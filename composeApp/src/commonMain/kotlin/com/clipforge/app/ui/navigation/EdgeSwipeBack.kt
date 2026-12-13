package com.clipforge.app.ui.navigation

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp

private val EdgeWidth = 24.dp
private const val COMMIT_FRACTION = 0.35f
private const val COMMIT_VELOCITY_DP = 600f

/**
 * iOS-style back: drag right from the left edge. Reports progress (0–1) while dragging, then either
 * [onBack] (dragged far or fast enough) or [onCancel].
 */
internal fun Modifier.edgeSwipeBack(
    enabled: Boolean,
    onProgress: (Float) -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
): Modifier = if (!enabled) this else composed {
    val progress by rememberUpdatedState(onProgress)
    val cancel by rememberUpdatedState(onCancel)
    val back by rememberUpdatedState(onBack)
    pointerInput(Unit) {
        val edgePx = EdgeWidth.toPx()
        val commitVelocity = COMMIT_VELOCITY_DP * density
        awaitEachGesture {
            // Initial pass, so the swipe wins over horizontal scrolling inside the screen.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.x > edgePx) return@awaitEachGesture
            var dragged = 0f
            val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                if (over > 0f) {
                    change.consume()
                    dragged = over
                }
            } ?: return@awaitEachGesture
            val tracker = VelocityTracker()
            tracker.addPosition(slop.uptimeMillis, slop.position)
            val width = size.width.toFloat().coerceAtLeast(1f)
            progress((dragged / width).coerceIn(0f, 1f))
            val completed = horizontalDrag(slop.id) { change ->
                dragged = (dragged + change.positionChange().x).coerceAtLeast(0f)
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
                progress((dragged / width).coerceIn(0f, 1f))
            }
            val velocity = tracker.calculateVelocity().x
            if (completed && (dragged / width > COMMIT_FRACTION || velocity > commitVelocity)) back() else cancel()
        }
    }
}
