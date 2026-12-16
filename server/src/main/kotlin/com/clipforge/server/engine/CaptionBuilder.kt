package com.clipforge.server.engine

import com.clipforge.server.captions.CaptionSegment
import com.clipforge.server.captions.Transcript
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Captions for the *edited* video. Words are timed on the original footage; after cutting, each
 * word that survived is moved to where it now plays, and words that were cut disappear with it.
 * Then words are grouped into what's on screen at once: 1–3 punchy words (Bold) or a normal
 * subtitle line (Classic).
 */
object CaptionBuilder {

    /** Moves the words that survived the cut onto the output timeline. */
    fun onOutput(words: List<Word>, clips: List<PlannedClip>): List<Word> {
        val result = mutableListOf<Word>()
        var offset = 0.0
        for (clip in clips) {
            val s = clip.source
            for (w in words) {
                val mid = (w.start + w.end) / 2
                if (mid < s.start || mid >= s.end) continue
                val start = offset + (max(w.start, s.start) - s.start)
                val end = offset + (min(w.end, s.end) - s.start)
                if (end - start >= 0.05) result += w.copy(start = start, end = end)
            }
            offset += s.length
        }
        return result
    }

    fun chunks(words: List<Word>, clips: List<PlannedClip>, style: CaptionStyle): List<CaptionChunk> {
        val placed = onOutput(words, clips)
        val (maxWords, maxChars, maxGap) = when (style) {
            CaptionStyle.Bold -> Triple(3, 18, 0.35)
            else -> Triple(12, 42, 0.7)
        }
        val chunks = mutableListOf<MutableList<Word>>()
        for (w in placed) {
            val current = chunks.lastOrNull()
            val text = current?.joinToString(" ") { it.text.trim() }.orEmpty()
            // A line may run a little long to finish its sentence, rather than leave one word on its own.
            val endsSentence = w.text.trimEnd().let { it.endsWith('.') || it.endsWith('?') || it.endsWith('!') }
            val limit = if (endsSentence && style != CaptionStyle.Bold) maxChars + 14 else maxChars
            val startNew = current == null ||
                current.size >= maxWords ||
                text.length + 1 + w.text.trim().length > limit ||
                w.start - current.last().end > maxGap ||
                current.last().text.trimEnd().let { it.endsWith('.') || it.endsWith('?') || it.endsWith('!') || it.endsWith('।') }
            if (startNew) chunks += mutableListOf(w) else current!! += w
        }
        return chunks.map { CaptionChunk(it) }
    }

    /** The captions to save and show in the app's Captions panel. */
    fun transcript(chunks: List<CaptionChunk>, words: List<Word>, clips: List<PlannedClip>, language: String): Transcript {
        // Even when nothing is burned in, the app gets readable lines.
        val lines = if (chunks.isNotEmpty()) chunks else chunks(words, clips, CaptionStyle.Classic)
        return Transcript(
            language = language,
            segments = lines.map { CaptionSegment((it.start * 1000).roundToInt(), (it.end * 1000).roundToInt(), it.text.take(500)) },
        )
    }

    /**
     * An ASS subtitle file (the format FFmpeg's `subtitles` filter draws, with fonts, outlines and
     * colours). Bold: big uppercase words in the lower middle, the word being spoken in yellow.
     * Classic: white text with a black outline at the bottom.
     */
    fun ass(chunks: List<CaptionChunk>, style: CaptionStyle, width: Int, height: Int): String {
        val portrait = height > width
        val bold = style == CaptionStyle.Bold
        val size = when {
            bold && portrait -> (height * 0.045).roundToInt()
            bold -> (height * 0.075).roundToInt()
            portrait -> (height * 0.03).roundToInt()
            else -> (height * 0.05).roundToInt()
        }
        val outline = max(2, size / 12)
        val marginV = when {
            bold && portrait -> (height * 0.28).roundToInt()
            bold -> (height * 0.12).roundToInt()
            else -> (height * 0.06).roundToInt()
        }
        val sb = StringBuilder()
        sb.appendLine("[Script Info]")
        sb.appendLine("ScriptType: v4.00+")
        sb.appendLine("PlayResX: $width")
        sb.appendLine("PlayResY: $height")
        sb.appendLine("WrapStyle: 0")
        sb.appendLine("ScaledBorderAndShadow: yes")
        sb.appendLine()
        sb.appendLine("[V4+ Styles]")
        sb.appendLine("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding")
        sb.appendLine("Style: Main,Arial,$size,&H00FFFFFF,&H0000FFFF,&H00000000,&H80000000,-1,0,0,0,100,100,0,0,1,$outline,${if (bold) 2 else 1},2,${width / 12},${width / 12},$marginV,1")
        sb.appendLine()
        sb.appendLine("[Events]")
        sb.appendLine("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text")
        for (chunk in chunks) {
            if (bold) {
                // One event per word: the whole chunk, with the current word yellow and a touch bigger.
                chunk.words.forEachIndexed { i, word ->
                    val start = word.start
                    val end = if (i == chunk.words.lastIndex) chunk.end else chunk.words[i + 1].start
                    val text = chunk.words.mapIndexed { k, w ->
                        val t = escape(w.text.trim().uppercase().trimEnd('.', ',', ';', ':'))
                        if (k == i) "{\\c&H0000FFFF&\\fscx110\\fscy110}$t{\\c&H00FFFFFF&\\fscx100\\fscy100}" else t
                    }.joinToString(" ")
                    sb.appendLine("Dialogue: 0,${time(start)},${time(max(end, start + 0.05))},Main,,0,0,0,,$text")
                }
            } else {
                sb.appendLine("Dialogue: 0,${time(chunk.start)},${time(chunk.end)},Main,,0,0,0,,${escape(chunk.text)}")
            }
        }
        return sb.toString()
    }

    private fun escape(text: String) = text.replace("\\", "").replace("{", "(").replace("}", ")").replace("\n", " ")

    /** ASS time: h:mm:ss.cc */
    private fun time(seconds: Double): String {
        val cs = (seconds * 100).roundToInt().coerceAtLeast(0)
        val h = cs / 360000
        val m = cs / 6000 % 60
        val s = cs / 100 % 60
        val c = cs % 100
        return "%d:%02d:%02d.%02d".format(h, m, s, c)
    }
}
