package com.clipforge.server.captions

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WhisperTranscriberTest {

    /** Shortened from a real whisper.cpp run (`-oj`); the extra fields are ignored. */
    private val sample = """
        {
          "systeminfo": "WHISPER : CPU : AVX2 = 1",
          "model": { "type": "base", "multilingual": true },
          "params": { "model": "ggml-base.bin", "language": "auto", "translate": false },
          "result": { "language": "en" },
          "transcription": [
            { "timestamps": { "from": "00:00:00,000", "to": "00:00:02,350" },
              "offsets": { "from": 0, "to": 2350 }, "text": " Welcome back to the channel. Today we are" },
            { "timestamps": { "from": "00:00:02,350", "to": "00:00:06,000" },
              "offsets": { "from": 2350, "to": 6000 }, "text": " testing automatic captions." },
            { "timestamps": { "from": "00:00:06,000", "to": "00:00:08,000" },
              "offsets": { "from": 6000, "to": 8000 }, "text": " [BLANK_AUDIO]" },
            { "timestamps": { "from": "00:00:08,000", "to": "00:00:09,000" },
              "offsets": { "from": 8000, "to": 9000 }, "text": " (upbeat music)" },
            { "timestamps": { "from": "00:00:09,000", "to": "00:00:09,000" },
              "offsets": { "from": 9000, "to": 9000 }, "text": "   " }
          ]
        }
    """.trimIndent()

    @Test
    fun `reads the lines with their timings and language`() {
        val transcript = WhisperTranscriber.parse(sample)
        assertEquals("en", transcript.language)
        assertEquals(
            listOf(
                CaptionSegment(0, 2350, "Welcome back to the channel. Today we are"),
                CaptionSegment(2350, 6000, "testing automatic captions."),
            ),
            transcript.segments,
        )
    }

    @Test
    fun `sounds that aren't speech and empty lines are left out`() {
        val texts = WhisperTranscriber.parse(sample).segments.map { it.text }
        assertTrue(texts.none { it.contains("BLANK_AUDIO") || it.contains("music") || it.isBlank() })
    }

    private fun whisperJson(vararg lines: Pair<Long, String>): String = """{ "result": { "language": "en" }, "transcription": [""" +
        lines.joinToString(",") { (at, text) ->
            """{ "offsets": { "from": $at, "to": ${at + 2000} }, "text": " ${text.replace("\"", "\\\"")}" }"""
        } + "] }"

    @Test
    fun `made-up text is thrown away (the -4-4-4 bug)`() {
        val transcript = WhisperTranscriber.parse(
            whisperJson(
                0L to "Let's attack this base.",
                2000L to "-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4-4",
                4000L to "...",
                6000L to "4 4 4 4 4 4 4 4",
                8000L to "the the the the the the the the the the the the",
                10000L to "Nice, three stars!",
            ),
        )
        assertEquals(listOf("Let's attack this base.", "Nice, three stars!"), transcript.segments.map { it.text })
    }

    @Test
    fun `real speech is kept, stretched words and Hindi included`() {
        for (line in listOf("Noooooo, not again!", "नमस्ते दोस्तों, आज हम खेल रहे हैं।", "We have 4 minutes left.", "Go go go, push B!")) {
            assertTrue(!WhisperTranscriber.looksLikeHallucination(line), line)
        }
    }

    @Test
    fun `a line stuck on repeat is kept at most twice in a row`() {
        val transcript = WhisperTranscriber.parse(
            whisperJson(0L to "Thank you.", 2000L to "Thank you.", 4000L to "Thank you.", 6000L to "Thank you.", 8000L to "Bye!"),
        )
        assertEquals(listOf("Thank you.", "Thank you.", "Bye!"), transcript.segments.map { it.text })
    }

    @Test
    fun `an over-long line is split into caption-sized lines sharing its time`() {
        val long = "this is a very long sentence that whisper did not split into shorter caption lines at all"
        val segments = WhisperTranscriber.parse(whisperJson(1000L to long)).segments
        assertTrue(segments.size >= 2, segments.toString())
        assertTrue(segments.all { it.text.length <= WhisperTranscriber.MAX_LINE_CHARS }, segments.toString())
        assertEquals(long, segments.joinToString(" ") { it.text })
        assertEquals(1000, segments.first().startMs)
        assertEquals(3000, segments.last().endMs)
        segments.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
    }

    @Test
    fun `no language and no lines is still a valid answer`() {
        val transcript = WhisperTranscriber.parse("""{ "transcription": [] }""")
        assertEquals("und", transcript.language) // "undetermined", the standard code
        assertTrue(transcript.segments.isEmpty())
    }

    /**
     * Runs the real Whisper. Only when it's set up: WHISPER_MODEL (and WHISPER_PATH if
     * whisper-cli isn't on the PATH) plus CAPTIONS_TEST_VIDEO, a video with clear English speech.
     * Otherwise it passes without doing anything, like the FFmpeg tests.
     */
    @Test
    fun `whisper writes down what is said`() = runBlocking<Unit> {
        val model = System.getenv("WHISPER_MODEL") ?: return@runBlocking
        val video = System.getenv("CAPTIONS_TEST_VIDEO")?.let(Path::of) ?: return@runBlocking
        val dir = Files.createTempDirectory("whisper-test")
        try {
            val transcript = WhisperTranscriber(System.getenv("WHISPER_PATH") ?: "whisper-cli", model).transcribe(video, dir)
            assertEquals("en", transcript.language)
            assertTrue(transcript.segments.isNotEmpty())
            assertTrue(transcript.segments.all { it.text.length <= WhisperTranscriber.MAX_LINE_CHARS + 10 })
            assertTrue(transcript.segments.zipWithNext().all { (a, b) -> a.startMs <= b.startMs })
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
