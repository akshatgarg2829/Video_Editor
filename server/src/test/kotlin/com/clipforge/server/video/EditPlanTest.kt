package com.clipforge.server.video

import com.clipforge.server.projects.AspectRatio
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EditPlanTest {

    @Test
    fun `reads silences from ffmpeg output, including one that runs to the end`() {
        val output = """
            [silencedetect @ 0x55] silence_start: 2.5
            [silencedetect @ 0x55] silence_end: 4.25 | silence_duration: 1.75
            frame=  10 fps=0.0
            [silencedetect @ 0x55] silence_start: 9
        """.trimIndent()
        assertEquals(listOf(Segment(2.5, 4.25), Segment(9.0, 12.0)), EditPlan.parseSilences(output, duration = 12.0))
    }

    @Test
    fun `keeps everything but long silences, with padding`() {
        val keep = EditPlan.keepSegments(10.0, listOf(Segment(2.0, 4.0), Segment(6.0, 6.3)))
        // The 0.3 s pause is too short to cut; the 2 s silence is cut minus 0.15 s each side.
        assertEquals(listOf(Segment(0.0, 2.15), Segment(3.85, 10.0)), keep)
    }

    @Test
    fun `a silent start and end are removed`() {
        val keep = EditPlan.keepSegments(10.0, listOf(Segment(0.0, 3.0), Segment(8.0, 10.0)))
        assertEquals(listOf(Segment(2.85, 8.15)), keep)
    }

    @Test
    fun `a video that is all silence is kept whole`() {
        assertEquals(listOf(Segment(0.0, 5.0)), EditPlan.keepSegments(5.0, listOf(Segment(0.0, 5.0))))
    }

    @Test
    fun `target length keeps the first seconds of the kept material`() {
        val segments = listOf(Segment(0.0, 4.0), Segment(10.0, 20.0))
        assertEquals(listOf(Segment(0.0, 4.0), Segment(10.0, 16.0)), EditPlan.limitLength(segments, 10))
        assertEquals(segments, EditPlan.limitLength(segments, null))
    }

    @Test
    fun `too many segments are joined across the smallest gaps`() {
        val segments = listOf(Segment(0.0, 1.0), Segment(1.1, 2.0), Segment(5.0, 6.0))
        assertEquals(listOf(Segment(0.0, 2.0), Segment(5.0, 6.0)), EditPlan.limitCount(segments, max = 2))
    }

    @Test
    fun `filter graph cuts, joins and reframes`() {
        val graph = EditPlan.filterGraph(listOf(Segment(0.0, 1.5), Segment(3.0, 4.0)), hasAudio = true, width = 720, height = 1280)
        assertTrue("[0:v]trim=start=0.000:end=1.500" in graph, graph)
        assertTrue("[0:a]atrim=start=3.000:end=4.000" in graph, graph)
        assertTrue("[v0][a0][v1][a1]concat=n=2:v=1:a=1[vjoined][aout]" in graph, graph)
        assertTrue("crop=720:1280" in graph, graph)
        assertEquals(720 to 1280, EditPlan.outputSize(AspectRatio.Portrait))
        assertTrue('\n' !in graph, "one line, for the command line")
    }

    @Test
    fun `the longest possible filter fits on a Windows command line`() {
        // Worst case: the most segments, far into a long video (big numbers), with sound.
        val segments = List(EditPlan.MAX_SEGMENTS) { i -> Segment(10_000.0 + i * 2, 10_001.0 + i * 2) }
        val graph = EditPlan.filterGraph(segments, hasAudio = true, width = 1080, height = 1080)
        // Windows allows 32,767 characters for the whole command; leave room for paths and options.
        assertTrue(graph.length < 25_000, "filter is ${graph.length} characters")
    }
}
