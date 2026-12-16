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
}
