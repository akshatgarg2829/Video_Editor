package com.clipforge.server.engine.vision

import kotlinx.serialization.Serializable

/** Something seen in a piece of the video: what (a COCO name like "car"), how sure, how many. */
@Serializable
data class SeenObject(val label: String, val confidence: Double, val count: Int = 1)

/**
 * One small piece of the video (half a second at the usual rate): what's in the picture, and how
 * good the picture is.
 */
@Serializable
data class SceneChunk(
    val start: Double,
    val end: Double,
    val objects: List<SeenObject> = emptyList(),
    /** Average brightness, 0 (black) … 1 (white). */
    val brightness: Double = 0.5,
    /** How much fine detail there is (higher = sharper); compared within the same video. */
    val sharpness: Double = 0.0,
    /** The picture is turned 90° (the phone was rotated while recording). */
    val sideways: Boolean = false,
    /** Top-right corner changed on its own (a kill-feed entry popping up in a shooter), 0 … 1. */
    val corner: Double = 0.0,
) {
    fun has(label: String) = objects.any { it.label == label }
}

/** What the camera saw, piece by piece. Empty when it wasn't looked at (old analyses). */
@Serializable
data class SceneTimeline(
    val chunks: List<SceneChunk> = emptyList(),
    /** The object model used, or null when only the picture checks ran (no VISION_MODEL). */
    val detector: String? = null,
) {
    val isEmpty: Boolean get() = chunks.isEmpty()

    /** Each label with how many seconds it's on screen, most seen first. */
    fun labelSeconds(): List<Pair<String, Double>> = chunks
        .flatMap { c -> c.objects.map { it.label to (c.end - c.start) } }
        .groupBy({ it.first }, { it.second })
        .map { (label, s) -> label to s.sum() }
        .sortedByDescending { it.second }

    /** Where [labels] are on screen, as merged time spans. */
    fun spansWith(labels: Set<String>): List<ClosedFloatingPointRange<Double>> =
        mergeSpans(chunks.filter { c -> c.objects.any { it.label in labels } }.map { it.start..it.end })

    companion object {
        val Empty = SceneTimeline()

        fun mergeSpans(spans: List<ClosedFloatingPointRange<Double>>, gap: Double = 0.01): List<ClosedFloatingPointRange<Double>> {
            val sorted = spans.sortedBy { it.start }
            val out = mutableListOf<ClosedFloatingPointRange<Double>>()
            for (s in sorted) {
                val last = out.lastOrNull()
                if (last != null && s.start <= last.endInclusive + gap) {
                    out[out.size - 1] = last.start..maxOf(last.endInclusive, s.endInclusive)
                } else {
                    out += s
                }
            }
            return out
        }
    }
}

/** Why a stretch of the video is a bad shot. */
enum class ShotProblem(val words: String) {
    Dark("too dark"),
    Blurry("blurry or shaky"),
    Sideways("turned sideways"),
}

/** A stretch of bad shots, already long enough to matter (at least a second). */
data class BadShot(val start: Double, val end: Double, val problem: ShotProblem) {
    val length: Double get() = end - start
}

object ShotQuality {
    /** Darker than this (0–1) is too dark to watch, whatever the rest of the video looks like. */
    const val DARK = 0.07

    /** Much darker than the video usually is: the camera is pointing at a wall, a curtain, a desk. */
    const val DARK_SHARE = 0.4
    const val DARK_RELATIVE_MAX = 0.16

    /** Much less detail than the video usually has: motion blur from a fast pan, out of focus. */
    const val BLURRY_SHARE = 0.3

    /** A problem has to last this long to count (a quick pan through a dark spot is fine). */
    const val MIN_SECONDS = 1.0

    /**
     * The stretches to cut. Each piece is judged against the video's own usual brightness and
     * sharpness, so a night video isn't "too dark" everywhere and a soft phone video isn't
     * "blurry" everywhere.
     */
    fun badShots(scenes: SceneTimeline): List<BadShot> {
        val chunks = scenes.chunks
        if (chunks.size < 3) return emptyList()
        val brightness = chunks.map { it.brightness }.sorted()[chunks.size / 2]
        val sharpness = chunks.map { it.sharpness }.sorted()[chunks.size / 2]
        fun problem(c: SceneChunk): ShotProblem? = when {
            c.sideways -> ShotProblem.Sideways
            c.brightness < DARK || (c.brightness < DARK_RELATIVE_MAX && c.brightness < brightness * DARK_SHARE) -> ShotProblem.Dark
            // Little detail in a dim shot is a dark shot (a desk, a curtain), not a blurry one.
            sharpness > 0 && c.sharpness < sharpness * BLURRY_SHARE ->
                if (c.brightness < DARK_RELATIVE_MAX) ShotProblem.Dark else ShotProblem.Blurry
            else -> null
        }
        val result = mutableListOf<BadShot>()
        var run: BadShot? = null
        for (c in chunks) {
            val p = problem(c)
            run = when {
                p == null -> null.also { run?.let { if (it.length >= MIN_SECONDS - 1e-6) result += it } }
                run == null -> BadShot(c.start, c.end, p)
                // One stretch can mix problems (a dark, blurry pan): it keeps the first one's name.
                else -> run.copy(end = c.end)
            }
        }
        run?.let { if (it.length >= MIN_SECONDS - 1e-6) result += it }
        return result
    }
}
