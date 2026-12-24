package com.clipforge.server.engine

import com.clipforge.server.jobs.JobOptions
import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import com.clipforge.server.video.Segment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The engine's decisions, tested on made-up measurements: no FFmpeg or Whisper needed. */
class EngineTest {

    // ------------------------------------------------------------------ prompt reader

    @Test
    fun `the prompt reader understands lengths, switches and looks`() {
        val a = PromptReader.read("Make a 30 second short of my best kills in Valorant, no music, cinematic look, fast paced")
        assertEquals(30, a.targetSeconds)
        assertEquals(false, a.music)
        assertEquals(ColorLook.Cinematic, a.color)
        assertEquals(true, a.fastPace)
        assertTrue(a.highlights)
        assertTrue("headshot" in a.focusWords)
        assertEquals("Valorant", a.game)

        val b = PromptReader.read("2 min video with captions and background music, keep the intro, remove the boring loading screens")
        assertEquals(120, b.targetSeconds)
        assertEquals(true, b.captions)
        assertEquals(true, b.music)
        assertTrue(b.keepIntro)
        assertTrue(b.cutDeadTime)

        val c = PromptReader.read("clash of clans attack, three star moments, hindi captions")
        assertEquals("Clash of Clans", c.game)
        assertEquals("hi", c.language)
        assertTrue(c.highlights)
        assertTrue("stars" in c.focusWords)

        val none = PromptReader.read("")
        assertNull(none.targetSeconds)
        assertNull(none.music)
        assertFalse(none.highlights)
    }

    @Test
    fun `music mood is read apart from the editing pace`() {
        val a = PromptReader.read("keep it tight, with captions and calm music")
        assertEquals(true, a.fastPace) // "tight" is about the editing
        assertEquals(MusicMood.Calm, a.musicMood)
        assertEquals(true, a.music)
        val b = PromptReader.read("chill music please")
        assertEquals(MusicMood.Chill, b.musicMood)
        assertNull(b.fastPace)
    }

    @Test
    fun `the title is the topic the video announces`() {
        val units = listOf(
            EditPlanner.Unit(Segment(0.0, 2.0), speech = true, dead = false, score = 0.2, text = "Hey everyone, welcome back."),
            EditPlanner.Unit(Segment(2.0, 5.0), speech = true, dead = false, score = 0.3, text = "Today I want to show you how I edit my videos."),
        )
        assertEquals("How I Edit My Videos", Summarizer.announcedTopic(units))
        assertNull(Summarizer.announcedTopic(units.take(1)))
    }

    @Test
    fun `focus words come from what the prompt is about`() {
        val intent = PromptReader.read("keep the part where I talk about pricing and the new update")
        assertTrue("pricing" in intent.focusWords)
        assertTrue("update" in intent.focusWords)
    }

    // ------------------------------------------------------------------ planner

    private fun words(vararg items: Triple<Double, Double, String>) = items.map { Word(it.first, it.second, it.third) }

    /** 60 s of footage: speech at 0–10 s and 30–40 s, a loud action peak at 50 s, silence elsewhere. */
    private fun analysis(): Analysis {
        val step = 0.5
        val n = 121
        val loud = List(n) { i ->
            val t = i * step
            when {
                t < 10 || (t in 30.0..40.0) -> -22.0
                t in 49.5..51.5 -> -6.0
                t in 45.0..55.0 -> -28.0
                else -> -70.0
            }
        }
        val motion = List(n) { i -> if (i * step in 45.0..55.0) 0.4 else 0.01 }
        val w = words(
            Triple(0.5, 1.0, "Hey"), Triple(1.0, 1.6, "everyone,"), Triple(1.7, 2.0, "um,"), Triple(2.1, 2.6, "welcome"),
            Triple(2.6, 3.0, "back."), Triple(6.0, 6.5, "Today"), Triple(6.5, 7.0, "we"), Triple(7.0, 7.6, "test."),
            Triple(30.5, 31.0, "Let's"), Triple(31.0, 31.5, "go!"), Triple(32.0, 32.6, "Headshot!"),
        )
        return Analysis(
            info = VideoInfo(60.0, 1920, 1080, hasAudio = true),
            loudness = Timeline(step, loud),
            motion = Timeline(step, motion),
            silences = listOf(Segment(10.5, 29.8), Segment(40.3, 44.8), Segment(55.5, 60.0)),
            sceneCuts = listOf(45.0),
            words = w,
            language = "en",
        )
    }

    private val planner = EditPlanner()

