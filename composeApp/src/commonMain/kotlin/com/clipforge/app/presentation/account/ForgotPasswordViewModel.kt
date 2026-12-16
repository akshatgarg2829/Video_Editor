package com.clipforge.app.presentation.account

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.repository.AccountRepository
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.launch

data class ForgotPasswordUiState(
    val email: String = "",
    /** After the code was sent: the form asks for the code and a new password. */
    val codeSent: Boolean = false,
    val code: String = "",
    val newPassword: String = "",
    val error: String? = null,
    val isBusy: Boolean = false,
)

sealed interface ForgotPasswordEvent {
    data class EmailChanged(val value: String) : ForgotPasswordEvent
    data object SendCode : ForgotPasswordEvent
    data class CodeChanged(val value: String) : ForgotPasswordEvent
    data class NewPasswordChanged(val value: String) : ForgotPasswordEvent
    data object Reset : ForgotPasswordEvent
    data object Resend : ForgotPasswordEvent
}

sealed interface ForgotPasswordEffect {
    data class ShowMessage(val message: String) : ForgotPasswordEffect
    /** The password was changed: back to Login. */
    data object Done : ForgotPasswordEffect
}

/** "Forgot password?": email → 6-digit code → new password. */
class ForgotPasswordViewModel(
    private val account: AccountRepository,
    email: String = "",
) : MviViewModel<ForgotPasswordUiState, ForgotPasswordEvent, ForgotPasswordEffect>(ForgotPasswordUiState(email = email)) {

    override fun onEvent(event: ForgotPasswordEvent) {
        when (event) {
            is ForgotPasswordEvent.EmailChanged -> setState { copy(email = event.value, error = null) }
            is ForgotPasswordEvent.CodeChanged -> setState { copy(code = event.value.filter { it.isDigit() }.take(6), error = null) }
            is ForgotPasswordEvent.NewPasswordChanged -> setState { copy(newPassword = event.value, error = null) }
            ForgotPasswordEvent.SendCode, ForgotPasswordEvent.Resend -> sendCode()
            ForgotPasswordEvent.Reset -> reset()
        }
    }

    private fun sendCode() {
        val email = currentState.email.trim()
        val error = when {
            email.isEmpty() -> Strings.Login.ERROR_EMAIL_BLANK
            !EMAIL.matches(email) -> Strings.Login.ERROR_EMAIL_INVALID
            else -> null
        }
        if (error != null) return setState { copy(error = error) }
        if (currentState.isBusy) return
        setState { copy(isBusy = true) }
        viewModelScope.launch {
            account.requestPasswordReset(email).fold(
                onSuccess = {
                    setState { copy(isBusy = false, codeSent = true) }
                    sendEffect(ForgotPasswordEffect.ShowMessage(Strings.Account.CODE_SENT))
                },
                onFailure = { setState { copy(isBusy = false, error = it.message ?: Strings.Errors.REQUEST_FAILED) } },
            )
        }
    }

    private fun reset() {
        val s = currentState
        val error = when {
            s.code.length != 6 -> Strings.Account.ERROR_CODE
            s.newPassword.length < AccountViewModel.MIN_PASSWORD -> Strings.Login.errorPasswordTooShort(AccountViewModel.MIN_PASSWORD)
            else -> null
        }
        if (error != null) return setState { copy(error = error) }
        if (s.isBusy) return
        setState { copy(isBusy = true) }
        viewModelScope.launch {
            account.resetPassword(s.email.trim(), s.code, s.newPassword).fold(
                onSuccess = {
                    setState { copy(isBusy = false) }
                    sendEffect(ForgotPasswordEffect.ShowMessage(Strings.Account.RESET_DONE))
                    sendEffect(ForgotPasswordEffect.Done)
                },
                onFailure = { setState { copy(isBusy = false, error = it.message ?: Strings.Errors.REQUEST_FAILED) } },
            )
        }
    }

    private companion object {
        val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
