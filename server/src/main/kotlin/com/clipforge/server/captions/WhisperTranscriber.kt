package com.clipforge.server.captions

import com.clipforge.server.video.VideoProcessingException
import com.clipforge.server.video.runProgram
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPOutputStream

/**
 * Speech-to-text with **Whisper**, OpenAI's free speech-recognition model, run on this computer
 * through **whisper.cpp** (a fast C++ version with a command-line program, `whisper-cli`).
 * Nothing is sent to another company: the audio never leaves the server.
 *
 * Two outside programs, run like FFmpeg is:
 *
 * 1. `ffmpeg` takes the sound out of the video as the format Whisper wants:
 *    16,000 samples a second, one channel (mono), plain 16-bit WAV.
 * 2. `whisper-cli` listens to it and writes a JSON file with one entry per line of speech.
 *    `-ml 42 -sow` keeps each line under about 42 characters, split between words, so a line
 *    fits on a phone screen as a caption.
 *
 * Whisper sometimes "hallucinates" on sound that isn't clear speech (game noise, music, long
 * quiet parts): it invents text, or gets stuck repeating a few characters like "-4-4-4-4…".
 * Three things guard against that:
 * - `-mc 0`: each piece of audio is transcribed on its own, without the previous text as a hint.
 *   Carrying text over is what lets one mistake turn into an endless repetition loop.
 * - `-sns`: never write tokens that aren't speech (symbols, music notes…).
 * - [parse] throws away lines that still look like a loop or have no words in them.
 * - Optional: a voice-activity model ([vadModel]) only sends the parts with a voice to Whisper.
 *
 * @param whisper the whisper-cli program (or its full path).
 * @param model the model file, e.g. ggml-base.bin. Bigger models are more accurate but slower.
 * @param language "auto" to detect it, or a code like "en" or "hi".
 * @param vadModel optional Silero VAD model file (ggml-silero-….bin). Strongly recommended for
 *   gameplay and other videos with lots of sound that isn't talking.
 */
