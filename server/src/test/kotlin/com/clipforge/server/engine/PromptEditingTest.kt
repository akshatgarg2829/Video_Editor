package com.clipforge.server.engine

import com.clipforge.server.engine.vision.SceneChunk
import com.clipforge.server.engine.vision.SceneTimeline
import com.clipforge.server.engine.vision.SeenObject
import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import com.clipforge.server.video.Segment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Steps 2–5: video type, the description as a command, cutting/keeping what it's about, skills. */
class PromptEditingTest {
    private val planner = EditPlanner()

    // ------------------------------------------------------------------ reading the description

    private fun read(text: String) = CommandReader.read(text)

    @Test
    fun `descriptions become clear commands, in English and Hinglish`() {
        val shot = read("from this video i want only the part when the shot is fired from the gun and remove all the extra part")
        assertEquals(CommandAction.KeepOnly, shot.action)
        assertEquals(listOf(TargetKind.Gunshot), shot.targets.map { it.kind })

        val bike = read("remove the section when the bike comes in the video")
        assertEquals(CommandAction.Remove, bike.action)
        assertEquals(setOf("motorcycle", "bicycle"), bike.targets.single().labels)

        assertEquals(CommandAction.Remove, read("bike wala part hata do").action)
        val cars = read("sirf car wale parts rakho")
        assertEquals(CommandAction.KeepOnly, cars.action)
        assertEquals(setOf("car"), cars.targets.single().labels)
        assertEquals(setOf("person"), read("remove the people walking").targets.single().labels)
        assertEquals(setOf("motorcycle"), read("cut out every scooter").targets.single().labels)
        // What the app sends when a seen thing is tapped.
        assertEquals(setOf("bench"), read("remove the parts with bench").targets.single().labels)
        assertEquals(setOf("cell phone"), read("remove the parts with cell phone").targets.single().labels)
    }

    @Test
    fun `sound requests mute the video, or only clean the noise`() {
        assertTrue(read("remove the background audio from the video").muteSource)
        assertTrue(read("mute it").muteSource)
        assertTrue(read("awaaz hatao").muteSource)
        val noise = read("remove the background noise")
        assertFalse(noise.muteSource)
        assertTrue(noise.denoise)
        assertFalse(read("no music").muteSource) // that's the added music, handled by the prompt reader
    }

    @Test
    fun `things it can't see, and descriptions that aren't commands`() {
        val trees = read("remove the trees")
        assertEquals(CommandAction.None, trees.action)
        assertEquals(listOf("trees"), trees.unknownThings)
        assertTrue(read("make it energetic with good music").isEmpty)
        val margins = read("keep only the bike parts, 1 second before and 2 seconds after")
        assertEquals(1.0, margins.before); assertEquals(2.0, margins.after)
    }

    // ------------------------------------------------------------------ footage helpers

    private fun scenes(duration: Double, vararg spans: Pair<ClosedFloatingPointRange<Double>, String>): SceneTimeline {
        val n = (duration * 2).toInt()
        return SceneTimeline(
            List(n) { i ->
                val t = i * 0.5
                SceneChunk(t, t + 0.5, spans.filter { t + 0.25 in it.first }.map { SeenObject(it.second, 0.8) } + SeenObject("car", 0.9))
            },
            detector = "test",
        )
    }

    private fun footage(duration: Double, scenes: SceneTimeline = SceneTimeline.Empty, shotsAt: List<Double> = emptyList(), words: List<Word> = emptyList()): Analysis {
        val n = (duration / 0.5).toInt() + 1
        return Analysis(
            VideoInfo(duration, 1080, 1920, true),
            Timeline(0.5, List(n) { -20.0 }), Timeline(0.5, List(n) { 0.05 }),
            emptyList(), emptyList(), words, "en",
            bursts = Timeline(0.5, List(n) { i -> if (shotsAt.any { (it / 0.5).toInt() == i }) 1.0 else 0.0 }),
            scenes = scenes,
        )
    }

    // ------------------------------------------------------------------ keeping / removing

