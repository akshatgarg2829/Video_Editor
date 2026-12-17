package com.clipforge.app.presentation.auth

import com.clipforge.app.domain.model.AuthProvider

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    val emailError: String? = null,
    val passwordError: String? = null,
    /** Error from the server, shown above the button. */
    val formError: String? = null,
    val isLoading: Boolean = false,
    /** Which social button is busy, if any. */
    val loadingProvider: AuthProvider? = null,
) {
    val isBusy: Boolean get() = isLoading || loadingProvider != null
}

sealed interface LoginEvent {
    data class EmailChanged(val value: String) : LoginEvent
    data class PasswordChanged(val value: String) : LoginEvent
    data object TogglePasswordVisibility : LoginEvent
    data object Submit : LoginEvent
    data class ContinueWith(val provider: AuthProvider) : LoginEvent
    data object ForgotPassword : LoginEvent
    data object SignUp : LoginEvent
    /** Google's sign-in sheet gave an ID token. */
    data class GoogleToken(val idToken: String) : LoginEvent
    /** Google's sheet failed ([message]) or was closed (null). */
    data class GoogleFailed(val message: String?) : LoginEvent
}

sealed interface LoginEffect {
    data object NavigateToDashboard : LoginEffect
    data object NavigateToSignUp : LoginEffect
    /** "Forgot password?", with the email typed so far. */
    data class NavigateToForgotPassword(val email: String) : LoginEffect
    data class ShowMessage(val message: String) : LoginEffect
    /** Show Google's sign-in sheet for this server's OAuth client. */
    data class LaunchGoogle(val serverClientId: String) : LoginEffect
}
