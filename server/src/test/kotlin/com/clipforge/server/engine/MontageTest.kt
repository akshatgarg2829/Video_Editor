package com.clipforge.server.engine

import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "Create a montage from these clips". */
class MontageTest {
    private val beat = 60.0 / MusicSynth.bpm(MusicMood.Energetic)

    @Test
    fun `montage requests are read`() {
        assertTrue(CommandReader.read("create a montage from them").montage)
        assertTrue(CommandReader.read("frag movie of my best kills").montage)
        assertTrue(CommandReader.read("montage bana do").montage)
        val first = CommandReader.read("make a montage, best first")
        assertTrue(first.montage && first.montageBestFirst)
        assertFalse(CommandReader.read("make a short of my best kills").montage)
        assertTrue(CommandReader.read("montage").describe().single().startsWith("make a montage ending on the best play"))
    }

    /** Five 20 s clips joined: fights of different strength in clips 1, 2, 4 and 5; clip 3 is calm. */
    private fun fiveClips(): Analysis {
        val n = 201
        val fights = mapOf(10.0 to 1.0, 25.0 to 3.0, 70.0 to 2.0, 85.0 to 1.5, 95.0 to 2.5)
        fun fight(t: Double) = fights.entries.firstOrNull { t >= it.key && t < it.key + 2 }?.value ?: 0.0
        return Analysis(
            VideoInfo(100.0, 1920, 1080, true),
            Timeline(0.5, List(n) { i -> if (fight(i * 0.5) > 0) -12.0 - (3 - fight(i * 0.5)) else -22.0 + (i % 7) * 0.3 }),
            Timeline(0.5, List(n) { i -> 0.05 + (i % 5) * 0.01 }),
            emptyList(), emptyList(), emptyList(), "en",
            bursts = Timeline(0.5, List(n) { i -> fight(i * 0.5) * 2 }),
        )
    }

    private val starts = listOf(0.0, 20.0, 40.0, 60.0, 80.0)

    /** The plays, as the output has them: a new play starts with a flash. */
    private fun plays(plan: RenderPlan): List<List<PlannedClip>> {
        val plays = mutableListOf<MutableList<PlannedClip>>()
        plan.clips.forEachIndexed { i, c -> if (i == 0 || c.flash) plays += mutableListOf(c) else plays.last() += c }
        return plays
    }

    @Test
    fun `a montage cuts on the beat, keeps each clip's best play, builds up to the best`() {
        val request = EditRequest(ProjectType.Gaming, AspectRatio.Landscape, brief = "create a montage from them", clipStarts = starts)
        val d = EditPlanner().planMontage(fiveClips(), request, PromptReader.read(request.brief), bestFirst = false)
        val plays = plays(d.plan)
        // Every clip gives at least one play, and no play crosses a clip's edge.
        val clipOf = plays.map { p -> starts.indexOfLast { p.first().source.start >= it - 1e-6 } }
        assertEquals(setOf(0, 1, 2, 3, 4), clipOf.toSet(), clipOf.toString())
        plays.zip(clipOf).forEach { (p, c) ->
            val end = starts.getOrNull(c + 1) ?: 100.0
            assertTrue(p.last().source.end <= end + 1e-6, "play ${p.map { it.source }} crosses into the next clip")
        }
        // Every play lasts whole beats, so every cut is on a beat.
        plays.forEach { p ->
            val beats = p.sumOf { it.outputLength } / beat
            assertTrue(abs(beats - beats.roundToInt()) < 0.02, "play of $beats beats")
        }
        // The strongest fight (25 s) is the last play, and it's in slow motion.
        val last = plays.last()
        assertTrue(last.first().source.start <= 25.0 && last.last().source.end >= 25.5, last.map { it.source }.toString())
        assertTrue(last.any { it.speed == 0.5 })
        assertEquals(MusicMood.Energetic, d.plan.music)
        assertEquals(EditPlanner.MONTAGE_SOURCE_GAIN, d.plan.sourceGain)
        assertTrue(d.plan.captions.isEmpty())
        val line = d.summary.actions.first { it.startsWith("Montage:") }
        assertTrue("from 5 clips" in line && "124 BPM" in line && "ending on the best play" in line, line)
    }

    @Test
    fun `best first opens with the strongest play`() {
        val request = EditRequest(ProjectType.Gaming, brief = "montage best first", clipStarts = starts)
        val d = EditPlanner().planMontage(fiveClips(), request, PromptReader.read(request.brief), bestFirst = true)
        val first = plays(d.plan).first()
        assertTrue(first.first().source.start <= 25.0 && first.last().source.end >= 25.5, first.map { it.source }.toString())
    }

    @Test
    fun `a montage ending on its best play is cut out of time order, so it is joined in play order first`() {
        val request = EditRequest(ProjectType.Gaming, brief = "montage", clipStarts = starts)
        val d = EditPlanner().planMontage(fiveClips(), request, PromptReader.read(request.brief), bestFirst = false)
        assertTrue(FfmpegRenderer.outOfOrder(d.plan.clips))
        val inOrder = d.plan.clips.sortedBy { it.source.start }
        assertTrue(!FfmpegRenderer.outOfOrder(inOrder))
    }

    @Test
    fun `the game sound sits under the music`() {
        val request = EditRequest(ProjectType.Gaming, brief = "montage", clipStarts = starts)
        val d = EditPlanner().planMontage(fiveClips(), request, PromptReader.read(request.brief), bestFirst = false)
        val graph = FfmpegRenderer.graph(VideoInfo(100.0, 1920, 1080, true), d.plan, burnCaptions = false, music = true, features = FfmpegFeatures(9, true, true, true, true))
        assertTrue("volume=0.450" in graph, graph)
    }

    private fun ffmpegAvailable() = runCatching { ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0 }.getOrDefault(false)

    @Test
    fun `a real montage renders with slow motion and music`() = runBlocking {
        if (!ffmpegAvailable()) return@runBlocking
        val dir = Files.createTempDirectory("montage")
        val video = dir.resolve("input.mp4")
        val made = ProcessBuilder(
            "ffmpeg", "-v", "error", "-y",
            "-f", "lavfi", "-i", "testsrc2=d=40:s=640x360:r=30",
            "-f", "lavfi", "-i", "anoisesrc=d=40:c=pink:a=0.1",
            "-f", "lavfi", "-i", "aevalsrc='0.9*sin(2*PI*180*t)*exp(-40*mod(t,0.25))*(between(t,8,10)+between(t,28,30))':d=40",
            "-filter_complex", "[1:a][2:a]amix=inputs=2:normalize=0[a]", "-map", "0:v", "-map", "[a]",
            "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", "-shortest", video.toString(),
        ).inheritIO().start().waitFor()
        assertEquals(0, made)
        val engine = AiEditEngine(MediaAnalyzer(), FfmpegRenderer())
        val result = engine.process(
            video, dir.resolve("out.mp4"),
            EditRequest(ProjectType.Gaming, AspectRatio.Landscape, brief = "make a montage", clipStarts = listOf(0.0, 20.0)),
            dir.resolve("work").also { Files.createDirectories(it) }, null,
        ) { _, _ -> }
        assertTrue(result.summary.actions.any { it.startsWith("Montage:") && "from 2 clips" in it }, result.summary.actions.toString())
        assertTrue(result.durationSeconds >= 5, "${result.durationSeconds} s")
        assertTrue(result.summary.timeline!!.clips.any { it.speed == 0.5 }, "slow motion in the edit")
    }
}