    @Test
    fun `only the gunshot from a 12 s clip gives about 2 seconds`() {
        val prompt = "from this video i want only the part when the shot is fired from the gun and remove all the extra part"
        for (type in ProjectType.entries) {
            val d = planner.plan(footage(12.0, shotsAt = listOf(6.0)), EditRequest(type, AspectRatio.Landscape, targetSeconds = 600, brief = prompt))
            assertTrue(d.plan.outputSeconds in 1.5..3.0, "$type kept ${d.plan.outputSeconds} s")
            val clip = d.plan.clips.single().source
            assertTrue(clip.start <= 6.0 && clip.end >= 6.5, clip.toString())
            assertTrue(d.summary.actions.any { it.startsWith("Understood: Keep only the parts with gunshots") }, d.summary.actions.toString())
            assertTrue(d.summary.actions.any { it.startsWith("Kept only the 1 part with gunshots") }, d.summary.actions.toString())
        }
    }

    @Test
    fun `every part with a bike is removed, wherever it is`() {
        val street = footage(12.0, scenes(12.0, 2.0..4.0 to "motorcycle", 8.0..9.0 to "bicycle"))
        val d = planner.plan(street, EditRequest(ProjectType.YouTube, AspectRatio.Portrait, brief = "remove the section when the bike comes in the video"))
        val kept = d.plan.clips.map { it.source }
        assertTrue(kept.none { it.end > 1.8 && it.start < 4.2 }, kept.toString())
        assertTrue(kept.none { it.end > 7.8 && it.start < 9.2 }, kept.toString())
        assertEquals(12.0 - 2.6 - 1.6, d.plan.outputSeconds, 0.3)
        assertTrue(d.summary.actions.any { it.startsWith("Removed 2 parts with bike") }, d.summary.actions.toString())
        assertEquals("Remove every part with bike", d.summary.understood)
        assertEquals("street", d.summary.videoKind)
    }

    @Test
    fun `asking for something that isn't there, or is everywhere, leaves the video and says so`() {
        val street = footage(12.0, scenes(12.0))
        val none = planner.plan(street, EditRequest(ProjectType.YouTube, brief = "remove the dog"))
        assertEquals(12.0, none.plan.outputSeconds, 0.3)
        assertTrue(none.summary.actions.any { it == "Didn't find any dog in the video." }, none.summary.actions.toString())

        val cars = planner.plan(street, EditRequest(ProjectType.YouTube, brief = "remove the cars"))
        assertEquals(12.0, cars.plan.outputSeconds, 0.3)
        assertTrue(cars.summary.actions.any { "practically the whole video" in it }, cars.summary.actions.toString())

        val noModel = planner.plan(footage(12.0), EditRequest(ProjectType.YouTube, brief = "remove the bikes"))
        assertTrue(noModel.summary.actions.any { "object detection is off" in it }, noModel.summary.actions.toString())
    }

    @Test
    fun `keep only the parts with a person`() {
        val d = planner.plan(footage(20.0, scenes(20.0, 5.0..7.0 to "person", 14.0..15.0 to "person")), EditRequest(ProjectType.YouTube, brief = "show only the part with people"))
        val kept = d.plan.clips.map { it.source }
        assertEquals(2, EditPlanner.merge(kept, 0.1).size, kept.toString())
        assertEquals(2.6 + 1.6, d.plan.outputSeconds, 0.3)
    }

    @Test
    fun `muting leaves the video's own sound out of the render`() {
        val d = planner.plan(footage(10.0), EditRequest(ProjectType.YouTube, brief = "remove the background audio"))
        assertTrue(d.plan.muteSource)
        assertFalse(d.plan.denoise)
        assertTrue(d.summary.actions.contains("Muted the video's own sound."))
        val features = FfmpegFeatures(9, subtitles = true, afftdn = true, sidechain = true, loudnorm = true)
        val silent = FfmpegRenderer.graph(VideoInfo(10.0, 1080, 1920, true), d.plan, burnCaptions = false, music = false, features = features)
        assertFalse("[0:a]" in silent, silent)
        val withMusic = FfmpegRenderer.graph(VideoInfo(10.0, 1080, 1920, true), d.plan.copy(music = MusicMood.Chill), burnCaptions = false, music = true, features = features)
        assertTrue("[1:a]" in withMusic && "[0:a]" !in withMusic, withMusic)
    }

    @Test
    fun `a description it can't understand is said so`() {
        val d = planner.plan(footage(10.0), EditRequest(ProjectType.YouTube, brief = "xyz qwerty"))
        assertEquals("Didn't understand the description", d.summary.understood)
        assertTrue(d.summary.actions.any { it.startsWith("Didn't understand the description") })
    }

