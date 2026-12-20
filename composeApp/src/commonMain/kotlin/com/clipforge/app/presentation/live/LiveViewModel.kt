package com.clipforge.app.presentation.live

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.LiveView
import com.clipforge.app.domain.repository.LiveRepository
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class LiveUiState(
    val view: LiveView? = null,
    /** The latest picture (JPEG bytes) and its version, so it's only fetched when it changes. */
    val frame: ByteArray? = null,
    val frameVersion: Int = 0,
    val isLoading: Boolean = true,
    /** The server has no live view for this edit (finished long ago, or the server restarted). */
    val unavailable: Boolean = false,
    /** Lost the connection for a moment: what's shown may be a few seconds old. */
    val reconnecting: Boolean = false,
    /** A link to watch the same thing in a browser on the computer. */
    val browserLink: String? = null,
) {
    override fun equals(other: Any?) = other is LiveUiState && view == other.view && frameVersion == other.frameVersion &&
        isLoading == other.isLoading && unavailable == other.unavailable && reconnecting == other.reconnecting && browserLink == other.browserLink
    override fun hashCode() = listOf(view, frameVersion, isLoading, unavailable, reconnecting, browserLink).hashCode()
}

sealed interface LiveEvent {
    data object CopyLinkClicked : LiveEvent
}

sealed interface LiveEffect {
    data class CopyToClipboard(val text: String, val message: String) : LiveEffect
}

/**
 * Watches an edit while the server works on it: asks for the live state about once a second,
 * and for the picture only when a new one is there. Stops when the edit has finished.
 */
class LiveViewModel(
    private val jobId: String,
    private val repository: LiveRepository,
    private val pollMillis: Long = 1_000,
) : MviViewModel<LiveUiState, LiveEvent, LiveEffect>(LiveUiState()) {

    init {
        viewModelScope.launch { follow() }
        viewModelScope.launch {
            val link = try { repository.browserLink(jobId) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            setState { copy(browserLink = link) }
        }
    }

    override fun onEvent(event: LiveEvent) {
        when (event) {
            LiveEvent.CopyLinkClicked -> currentState.browserLink?.let { sendEffect(LiveEffect.CopyToClipboard(it, Strings.Live.LINK_COPIED)) }
        }
    }

    private suspend fun follow() {
        while (true) {
            val view = try {
                repository.live(jobId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setState { copy(reconnecting = true) }
                delay(pollMillis * 2)
                continue
            }
            if (view == null) {
                setState { copy(isLoading = false, unavailable = currentState.view == null) }
                return
            }
            var frame = currentState.frame
            if (view.frameVersion > 0 && view.frameVersion != currentState.frameVersion) {
                frame = try { repository.frame(jobId) ?: frame } catch (e: CancellationException) { throw e } catch (e: Exception) { frame }
            }
            setState { copy(view = view, frame = frame, frameVersion = view.frameVersion, isLoading = false, reconnecting = false) }
            if (view.finished) return
            delay(pollMillis)
        }
    }
}
