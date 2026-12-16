package com.clipforge.server.video

import com.clipforge.server.projects.AspectRatio
import java.util.Locale

/** A stretch of the video, from [start] to [end] seconds. */
data class Segment(val start: Double, val end: Double) {
    val length: Double get() = end - start
}

/** What the user asked the edit to do. */
data class EditRequest(
    val aspectRatio: AspectRatio,
    /** Longest the result may be, in seconds; null keeps everything. */
    val targetSeconds: Int?,
    val removeSilences: Boolean,
)

/**
 * The decisions of an edit, as plain functions with no FFmpeg in them, so each one can be
 * tested on its own. [FfmpegVideoProcessor] runs them in order.
 */
object EditPlan {

    /** Silence shorter than this is a natural pause, not something to cut. */
    const val MIN_SILENCE_SECONDS = 0.7

    /** Quieter than this counts as silence (decibels; 0 dB is the loudest). */
    const val SILENCE_THRESHOLD_DB = -35

    /** Kept on each side of a cut so words don't sound clipped. */
    const val PADDING_SECONDS = 0.15

    /** Bits left over shorter than this are dropped: they'd only look like a glitch. */
    const val MIN_SEGMENT_SECONDS = 0.3

    /**
     * Many tiny cuts make FFmpeg slow; more than this and the shortest gaps are kept instead.
     * It also keeps the filter (passed on the command line) well under Windows' 32,767-character limit.
     */
    const val MAX_SEGMENTS = 150

    /**
     * Reads FFmpeg's `silencedetect` output, which looks like:
     * ```
     * [silencedetect @ 0x...] silence_start: 12.48
     * [silencedetect @ 0x...] silence_end: 15.02 | silence_duration: 2.54
     * ```
     * A silence that runs to the end of the file has a start but no end: it ends at [duration].
     */
    fun parseSilences(output: String, duration: Double): List<Segment> {
        val silences = mutableListOf<Segment>()
        var start: Double? = null
        for (line in output.lineSequence()) {
            Regex("""silence_start: (-?[0-9.]+)""").find(line)?.let { start = it.groupValues[1].toDouble().coerceAtLeast(0.0) }
            Regex("""silence_end: ([0-9.]+)""").find(line)?.let { match ->
                start?.let { silences += Segment(it, match.groupValues[1].toDouble()) }
                start = null
            }
        }
        start?.let { silences += Segment(it, duration) }
        return silences
    }

    /**
     * The parts to keep: everything except the silences, with a little [PADDING_SECONDS] left
     * around each cut. Silences shorter than [MIN_SILENCE_SECONDS] are left alone.
     */
    fun keepSegments(duration: Double, silences: List<Segment>): List<Segment> {
        val cuts = silences
            .filter { it.length >= MIN_SILENCE_SECONDS }
            .map { Segment(it.start + PADDING_SECONDS, it.end - PADDING_SECONDS) }
            .filter { it.length > 0 }
            .sortedBy { it.start }
        val keep = mutableListOf<Segment>()
        var position = 0.0
        for (cut in cuts) {
            if (cut.start > position) keep += Segment(position, cut.start)
            position = maxOf(position, cut.end)
        }
        if (position < duration) keep += Segment(position, duration)
        val result = keep.filter { it.length >= MIN_SEGMENT_SECONDS }
        // A video that's all silence: keep it whole rather than produce nothing.
        return result.ifEmpty { listOf(Segment(0.0, duration)) }
    }

    /** Joins segments separated by tiny gaps until there are at most [max]. */
    fun limitCount(segments: List<Segment>, max: Int = MAX_SEGMENTS): List<Segment> {
        var result = segments
        while (result.size > max) {
            // Close the smallest gap.
            val i = (0 until result.size - 1).minBy { result[it + 1].start - result[it].end }
            result = result.take(i) + Segment(result[i].start, result[i + 1].end) + result.drop(i + 2)
        }
        return result
    }

    /** Keeps the first [targetSeconds] of the kept material (null: all of it). */
    fun limitLength(segments: List<Segment>, targetSeconds: Int?): List<Segment> {
        if (targetSeconds == null) return segments
        var left = targetSeconds.toDouble()
        val result = mutableListOf<Segment>()
        for (segment in segments) {
            if (left <= 0) break
            val length = minOf(segment.length, left)
            result += Segment(segment.start, segment.start + length)
            left -= length
        }
        return result
    }

    /** Output size for each shape (width × height, both even, as H.264 requires). */
    fun outputSize(aspectRatio: AspectRatio): Pair<Int, Int> = when (aspectRatio) {
        AspectRatio.Landscape -> 1280 to 720
        AspectRatio.Portrait -> 720 to 1280
        AspectRatio.Square -> 1080 to 1080
    }

    /**
     * The FFmpeg filter that cuts out everything but [segments], joins the rest, and reframes it:
     * scale until the frame is filled, then crop the middle (so a 16:9 video becomes a 9:16 Short
     * by keeping the centre).
     *
     * One line, with `;` between the steps: it's passed straight on FFmpeg's command line.
     */
    fun filterGraph(segments: List<Segment>, hasAudio: Boolean, width: Int, height: Int): String {
        val parts = StringBuilder()
        val inputs = StringBuilder()
        segments.forEachIndexed { i, s ->
            val start = s.start.fmt()
            val end = s.end.fmt()
            parts.append("[0:v]trim=start=$start:end=$end,setpts=PTS-STARTPTS[v$i];")
            inputs.append("[v$i]")
            if (hasAudio) {
                parts.append("[0:a]atrim=start=$start:end=$end,asetpts=PTS-STARTPTS[a$i];")
                inputs.append("[a$i]")
            }
        }
        val audio = if (hasAudio) 1 else 0
        val joinedAudio = if (hasAudio) "[aout]" else ""
        parts.append("${inputs}concat=n=${segments.size}:v=1:a=$audio[vjoined]$joinedAudio;")
        parts.append("[vjoined]scale=$width:$height:force_original_aspect_ratio=increase,crop=$width:$height,setsar=1,fps=30[vout]")
        return parts.toString()
    }

    private fun Double.fmt() = String.format(Locale.ROOT, "%.3f", this)
}
