package com.clipforge.app.presentation.auth

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.domain.usecase.CredentialError
import com.clipforge.app.domain.usecase.LoginResult
import com.clipforge.app.domain.usecase.LoginUseCase
import com.clipforge.app.domain.usecase.ValidateCredentialsUseCase
import com.clipforge.app.domain.usecase.ValidateSignUpUseCase
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.launch

class LoginViewModel(
    private val login: LoginUseCase,
    private val auth: AuthRepository,
    /** Tells whether this server has Google sign-in (and its client id); null (tests) keeps the old behaviour. */
    private val profiles: com.clipforge.app.domain.repository.ProfileRepository? = null,
) : MviViewModel<LoginUiState, LoginEvent, LoginEffect>(LoginUiState()) {

    override fun onEvent(event: LoginEvent) {
        when (event) {
            is LoginEvent.EmailChanged -> setState { copy(email = event.value, emailError = null, formError = null) }
            is LoginEvent.PasswordChanged -> setState { copy(password = event.value, passwordError = null, formError = null) }
            LoginEvent.TogglePasswordVisibility -> setState { copy(passwordVisible = !passwordVisible) }
            LoginEvent.Submit -> submit()
            is LoginEvent.ContinueWith -> continueWith(event)
            LoginEvent.ForgotPassword -> sendEffect(LoginEffect.NavigateToForgotPassword(currentState.email.trim()))
            LoginEvent.SignUp -> sendEffect(LoginEffect.NavigateToSignUp)
            is LoginEvent.GoogleToken -> viewModelScope.launch {
                auth.loginWithGoogle(event.idToken)
                    .onSuccess {
                        setState { copy(loadingProvider = null) }
                        sendEffect(LoginEffect.NavigateToDashboard)
                    }
                    .onFailure { setState { copy(loadingProvider = null, formError = it.message ?: Strings.Errors.SIGN_IN_FAILED) } }
            }
            is LoginEvent.GoogleFailed -> setState { copy(loadingProvider = null, formError = event.message) }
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
        val repo = profiles
        if (event.provider == com.clipforge.app.domain.model.AuthProvider.Google && repo != null) {
            viewModelScope.launch {
                val clientId = runCatching { repo.features().googleClientId }.getOrNull()
                if (clientId == null) {
                    setState { copy(loadingProvider = null, formError = Strings.Errors.GOOGLE_NOT_SET_UP) }
                } else {
                    sendEffect(LoginEffect.LaunchGoogle(clientId))
                }
            }
            return
        }
        viewModelScope.launch {
            auth.loginWith(event.provider)
                .onSuccess {
                    setState { copy(loadingProvider = null) }
                    sendEffect(LoginEffect.NavigateToDashboard)
                }
                .onFailure { setState { copy(loadingProvider = null, formError = it.message ?: Strings.Errors.SIGN_IN_FAILED) } }
        }
    }
}

internal fun CredentialError.message(): String = when (this) {
    CredentialError.NameBlank -> Strings.SignUp.ERROR_NAME_BLANK
    CredentialError.NameTooLong -> Strings.SignUp.errorNameTooLong(ValidateSignUpUseCase.MAX_NAME_LENGTH)
    CredentialError.EmailBlank -> Strings.Login.ERROR_EMAIL_BLANK
    CredentialError.EmailInvalid -> Strings.Login.ERROR_EMAIL_INVALID
    CredentialError.PasswordBlank -> Strings.Login.ERROR_PASSWORD_BLANK
    CredentialError.PasswordTooShort -> Strings.Login.errorPasswordTooShort(ValidateCredentialsUseCase.MIN_PASSWORD_LENGTH)
}
