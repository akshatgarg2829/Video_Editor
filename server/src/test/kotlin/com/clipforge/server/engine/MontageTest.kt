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
        val d = EditPlanner().planMontage(fiveClips(), request, PromptReader.read(request.brief))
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
        val line = d.summary.actions.first { it.startsWith("Montage") }
        assertTrue("from 5 clips" in line && "124 BPM" in line && "ending on the best play" in line, line)
    }

    @Test
    fun `best first opens with the strongest play`() {
        val request = EditRequest(ProjectType.Gaming, brief = "montage best first", clipStarts = starts)
        val d = EditPlanner().planMontage(fiveClips(), request, PromptReader.read(request.brief), order = MontageOrder.BestFirst)
        val first = plays(d.plan).first()
        assertTrue(first.first().source.start <= 25.0 && first.last().source.end >= 25.5, first.map { it.source }.toString())
    }

    @Test
    fun `a montage ending on its best play is cut out of time order, so it is joined in play order first`() {
        val request = EditRequest(ProjectType.Gaming, brief = "montage", clipStarts = starts)
        val d = EditPlanner().planMontage(fiveClips(), request, PromptReader.read(request.brief))
        assertTrue(FfmpegRenderer.outOfOrder(d.plan.clips))
        val inOrder = d.plan.clips.sortedBy { it.source.start }
        assertTrue(!FfmpegRenderer.outOfOrder(inOrder))
    }

    @Test
    fun `the game sound sits under the music`() {
        val request = EditRequest(ProjectType.Gaming, brief = "montage", clipStarts = starts)
        val d = EditPlanner().planMontage(fiveClips(), request, PromptReader.read(request.brief))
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
        assertTrue(result.summary.actions.any { it.startsWith("Montage of kill shots: 2 kills") && "from 2 clips" in it }, result.summary.actions.toString())
        assertTrue(result.durationSeconds >= 5, "${result.durationSeconds} s")
        assertTrue(result.summary.timeline!!.clips.any { it.speed == 0.5 }, "slow motion in the edit")
    }

    // ------------------------------------------------------------------ montage types

    /** 60 s of gameplay: fights at 10 s and 40 s (the 40 s one followed by the kill feed), talking at 20–28 s. */
    private fun match(killFeedAt40: Boolean = true, laughs: List<Double> = emptyList(), words: List<Word> = talking()): Analysis {
        val n = 601
        fun shot(t: Double) = (t in 9.0..10.6 && ((t * 10).roundToInt() % 3 == 0)) || (t in 39.0..40.6 && ((t * 10).roundToInt() % 3 == 0))
        val chunks = List(120) { i ->
            val t = i * 0.5
            com.clipforge.server.engine.vision.SceneChunk(t, t + 0.5, corner = if (killFeedAt40 && t in 40.5..41.0) 0.2 else 0.0)
        }
        return Analysis(
            VideoInfo(60.0, 1920, 1080, true),
            Timeline(0.1, List(n) { i -> val t = i * 0.1; if (shot(t)) -8.0 else if (t in 20.0..28.0) -14.0 else -24.0 }),
            Timeline(0.1, List(n) { 0.06 }),
            emptyList(), emptyList(), words, "en",
            bursts = Timeline(0.1, List(n) { i -> if (shot(i * 0.1)) 1.0 else 0.0 }),
            scenes = com.clipforge.server.engine.vision.SceneTimeline(chunks, detector = "test"),
            laughs = laughs,
        )
    }

    private fun talking() = listOf(
        Word(20.0, 20.4, "bro"), Word(20.4, 20.8, "what"), Word(20.8, 21.2, "was"), Word(21.2, 21.6, "that"),
        Word(21.8, 22.2, "haha"), Word(25.0, 25.4, "okay"), Word(25.4, 25.8, "let's"), Word(25.8, 26.2, "push."),
    )

    private fun montage(a: Analysis, style: MontageStyle, order: MontageOrder = MontageOrder.BuildUp, type: ProjectType = ProjectType.Gaming) =
        EditPlanner().planMontage(a, EditRequest(type, AspectRatio.Landscape, brief = "montage", targetSeconds = 30), PromptReader.read("montage"), style, order)

    @Test
    fun `a kill montage is made of the gunfights, each play ending just after the last shot`() {
        val d = montage(match(), MontageStyle.Kills)
        val p = plays(d.plan)
        assertEquals(2, p.size, p.map { it.map { c -> c.source } }.toString())
        p.forEach { play ->
            val a = play.first().source.start; val b = play.last().source.end
            assertTrue((a <= 10.5 && b >= 10.6) || (a <= 40.5 && b >= 40.6), "play $a–$b doesn't hold a kill")
            assertTrue(b !in 20.5..27.0 || a > 28.0, "a kill play landed on the talking")
        }
        // The fight followed by the kill feed is the strongest: the build-up ends on it, in slow motion.
        assertTrue(p.last().first().source.start <= 40.5 && p.last().last().source.end >= 40.6)
        assertTrue(p.last().any { it.speed == 0.5 })
        val line = d.summary.actions.first { it.startsWith("Montage") }
        assertTrue(line.startsWith("Montage of kill shots: 2 kills") && "ending on the best kill" in line, line)
    }

    @Test
    fun `the kill feed decides which of two equal fights is the best kill`() {
        val kills = MomentFinder.kills(match())
        assertEquals(2, kills.size)
        assertTrue(kills.first { it.at > 30 }.strength > kills.first { it.at < 30 }.strength)
        val noFeed = MomentFinder.kills(match(killFeedAt40 = false))
        assertTrue(kills.first { it.at > 30 }.strength > noFeed.first { it.at > 30 }.strength)
    }

    @Test
    fun `the start of a spoken word isn't a gunshot`() {
        val a = match().let { it.copy(bursts = Timeline(0.1, List(601) { i -> if (i in setOf(200, 204, 208, 212)) 1.0 else it.bursts.values[i] })) }
        assertEquals(2, MomentFinder.kills(a).size, "word starts at 20.0, 20.4, 20.8, 21.2 counted as a fight")
    }

    @Test
    fun `a funny montage plays the joke from the start of its sentence, never in slow motion`() {
        val d = montage(match(laughs = listOf(22.3)), MontageStyle.Funny)
        val p = plays(d.plan)
        assertTrue(p.isNotEmpty())
        val first = p.first { it.first().source.start <= 21.0 }
        assertTrue(first.first().source.start <= 20.0 && first.last().source.end >= 22.2, first.map { it.source }.toString())
        assertTrue(d.plan.clips.none { it.speed != 1.0 })
        assertTrue(d.summary.actions.any { it.startsWith("Montage of funny moments: ") })
    }

    @Test
    fun `a mix interleaves kills and funny moments and still ends on the best kill`() {
        val d = montage(match(laughs = listOf(22.3)), MontageStyle.Mix)
        val line = d.summary.actions.first { it.startsWith("Montage") }
        assertTrue(line.startsWith("Montage of kills and funny moments: 2 kills and 1 funny moment"), line)
        val last = plays(d.plan).last()
        assertTrue(last.first().source.start <= 40.5 && last.last().source.end >= 40.6, "doesn't end on the best kill")
    }

    @Test
    fun `story order keeps the plays as they happened`() {
        val d = montage(match(laughs = listOf(22.3)), MontageStyle.Mix, MontageOrder.Story)
        val starts = plays(d.plan).map { it.first().source.start }
        assertEquals(starts.sorted(), starts)
        assertTrue(d.summary.actions.any { "in the order they happened" in it })
    }

    @Test
    fun `with no gunfights a kill montage says so and makes a hype montage`() {
        val quiet = match().copy(bursts = Timeline(0.1, List(601) { 0.0 }))
        val d = montage(quiet, MontageStyle.Kills)
        assertTrue(d.summary.actions.any { it.startsWith("No gunfights were heard") }, d.summary.actions.toString())
        assertTrue(d.summary.actions.any { it.startsWith("Montage of hype moments") })
    }

    @Test
    fun `the description picks the montage type and order`() {
        assertEquals(MontageStyle.Kills, CommandReader.read("make a kill montage").montageStyle)
        assertEquals(MontageStyle.Kills, CommandReader.read("montage of only the firing moments when the enemy died").montageStyle)
        assertEquals(MontageStyle.Funny, CommandReader.read("funny moments montage").montageStyle)
        assertEquals(MontageStyle.Mix, CommandReader.read("montage of kills and funny moments").montageStyle)
        assertEquals(MontageStyle.Mix, CommandReader.read("montage with a mixture of both").montageStyle)
        assertEquals(null, CommandReader.read("create a montage from them").montageStyle)
        assertTrue(CommandReader.read("montage of kills in order").montageStory)
        assertEquals("make a montage of kill shots ending on the best kill", CommandReader.read("kill montage").describe().single())
    }

    @Test
    fun `montage choices are kept with the job`() {
        val o = com.clipforge.server.jobs.JobOptions(montageStyle = "kills", montageOrder = "story")
        val back = com.clipforge.server.jobs.JobOptions.decode(o.encode())
        assertEquals("kills", back.montageStyle); assertEquals("story", back.montageOrder)
        assertEquals(null, com.clipforge.server.jobs.JobOptions.decode("mStyle=nonsense").montageStyle)
    }

    @Test
    fun `laughter Whisper hears marks a funny moment but stays out of the captions`() {
        val json = """{"result":{"language":"en"},"transcription":[
            {"text":" bro","offsets":{"from":1000,"to":1300},"tokens":[{"text":" bro","p":0.9}]},
            {"text":" [laughter]","offsets":{"from":1400,"to":2000},"tokens":[]},
            {"text":" (laughs)","offsets":{"from":5000,"to":5600},"tokens":[]}]}"""
        val r = WhisperWordRecognizer.parse(json)
        assertEquals(listOf("bro"), r.words.map { it.text })
        assertEquals(listOf(1.4, 5.0), r.laughs)
    }

    @Test
    fun `a kill-feed entry popping up in the corner is noticed, turning the camera is not`() {
        val w = 160; val h = 90
        fun frame(paint: (Int, Int) -> Int) = com.clipforge.server.engine.vision.Frame(w, h, ByteArray(w * h * 3) { i -> paint((i / 3) % w, (i / 3) / w).toByte() })
        val scene = frame { x, y -> (x * 3 + y * 5) % 200 }
        val withFeed = frame { x, y -> if (x > 120 && y < 15) 250 else (x * 3 + y * 5) % 200 }
        val turned = frame { x, y -> ((x + 17) * 3 + y * 5) % 200 }
        assertTrue(com.clipforge.server.engine.vision.FrameStats.cornerChange(scene, withFeed) >= MomentFinder.KILL_FEED)
        assertTrue(com.clipforge.server.engine.vision.FrameStats.cornerChange(scene, turned) < MomentFinder.KILL_FEED)
    }
}
