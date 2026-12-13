package com.clipforge.app.platform

import androidx.compose.runtime.Composable

/** Local hour of the day, 0–23. */
expect fun currentHourOfDay(): Int

/** System back gesture / button. No-op on iOS, where screens use their own back buttons. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
