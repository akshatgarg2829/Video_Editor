package com.clipforge.server.engine

import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Golden caption tests: real videos the engine must always caption correctly, kept so a future
 * change can't quietly break captions again (like the "-4-4-4" nonsense once did).
 *
 * Case 1 came from a test on a real phone: a black screen with clear English speech and long
 * pauses. Its audio is in `src/test/resources/golden/` (made with espeak-ng text-to-speech); the
 * black video is built from it when the test runs.
 *
 * These need FFmpeg and Whisper, so they run only when `WHISPER_MODEL` is set (and, if
 * whisper-cli isn't on the Path, `WHISPER_PATH`; `WHISPER_VAD_MODEL` is used when set, as on
 * the server). Otherwise they're skipped. On Windows (PowerShell):
 *
 *     $env:WHISPER_MODEL="C:\whisper\ggml-base.bin"; $env:WHISPER_PATH="C:\whisper\whisper-cli.exe"
 *     $env:WHISPER_VAD_MODEL="C:\whisper\ggml-silero-v5.1.2.bin"
 *     ./gradlew :server:test --tests "*GoldenCaptionsTest*"
 *
 * To add a case: put its audio (or video) in resources/golden, and add a [GoldenCase] below with
 * what's really said.
 */
class GoldenCaptionsTest {

    data class GoldenCase(
        val name: String,
        /** File in src/test/resources/golden: audio gets a black picture; a video is used as it is. */
        val file: String,
        /** What is really said, in order. */
        val transcript: String,
        val language: String,
        val type: ProjectType = ProjectType.YouTube,
        /** Share of the spoken words that must come out right (0–1). */
        val minWordAccuracy: Double = 0.85,
    )

    private val cases = listOf(
        GoldenCase(
            name = "black screen, English speech with long pauses",
            file = "english_speech_pauses.m4a",
            transcript = "Welcome back to the channel. Today we are testing automatic captions on a black screen. " +
                "This part comes after a long pause, so the pause should be cut. Thanks for watching, and see you in the next video.",
            language = "en",
        ),
    )

    private val model = System.getenv("WHISPER_MODEL")?.takeIf { Files.exists(Path.of(it)) }
    private fun ffmpegAvailable() = runCatching { ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0 }.getOrDefault(false)

    @Test
    fun `golden videos are captioned correctly`() = runBlocking {
        if (model == null || !ffmpegAvailable()) {
            println("GoldenCaptionsTest skipped: set WHISPER_MODEL (and WHISPER_PATH) to run it")
            return@runBlocking
        }
        for (case in cases) check(case)
    }

    private suspend fun check(case: GoldenCase) {
        val dir = Files.createTempDirectory("golden")
        try {
            val source = Path.of(javaClass.getResource("/golden/${case.file}")!!.toURI())
            val video = if (case.file.endsWith(".mp4")) source else blackVideo(source, dir.resolve("input.mp4"))
            val speech = WhisperWordRecognizer(
                whisper = System.getenv("WHISPER_PATH") ?: "whisper-cli",
                model = model!!,
                vadModel = System.getenv("WHISPER_VAD_MODEL")?.takeIf { Files.exists(Path.of(it)) },
                defaultLanguage = case.language,
            )
            val engine = AiEditEngine(MediaAnalyzer(speech = speech), FfmpegRenderer())
            val output = dir.resolve("edit.mp4")
            val result = engine.process(video, output, EditRequest(case.type, AspectRatio.Landscape, captions = true), dir, null) { _, _ -> }

            val heard = result.captions?.segments.orEmpty().joinToString(" ") { it.text }
            val accuracy = wordAccuracy(case.transcript, heard)
            println("GOLDEN ${case.name}: accuracy ${(accuracy * 100).toInt()}% | $heard")
            assertTrue(accuracy >= case.minWordAccuracy, "${case.name}: only ${(accuracy * 100).toInt()}% of the words right.\nSaid:  ${case.transcript}\nHeard: $heard")

            // No made-up text: no token repeated over and over, no captions of only symbols or digits.
            val tokens = heard.split(Regex("\\s+")).filter { it.isNotBlank() }
            val longestRun = tokens.zipWithNext().fold(1 to 1) { (best, run), (a, b) -> if (a == b) maxOf(best, run + 1) to run + 1 else best to 1 }.first
            assertTrue(longestRun <= 3, "${case.name}: a word repeats $longestRun times in a row: $heard")
            assertTrue(result.captions!!.segments.none { s -> s.text.none { it.isLetter() } }, "${case.name}: a caption has no letters: $heard")

            // Captions are on the edited video's timeline, and the long pauses were cut.
            val inputSeconds = MediaAnalyzer().probe(video).duration
            assertTrue(result.durationSeconds < inputSeconds - 2, "${case.name}: the pauses weren't cut (${result.durationSeconds}s of $inputSeconds s)")
            assertTrue(result.captions!!.segments.all { it.endMs <= (result.durationSeconds + 1) * 1000 }, "${case.name}: a caption ends after the video")
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `word accuracy ignores case and punctuation, and counts missing or made-up words`() {
        kotlin.test.assertEquals(1.0, wordAccuracy("Hello, world!", "hello world"))
        kotlin.test.assertEquals(0.5, wordAccuracy("one two three four", "one -4-4-4 three"))
        kotlin.test.assertEquals(0.0, wordAccuracy("good captions", "-4 -4 -4 -4"))
    }

    /** The audio with a black 1280×720 picture, like a phone recording with the camera covered. */
    private fun blackVideo(audio: Path, out: Path): Path {
        val cmd = listOf(
            "ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "color=black:s=1280x720:r=30",
            "-i", audio.toString(), "-shortest", "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-c:a", "aac", out.toString(),
        )
        check(ProcessBuilder(cmd).inheritIO().start().waitFor() == 0) { "couldn't make the black video" }
        return out
    }

    companion object {
        /** Share of the expected words found in order in what was heard (longest common subsequence), ignoring case and punctuation. */
        fun wordAccuracy(expected: String, heard: String): Double {
            fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }
            val a = words(expected)
            val b = words(heard)
            if (a.isEmpty()) return 1.0
            val dp = Array(a.size + 1) { IntArray(b.size + 1) }
            for (i in a.indices.reversed()) for (j in b.indices.reversed()) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
            return dp[0][0].toDouble() / a.size
        }
    }
}
