package com.clipforge.app.domain

import com.clipforge.app.domain.model.CaptionLine
import com.clipforge.app.domain.model.EditTimeline
import com.clipforge.app.domain.model.OverlayPreset
import com.clipforge.app.domain.model.TextOverlay
import com.clipforge.app.domain.model.TimelineClip
import com.clipforge.app.domain.usecase.History
import com.clipforge.app.domain.usecase.TimelineEditing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TimelineEditingTest {
    private val t = EditTimeline(listOf(TimelineClip(2.0, 10.0), TimelineClip(20.0, 32.0)))

    @Test fun splitCutsAtThePlayheadOrInTheMiddle() {
        val atPlayhead = TimelineEditing.split(t, 0, 6.0)
        assertEquals(listOf(TimelineClip(2.0, 6.0), TimelineClip(6.0, 10.0), TimelineClip(20.0, 32.0)), atPlayhead.clips)
        val middle = TimelineEditing.split(t, 1, 99.0) // not inside: the middle
        assertEquals(26.0, middle.clips[1].end)
        assertEquals(t.outputSeconds, middle.outputSeconds)
    }

    @Test fun trimmingStaysInsideTheFootageAndKeepsAMinimumLength() {
        assertEquals(0.0, TimelineEditing.trimStart(t, 0, -5.0).clips[0].start)
        assertEquals(10.0 - TimelineEditing.MIN_CLIP, TimelineEditing.trimStart(t, 0, 50.0).clips[0].start, 1e-9)
        assertEquals(60.0, TimelineEditing.trimEnd(t, 1, 100.0, sourceSeconds = 60.0).clips[1].end)
    }

    @Test fun deleteKeepsTheLastClipAndMoveReorders() {
        val one = EditTimeline(listOf(TimelineClip(0.0, 5.0)))
        assertSame(one, TimelineEditing.delete(one, 0))
        assertEquals(listOf(20.0, 2.0), TimelineEditing.move(t, 0, 1).clips.map { it.start })
        assertSame(t, TimelineEditing.move(t, 0, -1)) // already first
    }

    @Test fun speedChangesHowLongAClipPlays() {
        val fast = TimelineEditing.setSpeed(t, 1, 2.0)
        assertEquals(8.0 + 6.0, fast.outputSeconds)
        assertEquals(4.0, TimelineEditing.setSpeed(t, 0, 10.0).clips[0].speed) // capped
        assertEquals(1.2, TimelineEditing.toggleZoom(t, 0).clips[0].zoom)
    }

    @Test fun cutFootageCanBeBroughtBack() {
        val more = TimelineEditing.addAfter(t, 0, 3.0, sourceSeconds = 60.0)
        assertEquals(TimelineClip(10.0, 13.0), more.clips[1])
    }

    @Test fun footageAndEditTimesConvertBothWays() {
        val slow = TimelineEditing.setSpeed(t, 0, 0.5) // clip 1 plays 16 s
        assertEquals(4.0, TimelineEditing.toOutput(slow, 4.0)) // 2 s of footage in, at half speed
        assertEquals(17.0, TimelineEditing.toOutput(slow, 21.0))
        assertNull(TimelineEditing.toOutput(slow, 15.0)) // cut
        assertEquals(1 to 21.0, TimelineEditing.toSource(slow, 17.0))
    }

    @Test fun captionCorrectionsReplaceEarlierOnesForTheSameLine() {
        val line = CaptionLine(3.0, 4.6, "what a shot.")
        val once = TimelineEditing.editCaption(t, line, "WHAT a shot")
        val twice = TimelineEditing.editCaption(once, line, "What a SHOT")
        assertEquals(listOf(CaptionLine(3.0, 4.6, "What a SHOT")), twice.captionEdits)
    }

    @Test fun textItemsStayInsideTheEdit() {
        val added = TimelineEditing.addOverlay(t, TextOverlay("Hi", 18.0, 30.0, OverlayPreset.Subscribe))
        val o = added.overlays.single()
        assertTrue(o.start <= t.outputSeconds - 0.5 && o.end <= t.outputSeconds)
        val moved = TimelineEditing.updateOverlay(added, 0) { it.copy(start = 1.0, end = 3.0) }
        assertEquals(1.0, moved.overlays[0].start)
        assertTrue(TimelineEditing.removeOverlay(moved, 0).overlays.isEmpty())
    }

    @Test fun historyUndoesAndRedoes() {
        val h = History(1)
        h.push(2)
        h.push(3)
        assertEquals(2, h.undo())
        assertEquals(1, h.undo())
        assertFalse(h.canUndo)
        assertEquals(2, h.redo())
        h.push(5) // a new change drops the redo steps
        assertFalse(h.canRedo)
        h.push(5) // the same state again isn't a step
        assertEquals(5, h.undo().let { h.redo() })
    }
}
