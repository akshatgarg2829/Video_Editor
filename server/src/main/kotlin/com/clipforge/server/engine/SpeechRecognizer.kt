package com.clipforge.server.engine

import com.clipforge.server.video.VideoProcessingException
import com.clipforge.server.video.runProgram
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path

/** [laughs]: times Whisper heard laughter ("[laughter]", "(laughs)", "hahahaha"), for funny moments. */
data class SpeechResult(val words: List<Word>, val language: String, val laughs: List<Double> = emptyList())

/** Writes down what's said in a video, word by word with timings. */
interface SpeechRecognizer {
    suspend fun recognize(
        video: Path,
        workDir: Path,
        language: String?,
        verbatim: Boolean,
        onProgress: suspend (Double) -> Unit,
    ): SpeechResult
}

/**
 * Speech-to-text with Whisper (through whisper.cpp), one word at a time: `-ml 1 -sow` makes every
 * word its own entry with its own start and end, and `-ojf` adds Whisper's confidence for each.
 * Word timings are what let the engine cut out an "umm", tighten a pause between two words, and
 * highlight each word in Shorts-style captions as it's spoken.
 *
 * Guards against made-up text: `-mc 0`, `-sns`, optional voice detection,
 * and [cleanWords] drops low-confidence words and repetition loops.
 */
class WhisperWordRecognizer(
    private val whisper: String,
    private val model: String,
    private val ffmpeg: String = "ffmpeg",
    /** Used when the request doesn't say: "auto" or a code like "en". */
    private val defaultLanguage: String = "auto",
    private val threads: Int = 4,
    private val vadModel: String? = null,
) : SpeechRecognizer {

    override suspend fun recognize(
        video: Path,
        workDir: Path,
        language: String?,
        verbatim: Boolean,
        onProgress: suspend (Double) -> Unit,
    ): SpeechResult {
        val audio = workDir.resolve("speech.wav")
        runProgram(
            listOf(
                ffmpeg, "-hide_banner", "-nostdin", "-y", "-i", video.toString(),
                "-vn", "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", audio.toString(),
            ),
            missingMessage = MediaAnalyzer.MISSING_FFMPEG,
            failedMessage = "Couldn't read the sound of this video.",
        )
        val outputBase = workDir.resolve("words")
        val command = buildList {
            addAll(listOf(whisper, "-m", model, "-f", audio.toString(), "-l", language ?: defaultLanguage, "-t", threads.toString()))
            addAll(listOf("-ml", "1", "-sow", "-mc", "0", "-sns", "-ojf", "-of", outputBase.toString(), "-pp"))
            if (vadModel != null) addAll(listOf("--vad", "-vm", vadModel))
        }
        runProgram(
            command,
            missingMessage = "Speech-to-text isn't set up on the server (Whisper isn't installed).",
            failedMessage = "Couldn't write down the speech in this video.",
        ) { line ->
            // "-pp" prints "whisper_print_progress_callback: progress =  45%"
            Regex("progress\\s*=\\s*(\\d+)%").find(line)?.let { onProgress(it.groupValues[1].toDouble() / 100) }
        }
        val json = workDir.resolve("words.json")
        if (!Files.exists(json)) throw VideoProcessingException("Couldn't write down the speech in this video.")
        return parse(Files.readString(json))
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Words Whisper is less sure of than this are usually made up (noise heard as speech). */
        const val MIN_CONFIDENCE = 0.25

        fun parse(text: String): SpeechResult {
            val output = json.decodeFromString<Output>(text)
            // Laughter isn't a word (it's left out of the captions), but it marks a funny moment.
            val laughs = output.transcription.filter { e ->
                val t = e.text.trim().lowercase()
                ((t.startsWith("[") || t.startsWith("(") || t.startsWith("*")) && LAUGH.containsMatchIn(t)) || Regex("^(ha){3,}h?!*$").matches(t)
            }.map { it.offsets.from / 1000.0 }
            val raw = output.transcription.mapNotNull { entry ->
                val word = entry.text.trim()
                if (word.isEmpty() || word.startsWith("[") || word.startsWith("(")) return@mapNotNull null
                val tokens = entry.tokens.filterNot { it.text.startsWith("[_") }
                val confidence = if (tokens.isEmpty()) 1.0 else tokens.map { it.p }.average()
                Word(entry.offsets.from / 1000.0, entry.offsets.to / 1000.0, word, confidence)
            }
            return SpeechResult(cleanWords(fixTimings(raw)), output.result?.language ?: "und", laughs)
        }

        private val LAUGH = Regex("laugh|chuckl|giggl")

        /**
         * Whisper sometimes gives a word no length (start = end) or lets the last word of a
         * sentence run on through the following silence. Words get at least 0.15 s, at most 1.5 s.
         */
        fun fixTimings(words: List<Word>): List<Word> = words.mapIndexed { i, w ->
            val next = words.getOrNull(i + 1)?.start
            var end = if (w.end > w.start) w.end else (next ?: (w.start + 0.3))
            end = minOf(end, w.start + 1.5)
            if (end - w.start < 0.15) end = w.start + 0.15
            w.copy(end = end)
        }

        /** "-4-4-4-4-4-4", "hahahahahahaha": one short piece over and over inside a single "word". */
        private fun isLoop(text: String): Boolean {
            val run = Regex("(.{1,6}?)\\1{4,}").findAll(text).maxOfOrNull { it.value.length } ?: 0
            return run >= 8 && run * 2 >= text.length
        }

        /**
         * Drops what Whisper made up rather than heard: words with no letters or digits, very
         * unsure words, and loops (the same word five times in a row, "-4-4-4" style runs).
         */
        fun cleanWords(words: List<Word>): List<Word> {
            val kept = words.filter { w ->
                w.bare.isNotEmpty() && w.confidence >= MIN_CONFIDENCE && !isLoop(w.text)
            }
            val result = mutableListOf<Word>()
            var run = 0
            for (w in kept) {
                run = if (result.lastOrNull()?.bare == w.bare) run + 1 else 1
                if (run <= 3) result += w
            }
            return result
        }
    }

    @Serializable private data class Output(val result: Result? = null, val transcription: List<Entry> = emptyList())
    @Serializable private data class Result(val language: String? = null)
    @Serializable private data class Entry(val offsets: Offsets, val text: String, val tokens: List<Token> = emptyList())
    @Serializable private data class Offsets(val from: Long, val to: Long)
    @Serializable private data class Token(val text: String = "", val p: Double = 1.0)
}
