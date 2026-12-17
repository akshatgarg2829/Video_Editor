package com.clipforge.app.domain.usecase

import com.clipforge.app.domain.model.CaptionLine
import com.clipforge.app.domain.model.EditTimeline
import com.clipforge.app.domain.model.TextOverlay
import com.clipforge.app.domain.model.TimelineClip

/**
 * The Editor's hand-editing operations, as plain functions on an [EditTimeline]: each returns a
 * new timeline (never changes the old one), which makes undo a simple list of past timelines.
 * Times of clips are seconds of the footage ([sourceSeconds] long).
 */
object TimelineEditing {
    const val MIN_CLIP = 0.2
    val SPEEDS = listOf(0.25, 0.5, 1.0, 1.5, 2.0, 4.0)

    /** Moves clip [index]'s start by [delta] seconds (it can't pass its end or the footage's start). */
    fun trimStart(t: EditTimeline, index: Int, delta: Double): EditTimeline = t.change(index) {
        it.copy(start = (it.start + delta).coerceIn(0.0, it.end - MIN_CLIP))
    }

    fun trimEnd(t: EditTimeline, index: Int, delta: Double, sourceSeconds: Double): EditTimeline = t.change(index) {
        it.copy(end = (it.end + delta).coerceIn(it.start + MIN_CLIP, sourceSeconds))
    }

    /** Cuts clip [index] in two at footage second [at] (or in the middle when [at] isn't inside it). */
    fun split(t: EditTimeline, index: Int, at: Double?): EditTimeline {
        val clip = t.clips.getOrNull(index) ?: return t
        val cut = at?.takeIf { it > clip.start + MIN_CLIP && it < clip.end - MIN_CLIP } ?: ((clip.start + clip.end) / 2)
        if (cut - clip.start < MIN_CLIP || clip.end - cut < MIN_CLIP) return t
        val parts = listOf(clip.copy(end = cut), clip.copy(start = cut, flash = false))
        return t.copy(clips = t.clips.take(index) + parts + t.clips.drop(index + 1))
    }

    /** Removes clip [index]; the last clip can't be removed. */
    fun delete(t: EditTimeline, index: Int): EditTimeline =
        if (t.clips.size <= 1 || index !in t.clips.indices) t else t.copy(clips = t.clips.filterIndexed { i, _ -> i != index })

    /** Moves clip [index] one place earlier ([by] = -1) or later (+1). */
    fun move(t: EditTimeline, index: Int, by: Int): EditTimeline {
        val target = index + by
        if (index !in t.clips.indices || target !in t.clips.indices) return t
        val list = t.clips.toMutableList()
        val clip = list.removeAt(index)
        list.add(target, clip)
        return t.copy(clips = list)
    }

    fun setSpeed(t: EditTimeline, index: Int, speed: Double): EditTimeline = t.change(index) { it.copy(speed = speed.coerceIn(0.25, 4.0)) }

    fun toggleZoom(t: EditTimeline, index: Int): EditTimeline = t.change(index) { it.copy(zoom = if (it.zoom > 1.0) 1.0 else 1.2) }

    /**
     * Brings back footage the AI cut: a new clip of [seconds] after clip [index] (from where it
     * ends), as long as the footage lasts.
     */
    fun addAfter(t: EditTimeline, index: Int, seconds: Double, sourceSeconds: Double): EditTimeline {
        val clip = t.clips.getOrNull(index) ?: return t
        val start = clip.end
        val end = (start + seconds).coerceAtMost(sourceSeconds)
        if (end - start < MIN_CLIP) return t
        return t.copy(clips = t.clips.take(index + 1) + TimelineClip(start, end) + t.clips.drop(index + 1))
    }

    /** Footage second → where it plays in the edit (output second), or null if it was cut. */
    fun toOutput(t: EditTimeline, sourceSecond: Double): Double? {
        var offset = 0.0
        for (c in t.clips) {
            if (sourceSecond >= c.start && sourceSecond < c.end) return offset + (sourceSecond - c.start) / c.speed
            offset += c.outputLength
        }
        return null
    }

    /** Output second → (clip index, footage second). Past the end: the last clip's end. */
    fun toSource(t: EditTimeline, outputSecond: Double): Pair<Int, Double>? {
        var offset = 0.0
        t.clips.forEachIndexed { i, c ->
            if (outputSecond < offset + c.outputLength) return i to (c.start + (outputSecond - offset).coerceAtLeast(0.0) * c.speed)
            offset += c.outputLength
        }
        return t.clips.lastIndex.takeIf { it >= 0 }?.let { it to t.clips[it].end }
    }

    /** The user corrected caption [line] to [text] ("" hides it). Replaces an earlier correction of the same line. */
    fun editCaption(t: EditTimeline, line: CaptionLine, text: String): EditTimeline {
        val others = t.captionEdits.filterNot { it.start == line.start && it.end == line.end }
        return t.copy(captionEdits = others + line.copy(text = text.take(300)))
    }

    fun addOverlay(t: EditTimeline, overlay: TextOverlay): EditTimeline =
        if (t.overlays.size >= MAX_OVERLAYS) t else t.copy(overlays = t.overlays + overlay.fitTo(t.outputSeconds))

    fun updateOverlay(t: EditTimeline, index: Int, change: (TextOverlay) -> TextOverlay): EditTimeline =
        if (index !in t.overlays.indices) t else t.copy(overlays = t.overlays.mapIndexed { i, o -> if (i == index) change(o).fitTo(t.outputSeconds) else o })

    fun removeOverlay(t: EditTimeline, index: Int): EditTimeline = t.copy(overlays = t.overlays.filterIndexed { i, _ -> i != index })

    private fun TextOverlay.fitTo(total: Double): TextOverlay {
        val s = start.coerceIn(0.0, (total - 0.5).coerceAtLeast(0.0))
        return copy(text = text.take(120), start = s, end = end.coerceIn(s + 0.5, total.coerceAtLeast(s + 0.5)))
    }

    private fun EditTimeline.change(index: Int, block: (TimelineClip) -> TimelineClip): EditTimeline =
        if (index !in clips.indices) this else copy(clips = clips.mapIndexed { i, c -> if (i == index) block(c) else c })

    const val MAX_OVERLAYS = 30
}

/** Undo/redo for any state: [push] a new state, then step back and forward. Keeps the last [limit] steps. */
class History<T>(initial: T, private val limit: Int = 50) {
    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()
    var current: T = initial
        private set

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    fun push(next: T) {
        if (next == current) return
        past.addLast(current)
        if (past.size > limit) past.removeFirst()
        future.clear()
        current = next
    }

    fun undo(): T {
        if (past.isEmpty()) return current
        future.addFirst(current)
        current = past.removeLast()
        return current
    }

    fun redo(): T {
        if (future.isEmpty()) return current
        past.addLast(current)
        current = future.removeFirst()
        return current
    }

    /** Starts over from [state] (after loading or rendering). */
    fun reset(state: T) {
        past.clear()
        future.clear()
        current = state
    }
}
