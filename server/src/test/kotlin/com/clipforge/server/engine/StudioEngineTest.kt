package com.clipforge.server.engine

import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import com.clipforge.server.video.Segment
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Hand-made edits, caption changes, text items, and FFmpeg extras (join, filmstrip, cover). */
class StudioEngineTest {

    private fun analysis(duration: Double = 20.0) = Analysis(
        info = VideoInfo(duration, 1280, 720, hasAudio = true),
        loudness = Timeline(0.5, List((duration * 2).toInt() + 1) { -25.0 }),
        motion = Timeline(0.5, List((duration * 2).toInt() + 1) { 0.1 }),
        silences = emptyList(),
        sceneCuts = emptyList(),
        words = listOf(Word(1.0, 1.4, "hello"), Word(1.4, 2.0, "there."), Word(10.0, 10.5, "big"), Word(10.5, 11.0, "fight")),
        language = "en",
    )

    @Test
    fun `a hand-made edit keeps the user's clips, speeds, text and music`() {
        val timeline = EditTimeline(
            clips = listOf(TimelineClip(0.0, 4.0, speed = 2.0), TimelineClip(9.0, 12.0, speed = 0.5, zoom = 1.3)),
            captionStyle = CaptionStyle.Classic,
            captionEdits = listOf(CaptionLine(1.0, 2.0, "Hi friends")),
            overlays = listOf(TextOverlay("Watch this", 1.0, 3.0, OverlayPreset.Title), TextOverlay("too late", 50.0, 60.0)),
            music = MusicChoice("calm", 0.5, 1.5),
        )
        // A talking video: in gameplay, four words on their own would count as game sound, not commentary.
        val request = EditRequest(type = ProjectType.YouTube, aspectRatio = AspectRatio.Landscape, manual = timeline, base = EditSummary(title = "Clutch"))
        val decision = EditPlanner().manual(analysis(), request, timeline)
        val plan = decision.plan
        assertEquals(listOf(2.0, 0.5), plan.clips.map { it.speed })
        assertEquals(8.0, plan.outputSeconds) // 4 s at 2× + 3 s at 0.5×
        assertEquals(MusicMood.Calm, plan.music)
        assertEquals(1.5, plan.musicStart)
        assertEquals(1, plan.overlays.size) // the one past the end is dropped
        assertEquals(listOf("Hi friends", "big fight"), plan.captions.map { it.text })
        // "Hi friends" (1–2 s of footage) plays at 2×: 0.5–1.0 s of output.
        assertEquals(0.5, plan.captions.first().start, 0.01)
        assertEquals("Clutch", decision.summary.title)
        assertEquals("manual", decision.summary.planner)
        assertTrue(decision.summary.actions.any { it.startsWith("Changed the speed of 2 clips") })
        assertEquals(timeline.clips, decision.summary.timeline!!.clips)
    }

    @Test
    fun `an AI edit carries its timeline for the Editor`() {
        val decision = EditPlanner().plan(analysis(), EditRequest(type = ProjectType.YouTube))
        val timeline = decision.summary.timeline!!
        assertEquals(decision.plan.clips.map { it.source.start }, timeline.clips.map { it.start })
        assertEquals(decision.plan.outputSeconds, timeline.outputSeconds, 0.001)
    }

    @Test
    fun `caption corrections replace the words said in that line`() {
        val words = analysis().words
        val edited = CaptionEdits.apply(words, listOf(CaptionLine(9.9, 11.1, "BIG FIGHT now"), CaptionLine(0.9, 2.1, "")))
        assertEquals(listOf("BIG", "FIGHT", "now"), edited.map { it.text })
        assertTrue(edited.zipWithNext().all { (a, b) -> a.end <= b.start + 1e-9 })
        val lines = CaptionEdits.lines(words, listOf(TimelineClip(0.0, 5.0)), emptyList())
        assertEquals(listOf("hello there."), lines.map { it.text }) // only what's kept
    }

    @Test
    fun `timeline problems are found before rendering`() {
        assertTrue(EditTimeline(emptyList()).problems(10.0).isNotEmpty())
        assertTrue(EditTimeline(listOf(TimelineClip(0.0, 5.0, speed = 8.0))).problems(10.0).isNotEmpty())
        assertTrue(EditTimeline(listOf(TimelineClip(2.0, 30.0))).problems(10.0).isNotEmpty())
        assertTrue(EditTimeline(listOf(TimelineClip(2.0, 3.0)), overlays = listOf(TextOverlay("", 0.0, 1.0))).problems(10.0).isNotEmpty())
        assertTrue(EditTimeline(listOf(TimelineClip(2.0, 3.0, speed = 0.25))).problems(10.0).isEmpty())
    }

