package com.clipforge.app.presentation.auth

/** Everything the Sign-up screen shows. */
data class SignUpUiState(
    val name: String = "",
    val email: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    val nameError: String? = null,
    val emailError: String? = null,
    val passwordError: String? = null,
    /** Error from the server (e.g. email already used), shown above the button. */
    val formError: String? = null,
    val isLoading: Boolean = false,
)

/** What the user can do on the Sign-up screen. */
sealed interface SignUpEvent {
    data class NameChanged(val value: String) : SignUpEvent
    data class EmailChanged(val value: String) : SignUpEvent
    data class PasswordChanged(val value: String) : SignUpEvent
    data object TogglePasswordVisibility : SignUpEvent
    data object Submit : SignUpEvent
    data object LogIn : SignUpEvent
}

/** One-time actions for the screen to carry out. */
sealed interface SignUpEffect {
    data object NavigateToDashboard : SignUpEffect
    data object NavigateToLogin : SignUpEffect
}
