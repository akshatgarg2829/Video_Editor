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
    VerifyEmail(Strings.Profile.LINK_VERIFY_EMAIL),
    Plans(Strings.Profile.LINK_PLANS),
    Editing(Strings.Profile.LINK_EDITING),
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
    /** The server profile (photo, verification, settings); null until loaded or in tests. */
    val profile: com.clipforge.app.domain.model.Profile? = null,
    val isUploadingPhoto: Boolean = false,
) {
    /** The links shown: "Confirm your email" only while it isn't confirmed. */
    val links: List<SettingsLink> get() = SettingsLink.entries.filter { it != SettingsLink.VerifyEmail || profile?.emailVerified == false }
    val planFraction: Float get() = plan?.let { it.minutesUsed.toFloat() / it.minutesTotal } ?: 0f
    val planUsage: String get() = plan?.let { Strings.Profile.planUsage(it.minutesUsed, it.minutesTotal) }.orEmpty()

    fun linkValue(link: SettingsLink): String = when (link) {
        SettingsLink.Account -> user?.email.orEmpty()
        SettingsLink.Plans -> profile?.planLabel ?: plan?.name.orEmpty()
        SettingsLink.Editing -> profile?.settings?.let { "${it.defaultQuality.label} · ${it.defaultFrameRate.label}" }.orEmpty()
        SettingsLink.VerifyEmail -> Strings.Profile.NOT_CONFIRMED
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
    data object PhotoClicked : ProfileEvent
    data class PhotoPicked(val image: com.clipforge.app.domain.model.PickedImage?) : ProfileEvent
    data object RemovePhotoClicked : ProfileEvent
}

sealed interface ProfileEffect {
    data object LoggedOut : ProfileEffect
    data class Open(val link: SettingsLink) : ProfileEffect
    data class ShowMessage(val message: String) : ProfileEffect
    /** Open the system's photo picker; the screen answers with [ProfileEvent.PhotoPicked]. */
    data object PickPhoto : ProfileEffect
}

class ProfileViewModel(
    private val auth: AuthRepository,
    private val settings: SettingsRepository,
    /** Photo, plan, settings on the server; null (tests) uses the phone-only preferences. */
    private val profiles: com.clipforge.app.domain.repository.ProfileRepository? = null,
) : MviViewModel<ProfileUiState, ProfileEvent, ProfileEffect>(ProfileUiState(user = auth.currentUser.value)) {

    init {
        profiles?.let { repo ->
            viewModelScope.launch {
                repo.profile.collect { p ->
                    if (p != null) {
                        setState {
                            copy(
                                profile = p,
                                plan = Plan(p.planLabel, p.minutesUsed, p.minutesTotal, plan?.renewsLabel.orEmpty()),
                                preferences = preferences.copy(notifyWhenReady = p.settings.emailNotifications, uploadOnWifiOnly = p.settings.wifiOnlyUploads),
                            )
                        }
                    }
                }
            }
            viewModelScope.launch { runCatching { repo.refresh() } }
        }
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
                // Email and Wi-Fi settings live on the server (they follow the account).
                val repo = profiles
                if (repo != null && event.preference != Preference.AutoPublish) {
                    try {
                        repo.updateSettings {
                            when (event.preference) {
                                Preference.NotifyWhenReady -> it.copy(emailNotifications = event.enabled, pushNotifications = event.enabled)
                                else -> it.copy(wifiOnlyUploads = event.enabled)
                            }
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        sendEffect(ProfileEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
                    }
                }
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
            ProfileEvent.UpgradeClicked -> sendEffect(if (profiles != null) ProfileEffect.Open(SettingsLink.Plans) else ProfileEffect.ShowMessage(Strings.Profile.UPGRADE_SOON))
            ProfileEvent.PhotoClicked -> if (profiles != null) sendEffect(ProfileEffect.PickPhoto)
            is ProfileEvent.PhotoPicked -> event.image?.let(::uploadPhoto)
            ProfileEvent.RemovePhotoClicked -> profiles?.let { repo ->
                viewModelScope.launch { runCatching { repo.removeAvatar() }.onFailure { sendEffect(ProfileEffect.ShowMessage(it.message ?: Strings.Errors.REQUEST_FAILED)) } }
            }
            ProfileEvent.LogoutClicked -> setState { copy(confirmLogout = true) }
            ProfileEvent.LogoutDismissed -> setState { copy(confirmLogout = false) }
            ProfileEvent.LogoutConfirmed -> logout()
        }
    }

    private fun uploadPhoto(image: com.clipforge.app.domain.model.PickedImage) {
        val repo = profiles ?: return
        setState { copy(isUploadingPhoto = true) }
        viewModelScope.launch {
            try {
                repo.uploadAvatar(image)
                sendEffect(ProfileEffect.ShowMessage(Strings.Profile.PHOTO_UPDATED))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                sendEffect(ProfileEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            } finally {
                setState { copy(isUploadingPhoto = false) }
            }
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