    @Test
    fun `speed changes and text items reach the render recipe`() {
        val plan = RenderPlan(
            clips = listOf(PlannedClip(Segment(0.0, 4.0), speed = 4.0), PlannedClip(Segment(5.0, 7.0), speed = 0.25)),
            width = 1280, height = 720, fps = 30, reframe = Reframe.Fill, color = null,
            denoise = false, levelLoudness = false, music = MusicMood.Chill, captions = emptyList(),
            captionStyle = CaptionStyle.None, thumbnailAt = 0.0, musicStart = 2.0,
        )
        val graph = FfmpegRenderer.graph(VideoInfo(10.0, 1280, 720, true), plan, burnCaptions = true, music = true, features = FfmpegFeatures(6, true, true, true, true))
        for (part in listOf("setpts=(PTS-STARTPTS)/4.000", "atempo=2.000,atempo=2.000", "setpts=(PTS-STARTPTS)/0.250", "atempo=0.500,atempo=0.500", "adelay=2000|2000")) {
            assertTrue(part in graph, "missing $part in\n$graph")
        }
        assertEquals(listOf(2.0, 2.0), FfmpegRenderer.atempo(4.0))
        assertEquals(listOf(1.5), FfmpegRenderer.atempo(1.5))
    }

    @Test
    fun `caption looks and text items are written into the subtitles file`() {
        val chunk = CaptionChunk(listOf(Word(0.0, 0.5, "go")))
        val ass = CaptionBuilder.ass(
            listOf(chunk), CaptionStyle.Classic, 1280, 720,
            CaptionLook(font = "Impact", color = "#FF0000", position = CaptionPosition.Top),
            listOf(TextOverlay("Subscribe", 1.0, 2.0, OverlayPreset.Subscribe), TextOverlay("look", 2.0, 3.0, OverlayPreset.Arrow)),
        )
        assertTrue("Style: Main,Impact," in ass)
        assertTrue(",&H000000FF," in ass) // red, in ASS's blue-green-red order
        assertTrue(Regex("Style: Main,[^\\n]*,8,").containsMatchIn(ass)) // top
        assertTrue("Subscribe,,0,0,0,," in ass)
        assertTrue("\u2192 LOOK" in ass)
        assertEquals("&H00563412", CaptionBuilder.assColor("#123456"))
    }

    // ------------------------------------------------------------------ with the real FFmpeg

    private fun ffmpegAvailable() = runCatching { ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0 }.getOrDefault(false)

    private fun makeVideo(dir: Path, name: String, seconds: Int, size: String, audio: Boolean): Path {
        val out = dir.resolve(name)
        val cmd = mutableListOf("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "testsrc2=size=$size:rate=30:duration=$seconds")
        if (audio) cmd += listOf("-f", "lavfi", "-i", "sine=frequency=440:duration=$seconds")
        cmd += listOf("-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p")
        if (audio) cmd += listOf("-c:a", "aac", "-shortest")
        cmd += out.toString()
        check(ProcessBuilder(cmd).inheritIO().start().waitFor() == 0)
        return out
    }

    @Test
    fun `clips are joined, a filmstrip and a cover are made, and a hand-made edit renders`() = runBlocking {
        if (!ffmpegAvailable()) return@runBlocking
        val dir = Files.createTempDirectory("studio-ffmpeg")
        val a = makeVideo(dir, "a.mp4", 3, "640x360", audio = true)
        val b = makeVideo(dir, "b.mp4", 2, "360x640", audio = false) // other shape, no sound
        val analyzer = MediaAnalyzer()
        val renderer = FfmpegRenderer()
        val joined = dir.resolve("input") // no extension, like the worker's file
        renderer.join(listOf(a, b), listOf(analyzer.probe(a), analyzer.probe(b)), joined)
        val info = analyzer.probe(joined)
        assertEquals(5.0, info.duration, 0.3)
        assertEquals(640, info.width)
        assertTrue(info.hasAudio)

        val strip = dir.resolve("strip.jpg")
        assertTrue(renderer.filmstrip(joined, info.duration, 8, strip))
        assertEquals(1280 to 90, analyzer.probe(strip).let { it.width to it.height })

        val clip = dir.resolve("clip")
        renderer.audioClip(joined, 0.5, 2.0, clip)
        assertEquals("RIFF", String(Files.readAllBytes(clip), 0, 4)) // a WAV file
        // 16,000 samples a second × 2 bytes × 1.5 s, plus the header.
        assertEquals(48_000.0, (Files.size(clip) - 44).toDouble(), 1_600.0)

        val cover = dir.resolve("cover.jpg")
        renderer.cover(joined, 1.0, "BIG MOMENT", "gaming", 1280, 720, dir, cover)
        assertEquals(1280 to 720, analyzer.probe(cover).let { it.width to it.height })

        val timeline = EditTimeline(
            clips = listOf(TimelineClip(0.0, 2.0, speed = 2.0), TimelineClip(3.0, 5.0, speed = 0.5)),
            overlays = listOf(TextOverlay("Hello", 0.0, 1.0)),
            music = MusicChoice("energetic", 0.3, 0.5),
            captionStyle = CaptionStyle.None,
        )
        val request = EditRequest(type = ProjectType.YouTube, aspectRatio = AspectRatio.Landscape, manual = timeline, quality = OutputQuality.HD)
        val output = dir.resolve("out.mp4")
        val result = AiEditEngine(analyzer, renderer).process(joined, output, request, dir, null) { _, _ -> }
        assertEquals(5.0, analyzer.probe(output).duration, 0.3) // 1 s + 4 s
        assertEquals("manual", result.summary.planner)
        dir.toFile().deleteRecursively()
    }
}