    @Test
    fun `a YouTube edit keeps the talking and the action, and cuts silence and fillers`() {
        val decision = planner.plan(analysis(), EditRequest(ProjectType.YouTube, AspectRatio.Landscape, captions = true))
        val kept = decision.plan.clips.map { it.source }
        // Nothing from the long silence in the middle.
        assertTrue(kept.none { it.start > 12 && it.end < 29 }, kept.toString())
        // The "um" is gone, the words around it stay.
        assertTrue(kept.none { it.start <= 1.75 && it.end >= 1.95 }, kept.toString())
        assertTrue(kept.any { it.start <= 2.15 && it.end >= 2.5 })
        assertTrue(decision.plan.outputSeconds < 40)
        assertTrue(decision.summary.actions.any { "filler" in it }, decision.summary.actions.toString())
        assertEquals(CaptionStyle.Classic, decision.plan.captionStyle)
        assertTrue(decision.plan.captions.none { c -> c.words.any { it.bare == "um" } })
        assertEquals(1920 to 1080, decision.plan.width to decision.plan.height)
    }

    @Test
    fun `a Short picks the best moments up to the target, vertical with bold captions`() {
        val decision = planner.plan(
            analysis(),
            EditRequest(ProjectType.Shorts, AspectRatio.Portrait, targetSeconds = 15, captions = true, music = true),
        )
        assertTrue(decision.plan.outputSeconds <= 15.01, decision.plan.outputSeconds.toString())
        assertEquals(1080 to 1920, decision.plan.width to decision.plan.height)
        assertEquals(CaptionStyle.Bold, decision.plan.captionStyle)
        assertEquals(MusicMood.Energetic, decision.plan.music)
        // The excited "Let's go! Headshot!" moment made it in.
        assertTrue(decision.plan.clips.any { it.source.start <= 31.0 && it.source.end >= 31.5 }, decision.plan.clips.toString())
    }

    @Test
    fun `gameplay in a vertical video is fitted over a blurred background`() {
        val decision = planner.plan(analysis(), EditRequest(ProjectType.Gaming, AspectRatio.Portrait))
        assertEquals(Reframe.FitBlur, decision.plan.reframe)
        assertEquals(ColorLook.Vivid, decision.plan.color)
        // The loud, busy action around 50 s is the best moment (it may be split in two by its zoom).
        val kept = EditPlanner.merge(decision.plan.clips.map { it.source }, 0.01)
        assertTrue(kept.any { it.start <= 50.0 && it.end >= 50.5 }, kept.toString())
        assertTrue(decision.plan.clips.any { it.zoom > 1.0 })
        // The build-up doesn't reach back into the dead stretch before the action.
        assertTrue(kept.none { it.start < 44.0 && it.end > 46.0 }, kept.toString())
    }

    @Test
    fun `the prompt overrides the switches`() {
        val decision = planner.plan(
            analysis(),
            EditRequest(ProjectType.YouTube, AspectRatio.Landscape, captions = true, music = true, brief = "no music, no captions, black and white"),
        )
        assertNull(decision.plan.music)
        assertTrue(decision.plan.captions.isEmpty())
        assertEquals(ColorLook.Mono, decision.plan.color)
        // First what kind of footage it is, then what the prompt changed.
        assertTrue(decision.summary.actions.first().startsWith("Video type:"), decision.summary.actions.toString())
        assertTrue(decision.summary.actions.any { it.startsWith("Followed your prompt") })
    }

    @Test
    fun `tighten cuts fillers, stutters and long pauses`() {
        val w = words(
            Triple(0.0, 0.3, "I"), Triple(0.35, 0.6, "I"), Triple(0.7, 1.0, "think"), Triple(1.1, 1.4, "uh"),
            Triple(3.0, 3.5, "yes."),
        )
        val (kept, fillers, pauses) = planner.tighten(listOf(Segment(0.0, 4.0)), w, removeFillers = true, maxPause = 0.5)
        assertEquals(2, fillers) // the first "I" and "uh"
        assertEquals(1, pauses) // 1.4 → 3.0
        assertTrue(kept.none { it.start < 0.2 && it.end > 0.2 }) // the stuttered "I" is cut
        assertTrue(kept.none { it.start < 2.0 && it.end > 2.0 }) // the pause is cut
        assertTrue(kept.sumOf { it.length } < 3.0)
    }

    @Test
    fun `suggestions offer what this edit didn't do`() {
        val decision = planner.plan(analysis(), EditRequest(ProjectType.YouTube, AspectRatio.Landscape, colorGrade = false))
        val ids = decision.summary.suggestions.map { it.id }
        assertTrue("music" in ids)
        assertTrue("captions" in ids)
        assertTrue("color" in ids)
        assertEquals("true", decision.summary.suggestions.first { it.id == "music" }.changes["music"])
    }

