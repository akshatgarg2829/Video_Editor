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
