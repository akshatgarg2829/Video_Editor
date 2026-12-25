package com.clipforge.server.engine

import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import com.clipforge.server.video.Segment
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// =====================================================================================
// What the user asks for
// =====================================================================================

/** How captions look when burned into the video. */
@Serializable
enum class CaptionStyle(val dbValue: String) {
    /** Picked from the edit type: Bold for Shorts and Gaming, Classic otherwise. */
    @SerialName("auto") Auto("auto"),
    /** Big, bold, a few words at a time, the spoken word highlighted (Shorts style). */
    @SerialName("bold") Bold("bold"),
    /** Normal subtitles at the bottom, one or two lines. */
    @SerialName("classic") Classic("classic"),
    /** Not burned in: the app shows them over the video and the export has none. */
    @SerialName("none") None("none"),
    ;

    companion object {
        fun fromDb(value: String?) = entries.firstOrNull { it.dbValue == value } ?: Auto
    }
}

/** Output size. Edits render at Full HD; exports can pick another size. */
@Serializable
enum class OutputQuality(val dbValue: String, val shortSide: Int) {
    @SerialName("hd") HD("hd", 720),
    @SerialName("fullhd") FullHD("fullhd", 1080),
    @SerialName("uhd") UltraHD("uhd", 2160),
    ;

    companion object {
        fun fromDb(value: String?) = entries.firstOrNull { it.dbValue == value } ?: FullHD
    }
}

/**
 * Everything the user chose for one edit. The edit type changes *how* the engine edits
 * (see [EditStyle]); the switches turn single tools on or off; [brief] is the free-text prompt.
 */
data class EditRequest(
    val type: ProjectType = ProjectType.YouTube,
    val aspectRatio: AspectRatio = AspectRatio.Landscape,
    /** Longest the result may be, in seconds; null lets the engine decide. */
    val targetSeconds: Int? = null,
    val brief: String = "",
    val removeSilences: Boolean = true,
    val removeFillers: Boolean = true,
    val captions: Boolean = false,
    val captionStyle: CaptionStyle = CaptionStyle.Auto,
    /** Punch-in zooms on the best moments and quick flash transitions between clips. */
    val hypeFx: Boolean = true,
    val music: Boolean = false,
    val colorGrade: Boolean = true,
    /** Noise cleanup and volume levelling. */
    val cleanAudio: Boolean = true,
    val quality: OutputQuality = OutputQuality.FullHD,
    val fps: Int = 30,
    /** A hand-made edit from the Editor: render exactly this instead of planning. */
    val manual: EditTimeline? = null,
    /** The summary of the version the hand-made edit started from (title, tags...). */
    val base: EditSummary? = null,
    /** Speech-to-text language from the user's settings ("auto" lets Whisper detect it). */
    val language: String = "auto",
    /** The description already read into a command (by Claude); null: the built-in reader reads [brief]. */
    val command: EditCommand? = null,
    /** Chosen in the app: make this many separate Shorts (2–20). Wins over the description's number. */
    val shortsCount: Int? = null,
    /** Chosen in the app: each Short's length in seconds. Wins over the description's length. */
    val shortSeconds: Int? = null,
    /** Several clips joined into one video: where each clip starts in it, in seconds (empty: one clip). */
    val clipStarts: List<Double> = emptyList(),
    /** Chosen in the app: make a montage of these moments. Wins over the description. */
    val montageStyle: MontageStyle? = null,
    /** Chosen in the app: the order of the montage's plays. */
    val montageOrder: MontageOrder? = null,
)

// =====================================================================================
// What the engine learns from the footage
// =====================================================================================

/** One spoken word, [start]–[end] seconds into the footage, with Whisper's confidence (0–1). */
@Serializable
data class Word(val start: Double, val end: Double, val text: String, val confidence: Double = 1.0) {
    /** Lower-case letters and digits only: "Let's," → "lets". */
    val bare: String get() = text.lowercase().filter { it.isLetterOrDigit() }
}

/** A value measured every [step] seconds (loudness in dB, motion 0–1). */
@Serializable
data class Timeline(val step: Double, val values: List<Double>) {
    fun at(seconds: Double): Double =
        values.getOrElse((seconds / step).toInt().coerceAtLeast(0)) { values.lastOrNull() ?: 0.0 }

    /** Average over [from]–[to] seconds. */
    fun mean(from: Double, to: Double): Double {
        val a = (from / step).toInt().coerceIn(0, values.size)
        val b = (to / step).toInt().coerceIn(a, values.size)
        if (a >= values.size) return values.lastOrNull() ?: 0.0
        val slice = values.subList(a, maxOf(b, a + 1).coerceAtMost(values.size))
        return slice.average()
    }

    companion object {
        val Empty = Timeline(0.5, emptyList())
    }
}

@Serializable
data class VideoInfo(
    val duration: Double,
    val width: Int,
    val height: Int,
    val hasAudio: Boolean,
)