    // ------------------------------------------------------------------ captions

    @Test
    fun `captions move with the cuts and words that were cut disappear`() {
        val w = words(Triple(1.0, 1.5, "one"), Triple(5.0, 5.5, "two"), Triple(9.0, 9.5, "three"))
        val clips = listOf(PlannedClip(Segment(0.5, 2.0)), PlannedClip(Segment(8.5, 10.0)))
        val placed = CaptionBuilder.onOutput(w, clips)
        assertEquals(listOf("one", "three"), placed.map { it.text })
        assertEquals(0.5, placed[0].start, 0.001) // 1.0 − 0.5
        assertEquals(2.0, placed[1].start, 0.001) // 1.5 s of the first clip + (9.0 − 8.5)
    }

    @Test
    fun `bold captions show a few words with the spoken one highlighted`() {
        val w = words(Triple(0.0, 0.4, "this"), Triple(0.4, 0.8, "is"), Triple(0.8, 1.2, "insane."), Triple(1.3, 1.7, "wow"))
        val chunks = CaptionBuilder.chunks(w, listOf(PlannedClip(Segment(0.0, 2.0))), CaptionStyle.Bold)
        assertEquals(listOf("this is insane.", "wow"), chunks.map { it.text })
        val ass = CaptionBuilder.ass(chunks, CaptionStyle.Bold, 1080, 1920)
        assertTrue("PlayResX: 1080" in ass)
        assertTrue("{\\c&H0000FFFF&\\fscx110\\fscy110}INSANE{\\c&H00FFFFFF&\\fscx100\\fscy100}" in ass, ass)
        assertEquals(4, ass.lines().count { it.startsWith("Dialogue:") }) // one per word
    }

    // ------------------------------------------------------------------ analysis parsing

    @Test
    fun `ffprobe output gives size, audio and the upright shape of phone videos`() {
        val portraitPhone = """
            {"streams":[{"codec_type":"video","width":1920,"height":1080,"side_data_list":[{"rotation":-90}]},{"codec_type":"audio"}],
             "format":{"duration":"12.5"}}
        """.trimIndent()
        val info = MediaAnalyzer.parseProbe(portraitPhone)
        assertEquals(VideoInfo(12.5, 1080, 1920, hasAudio = true), info)
    }

    @Test
    fun `a playlist disguised as a video is refused, so FFmpeg never opens what it lists`() {
        val playlist = """{"streams":[{"codec_type":"video","width":320,"height":240}],"format":{"duration":"2.0","format_name":"hls"}}"""
        assertFailsWith<com.clipforge.server.video.VideoProcessingException> { MediaAnalyzer.parseProbe(playlist) }
        val mp4 = """{"streams":[{"codec_type":"video","width":320,"height":240}],"format":{"duration":"2.0","format_name":"mov,mp4,m4a,3gp,3g2,mj2"}}"""
        assertEquals(320, MediaAnalyzer.parseProbe(mp4).width)
    }

    @Test
    fun `loudness and motion are read from FFmpeg's printout`() {
        val lines = listOf(
            "[Parsed_metadata_8 @ 0x1] frame:0    pts:0       pts_time:0",
            "[Parsed_metadata_8 @ 0x1] lavfi.scene_score=0.000000",
            "[Parsed_ametadata_4 @ 0x2] frame:0    pts:0       pts_time:0",
            "[Parsed_ametadata_4 @ 0x2] lavfi.astats.Overall.RMS_level=-20.5",
            "[Parsed_metadata_8 @ 0x1] frame:1    pts:1       pts_time:0.5",
            "[Parsed_metadata_8 @ 0x1] lavfi.scene_score=0.45",
            "[Parsed_ametadata_4 @ 0x2] frame:1    pts:8000    pts_time:0.5",
            "[Parsed_ametadata_4 @ 0x2] lavfi.astats.Overall.RMS_level=-inf",
        )
        val (loud, motion) = MediaAnalyzer.parseSignals(lines, 1.0, 0.5)
        assertEquals(-20.5, loud.values[0])
        assertEquals(-90.0, loud.values[1])
        assertEquals(0.45, motion.values[1])
        assertEquals(listOf(0.5), MediaAnalyzer.sceneCutsFrom(motion))
    }

