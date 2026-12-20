package com.clipforge.server.engine

import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Make 10 Shorts of 10 s each with the best killing moments". */
class ShortsSeriesTest {
    @Test
    fun `requests for several Shorts are read`() {
        fun read(s: String) = CommandReader.read(s).let { it.shortsCount to it.shortSeconds }
        assertEquals(10 to 10, read("make 10 short of 10s each with the best killing moments"))
        assertEquals(5 to 30, read("5 reels of 30 seconds"))
        assertEquals(3 to 60, read("give me three shorts, 1 minute each"))
        assertEquals(10 to null, read("das short bana do"))
        assertEquals(20 to null, read("make 50 clips")) // at most 20
        assertEquals(null to null, read("make a short of my best kills"))
        assertEquals(null to null, read("make it 30 seconds"))
        assertTrue(CommandReader.read("make 10 shorts").isSeries)
        assertTrue(PromptReader.read("best killing moments").highlights)
    }

    /** 120 s of gameplay: steady sound, with fights at 15, 50, 80 and 105 s (the one at 50 s the biggest). */
    private fun gameplay(): Analysis {
        val n = 241
        val fights = mapOf(15.0 to 1.0, 50.0 to 3.0, 80.0 to 2.0, 105.0 to 1.5)
        fun fight(t: Double) = fights.entries.firstOrNull { t >= it.key && t < it.key + 4 }?.value ?: 0.0
        return Analysis(
            VideoInfo(120.0, 1920, 1080, true),
            Timeline(0.5, List(n) { i -> if (fight(i * 0.5) > 0) -14.0 else -20.0 }),
            Timeline(0.5, List(n) { 0.08 }),
            emptyList(), emptyList(), emptyList(), "en",
            bursts = Timeline(0.5, List(n) { i -> fight(i * 0.5) * 2 }),
        )
    }

    @Test
    fun `the best separate moments become vertical Shorts, best first`() {
        val request = EditRequest(ProjectType.Gaming, AspectRatio.Landscape, brief = "make 3 shorts of 10s each")
        val decisions = EditPlanner().planSeries(gameplay(), request, PromptReader.read(request.brief), 3, 10.0)
        assertEquals(3, decisions.size)
        val windows = decisions.map { it.plan.clips.first().source.start to it.plan.clips.last().source.end }
        // The three biggest fights, biggest first: 50 s, 80 s, 105 s.
        for ((window, fight) in windows.zip(listOf(50.0, 80.0, 105.0))) {
            assertTrue(window.first <= fight && window.second >= fight + 4, "$window should hold the fight at $fight")
        }
        for (d in decisions) {
            assertTrue(d.plan.outputSeconds in 8.0..10.01, "${d.plan.outputSeconds}")
            assertEquals(1080 to 1920, d.plan.width to d.plan.height) // vertical
        }
        assertTrue(decisions.first().summary.title.startsWith("Short 1: "))
        // No two overlap.
        val sorted = windows.sortedBy { it.first }
        sorted.zipWithNext().forEach { (a, b) -> assertTrue(a.second < b.first) }
    }

    @Test
    fun `a short video gives as many Shorts as fit`() {
        val a = gameplay().let { it.copy(info = it.info.copy(duration = 25.0)) }
        val decisions = EditPlanner().planSeries(a, EditRequest(ProjectType.Gaming), PromptIntent(), 10, 10.0)
        assertEquals(2, decisions.size)
    }

    private fun ffmpegAvailable() = runCatching { ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0 }.getOrDefault(false)

    @Test
    fun `the engine renders every Short from one analysis`() = runBlocking {
        if (!ffmpegAvailable()) return@runBlocking
        val (dir, video) = gameVideo()
        val engine = AiEditEngine(MediaAnalyzer(), FfmpegRenderer())
        val out = dir.resolve("out.mp4")
        val result = engine.process(
            video, out, EditRequest(ProjectType.Gaming, AspectRatio.Landscape, brief = "make 2 shorts of 6 seconds", hypeFx = false, music = false),
            dir.resolve("work").also { Files.createDirectories(it) }, null,
        ) { _, _ -> }
        assertEquals(2, result.summary.shorts.size)
        assertEquals(1, result.extras.size)
        assertTrue(Files.size(result.extras.single().path) > 1000)
        val starts = result.summary.shorts.map { it.sourceStart }
        assertTrue(starts.any { it in 3.0..11.0 } && starts.any { it in 23.0..31.0 }, starts.toString())
        result.summary.shorts.forEach { assertTrue(it.seconds in 5.0..6.5, "${it.seconds}") }
        assertTrue(result.summary.actions.first().startsWith("Made 2 Shorts of 0:06 each"), result.summary.actions.toString())
        assertNull(result.summary.shorts.first().mediaId) // filled in when saved
    }

    @Test
    fun `the app's clip fields work without a description, and win over it`() = runBlocking {
        if (!ffmpegAvailable()) return@runBlocking
        val (dir, video) = gameVideo()
        val engine = AiEditEngine(MediaAnalyzer(), FfmpegRenderer())
        val result = engine.process(
            video, dir.resolve("out.mp4"),
            EditRequest(ProjectType.Gaming, brief = "make 5 shorts of 20 seconds", shortsCount = 2, shortSeconds = 4, hypeFx = false),
            dir.resolve("work").also { Files.createDirectories(it) }, null,
        ) { _, _ -> }
        assertEquals(2, result.summary.shorts.size)
        result.summary.shorts.forEach { assertTrue(it.seconds in 3.0..4.5, "${it.seconds}") }
    }

    /** 40 s of gameplay-like sound with loud bursts at 8 s and 28 s. */
    private fun gameVideo(): Pair<java.nio.file.Path, java.nio.file.Path> {
        val dir = Files.createTempDirectory("series")
        val video = dir.resolve("input.mp4")
        // 40 s of gameplay-like sound with loud bursts at 8 s and 28 s.
        val made = ProcessBuilder(
            "ffmpeg", "-v", "error", "-y",
            "-f", "lavfi", "-i", "testsrc2=d=40:s=640x360:r=30",
            "-f", "lavfi", "-i", "anoisesrc=d=40:c=pink:a=0.1",
            "-f", "lavfi", "-i", "aevalsrc='0.9*sin(2*PI*180*t)*exp(-40*mod(t,0.25))*(between(t,8,11)+between(t,28,31))':d=40",
            "-filter_complex", "[1:a][2:a]amix=inputs=2:normalize=0[a]", "-map", "0:v", "-map", "[a]",
            "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", "-shortest", video.toString(),
        ).inheritIO().start().waitFor()
        assertEquals(0, made)
        return dir to video
    }
}