/** Everything measured about one video, in one place. Saved next to the video so re-edits are quick. */
@Serializable
data class Analysis(
    val info: VideoInfo,
    /** Loudness every half second, in dB (about -60 quiet … 0 loudest). */
    val loudness: Timeline,
    /** How much the picture changes every half second, 0 (still) … 1 (a new scene). */
    val motion: Timeline,
    /** Quiet stretches found by FFmpeg (precise to a few milliseconds). */
    val silences: List<Segment>,
    /** Moments the picture jumps to a new scene. */
    val sceneCuts: List<Double>,
    /** What's said, word by word. Empty when there is no speech or no speech-to-text. */
    val words: List<Word>,
    val language: String,
    /**
     * Sudden sounds every half second: how many tenth-of-a-second bursts jump well above the
     * sound just before them (gunshots, explosions, a kill sound). Busy stretches are fights.
     */
    val bursts: Timeline = Timeline.Empty,
    /** What the camera saw, piece by piece: objects, brightness, sharpness, sideways. */
    val scenes: com.clipforge.server.engine.vision.SceneTimeline = com.clipforge.server.engine.vision.SceneTimeline.Empty,
    /** When Whisper heard laughter, in seconds (funny moments). */
    val laughs: List<Double> = emptyList(),
)

// =====================================================================================
// What the engine decides
// =====================================================================================

/** How the picture is fitted to the output shape. */
enum class Reframe {
    /** Fill the frame and crop the middle (faces stay centred). */
    Fill,
    /** Whole picture, with a blurred copy filling the empty space (gameplay in a Short). */
    FitBlur,
}

enum class ColorLook(val label: String) {
    Natural("natural"),
    Vivid("vivid"),
    Warm("warm"),
    Cinematic("cinematic"),
    Mono("black and white"),
}

enum class MusicMood(val label: String) { Energetic("energetic"), Chill("chill"), Calm("calm") }

/** One kept piece of the footage, in output order. */
data class PlannedClip(
    val source: Segment,
    /** Punch-in zoom (1.0 = none). */
    val zoom: Double = 1.0,
    /** Starts with a quick flash (a jump to a different moment). */
    val flash: Boolean = false,
    /** Playback speed (1.0 = normal; 0.5 = slow motion). */
    val speed: Double = 1.0,
) {
    val outputLength: Double get() = source.length / speed
}

/** A caption on the *output* timeline: a few words shown together, each with its own timing. */
data class CaptionChunk(val words: List<Word>) {
    val start: Double get() = words.first().start
    val end: Double get() = words.last().end
    val text: String get() = words.joinToString(" ") { it.text.trim() }
}

/** The complete recipe for the renderer. */
data class RenderPlan(
    val clips: List<PlannedClip>,
    val width: Int,
    val height: Int,
    val fps: Int,
    val reframe: Reframe,
    val color: ColorLook?,
    val denoise: Boolean,
    val levelLoudness: Boolean,
    val music: MusicMood?,
    /** How loud the music is under the video (0–1), and how loud the video must be to push it down. */
    val musicGain: Double = 0.3,
    val duckThreshold: Double = 0.03,
    /** Burned-in captions (output timeline); empty for none. */
    val captions: List<CaptionChunk>,
    val captionStyle: CaptionStyle,
    /** Output second showing the best moment, for the thumbnail. */
    val thumbnailAt: Double,
    val captionLook: CaptionLook = CaptionLook(),
    /** Text on the video (output timeline). */
    val overlays: List<TextOverlay> = emptyList(),
    /** Output second the music starts at. */
    val musicStart: Double = 0.0,
    /** Leave out the video's own sound (only the music, if any, is heard). */
    val muteSource: Boolean = false,
    /** The video's own sound level under the music (1 = as recorded; a montage puts the music first). */
    val sourceGain: Double = 1.0,
) {
    val outputSeconds: Double get() = clips.sumOf { it.outputLength }
}

/**
 * A change the user can apply with one tap in the Editor. [changes] are option names with their
 * new value, e.g. `music=true` or `target=30`; the server re-runs the edit with them.
 */
@Serializable
data class Suggestion(
    val id: String,
    val title: String,
    val detail: String,
    val changes: Map<String, String> = emptyMap(),
)

/** A moment worth knowing about, on the output timeline. */
@Serializable
data class Highlight(val atSeconds: Double, val label: String)

/**
 * One of several Shorts made from the same footage: where it comes from, how long it is, and its
 * video file (the server fills [mediaId] in once it's saved).
 */
@Serializable
data class ShortClip(
    val index: Int,
    val title: String,
    /** Where it starts in the footage, in seconds. */
    val sourceStart: Double,
    val seconds: Double,
    val mediaId: String? = null,
)

/** Something seen in the video ("car") and its total time on screen. */
@Serializable
data class SeenLabel(val label: String, val seconds: Double)

/** What the engine did, explained, plus ideas for the next version and publishing text. */
@Serializable
data class EditSummary(
    val title: String = "",
    val description: String = "",
    val tags: List<String> = emptyList(),
    /** Plain sentences: "Removed 23 silences (1:12)". */
    val actions: List<String> = emptyList(),
    val highlights: List<Highlight> = emptyList(),
    val suggestions: List<Suggestion> = emptyList(),
    val sourceSeconds: Double = 0.0,
    val outputSeconds: Double = 0.0,
    val planner: String = "local",
    /** The edit as the Editor's timeline shows it (null for edits made before the Editor could change them). */
    val timeline: EditTimeline? = null,
    /** What kind of footage it is: gaming, talking, vlog, street, daily (null for older edits). */
    val videoKind: String? = null,
    /** What the description was understood as, in plain words; null when there was no description. */
    val understood: String? = null,
    /** What's in the video and for how long, most seen first. */
    val seen: List<SeenLabel> = emptyList(),
    /** "Make 10 Shorts": every Short made from this footage, best first (empty for a normal edit). */
    val shorts: List<ShortClip> = emptyList(),
) {
    companion object {
        val Empty = EditSummary()
    }
}

/** Everything the planner produces. */
data class EditDecision(val plan: RenderPlan, val summary: EditSummary)
