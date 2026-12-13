package com.clipforge.app.platform

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import java.util.Calendar

actual fun currentHourOfDay(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}
