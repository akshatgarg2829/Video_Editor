package com.clipforge.app.platform

import androidx.compose.runtime.Composable
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSDate

actual fun currentHourOfDay(): Int =
    NSCalendar.currentCalendar.component(NSCalendarUnitHour, fromDate = NSDate()).toInt()

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // iOS has no system back button.
}

@Composable
actual fun PlatformBackGestureHandler(
    enabled: Boolean,
    onProgress: (Float) -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
) {
    // iOS has no system back gesture; the app's edge swipe (Modifier.edgeSwipeBack) stands in for it.
}

actual val platformHasSystemBack: Boolean = false
