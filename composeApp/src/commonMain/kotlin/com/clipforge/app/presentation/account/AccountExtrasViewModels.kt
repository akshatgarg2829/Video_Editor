package com.clipforge.app.presentation.account

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.AccountSettings
import com.clipforge.app.domain.model.CaptionMode
import com.clipforge.app.domain.model.FrameRate
import com.clipforge.app.domain.model.PlanTier
import com.clipforge.app.domain.model.Profile
import com.clipforge.app.domain.model.VideoQuality
import com.clipforge.app.domain.repository.ProfileRepository
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// ================================================================ Plans

data class PlansUiState(
    val profile: Profile? = null,
    val billingEnabled: Boolean = false,
    val productIds: List<String> = emptyList(),
    val buying: String? = null,
    val error: String? = null,
) {
    val isPro: Boolean get() = profile?.plan == PlanTier.Pro
}

sealed interface PlansEvent {
    data class Buy(val productId: String) : PlansEvent
    /** Google Play finished: check the purchase with the server. */
    data class Purchased(val productId: String, val purchaseToken: String) : PlansEvent
    /** The purchase sheet failed ([message]) or was closed (null). */
    data class PurchaseFailed(val message: String?) : PlansEvent
}

sealed interface PlansEffect {
    data class LaunchPurchase(val productId: String) : PlansEffect
    data class ShowMessage(val message: String) : PlansEffect
}

/** Free vs Pro, and buying Pro with Google Play (the server checks each purchase with Google). */
class PlansViewModel(private val profiles: ProfileRepository) : MviViewModel<PlansUiState, PlansEvent, PlansEffect>(PlansUiState(profiles.profile.value)) {
    init {
        viewModelScope.launch {
            runCatching { profiles.refresh() }.onSuccess { p -> setState { copy(profile = p) } }
            runCatching { profiles.features() }.onSuccess { f -> setState { copy(billingEnabled = f.billingEnabled, productIds = f.productIds) } }
        }
    }

    override fun onEvent(event: PlansEvent) {
        when (event) {
            is PlansEvent.Buy -> when {
                currentState.buying != null -> Unit
                !currentState.billingEnabled -> sendEffect(PlansEffect.ShowMessage(Strings.Plans.NOT_AVAILABLE))
                else -> {
                    setState { copy(buying = event.productId, error = null) }
                    sendEffect(PlansEffect.LaunchPurchase(event.productId))
                }
            }
            is PlansEvent.Purchased -> viewModelScope.launch {
                try {
                    val p = profiles.verifyPurchase(event.productId, event.purchaseToken)
                    setState { copy(profile = p, buying = null) }
                    sendEffect(PlansEffect.ShowMessage(Strings.Plans.WELCOME_PRO))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    setState { copy(buying = null, error = e.message ?: Strings.Errors.REQUEST_FAILED) }
                }
            }
            is PlansEvent.PurchaseFailed -> setState { copy(buying = null, error = event.message) }
        }
    }
}

// ================================================================ Confirm your email

data class VerifyEmailUiState(
    val email: String = "",
    val code: String = "",
    val error: String? = null,
    val isSending: Boolean = false,
    val isVerifying: Boolean = false,
    val sent: Boolean = false,
)

sealed interface VerifyEmailEvent {
    data class CodeChanged(val value: String) : VerifyEmailEvent
    data object Send : VerifyEmailEvent
    data object Verify : VerifyEmailEvent
}

sealed interface VerifyEmailEffect {
    data object Verified : VerifyEmailEffect
    data class ShowMessage(val message: String) : VerifyEmailEffect
}

class VerifyEmailViewModel(private val profiles: ProfileRepository) :
    MviViewModel<VerifyEmailUiState, VerifyEmailEvent, VerifyEmailEffect>(VerifyEmailUiState(email = profiles.profile.value?.user?.email.orEmpty())) {

    override fun onEvent(event: VerifyEmailEvent) {
        when (event) {
            is VerifyEmailEvent.CodeChanged -> setState { copy(code = event.value.filter { it.isDigit() }.take(6), error = null) }
            VerifyEmailEvent.Send -> {
                if (currentState.isSending) return
                setState { copy(isSending = true) }
                viewModelScope.launch {
                    try {
                        profiles.sendVerification()
                        setState { copy(isSending = false, sent = true) }
                        sendEffect(VerifyEmailEffect.ShowMessage(Strings.VerifyEmail.SENT))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        setState { copy(isSending = false, error = e.message ?: Strings.Errors.REQUEST_FAILED) }
                    }
                }
            }
            VerifyEmailEvent.Verify -> {
                if (currentState.code.length != 6) {
                    setState { copy(error = Strings.Account.ERROR_CODE) }
                    return
                }
                setState { copy(isVerifying = true) }
                viewModelScope.launch {
                    try {
                        profiles.verifyEmail(currentState.code)
                        setState { copy(isVerifying = false) }
                        sendEffect(VerifyEmailEffect.ShowMessage(Strings.VerifyEmail.DONE))
                        sendEffect(VerifyEmailEffect.Verified)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        setState { copy(isVerifying = false, error = e.message ?: Strings.Account.CODE_WRONG) }
                    }
                }
            }
        }
    }
}