    @Test
    fun `a short gameplay clip makes a short reel, not the whole clip`() {
        val d = planner.plan(footage(12.0, shotsAt = listOf(6.0)), EditRequest(ProjectType.Gaming, AspectRatio.Landscape))
        assertTrue(d.plan.outputSeconds <= 6.5, "kept ${d.plan.outputSeconds} s")
    }

    // ------------------------------------------------------------------ video type and skills

    @Test
    fun `the kind of footage is recognised`() {
        val intent = PromptIntent()
        assertEquals(VideoKind.Gaming, VideoKindDetector.guess(footage(10.0), ProjectType.Gaming, intent).kind)
        assertEquals(VideoKind.Gaming, VideoKindDetector.guess(footage(10.0), ProjectType.YouTube, PromptReader.read("valorant clutch")).kind)
        assertEquals(VideoKind.Street, VideoKindDetector.guess(footage(10.0, scenes(10.0)), ProjectType.YouTube, intent).kind)
        val talk = (0 until 30).map { Word(it * 0.3, it * 0.3 + 0.28, "word") }
        assertEquals(VideoKind.Talking, VideoKindDetector.guess(footage(10.0, words = talk), ProjectType.YouTube, intent).kind)
        assertEquals(VideoKind.Daily, VideoKindDetector.guess(footage(10.0), ProjectType.YouTube, intent).kind)
        // Nothing real in the picture, lots of gunfire: a game recording.
        val empty = SceneTimeline(List(20) { SceneChunk(it * 0.5, it * 0.5 + 0.5) }, detector = "test")
        assertEquals(VideoKind.Gaming, VideoKindDetector.guess(footage(10.0, empty, shotsAt = (0 until 10).map { it.toDouble() }), ProjectType.YouTube, intent).kind)
        // Talking over a black screen: the sudden sounds are the starts of words, not gunfire.
        assertEquals(VideoKind.Talking, VideoKindDetector.guess(footage(10.0, empty, shotsAt = (0 until 10).map { it.toDouble() }, words = talk), ProjectType.YouTube, intent).kind)
    }

    @Test
    fun `every kind has a skill file, and its settings change the edit`() {
        for (kind in VideoKind.entries) {
            val skill = Skills.forKind(kind)
            assertTrue(skill.instructions.startsWith("# "), "$kind has instructions")
            assertNotNull(skill.settings["mode"], "$kind has a mode")
        }
        val gaming = Skills.forKind(VideoKind.Gaming).applyTo(EditStyle.of(ProjectType.YouTube, AspectRatio.Landscape))
        assertTrue(gaming.highlightReel)
        assertEquals(1.0, gaming.actionWeight)
        assertFalse(gaming.denoise)
        val street = Skills.forKind(VideoKind.Street)
        assertFalse(street.applyTo(EditStyle.of(ProjectType.YouTube, AspectRatio.Landscape)).denoise)
        assertEquals(MusicMood.Chill, street.applyTo(EditStyle.of(ProjectType.Shorts, AspectRatio.Portrait)).music)

        val parsed = Skill.parse(VideoKind.Daily, "---\nmode: highlights   # comment\nmax_pause: 0.2\ncut_bad_shots: no\n---\n# Mine\nText")
        assertEquals(true, parsed.highlights)
        assertEquals(0.2, parsed.applyTo(EditStyle.of(ProjectType.YouTube, AspectRatio.Landscape)).maxPause)
        assertFalse(parsed.cutBadShots)
        assertEquals("# Mine\nText", parsed.instructions)
        assertNull(Skill.parse(VideoKind.Daily, "no settings").highlights)
    }

    @Test
    fun `a street video says what it is and what was seen`() {
        val d = planner.plan(footage(12.0, scenes(12.0, 2.0..6.0 to "person")), EditRequest(ProjectType.YouTube))
        assertTrue(d.summary.actions.first().startsWith("Video type: street or outdoor recording"), d.summary.actions.toString())
        assertEquals(listOf("car", "person"), d.summary.seen.map { it.label })
        assertEquals(12.0, d.summary.seen.first().seconds, 0.01)
        assertNull(d.summary.understood)
        assertEquals(listOf(Segment(0.0, 12.0)), EditPlanner.merge(d.plan.clips.map { it.source }, 0.1))
    }
}
