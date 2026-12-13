package com.clipforge.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role

/** Shared motion values, so every animation in the app feels like the same family. */
object Motion {
    const val SHORT_MS = 160
    const val MEDIUM_MS = 260
    const val LONG_MS = 420

    /** Progress bars and meters: smooth, never overshooting. */
    val progressSpec = tween<Float>(LONG_MS, easing = FastOutSlowInEasing)
    fun <T> colorSpec() = tween<T>(MEDIUM_MS, easing = FastOutSlowInEasing)
}

/**
 * Clickable with a tactile press: the element shrinks slightly while pressed and springs back,
 * with the ripple clipped to [shape] and optional [haptic] feedback.
 *
 * Put it before `background` / `border` in the modifier chain, where `clip` + `clickable` would go,
 * so the whole element scales and the ripple draws over its background.
 */
fun Modifier.pressable(
    shape: Shape? = null,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    pressedScale: Float = 0.97f,
    haptic: HapticFeedbackType? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
        label = "pressScale",
    )
    val haptics = LocalHapticFeedback.current
    this
        // Read inside the layer block: pressing only re-draws, it never recomposes the screen.
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(if (shape != null) Modifier.clip(shape) else Modifier)
        .clickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            enabled = enabled,
            onClickLabel = onClickLabel,
            role = role,
        ) {
            haptic?.let(haptics::performHapticFeedback)
            onClick()
        }
}

/** [value] eased towards each new target, e.g. upload progress arriving in chunks. */
@Composable
fun animatedFraction(value: Float): State<Float> =
    animateFloatAsState(value.coerceIn(0f, 1f), Motion.progressSpec, label = "fraction")

/** A number that counts towards each new value instead of jumping (percentages, counters). */
@Composable
fun animatedCount(value: Int): State<Int> =
    animateIntAsState(value, tween(Motion.LONG_MS, easing = FastOutSlowInEasing), label = "count")

@Composable
fun animatedColor(target: Color): State<Color> =
    animateColorAsState(target, Motion.colorSpec(), label = "color")

/** Plays [type] once each time [trigger] becomes true (a success, an error appearing). */
@Composable
fun HapticOnChange(trigger: Boolean, type: HapticFeedbackType) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(trigger) { if (trigger) haptics.performHapticFeedback(type) }
}

/**
 * Shows [value] with a fade + expand, and keeps showing the last value while it animates away,
 * so error and hint messages never pop in or out.
 */
@Composable
fun <T : Any> AnimatedPresence(value: T?, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    var last by remember { mutableStateOf(value) }
    if (value != null && value != last) last = value
    AnimatedVisibility(
        visible = value != null,
        modifier = modifier,
        enter = fadeIn(tween(Motion.MEDIUM_MS)) + expandVertically(tween(Motion.MEDIUM_MS)),
        exit = fadeOut(tween(Motion.SHORT_MS)) + shrinkVertically(tween(Motion.MEDIUM_MS)),
    ) {
        last?.let { content(it) }
    }
}