// ================================================================ Export, captions & storage

/** Speech-to-text languages offered for captions ("auto" detects it). */
val CAPTION_LANGUAGES = listOf("auto" to Strings.EditingSettings.LANG_AUTO, "en" to "English", "hi" to "हिन्दी (Hindi)", "es" to "Español", "pt" to "Português", "fr" to "Français", "de" to "Deutsch")

data class EditingSettingsUiState(
    val settings: AccountSettings? = null,
    val profile: Profile? = null,
    val cacheBytes: Long = 0,
    val confirmClear: Boolean = false,
    /** Caption training data kept (only when this account collects it). */
    val training: com.clipforge.app.domain.model.TrainingStats? = null,
)

sealed interface EditingSettingsEvent {
    data class Quality(val value: VideoQuality) : EditingSettingsEvent
    data class Fps(val value: FrameRate) : EditingSettingsEvent
    data class Captions(val value: CaptionMode) : EditingSettingsEvent
    data class Language(val code: String) : EditingSettingsEvent
    data object ClearCacheClicked : EditingSettingsEvent
    data object ClearCacheConfirmed : EditingSettingsEvent
    data object ClearCacheDismissed : EditingSettingsEvent
    data object ShowTipsAgain : EditingSettingsEvent
}

sealed interface EditingSettingsEffect {
    data class ShowMessage(val message: String) : EditingSettingsEffect
}

class EditingSettingsViewModel(
    private val profiles: ProfileRepository,
    private val cacheBytes: () -> Long = { 0 },
    private val clearCache: () -> Unit = {},
) : MviViewModel<EditingSettingsUiState, EditingSettingsEvent, EditingSettingsEffect>(EditingSettingsUiState()) {

    init {
        viewModelScope.launch {
            profiles.profile.collect { p -> if (p != null) setState { copy(profile = p, settings = p.settings) } }
        }
        viewModelScope.launch {
            runCatching { profiles.refresh() }
            runCatching { profiles.trainingStats() }.getOrNull()?.let { t -> setState { copy(training = t) } }
        }
        setState { copy(cacheBytes = cacheBytes()) }
    }

    override fun onEvent(event: EditingSettingsEvent) {
        when (event) {
            is EditingSettingsEvent.Quality -> save {
                if (event.value == VideoQuality.UltraHD && currentState.profile?.plan != PlanTier.Pro) {
                    sendEffect(EditingSettingsEffect.ShowMessage(Strings.EditingSettings.FOUR_K_PRO))
                    it
                } else {
                    it.copy(defaultQuality = event.value)
                }
            }
            is EditingSettingsEvent.Fps -> save { it.copy(defaultFrameRate = event.value) }
            is EditingSettingsEvent.Captions -> save { it.copy(captionMode = event.value) }
            is EditingSettingsEvent.Language -> save { it.copy(captionLanguage = event.code) }
            EditingSettingsEvent.ClearCacheClicked -> setState { copy(confirmClear = true) }
            EditingSettingsEvent.ClearCacheDismissed -> setState { copy(confirmClear = false) }
            EditingSettingsEvent.ClearCacheConfirmed -> {
                clearCache()
                setState { copy(confirmClear = false, cacheBytes = cacheBytes()) }
                sendEffect(EditingSettingsEffect.ShowMessage(Strings.EditingSettings.CACHE_CLEARED))
            }
            EditingSettingsEvent.ShowTipsAgain -> save { it.copy(onboardingDone = false) }
        }
    }

    private fun save(change: (AccountSettings) -> AccountSettings) {
        viewModelScope.launch {
            try {
                profiles.updateSettings(change)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendEffect(EditingSettingsEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            }
        }
    }
}
