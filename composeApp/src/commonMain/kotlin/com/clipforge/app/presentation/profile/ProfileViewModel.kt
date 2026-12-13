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
    ConnectedAccounts(Strings.Profile.LINK_CONNECTED_ACCOUNTS),
    ExportQuality(Strings.Profile.LINK_EXPORT_QUALITY),
    Captions(Strings.Profile.LINK_CAPTIONS),
    Storage(Strings.Profile.LINK_STORAGE),
    Help(Strings.Profile.LINK_HELP),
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
        SettingsLink.ConnectedAccounts -> Strings.Profile.VALUE_CONNECTED_ACCOUNTS
        SettingsLink.ExportQuality -> Strings.Profile.VALUE_EXPORT_QUALITY
        SettingsLink.Captions -> Strings.Profile.VALUE_CAPTIONS
        SettingsLink.Storage -> Strings.Profile.VALUE_STORAGE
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
            is ProfileEvent.LinkClicked -> sendEffect(ProfileEffect.ShowMessage(Strings.Profile.linkSoon(event.link.title)))
            ProfileEvent.EditProfileClicked -> sendEffect(ProfileEffect.ShowMessage(Strings.Profile.EDIT_PROFILE_SOON))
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