class WhisperTranscriber(
    private val whisper: String,
    private val model: String,
    private val ffmpeg: String = "ffmpeg",
    private val language: String = "auto",
    private val threads: Int = 4,
    private val vadModel: String? = null,
) : Transcriber {

    override suspend fun transcribe(video: Path, workDir: Path): Transcript {
        val audio = workDir.resolve("speech.wav")
        runProgram(
            listOf(
                ffmpeg, "-hide_banner", "-nostdin", "-y", "-i", video.toString(),
                "-vn", "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", audio.toString(),
            ),
            missingMessage = "The video tools (FFmpeg) aren't installed on the server.",
            failedMessage = "Couldn't read the sound of this video for captions.",
        )

        val outputBase = workDir.resolve("captions") // whisper-cli adds ".json"
        runProgram(
            listOf(
                whisper, "-m", model, "-f", audio.toString(),
                "-l", language, "-t", threads.toString(),
                "-ml", MAX_LINE_CHARS.toString(), "-sow",
                "-mc", "0", "-sns",
                "-oj", "-of", outputBase.toString(), "-np",
            ) + (if (vadModel != null) listOf("--vad", "-vm", vadModel) else emptyList()),
            missingMessage = "Captions aren't set up on the server (Whisper isn't installed).",
            failedMessage = "Couldn't make captions for this video.",
        )

        val json = workDir.resolve("captions.json")
        if (!Files.exists(json)) throw VideoProcessingException("Couldn't make captions for this video.")
        return parse(Files.readString(json))
    }

    companion object {
        /** Longest caption line, in characters. */
        const val MAX_LINE_CHARS = 42

        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Reads whisper.cpp's JSON output (`-oj`). Only the parts we need are described below;
         * `ignoreUnknownKeys` skips the rest (model details, system info...).
         */
        fun parse(text: String): Transcript {
            val output = json.decodeFromString<WhisperOutput>(text)
            val segments = output.transcription.mapNotNull { entry ->
                val line = entry.text.trim()
                when {
                    line.isEmpty() -> null
                    // Whisper marks sounds that aren't speech like [BLANK_AUDIO], [Music] or (laughs).
                    line.startsWith("[") && line.endsWith("]") -> null
                    line.startsWith("(") && line.endsWith(")") -> null
                    looksLikeHallucination(line) -> null
                    else -> CaptionSegment(
                        startMs = entry.offsets.from.toInt(),
                        endMs = maxOf(entry.offsets.from, entry.offsets.to).toInt(),
                        text = line.take(500),
                    )
                }
            }
            val cleaned = dropRepeatedLines(segments).flatMap { splitLong(it) }
            return Transcript(language = output.result?.language ?: "und", segments = cleaned)
        }

        /** A run of the same short piece this many times in a row is a loop, not speech. */
        private const val MAX_REPEATS = 5

        /**
         * True for text Whisper made up rather than heard:
         * - no letters at all ("-4-4-4", "...", "♪ ♪"), in any alphabet;
         * - one short piece repeated over and over ("-4-4-4-4-4-4", "the the the the the the");
         * - text that squeezes very small when zipped, the test Whisper itself uses for a stuck
         *   decoder (normal speech zips to about half; a loop zips to almost nothing).
         */
        internal fun looksLikeHallucination(text: String): Boolean {
            if (text.none { it.isLetter() }) return true
            val compact = text.filterNot { it.isWhitespace() }
            // A long run of one short piece that makes up most of the line. (Short runs are fine:
            // "Noooooo!" is a real word in a gaming video.)
            val loop = Regex("(.{1,12}?)\\1{$MAX_REPEATS,}").findAll(compact).maxOfOrNull { it.value.length } ?: 0
            if (loop >= 12 && loop * 2 >= compact.length) return true
            return text.length >= 40 && compressionRatio(text) > 2.4
        }

        private fun compressionRatio(text: String): Double {
            val bytes = text.toByteArray()
            val zipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.size()
            return bytes.size.toDouble() / zipped
        }

        /** Whisper stuck on one line repeats it back to back. Keep it at most twice in a row. */
        private fun dropRepeatedLines(segments: List<CaptionSegment>): List<CaptionSegment> {
            val result = mutableListOf<CaptionSegment>()
            var run = 0
            for (segment in segments) {
                val same = result.lastOrNull()?.text.equals(segment.text, ignoreCase = true)
                run = if (same) run + 1 else 1
                if (run <= 2) result += segment
            }
            return result
        }

        /**
         * A line longer than a caption should be (Whisper can't split a "word" with no spaces in it)
         * becomes several lines, with the time shared out by length.
         */
        private fun splitLong(segment: CaptionSegment): List<CaptionSegment> {
            if (segment.text.length <= MAX_LINE_CHARS + 8) return listOf(segment)
            val pieces = mutableListOf<String>()
            var current = StringBuilder()
            for (word in segment.text.split(' ').filter { it.isNotEmpty() }.flatMap { it.chunked(MAX_LINE_CHARS) }) {
                if (current.isNotEmpty() && current.length + 1 + word.length > MAX_LINE_CHARS) {
                    pieces += current.toString(); current = StringBuilder()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(word)
            }
            if (current.isNotEmpty()) pieces += current.toString()
            val total = pieces.sumOf { it.length }.coerceAtLeast(1)
            val span = segment.endMs - segment.startMs
            var start = segment.startMs
            return pieces.mapIndexed { i, piece ->
                val end = if (i == pieces.lastIndex) segment.endMs else start + span * piece.length / total
                CaptionSegment(start, end, piece).also { start = end }
            }
        }
    }

    // The shape of whisper.cpp's JSON, only the fields we read.
    @Serializable private data class WhisperOutput(val result: WhisperResult? = null, val transcription: List<WhisperEntry> = emptyList())
    @Serializable private data class WhisperResult(val language: String? = null)
    @Serializable private data class WhisperEntry(val offsets: WhisperOffsets, val text: String)
    @Serializable private data class WhisperOffsets(val from: Long, val to: Long)
}
