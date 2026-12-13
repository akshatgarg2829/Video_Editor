package com.clipforge.app.presentation.common

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update

/**
 * Base for every screen's ViewModel (unidirectional data flow):
 *
 *  - [state]   what the screen shows — one immutable UiState, observed by Compose.
 *  - [onEvent] everything the user does (taps, typing) goes in as an Event.
 *  - [effects] one-off things the UI does once, e.g. navigate or show a message.
 *
 * @param S UiState, @param E Event, @param F Effect.
 */
abstract class MviViewModel<S, E, F>(initialState: S) : ViewModel() {
    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<S> = _state.asStateFlow()

    private val _effects = Channel<F>(Channel.BUFFERED)
    val effects: Flow<F> = _effects.receiveAsFlow()

    protected val currentState: S get() = _state.value

    abstract fun onEvent(event: E)

    protected fun setState(reduce: S.() -> S) {
        _state.update(reduce)
    }

    protected fun sendEffect(effect: F) {
        _effects.trySend(effect)
    }
}
