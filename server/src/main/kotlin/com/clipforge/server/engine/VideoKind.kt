package com.clipforge.server.engine

import com.clipforge.server.projects.ProjectType

/**
 * What kind of footage this is: the content, not the output (the edit type the user picked,
 * YouTube/Shorts/Gaming/Podcast, is the output). Each kind has its own skill file (skills/<kind>.md).
 */
enum class VideoKind(val id: String, val label: String) {
    Gaming("gaming", "gameplay"),
    Talking("talking", "talking to the camera / podcast"),
    Vlog("vlog", "vlog"),
    Street("street", "street or outdoor recording"),
    Daily("daily", "everyday recording"),
    ;

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id }
    }
}

/** The kind, how sure (0–1), and the reasons in plain words (shown in "What the AI did"). */
data class KindGuess(val kind: VideoKind, val confidence: Double, val reasons: List<String>)

/**
 * Guesses the kind from what was heard and seen. Rules, in order:
 * 1. The user picked Gaming, or the prompt names a game: gameplay.
 * 2. Nothing from the real world in the picture (no people, vehicles, animals or things) but
 *    plenty of sudden sounds (gunfire): a screen recording of a game.
 * 3. Talking most of the time with little camera movement: talking to the camera / podcast.
 * 4. Talking for a good part, the camera moving: a vlog.
 * 5. Little talking, vehicles in the picture a good part of the time: street / outdoor.
 * 6. Otherwise: an everyday recording.
 */
object VideoKindDetector {
    private val VEHICLES = setOf("car", "motorcycle", "bicycle", "bus", "truck", "traffic light", "train")

    fun guess(analysis: Analysis, type: ProjectType, intent: PromptIntent): KindGuess {
        val duration = analysis.info.duration.coerceAtLeast(0.1)
        val speech = analysis.words.sumOf { (it.end - it.start) } / duration
        val scenes = analysis.scenes
        val pieces = scenes.chunks.size.coerceAtLeast(1)
        fun share(test: (com.clipforge.server.engine.vision.SceneChunk) -> Boolean) = scenes.chunks.count(test).toDouble() / pieces
        val people = share { it.has("person") }
        val vehicles = share { c -> c.objects.any { it.label in VEHICLES } }
        val anything = share { it.objects.isNotEmpty() }
        val motion = analysis.motion.values.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        // Only sudden sounds outside speech count as gunfire: the start of a spoken word is sudden too,
        // so a person talking over a black screen would otherwise look like a game recording.
        val step = analysis.bursts.step
        val bursts = analysis.bursts.values.withIndex().sumOf { (i, v) ->
            val t = i * step
            if (analysis.words.any { t + step > it.start - 0.1 && t < it.end + 0.1 }) 0.0 else v
        } / duration
        val pct = { v: Double -> "${(v * 100).toInt()}%" }

        return when {
            type == ProjectType.Gaming ->
                KindGuess(VideoKind.Gaming, 1.0, listOf("you picked Gaming"))
            intent.game != null ->
                KindGuess(VideoKind.Gaming, 0.9, listOf("the description names ${intent.game}"))
            scenes.detector != null && anything < 0.1 && bursts >= 0.5 ->
                KindGuess(VideoKind.Gaming, 0.6, listOf("nothing from the real world in the picture", "lots of sudden sounds like gunfire"))
            speech >= 0.5 && motion < 0.08 ->
                KindGuess(VideoKind.Talking, 0.7, listOf("talking ${pct(speech)} of the time", "a steady camera"))
            speech >= 0.2 ->
                KindGuess(VideoKind.Vlog, 0.6, listOf("talking ${pct(speech)} of the time", "the camera moves"))
            scenes.detector != null && vehicles >= 0.3 ->
                KindGuess(VideoKind.Street, 0.7, listOf("vehicles in ${pct(vehicles)} of the video", "little or no talking") +
                    listOfNotNull(if (people >= 0.2) "people in ${pct(people)}" else null))
            else ->
                KindGuess(VideoKind.Daily, 0.4, listOf(if (speech < 0.05) "no talking" else "a little talking"))
        }
    }
}
