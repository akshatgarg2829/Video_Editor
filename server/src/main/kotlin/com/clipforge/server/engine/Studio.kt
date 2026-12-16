package com.clipforge.server.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// =====================================================================================
// An edit as the Editor's timeline shows it, and as the user changes it by hand.
// Times of clips and caption lines are seconds of the ORIGINAL footage; overlays and music
// are seconds of the EDITED video.
// =====================================================================================

/** One kept piece of the footage, played at [speed] (0.25–4×), with an optional punch-in [zoom]. */
@Serializable
data class TimelineClip(
    val start: Double,
    val end: Double,
    val speed: Double = 1.0,
    val zoom: Double = 1.0,
    val flash: Boolean = false,
)

/** A caption line on the footage's timeline; an edit replaces the words said in [start]–[end] with [text] ("" removes them). */
@Serializable
data class CaptionLine(val start: Double, val end: Double, val text: String)

@Serializable
enum class CaptionPosition {
    @SerialName("bottom") Bottom,
    @SerialName("middle") Middle,
    @SerialName("top") Top,
}

/** How burned-in captions look. Colours are "#RRGGBB"; [size] scales the usual size (0.6–1.8). */
@Serializable
data class CaptionLook(
    val font: String = "Arial",
    val color: String = "#FFFFFF",
    val highlight: String = "#FFFF00",
    val size: Double = 1.0,
    val position: CaptionPosition = CaptionPosition.Bottom,
) {
    fun validated() = copy(
        font = font.takeIf { it in FONTS } ?: "Arial",
        color = color.takeIf { HEX.matches(it) } ?: "#FFFFFF",
        highlight = highlight.takeIf { HEX.matches(it) } ?: "#FFFF00",
        size = size.coerceIn(0.6, 1.8),
    )

    companion object {
        /** Fonts the editor offers; the server's font library picks the closest it has. */
        val FONTS = listOf("Arial", "Impact", "Georgia", "Verdana", "Courier New", "Comic Sans MS")
        private val HEX = Regex("#[0-9A-Fa-f]{6}")
    }
}

/** Ready-made looks for text on the video. */
@Serializable
enum class OverlayPreset {
    /** Big bold title at the top. */
    @SerialName("title") Title,
    /** A red "Subscribe" style button that pops in at the bottom left. */
    @SerialName("subscribe") Subscribe,
    /** Name/topic strip at the bottom left. */
    @SerialName("lower_third") LowerThird,
    /** A yellow arrow with a word, pointing at something. */
    @SerialName("arrow") Arrow,
    /** A plain label in the middle. */
    @SerialName("label") Label,
}

/** Text shown on the edited video from [start] to [end] seconds. */
@Serializable
data class TextOverlay(val text: String, val start: Double, val end: Double, val preset: OverlayPreset = OverlayPreset.Title)

/** Background music: [mood] "none", "energetic", "chill" or "calm"; [volume] 0–1; starts [start] seconds into the edit. */
@Serializable
data class MusicChoice(val mood: String = "none", val volume: Double = 0.3, val start: Double = 0.0) {
    val musicMood: MusicMood? get() = MusicMood.entries.firstOrNull { it.name.equals(mood, ignoreCase = true) }
}

/** The whole edit, as the Editor shows it. Sent back (changed) to render a hand-made version. */
@Serializable
data class EditTimeline(
    val clips: List<TimelineClip>,
    val captionStyle: CaptionStyle = CaptionStyle.Auto,
    val captionLook: CaptionLook = CaptionLook(),
    val captionEdits: List<CaptionLine> = emptyList(),
    val overlays: List<TextOverlay> = emptyList(),
    val music: MusicChoice = MusicChoice(),
) {
    val outputSeconds: Double get() = clips.sumOf { (it.end - it.start) / it.speed }

    /** Problems the user must fix, or empty. [sourceSeconds] is the footage's length. */
    fun problems(sourceSeconds: Double): List<String> = buildList {
        if (clips.isEmpty()) add("Keep at least one clip.")
        if (clips.size > MAX_CLIPS) add("Use at most $MAX_CLIPS clips.")
        clips.forEach { c ->
            if (c.end - c.start < 0.1 || c.start < -0.01 || c.end > sourceSeconds + 0.5) {
                add("A clip is outside the video or shorter than 0.1 s.")
                return@forEach
            }
            if (c.speed !in 0.25..4.0) add("Speed must be between 0.25× and 4×.")
        }
        if (overlays.size > MAX_OVERLAYS) add("Use at most $MAX_OVERLAYS text items.")
        if (overlays.any { it.text.isBlank() || it.text.length > 120 || it.end <= it.start }) add("Each text item needs 1–120 characters and an end after its start.")
        if (captionEdits.size > 2000 || captionEdits.any { it.text.length > 300 || it.end < it.start }) add("A caption line is too long.")
        if (music.volume !in 0.0..1.0) add("Music volume must be between 0 and 100%.")
    }.distinct()

    companion object {
        const val MAX_CLIPS = 150
        const val MAX_OVERLAYS = 30

        fun fromPlan(plan: RenderPlan, look: CaptionLook = CaptionLook(), edits: List<CaptionLine> = emptyList(), overlays: List<TextOverlay> = emptyList()) = EditTimeline(
            clips = plan.clips.map { TimelineClip(it.source.start, it.source.end, it.speed, it.zoom, it.flash) },
            captionStyle = plan.captionStyle,
            captionLook = look,
            captionEdits = edits,
            overlays = overlays,
            music = plan.music?.let { MusicChoice(it.name.lowercase(), plan.musicGain, plan.musicStart) } ?: MusicChoice(),
        )
    }
}

object CaptionEdits {
    /**
     * The footage's words with the user's caption edits applied: words said inside an edited
     * line are replaced by the new text, spread over the same time (longer words get more time).
     */
    fun apply(words: List<Word>, edits: List<CaptionLine>): List<Word> {
        if (edits.isEmpty()) return words
        val result = words.filter { w -> val mid = (w.start + w.end) / 2; edits.none { mid >= it.start && mid < it.end } }.toMutableList()
        for (line in edits) {
            val tokens = line.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) continue
            val total = tokens.sumOf { it.length + 1 }.toDouble()
            var t = line.start
            val span = (line.end - line.start).coerceAtLeast(0.2)
            for (token in tokens) {
                val d = span * (token.length + 1) / total
                result += Word(t, t + d, token)
                t += d
            }
        }
        return result.sortedBy { it.start }
    }

    /** Caption lines on the footage's timeline (for the Editor's caption list), edits included. */
    fun lines(words: List<Word>, clips: List<TimelineClip>, edits: List<CaptionLine>): List<CaptionLine> {
        val applied = apply(words, edits)
        val kept = applied.filter { w -> val mid = (w.start + w.end) / 2; clips.any { mid >= it.start && mid < it.end } }
        val chunks = CaptionBuilder.chunks(kept, listOf(PlannedClip(com.clipforge.server.video.Segment(0.0, (kept.lastOrNull()?.end ?: 0.0) + 1))), CaptionStyle.Classic)
        return chunks.map { CaptionLine(it.start, it.end, it.text) }
    }
}
