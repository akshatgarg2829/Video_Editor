package com.clipforge.app.platform

import androidx.compose.runtime.Composable
import com.clipforge.app.domain.model.PickedVideo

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

/** Opens the system's video picker. Get one with [rememberVideoPicker]. */
fun interface VideoPicker {
    /** [fromFiles]: browse all files (Android "Files") instead of the photo/video gallery. */
    fun launch(fromFiles: Boolean)
}

/**
 * The platform's video picker. When the user has chosen (or backed out), [onResult] gets the
 * video's details, or null. Where picking isn't built yet (iOS for now), [onUnavailable] is called.
 *
 * - Android: the system Photo Picker (no storage permission needed) or the Files app.
 */
@Composable
expect fun rememberVideoPicker(onResult: (PickedVideo?) -> Unit, onUnavailable: () -> Unit): VideoPicker
