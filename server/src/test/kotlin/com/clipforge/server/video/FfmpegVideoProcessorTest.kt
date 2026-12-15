package com.clipforge.server.video

import com.clipforge.server.projects.AspectRatio
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Runs the real FFmpeg on a generated 12-second clip: a tone that is silent from 4 s to 8 s.
 * Skipped (passes without doing anything) when FFmpeg isn't installed.
 */
class FfmpegVideoProcessorTest {

    private fun ffmpegInstalled() = runCatching { ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0 }.getOrDefault(false)

    private fun makeClip(dir: Path): Path {
        val clip = dir.resolve("clip.mp4")
        val exit = ProcessBuilder(
            "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
            "-f", "lavfi", "-i", "testsrc=size=640x360:rate=30:duration=12",
            "-f", "lavfi", "-i", "sine=frequency=440:duration=12",
            "-af", "volume=enable='between(t,4,8)':volume=0",
            "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", "-shortest", clip.toString(),
        ).inheritIO().start().waitFor()
        check(exit == 0) { "couldn't make the test clip" }
        return clip
    }

    @Test
    fun `removes the silence and reframes to portrait`() = runBlocking<Unit> {
        if (!ffmpegInstalled()) return@runBlocking
        val dir = Files.createTempDirectory("ffmpeg-test")
        val clip = makeClip(dir)
        val steps = mutableListOf<ProcessingStep>()
        val output = dir.resolve("out.mp4")

        val result = FfmpegVideoProcessor().process(clip, output, EditRequest(AspectRatio.Portrait, null, removeSilences = true)) { step, _ ->
            if (steps.lastOrNull() != step) steps += step
        }

        // 12 s minus the 4 s silence (plus 0.15 s padding each side) ≈ 8.3 s.
        assertTrue(result.durationSeconds in 8..9, "duration ${result.durationSeconds}")
        assertEquals(ProcessingStep.entries.toList(), steps.toList())
        val size = ProcessBuilder("ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries", "stream=width,height", "-of", "csv=p=0", output.toString())
            .start().inputStream.bufferedReader().readText().trim()
        assertEquals("720,1280", size)
    }

    @Test
    fun `target length and no silence removal`() = runBlocking<Unit> {
        if (!ffmpegInstalled()) return@runBlocking
        val dir = Files.createTempDirectory("ffmpeg-test")
        val result = FfmpegVideoProcessor().process(makeClip(dir), dir.resolve("out.mp4"), EditRequest(AspectRatio.Square, 5, removeSilences = false)) { _, _ -> }
        assertEquals(5, result.durationSeconds)
    }

    @Test
    fun `takes a small jpeg thumbnail`() = runBlocking<Unit> {
        if (!ffmpegInstalled()) return@runBlocking
        val dir = Files.createTempDirectory("ffmpeg-test")
        val jpeg = dir.resolve("thumb.jpg")
        FfmpegVideoProcessor().thumbnail(makeClip(dir), jpeg)
        val image = javax.imageio.ImageIO.read(jpeg.toFile())
        assertEquals(480, image.width) // 480 px wide, height keeps the shape
    }

    @Test
    fun `a file that isn't a video fails with a readable message`() = runBlocking<Unit> {
        if (!ffmpegInstalled()) return@runBlocking
        val dir = Files.createTempDirectory("ffmpeg-test")
        val notVideo = dir.resolve("notes.mp4").also { Files.writeString(it, "hello") }
        val error = runCatching { FfmpegVideoProcessor().process(notVideo, dir.resolve("out.mp4"), EditRequest(AspectRatio.Landscape, null, true)) { _, _ -> } }
            .exceptionOrNull()
        assertTrue(error is VideoProcessingException, "got $error")
    }
}
