package com.clipforge.app.presentation.auth

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.domain.usecase.CredentialError
import com.clipforge.app.domain.usecase.LoginResult
import com.clipforge.app.domain.usecase.LoginUseCase
import com.clipforge.app.domain.usecase.ValidateCredentialsUseCase
import com.clipforge.app.presentation.common.MviViewModel
import kotlinx.coroutines.launch

class LoginViewModel(
    private val login: LoginUseCase,
    private val auth: AuthRepository,
) : MviViewModel<LoginUiState, LoginEvent, LoginEffect>(LoginUiState()) {

    override fun onEvent(event: LoginEvent) {
        when (event) {
            is LoginEvent.EmailChanged -> setState { copy(email = event.value, emailError = null, formError = null) }
            is LoginEvent.PasswordChanged -> setState { copy(password = event.value, passwordError = null, formError = null) }
            LoginEvent.TogglePasswordVisibility -> setState { copy(passwordVisible = !passwordVisible) }
            LoginEvent.Submit -> submit()
            is LoginEvent.ContinueWith -> continueWith(event)
            LoginEvent.ForgotPassword -> sendEffect(LoginEffect.ShowMessage("Password reset arrives with the backend."))
            LoginEvent.SignUp -> sendEffect(LoginEffect.ShowMessage("Sign-up arrives with the backend. Any email and an 8+ character password works for now."))
        }
    }

    private fun submit() {
        if (currentState.isBusy) return
        val email = currentState.email
        val password = currentState.password
        setState { copy(isLoading = true, formError = null) }
        viewModelScope.launch {
            when (val result = login(email, password)) {
                is LoginResult.Success -> {
                    setState { copy(isLoading = false) }
                    sendEffect(LoginEffect.NavigateToDashboard)
                }
                is LoginResult.Invalid -> setState {
                    copy(
                        isLoading = false,
                        emailError = result.errors.email?.message(),
                        passwordError = result.errors.password?.message(),
                    )
                }
                is LoginResult.Failure -> setState { copy(isLoading = false, formError = result.message) }
            }
        }
    }

    private fun continueWith(event: LoginEvent.ContinueWith) {
        if (currentState.isBusy) return
        setState { copy(loadingProvider = event.provider, formError = null) }
        viewModelScope.launch {
            auth.loginWith(event.provider)
                .onSuccess {
                    setState { copy(loadingProvider = null) }
                    sendEffect(LoginEffect.NavigateToDashboard)
                }
                .onFailure { setState { copy(loadingProvider = null, formError = it.message ?: "Couldn't sign in.") } }
        }
    }
}

internal fun CredentialError.message(): String = when (this) {
    CredentialError.EmailBlank -> "Enter your email"
    CredentialError.EmailInvalid -> "Enter a valid email, like you@example.com"
    CredentialError.PasswordBlank -> "Enter your password"
    CredentialError.PasswordTooShort -> "Password must be at least ${ValidateCredentialsUseCase.MIN_PASSWORD_LENGTH} characters"
}
