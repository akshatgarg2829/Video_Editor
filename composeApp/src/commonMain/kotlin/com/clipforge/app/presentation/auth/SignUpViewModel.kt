package com.clipforge.app.presentation.auth

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.usecase.SignUpResult
import com.clipforge.app.domain.usecase.SignUpUseCase
import com.clipforge.app.presentation.common.MviViewModel
import kotlinx.coroutines.launch

class SignUpViewModel(
    private val signUp: SignUpUseCase,
) : MviViewModel<SignUpUiState, SignUpEvent, SignUpEffect>(SignUpUiState()) {

    override fun onEvent(event: SignUpEvent) {
        when (event) {
            // Typing in a field clears its error and the form error.
            is SignUpEvent.NameChanged -> setState { copy(name = event.value, nameError = null, formError = null) }
            is SignUpEvent.EmailChanged -> setState { copy(email = event.value, emailError = null, formError = null) }
            is SignUpEvent.PasswordChanged -> setState { copy(password = event.value, passwordError = null, formError = null) }
            SignUpEvent.TogglePasswordVisibility -> setState { copy(passwordVisible = !passwordVisible) }
            SignUpEvent.Submit -> submit()
            SignUpEvent.LogIn -> if (!currentState.isLoading) sendEffect(SignUpEffect.NavigateToLogin)
        }
    }

    private fun submit() {
        if (currentState.isLoading) return
        val (name, email, password) = Triple(currentState.name, currentState.email, currentState.password)
        setState { copy(isLoading = true, formError = null) }
        viewModelScope.launch {
            when (val result = signUp(name, email, password)) {
                is SignUpResult.Success -> {
                    setState { copy(isLoading = false) }
                    sendEffect(SignUpEffect.NavigateToDashboard)
                }
                is SignUpResult.Invalid -> setState {
                    copy(
                        isLoading = false,
                        nameError = result.errors.name?.message(),
                        emailError = result.errors.email?.message(),
                        passwordError = result.errors.password?.message(),
                    )
                }
                is SignUpResult.Failure -> setState { copy(isLoading = false, formError = result.message) }
            }
        }
    }
}
