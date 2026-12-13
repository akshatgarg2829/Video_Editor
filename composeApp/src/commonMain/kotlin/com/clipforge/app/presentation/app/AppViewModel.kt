package com.clipforge.app.presentation.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.SessionCheck
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.navigation.Navigator
import com.clipforge.app.navigation.Screen
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * Root ViewModel. Holds the [Navigator] so the back stack survives configuration changes
 * such as rotation, and checks the saved login when the app starts.
 */
class AppViewModel(private val auth: AuthRepository) : ViewModel() {

    /** A saved login opens straight to the Dashboard; otherwise the welcome screen. */
    val navigator = Navigator(if (auth.currentUser.value != null) Screen.Dashboard else Screen.Onboarding)

    private val _messages = Channel<String>(Channel.BUFFERED)
    /** Messages for the snackbar, e.g. "Your session has expired". */
    val messages: Flow<String> = _messages.receiveAsFlow()

    init {
        // Open instantly with the saved login, then ask the server in the background whether
        // it's still valid. Only a clear "no" (expired token) logs the user out.
        if (auth.currentUser.value != null) {
            viewModelScope.launch {
                if (auth.checkSession() == SessionCheck.Expired) {
                    navigator.reset(Screen.Login)
                    _messages.send(Strings.Errors.SESSION_EXPIRED)
                }
            }
        }
    }

    override fun onCleared() {
        navigator.clear()
    }
}