    @Test
    fun `whisper words keep their timing and made-up words are dropped`() {
        val json = """
            {"result":{"language":"en"},"transcription":[
              {"offsets":{"from":0,"to":0},"text":"","tokens":[{"text":"[_BEG_]","p":0.99}]},
              {"offsets":{"from":0,"to":470},"text":" Welcome","tokens":[{"text":" Welcome","p":0.9}]},
              {"offsets":{"from":470,"to":470},"text":" back.","tokens":[{"text":" back","p":0.93}]},
              {"offsets":{"from":900,"to":1200},"text":" -4-4-4-4-4-4-4-4","tokens":[{"text":"-4","p":0.5}]},
              {"offsets":{"from":1200,"to":1500},"text":" mumble","tokens":[{"text":" mumble","p":0.05}]},
              {"offsets":{"from":2000,"to":2400},"text":" [Music]","tokens":[]}
            ]}
        """.trimIndent()
        val result = WhisperWordRecognizer.parse(json)
        assertEquals("en", result.language)
        assertEquals(listOf("Welcome", "back."), result.words.map { it.text })
        assertTrue(result.words[1].end > result.words[1].start) // a zero-length word gets a length
    }

    // ------------------------------------------------------------------ rendering bits

    @Test
    fun `the filter is passed the way the installed FFmpeg understands`() {
        assertEquals(6, FfmpegFeatures.majorVersion("ffmpeg version 6.1.1-3ubuntu5 Copyright"))
        assertEquals(9, FfmpegFeatures.majorVersion("ffmpeg version 9.1-essentials_build-www.gyan.dev"))
        assertEquals(99, FfmpegFeatures.majorVersion("ffmpeg version N-118000-g1234abcd"))
        assertEquals(99, FfmpegFeatures.majorVersion("ffmpeg version 2025-12-01-git-abcdef-full_build"))
    }

    @Test
    fun `the render recipe has every step the plan asks for`() {
        val plan = RenderPlan(
            clips = listOf(PlannedClip(Segment(0.0, 2.0)), PlannedClip(Segment(5.0, 7.0), zoom = 1.2, flash = true)),
            width = 1080, height = 1920, fps = 30, reframe = Reframe.FitBlur, color = ColorLook.Vivid,
            denoise = true, levelLoudness = true, music = MusicMood.Energetic, captions = emptyList(),
            captionStyle = CaptionStyle.None, thumbnailAt = 1.0,
        )
        val features = FfmpegFeatures(9, subtitles = true, afftdn = true, sidechain = true, loudnorm = true)
        val graph = FfmpegRenderer.graph(VideoInfo(10.0, 1920, 1080, true), plan, burnCaptions = true, music = true, features = features)
        for (part in listOf("trim=start=5.000:end=7.000", "crop=iw/1.200", "fade=t=in:st=0:d=0.18:color=white", "concat=n=2:v=1:a=1",
            "boxblur", "overlay", "saturation=1.3", "afftdn", "sidechaincompress", "loudnorm=I=-14", "subtitles=captions.ass", "[vout]", "[aout]")) {
            assertTrue(part in graph, "missing $part in\n$graph")
        }
    }

    @Test
    fun `background music is a real WAV file of the right length`() {
        val file = kotlin.io.path.createTempFile(suffix = ".wav")
        MusicSynth.write(file, 3.0, MusicMood.Chill)
        val bytes = java.nio.file.Files.readAllBytes(file)
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals("WAVE", String(bytes, 8, 4))
        assertEquals(44 + 3 * 22050 * 2, bytes.size)
        assertTrue(bytes.drop(44).any { it != 0.toByte() }) // not silence
    }

    @Test
    fun `job options survive the trip through the database`() {
        val options = JobOptions(removeFillers = false, captionStyle = CaptionStyle.Bold, hypeFx = false, music = true, quality = OutputQuality.UltraHD, fps = 60)
        assertEquals(options, JobOptions.decode(options.encode()))
        assertEquals(JobOptions(), JobOptions.decode("")) // rows from before the engine
    }

    @Test
    fun `a word speech-to-text missed after a pause isn't cut off`() {
        // From the golden test: quiet until 15.98 s, but the first word heard ("for") starts at 16.65 s:
        // "Thanks" was said in between. The kept piece must start where the quiet ends.
        val silences = listOf(Segment(13.06, 15.98))
        val snapped = EditPlanner.snapToSound(listOf(Segment(16.53, 19.74), Segment(8.9, 12.5)), silences, duration = 20.0)
        assertEquals(15.90, snapped[0].start, 0.001)
        assertEquals(19.74, snapped[0].end)
        assertEquals(13.14, snapped[1].end, 0.001) // and the piece before it runs up to where the quiet starts
        // Far from any quiet stretch: unchanged.
        assertEquals(listOf(Segment(2.0, 3.0)), EditPlanner.snapToSound(listOf(Segment(2.0, 3.0)), silences, 20.0))
    }
}
