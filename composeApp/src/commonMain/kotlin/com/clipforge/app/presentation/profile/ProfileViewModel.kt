package com.clipforge.app.presentation.profile

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.Plan
import com.clipforge.app.domain.model.Preferences
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.domain.repository.SettingsRepository
import com.clipforge.app.presentation.common.MviViewModel
import kotlinx.coroutines.launch

enum class Preference { NotifyWhenReady, UploadOnWifiOnly, AutoPublish }

enum class SettingsLink(val title: String) {
    ConnectedAccounts("Connected accounts"),
    ExportQuality("Default export quality"),
    Captions("Caption style & language"),
    Storage("Storage"),
    Help("Help & feedback"),
}

data class ProfileUiState(
    val user: User? = null,
    val plan: Plan? = null,
    val preferences: Preferences = Preferences(),
    val isLoggingOut: Boolean = false,
    val confirmLogout: Boolean = false,
) {
    val planFraction: Float get() = plan?.let { it.minutesUsed.toFloat() / it.minutesTotal } ?: 0f
    val planUsage: String get() = plan?.let { "${it.minutesUsed} of ${it.minutesTotal} used" }.orEmpty()

    fun linkValue(link: SettingsLink): String = when (link) {
        SettingsLink.ConnectedAccounts -> "YouTube, Instagram"
        SettingsLink.ExportQuality -> "1080p 60"
        SettingsLink.Captions -> "Bold · English"
        SettingsLink.Storage -> "12.4 GB"
        SettingsLink.Help -> ""
    }
}

sealed interface ProfileEvent {
    data class PreferenceToggled(val preference: Preference, val enabled: Boolean) : ProfileEvent
    data class LinkClicked(val link: SettingsLink) : ProfileEvent
    data object EditProfileClicked : ProfileEvent
    data object UpgradeClicked : ProfileEvent
    data object LogoutClicked : ProfileEvent
    data object LogoutConfirmed : ProfileEvent
    data object LogoutDismissed : ProfileEvent
}

sealed interface ProfileEffect {
    data object LoggedOut : ProfileEffect
    data class ShowMessage(val message: String) : ProfileEffect
}

class ProfileViewModel(
    private val auth: AuthRepository,
    private val settings: SettingsRepository,
) : MviViewModel<ProfileUiState, ProfileEvent, ProfileEffect>(ProfileUiState(user = auth.currentUser.value)) {

    init {
        viewModelScope.launch {
            settings.preferences.collect { setState { copy(preferences = it) } }
        }
        viewModelScope.launch {
            val plan = settings.getPlan()
            setState { copy(plan = plan) }
        }
    }

    override fun onEvent(event: ProfileEvent) {
        when (event) {
            is ProfileEvent.PreferenceToggled -> viewModelScope.launch {
                settings.updatePreferences { prefs ->
                    when (event.preference) {
                        Preference.NotifyWhenReady -> prefs.copy(notifyWhenReady = event.enabled)
                        Preference.UploadOnWifiOnly -> prefs.copy(uploadOnWifiOnly = event.enabled)
                        Preference.AutoPublish -> prefs.copy(autoPublish = event.enabled)
                    }
                }
            }
            is ProfileEvent.LinkClicked -> sendEffect(ProfileEffect.ShowMessage("${event.link.title} opens in a later update."))
            ProfileEvent.EditProfileClicked -> sendEffect(ProfileEffect.ShowMessage("Profile editing arrives with the backend."))
            ProfileEvent.UpgradeClicked -> sendEffect(ProfileEffect.ShowMessage("Plans and payments arrive with the backend."))
            ProfileEvent.LogoutClicked -> setState { copy(confirmLogout = true) }
            ProfileEvent.LogoutDismissed -> setState { copy(confirmLogout = false) }
            ProfileEvent.LogoutConfirmed -> logout()
        }
    }

    private fun logout() {
        if (currentState.isLoggingOut) return
        setState { copy(confirmLogout = false, isLoggingOut = true) }
        viewModelScope.launch {
            auth.logout()
            setState { copy(isLoggingOut = false) }
            sendEffect(ProfileEffect.LoggedOut)
        }
    }
}
