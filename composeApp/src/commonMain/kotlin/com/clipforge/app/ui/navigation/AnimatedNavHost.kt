package com.clipforge.app.ui.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipforge.app.navigation.BackStackEntry
import com.clipforge.app.navigation.NavTransition
import com.clipforge.app.navigation.Navigator
import com.clipforge.app.platform.PlatformBackGestureHandler
import com.clipforge.app.platform.platformHasSystemBack
import kotlinx.coroutines.launch

/** Material "emphasized decelerate" curve, for screens arriving. */
private val EnterEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private const val SLIDE_MS = 340
private const val FADE_MS = 220

/**
 * Shows the top of [navigator]'s back stack and animates every change:
 * push and pop slide, tab switches cross-fade, and restarts fade through.
 *
 * The back gesture is interactive: on Android 14+ (predictive back) and with the iOS edge swipe,
 * the top screen follows the finger and the previous screen shows underneath; letting go finishes
 * the pop, and cancelling slides it back.
 *
 * Each entry's `rememberSaveable` state (scroll position, text being typed) is kept while it is on the
 * stack, so coming back to a screen puts you where you were.
 */
@Composable
fun AnimatedNavHost(
    navigator: Navigator,
    modifier: Modifier = Modifier,
    content: @Composable (BackStackEntry) -> Unit,
) {
    val backStack by navigator.backStack.collectAsStateWithLifecycle()
    val latestStack by rememberUpdatedState(backStack)
    val top = backStack.last()
    val previous = backStack.getOrNull(backStack.lastIndex - 1)

    val transitionState = remember { SeekableTransitionState(top) }
    val transition = rememberTransition(transitionState, label = "navigation")
    // Non-null while a back gesture is in progress: how far along it is, 0–1.
    var backProgress by remember { mutableStateOf<Float?>(null) }

    val onProgress: (Float) -> Unit = { backProgress = it }
    val onCancel: () -> Unit = { backProgress = null }
    val onBack: () -> Unit = {
        backProgress = null
        navigator.back()
    }
    PlatformBackGestureHandler(enabled = previous != null, onProgress = onProgress, onCancel = onCancel, onBack = onBack)

    val progress = backProgress
    LaunchedEffect(top, progress) {
        when {
            // Gesture in progress: scrub the pop animation with the finger.
            progress != null && previous != null -> transitionState.seekTo(progress, targetState = previous)
            // Normal navigation, or a finished gesture: animate (from wherever the gesture left it).
            transitionState.currentState != top -> transitionState.animateTo(top)
            // Cancelled gesture: slide the top screen back into place, then settle.
            transitionState.targetState != top -> {
                val remainingMs = (transitionState.fraction * SLIDE_MS).toInt().coerceAtLeast(1)
                animate(transitionState.fraction, 0f, animationSpec = tween(remainingMs)) { value, _ ->
                    launch { if (value > 0f) transitionState.seekTo(value) }
                }
                transitionState.snapTo(top)
            }
        }
    }

    // Forget saved UI state of screens that have left the stack.
    val saveableStateHolder = rememberSaveableStateHolder()
    val knownIds = remember { mutableSetOf<Long>() }
    LaunchedEffect(backStack) {
        val ids = backStack.map { it.id }.toSet()
        (knownIds - ids).forEach { saveableStateHolder.removeState(it) }
        knownIds.retainAll(ids)
        knownIds.addAll(ids)
    }

    val hostModifier = if (platformHasSystemBack) {
        modifier
    } else {
        modifier.edgeSwipeBack(enabled = previous != null, onProgress = onProgress, onCancel = onCancel, onBack = onBack)
    }

    transition.AnimatedContent(
        modifier = hostModifier.fillMaxSize(),
        transitionSpec = { transitionFor(NavTransition.between(initialState, targetState, latestStack)) },
        contentKey = { it.id },
    ) { entry ->
        saveableStateHolder.SaveableStateProvider(entry.id) { content(entry) }
    }
}

private fun AnimatedContentTransitionScope<BackStackEntry>.transitionFor(kind: NavTransition): ContentTransform =
    when (kind) {
        NavTransition.Push ->
            (slideInHorizontally(tween(SLIDE_MS, easing = EnterEasing)) { it } + fadeIn(tween(FADE_MS)))
                .togetherWith(slideOutHorizontally(tween(SLIDE_MS, easing = EnterEasing)) { -it / 4 } + fadeOut(tween(SLIDE_MS), targetAlpha = 0.6f))
                .apply { targetContentZIndex = 1f }
        NavTransition.Pop ->
            (slideInHorizontally(tween(SLIDE_MS, easing = EnterEasing)) { -it / 4 } + fadeIn(tween(SLIDE_MS), initialAlpha = 0.6f))
                .togetherWith(slideOutHorizontally(tween(SLIDE_MS, easing = EnterEasing)) { it })
                .apply { targetContentZIndex = -1f }
        NavTransition.Tab ->
            fadeIn(tween(FADE_MS, delayMillis = 60)).togetherWith(fadeOut(tween(120)))
        NavTransition.FadeThrough ->
            (fadeIn(tween(FADE_MS, delayMillis = 90)) + scaleIn(tween(FADE_MS, delayMillis = 90), initialScale = 0.96f))
                .togetherWith(fadeOut(tween(90)))
    }
