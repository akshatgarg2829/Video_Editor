package com.clipforge.app.ui.components

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

/** App-wide snackbar, so any screen can show a short message from a ViewModel effect. */
val LocalSnackbarHostState = staticCompositionLocalOf<SnackbarHostState> {
    error("No SnackbarHostState provided")
}

/**
 * Collects a ViewModel's one-off effects while the screen is shown.
 * [onEffect] runs in a coroutine scope, so it can `launch` a snackbar.
 */
@Composable
fun <F> CollectEffects(
    effects: Flow<F>,
    onEffect: suspend CoroutineScope.(F) -> Unit,
) {
    val latest = rememberUpdatedState(onEffect)
    LaunchedEffect(effects) {
        effects.collect { latest.value(this, it) }
    }
}
