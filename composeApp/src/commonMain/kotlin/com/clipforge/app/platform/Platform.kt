package com.clipforge.app.platform

import androidx.compose.runtime.Composable

/** Local hour of the day, 0–23. */
expect fun currentHourOfDay(): Int

/** System back gesture / button. No-op on iOS, where screens use their own back buttons. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/**
 * The system back gesture with its progress, so the previous screen can follow the finger.
 * Android 14+ reports progress (predictive back); older Android versions call [onBack] straight away.
 * iOS has no system back gesture: [platformHasSystemBack] is false there and the app adds an edge swipe.
 */
@Composable
expect fun PlatformBackGestureHandler(
    enabled: Boolean,
    onProgress: (Float) -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
)

/** True where the OS provides a back button or gesture (Android). */
expect val platformHasSystemBack: Boolean
