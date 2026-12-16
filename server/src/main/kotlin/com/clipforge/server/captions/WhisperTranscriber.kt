package com.clipforge.server.captions

import com.clipforge.server.video.VideoProcessingException
import com.clipforge.server.video.runProgram
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path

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
 * @param whisper the whisper-cli program (or its full path).
 * @param model the model file, e.g. ggml-base.bin. Bigger models are more accurate but slower.
 * @param language "auto" to detect it, or a code like "en" or "hi".
 */
class WhisperTranscriber(
    private val whisper: String,
    private val model: String,
    private val ffmpeg: String = "ffmpeg",
    private val language: String = "auto",
    private val threads: Int = 4,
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
                "-oj", "-of", outputBase.toString(), "-np",
            ),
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
                    else -> CaptionSegment(
                        startMs = entry.offsets.from.toInt(),
                        endMs = maxOf(entry.offsets.from, entry.offsets.to).toInt(),
                        text = line.take(500),
                    )
                }
            }
            return Transcript(language = output.result?.language ?: "und", segments = segments)
        }
    }

    // The shape of whisper.cpp's JSON, only the fields we read.
    @Serializable private data class WhisperOutput(val result: WhisperResult? = null, val transcription: List<WhisperEntry> = emptyList())
    @Serializable private data class WhisperResult(val language: String? = null)
    @Serializable private data class WhisperEntry(val offsets: WhisperOffsets, val text: String)
    @Serializable private data class WhisperOffsets(val from: Long, val to: Long)
}
