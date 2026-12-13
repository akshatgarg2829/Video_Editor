package com.clipforge.app.presentation.app

import androidx.lifecycle.ViewModel
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.navigation.Navigator
import com.clipforge.app.navigation.Screen

/**
 * Root ViewModel. Holds the [Navigator] so the back stack survives
 * configuration changes such as rotation.
 */
class AppViewModel(auth: AuthRepository) : ViewModel() {
    val navigator = Navigator(if (auth.currentUser.value != null) Screen.Dashboard else Screen.Onboarding)

    override fun onCleared() {
        navigator.clear()
    }
}
