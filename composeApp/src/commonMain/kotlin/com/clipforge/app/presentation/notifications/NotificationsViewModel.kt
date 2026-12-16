package com.clipforge.app.presentation.notifications

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.AppNotification
import com.clipforge.app.domain.repository.NotificationRepository
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class NotificationsUiState(
    val isLoading: Boolean = true,
    val items: List<AppNotification> = emptyList(),
    val error: String? = null,
) {
    val unread: Int get() = items.count { !it.read }
}

sealed interface NotificationsEvent {
    data class Opened(val notification: AppNotification) : NotificationsEvent
    data object MarkAllRead : NotificationsEvent
    data object Retry : NotificationsEvent
}

sealed interface NotificationsEffect {
    data class OpenProject(val projectId: String) : NotificationsEffect
}

/** "Your edit is ready", "Export ready"... Opening the screen marks them read. */
class NotificationsViewModel(
    private val notifications: NotificationRepository,
) : MviViewModel<NotificationsUiState, NotificationsEvent, NotificationsEffect>(NotificationsUiState()) {

    init {
        load(markRead = true)
    }

    override fun onEvent(event: NotificationsEvent) {
        when (event) {
            is NotificationsEvent.Opened -> event.notification.projectId?.let { sendEffect(NotificationsEffect.OpenProject(it)) }
            NotificationsEvent.MarkAllRead -> viewModelScope.launch {
                runCatching { notifications.markAllRead() }
                setState { copy(items = items.map { it.copy(read = true) }) }
            }
            NotificationsEvent.Retry -> load(markRead = false)
        }
    }

    private fun load(markRead: Boolean) {
        setState { copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val list = notifications.list()
                setState { copy(isLoading = false, items = list) }
                // Seen now: the dot on the bell goes away. The list still shows which were new.
                if (markRead && list.any { !it.read }) runCatching { notifications.markAllRead() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setState { copy(isLoading = false, error = Strings.Notifications.LOAD_FAILED) }
            }
        }
    }
}
