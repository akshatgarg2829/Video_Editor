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
                val start = offset + (max(w.start, s.start) - s.start) / clip.speed
                val end = offset + (min(w.end, s.end) - s.start) / clip.speed
                if (end - start >= 0.05) result += w.copy(start = start, end = end)
            }
            offset += clip.outputLength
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
     * colours). Bold: big uppercase words, the word being spoken in the highlight colour.
     * Classic: text with a black outline. [look] sets font, colours, size and position;
     * [overlays] are the user's text items (titles, a "Subscribe" button...), each in its own style.
     */
    fun ass(
        chunks: List<CaptionChunk>,
        style: CaptionStyle,
        width: Int,
        height: Int,
        look: CaptionLook = CaptionLook(),
        overlays: List<TextOverlay> = emptyList(),
    ): String {
        val portrait = height > width
        val bold = style == CaptionStyle.Bold
        val base = when {
            bold && portrait -> height * 0.045
            bold -> height * 0.075
            portrait -> height * 0.03
            else -> height * 0.05
        }
        val size = (base * look.size).roundToInt()
        val outline = max(2, size / 12)
        val marginV = when (look.position) {
            CaptionPosition.Middle -> 0
            CaptionPosition.Top -> (height * 0.08).roundToInt()
            CaptionPosition.Bottom -> when {
                bold && portrait -> (height * 0.28).roundToInt()
                bold -> (height * 0.12).roundToInt()
                else -> (height * 0.06).roundToInt()
            }
        }
        val align = when (look.position) {
            CaptionPosition.Bottom -> 2
            CaptionPosition.Middle -> 5
            CaptionPosition.Top -> 8
        }
        val primary = assColor(look.color)
        val highlight = assColor(look.highlight)
        val unit = min(width, height)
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
        sb.appendLine("Style: Main,${look.font},$size,$primary,$highlight,&H00000000,&H80000000,-1,0,0,0,100,100,0,0,1,$outline,${if (bold) 2 else 1},$align,${width / 12},${width / 12},$marginV,1")
        val m = unit / 20
        sb.appendLine("Style: Title,Impact,${(unit * 0.11).roundToInt()},&H00FFFFFF,&H00FFFFFF,&H00000000,&H80000000,-1,0,0,0,100,100,1,0,1,${max(3, unit / 90)},3,8,$m,$m,${(height * 0.07).roundToInt()},1")
        sb.appendLine("Style: Subscribe,Arial,${(unit * 0.055).roundToInt()},&H00FFFFFF,&H00FFFFFF,&H002D2DE5,&H002D2DE5,-1,0,0,0,100,100,1,0,3,${max(6, unit / 60)},0,1,$m,$m,${(height * 0.08).roundToInt()},1")
        sb.appendLine("Style: Lower,Arial,${(unit * 0.05).roundToInt()},&H00FFFFFF,&H00FFFFFF,&HB0000000,&HB0000000,-1,0,0,0,100,100,0,0,3,${max(6, unit / 70)},0,1,$m,$m,${(height * 0.14).roundToInt()},1")
        sb.appendLine("Style: Arrow,Impact,${(unit * 0.08).roundToInt()},&H0000D4FF,&H0000D4FF,&H00000000,&H80000000,-1,0,0,0,100,100,0,0,1,${max(3, unit / 100)},2,4,$m,$m,0,1")
        sb.appendLine("Style: Label,Arial,${(unit * 0.06).roundToInt()},&H00FFFFFF,&H00FFFFFF,&HC0000000,&HC0000000,-1,0,0,0,100,100,0,0,3,${max(6, unit / 70)},0,5,$m,$m,0,1")
        sb.appendLine()
        sb.appendLine("[Events]")
        sb.appendLine("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text")
        val hl = assColor(look.highlight)
        val pc = assColor(look.color)
        for (chunk in chunks) {
            if (bold) {
                // One event per word: the whole chunk, with the current word highlighted and a touch bigger.
                chunk.words.forEachIndexed { i, word ->
                    val start = word.start
                    val end = if (i == chunk.words.lastIndex) chunk.end else chunk.words[i + 1].start
                    val text = chunk.words.mapIndexed { k, w ->
                        val t = escape(w.text.trim().uppercase().trimEnd('.', ',', ';', ':'))
                        if (k == i) "{\\c$hl&\\fscx110\\fscy110}$t{\\c$pc&\\fscx100\\fscy100}" else t
                    }.joinToString(" ")
                    sb.appendLine("Dialogue: 0,${time(start)},${time(max(end, start + 0.05))},Main,,0,0,0,,$text")
                }
            } else {
                sb.appendLine("Dialogue: 0,${time(chunk.start)},${time(chunk.end)},Main,,0,0,0,,${escape(chunk.text)}")
            }
        }
        for (o in overlays) {
            val (styleName, effect, text) = when (o.preset) {
                OverlayPreset.Title -> Triple("Title", "{\\fad(250,250)}", escape(o.text).uppercase())
                OverlayPreset.Subscribe -> Triple("Subscribe", "{\\fad(150,200)\\fscx60\\fscy60\\t(0,180,\\fscx112\\fscy112)\\t(180,320,\\fscx100\\fscy100)}", " ${escape(o.text)} ")
                OverlayPreset.LowerThird -> Triple("Lower", "{\\fad(250,250)}", " ${escape(o.text)} ")
                OverlayPreset.Arrow -> Triple("Arrow", "{\\fad(120,120)}", "\u2192 ${escape(o.text).uppercase()}")
                OverlayPreset.Label -> Triple("Label", "{\\fad(200,200)}", " ${escape(o.text)} ")
            }
            sb.appendLine("Dialogue: 1,${time(o.start)},${time(max(o.end, o.start + 0.2))},$styleName,,0,0,0,,$effect$text")
        }
        return sb.toString()
    }

    /**
     * The text of a cover picture: "bold" (white, thick black outline, last word yellow),
     * "clean" (white on a dark band at the bottom) or "gaming" (yellow, red outline, tilted).
     */
    fun coverAss(text: String, look: String, width: Int, height: Int): String {
        val unit = min(width, height)
        val words = escape(text.trim()).uppercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val (style, body) = when (look) {
            "clean" -> "Style: C,Arial,${(unit * 0.11).roundToInt()},&H00FFFFFF,&H00FFFFFF,&HB0000000,&HB0000000,-1,0,0,0,100,100,0,0,3,${unit / 30},0,2,${width / 20},${width / 20},${height / 12},1" to
                words.joinToString(" ")
            "gaming" -> "Style: C,Impact,${(unit * 0.2).roundToInt()},&H0000D4FF,&H0000D4FF,&H001A1AE0,&H00000000,-1,0,0,0,100,100,2,0,1,${unit / 45},${unit / 90},5,${width / 20},${width / 20},0,1" to
                "{\\frz4}" + words.joinToString(" ")
            else -> "Style: C,Impact,${(unit * 0.2).roundToInt()},&H00FFFFFF,&H00FFFFFF,&H00000000,&H00000000,-1,0,0,0,100,100,2,0,1,${unit / 40},${unit / 80},1,${width / 18},${width / 18},${height / 10},1" to
                words.mapIndexed { i, w -> if (i == words.lastIndex && words.size > 1) "{\\c&H0000D4FF&}$w{\\c&H00FFFFFF&}" else w }.joinToString(" ")
        }
        return buildString {
            appendLine("[Script Info]")
            appendLine("ScriptType: v4.00+")
            appendLine("PlayResX: $width")
            appendLine("PlayResY: $height")
            appendLine("WrapStyle: 0")
            appendLine("ScaledBorderAndShadow: yes")
            appendLine()
            appendLine("[V4+ Styles]")
            appendLine("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding")
            appendLine(style)
            appendLine()
            appendLine("[Events]")
            appendLine("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text")
            appendLine("Dialogue: 0,0:00:00.00,0:00:10.00,C,,0,0,0,,$body")
        }
    }

    /** "#RRGGBB" → ASS's "&H00BBGGRR". */
    fun assColor(hex: String): String {
        val h = hex.removePrefix("#").padEnd(6, 'F').take(6).uppercase()
        return "&H00${h.substring(4, 6)}${h.substring(2, 4)}${h.substring(0, 2)}"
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
