package com.clipforge.app.presentation.profile

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.Plan
import com.clipforge.app.domain.model.Preferences
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.domain.repository.SettingsRepository
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.launch

enum class Preference { NotifyWhenReady, UploadOnWifiOnly, AutoPublish }

enum class SettingsLink(val title: String) {
    Account(Strings.Profile.LINK_ACCOUNT),
    Help(Strings.Profile.LINK_HELP),
    Privacy(Strings.Profile.LINK_PRIVACY),
    Terms(Strings.Profile.LINK_TERMS),
}

data class ProfileUiState(
    val user: User? = null,
    val plan: Plan? = null,
    val preferences: Preferences = Preferences(),
    val isLoggingOut: Boolean = false,
    val confirmLogout: Boolean = false,
) {
    val planFraction: Float get() = plan?.let { it.minutesUsed.toFloat() / it.minutesTotal } ?: 0f
    val planUsage: String get() = plan?.let { Strings.Profile.planUsage(it.minutesUsed, it.minutesTotal) }.orEmpty()

    fun linkValue(link: SettingsLink): String = when (link) {
        SettingsLink.Account -> user?.email.orEmpty()
        else -> ""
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
    data class Open(val link: SettingsLink) : ProfileEffect
    data class ShowMessage(val message: String) : ProfileEffect
}

class ProfileViewModel(
    private val auth: AuthRepository,
    private val settings: SettingsRepository,
) : MviViewModel<ProfileUiState, ProfileEvent, ProfileEffect>(ProfileUiState(user = auth.currentUser.value)) {

    init {
        // The name may have changed on the Account screen.
        viewModelScope.launch { auth.currentUser.collect { setState { copy(user = it) } } }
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
            is ProfileEvent.LinkClicked -> sendEffect(ProfileEffect.Open(event.link))
            ProfileEvent.EditProfileClicked -> sendEffect(ProfileEffect.Open(SettingsLink.Account))
            ProfileEvent.UpgradeClicked -> sendEffect(ProfileEffect.ShowMessage(Strings.Profile.UPGRADE_SOON))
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
