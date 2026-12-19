package com.clipforge.server.engine.vision

import com.clipforge.server.engine.MediaAnalyzer
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The real FFmpeg run: one decode gives both the sound/motion signals and the pictures. A 12 s
 * phone-shaped video (portrait) with 4 s of black in the middle, like pointing the camera at a desk.
 * With VISION_MODEL set, objects are looked for too (the test picture has none).
 */
class ScenesWithFfmpegTest {
    private fun ffmpegAvailable() = runCatching { ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0 }.getOrDefault(false)

    @Test
    fun `a black stretch in a real video is found as a dark shot`() = runBlocking {
        if (!ffmpegAvailable()) return@runBlocking
        val dir = Files.createTempDirectory("scenes")
        val video = dir.resolve("input.mp4")
        val make = ProcessBuilder(
            "ffmpeg", "-v", "error", "-y",
            "-f", "lavfi", "-i", "testsrc2=d=12:s=360x640:r=30",
            "-f", "lavfi", "-i", "sine=f=300:d=12",
            "-vf", "drawbox=x=0:y=0:w=iw:h=ih:color=black:t=fill:enable='between(t,4,8)'",
            "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", "-shortest", video.toString(),
        ).inheritIO().start().waitFor()
        assertEquals(0, make)
        val detector = System.getenv("VISION_MODEL")?.let { YoloxDetector(Path.of(it), 2) }
        val analyzer = MediaAnalyzer("ffmpeg", "ffprobe", null, SceneAnalyzer("ffmpeg", detector, "test"))
        val analysis = analyzer.analyze(video, dir.resolve("work"), null, false) { _, _ -> }

        val scenes = analysis.scenes
        assertEquals(24, scenes.chunks.size) // 2 pieces a second
        assertEquals(12.0, scenes.chunks.last().end, 0.01)
        assertTrue(analysis.loudness.values.size >= 24, "the sound was measured in the same run")
        val bad = ShotQuality.badShots(scenes)
        assertEquals(1, bad.size, bad.toString())
        assertEquals(ShotProblem.Dark, bad[0].problem)
        assertEquals(4.0, bad[0].start, 0.3)
        assertEquals(8.0, bad[0].end, 0.3)
        assertTrue(Files.notExists(dir.resolve("work/frames")) || Files.list(dir.resolve("work/frames")).use { it.count() } == 0L, "pictures are deleted")
    }
}
