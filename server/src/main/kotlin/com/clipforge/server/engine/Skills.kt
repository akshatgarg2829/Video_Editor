package com.clipforge.server.engine

import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * How to edit one kind of footage, written as a file anyone can read and change:
 * `skills/<kind>.md` (gaming.md, vlog.md…). The top part between `---` lines are settings the
 * built-in planner uses; the rest is plain instructions, which the Claude planner follows when
 * it's turned on.
 *
 * ```
 * ---
 * mode: keep            # keep (everything worth keeping) or highlights (best moments)
 * cut_bad_shots: true   # cut dark, blurry and sideways stretches
 * max_pause: 0.5        # longest pause kept between words, seconds
 * denoise: false        # clean background noise from the voice
 * action_weight: 0.3    # how much gunfire/explosions count towards a highlight
 * pre_roll: 3           # seconds kept before a highlight
 * post_roll: 2          # … and after
 * min_word_confidence: 0.25
 * music: chill          # calm, chill or energetic (when music is on), or none
 * ---
 * # Street recording
 * Keep the walk flowing…
 * ```
 * A setting that isn't in the file keeps the edit type's own value.
 */
data class Skill(
    val kind: VideoKind,
    val settings: Map<String, String>,
    val instructions: String,
) {
    private fun number(key: String) = settings[key]?.toDoubleOrNull()
    private fun flag(key: String) = settings[key]?.lowercase()?.let { it == "true" || it == "yes" || it == "on" }

    val highlights: Boolean? get() = settings["mode"]?.lowercase()?.let { it == "highlights" }
    val cutBadShots: Boolean get() = flag("cut_bad_shots") ?: true
    val musicOff: Boolean get() = settings["music"]?.lowercase() == "none"

    /** The edit type's style with this skill's settings on top. */
    fun applyTo(style: EditStyle): EditStyle = style.copy(
        highlightReel = highlights ?: style.highlightReel,
        maxPause = number("max_pause") ?: style.maxPause,
        denoise = flag("denoise") ?: style.denoise,
        actionWeight = number("action_weight") ?: style.actionWeight,
        preRoll = number("pre_roll") ?: style.preRoll,
        postRoll = number("post_roll") ?: style.postRoll,
        minWordConfidence = number("min_word_confidence") ?: style.minWordConfidence,
        music = settings["music"]?.let { m -> MusicMood.entries.firstOrNull { it.name.equals(m, ignoreCase = true) } } ?: style.music,
    )

    companion object {
        /** Reads a skill file's text: the settings between the first two `---` lines, then the instructions. */
        fun parse(kind: VideoKind, text: String): Skill {
            val lines = text.replace("\r\n", "\n").lines()
            if (lines.firstOrNull()?.trim() != "---") return Skill(kind, emptyMap(), text.trim())
            val end = lines.drop(1).indexOfFirst { it.trim() == "---" }.takeIf { it >= 0 }?.plus(1) ?: return Skill(kind, emptyMap(), text.trim())
            val settings = lines.subList(1, end).mapNotNull { line ->
                val clean = line.substringBefore('#').trim()
                if (':' !in clean) null else clean.substringBefore(':').trim().lowercase() to clean.substringAfter(':').trim()
            }.filter { it.first.isNotEmpty() && it.second.isNotEmpty() }.toMap()
            return Skill(kind, settings, lines.drop(end + 1).joinToString("\n").trim())
        }
    }
}

/**
 * Finds the skill for a kind: in SKILLS_DIR if that's set and has the file (so the rules can be
 * changed without rebuilding the server), otherwise the one built into the server.
 */
object Skills {
    private val log = LoggerFactory.getLogger(Skills::class.java)
    private val directory: Path? = System.getenv("SKILLS_DIR")?.takeIf { it.isNotBlank() }?.let { Path.of(it) }

    fun forKind(kind: VideoKind): Skill = load(kind) ?: Skill(kind, emptyMap(), "")

    private fun load(kind: VideoKind): Skill? {
        val name = "${kind.id}.md"
        try {
            directory?.resolve(name)?.takeIf { Files.isRegularFile(it) }?.let { return Skill.parse(kind, Files.readString(it)) }
        } catch (e: Exception) {
            log.warn("Couldn't read the skill {} from SKILLS_DIR ({}); using the built-in one", name, e.message)
        }
        return Skills::class.java.getResourceAsStream("/skills/$name")?.use { Skill.parse(kind, it.readBytes().decodeToString()) }
    }
}
