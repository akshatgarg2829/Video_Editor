package com.clipforge.app.ui.screens

import com.clipforge.app.platform.UserCancelledException

import com.clipforge.app.platform.rememberGoogleSignIn

import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipforge.app.domain.model.AuthProvider
import com.clipforge.app.presentation.auth.LoginEffect
import com.clipforge.app.presentation.auth.LoginEvent
import com.clipforge.app.presentation.auth.LoginUiState
import com.clipforge.app.presentation.auth.LoginViewModel
import com.clipforge.app.presentation.auth.SignUpEffect
import com.clipforge.app.presentation.auth.SignUpEvent
import com.clipforge.app.presentation.auth.SignUpUiState
import com.clipforge.app.presentation.auth.SignUpViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.components.CfTextField
import com.clipforge.app.ui.components.CollectEffects
import com.clipforge.app.ui.components.ErrorText
import com.clipforge.app.ui.components.FieldLabel
import com.clipforge.app.ui.components.LinkText
import com.clipforge.app.ui.components.LocalSnackbarHostState
import com.clipforge.app.ui.components.PrimaryButton
import com.clipforge.app.ui.components.ScreenColumn
import com.clipforge.app.ui.components.SecondaryButton
import com.clipforge.app.ui.theme.CfBrush
import com.clipforge.app.ui.theme.CfColors
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Onboarding (static, no ViewModel)

@Composable
fun OnboardingScreen(onGetStarted: () -> Unit, onHaveAccount: () -> Unit) {
    ScreenColumn(scrollable = false, spacing = 22.dp) {
        OnboardingHero()
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(Strings.Onboarding.HEADLINE, style = MaterialTheme.typography.displaySmall, color = CfColors.TextPrimary)
            Text(
                Strings.Onboarding.BODY,
                style = MaterialTheme.typography.bodyLarge,
                color = CfColors.TextSecondary,
            )
        }
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PrimaryButton(Strings.Onboarding.GET_STARTED, onGetStarted)
            Text(
                Strings.Onboarding.HAVE_ACCOUNT,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = CfColors.TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onHaveAccount)
                    .padding(vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun OnboardingHero() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(340.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.radialGradient(listOf(CfColors.Primary.copy(alpha = 0.45f), Color.Transparent))),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = 30.dp)
                .size(width = 190.dp, height = 236.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF2B1F6B), Color(0xFF6B1F45))))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(60.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
            }
        }
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(70 to CfColors.Primary, 40 to CfColors.Cyan, 90 to CfColors.Accent, 56 to CfColors.Lime).forEach { (w, c) ->
                Box(Modifier.width(w.dp).height(30.dp).clip(RoundedCornerShape(8.dp)).background(c))
            }
        }
        FeatureChip(Strings.Onboarding.CHIP_SILENCES, Icons.Rounded.ContentCut, CfColors.Cyan, Modifier.align(Alignment.TopStart).offset(4.dp, 60.dp))
        FeatureChip(Strings.Onboarding.CHIP_CAPTIONS, Icons.Rounded.ClosedCaption, CfColors.Lime, Modifier.align(Alignment.TopEnd).offset((-4).dp, 140.dp))
        FeatureChip(Strings.Onboarding.CHIP_SHORTS, Icons.Rounded.Smartphone, CfColors.AccentText, Modifier.align(Alignment.TopStart).offset(12.dp, 222.dp))
    }
}

@Composable
private fun FeatureChip(text: String, icon: ImageVector, color: Color, modifier: Modifier) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(CfColors.Elevated)
            .border(1.dp, color.copy(alpha = 0.6f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = CfColors.TextPrimary)
    }
}

// ---------------------------------------------------------------- Login

@Composable
fun LoginRoute(viewModel: LoginViewModel, onLoggedIn: () -> Unit, onSignUp: () -> Unit, onForgotPassword: (String) -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val google = rememberGoogleSignIn()
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            LoginEffect.NavigateToDashboard -> onLoggedIn()
            LoginEffect.NavigateToSignUp -> onSignUp()
            is LoginEffect.NavigateToForgotPassword -> onForgotPassword(effect.email)
            is LoginEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
            is LoginEffect.LaunchGoogle -> launch {
                if (google == null) {
                    viewModel.onEvent(LoginEvent.GoogleFailed(Strings.Errors.providerNotAvailable(Strings.AuthProviders.GOOGLE)))
                } else {
                    try {
                        viewModel.onEvent(LoginEvent.GoogleToken(google.idToken(effect.serverClientId)))
                    } catch (e: UserCancelledException) {
                        viewModel.onEvent(LoginEvent.GoogleFailed(null))
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        viewModel.onEvent(LoginEvent.GoogleFailed(e.message ?: Strings.Errors.SIGN_IN_FAILED))
                    }
                }
            }
        }
    }
    LoginScreen(state, viewModel::onEvent)
}

@Composable
fun LoginScreen(state: LoginUiState, onEvent: (LoginEvent) -> Unit) {
    val focus = LocalFocusManager.current
    val passwordField = remember { FocusRequester() }
    val submit = {
        focus.clearFocus()
        onEvent(LoginEvent.Submit)
    }
    ScreenColumn(spacing = 18.dp) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(CfBrush.BrandDiagonal),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(Strings.Login.TITLE, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp), color = CfColors.TextPrimary)
            Text(Strings.Login.SUBTITLE, style = MaterialTheme.typography.bodyLarge, color = CfColors.TextSecondary)
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.Login.EMAIL)
            CfTextField(
                value = state.email,
                onValueChange = { onEvent(LoginEvent.EmailChanged(it)) },
                placeholder = Strings.Login.EMAIL_PLACEHOLDER,
                leadingIcon = Icons.Rounded.Email,
                keyboardType = KeyboardType.Email,
                error = state.emailError,
                enabled = !state.isBusy,
                // Keyboard "Next" jumps to the password.
                imeAction = ImeAction.Next,
                onImeAction = { passwordField.requestFocus() },
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.Login.PASSWORD)
            CfTextField(
                value = state.password,
                onValueChange = { onEvent(LoginEvent.PasswordChanged(it)) },
                placeholder = Strings.Login.PASSWORD_PLACEHOLDER,
                leadingIcon = Icons.Rounded.Lock,
                modifier = Modifier.focusRequester(passwordField),
                keyboardType = KeyboardType.Password,
                error = state.passwordError,
                enabled = !state.isBusy,
                // Keyboard "Done" logs in.
                imeAction = ImeAction.Done,
                onImeAction = submit,
                visualTransformation = if (state.passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailing = {
                    IconButton(onClick = { onEvent(LoginEvent.TogglePasswordVisibility) }) {
                        Icon(
                            if (state.passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (state.passwordVisible) Strings.Login.HIDE_PASSWORD else Strings.Login.SHOW_PASSWORD,
                            tint = CfColors.TextSecondary,
                        )
                    }
                },
            )
            LinkText(Strings.Login.FORGOT_PASSWORD, { onEvent(LoginEvent.ForgotPassword) }, Modifier.align(Alignment.End))
        }

        ErrorText(state.formError)
        PrimaryButton(Strings.Login.LOG_IN, submit, loading = state.isLoading, enabled = !state.isBusy || state.isLoading)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(1.dp).background(CfColors.Border))
            Text(
                Strings.Login.OR_CONTINUE_WITH,
                style = MaterialTheme.typography.bodySmall,
                color = CfColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Box(Modifier.weight(1f).height(1.dp).background(CfColors.Border))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AuthProvider.entries.forEach { provider ->
                SecondaryButton(
                    provider.label,
                    { onEvent(LoginEvent.ContinueWith(provider)) },
                    Modifier.weight(1f),
                    loading = state.loadingProvider == provider,
                    enabled = !state.isBusy,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(Strings.Login.NO_ACCOUNT, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
            LinkText(Strings.Login.SIGN_UP, { onEvent(LoginEvent.SignUp) }, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// ---------------------------------------------------------------- Sign-up

@Composable
fun SignUpRoute(viewModel: SignUpViewModel, onSignedUp: () -> Unit, onLogIn: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            SignUpEffect.NavigateToDashboard -> onSignedUp()
            SignUpEffect.NavigateToLogin -> onLogIn()
        }
    }
    SignUpScreen(state, viewModel::onEvent)
}

@Composable
fun SignUpScreen(state: SignUpUiState, onEvent: (SignUpEvent) -> Unit) {
    val focus = LocalFocusManager.current
    val emailField = remember { FocusRequester() }
    val passwordField = remember { FocusRequester() }
    val submit = {
        focus.clearFocus()
        onEvent(SignUpEvent.Submit)
    }
    ScreenColumn(spacing = 18.dp) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(CfBrush.BrandDiagonal),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(Strings.SignUp.TITLE, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp), color = CfColors.TextPrimary)
            Text(Strings.SignUp.SUBTITLE, style = MaterialTheme.typography.bodyLarge, color = CfColors.TextSecondary)
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.SignUp.NAME)
            CfTextField(
                value = state.name,
                onValueChange = { onEvent(SignUpEvent.NameChanged(it)) },
                placeholder = Strings.SignUp.NAME_PLACEHOLDER,
                leadingIcon = Icons.Rounded.Person,
                capitalization = KeyboardCapitalization.Words,
                error = state.nameError,
                enabled = !state.isLoading,
                imeAction = ImeAction.Next,
                onImeAction = { emailField.requestFocus() },
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.Login.EMAIL)
            CfTextField(
                value = state.email,
                onValueChange = { onEvent(SignUpEvent.EmailChanged(it)) },
                placeholder = Strings.Login.EMAIL_PLACEHOLDER,
                leadingIcon = Icons.Rounded.Email,
                modifier = Modifier.focusRequester(emailField),
                keyboardType = KeyboardType.Email,
                error = state.emailError,
                enabled = !state.isLoading,
                imeAction = ImeAction.Next,
                onImeAction = { passwordField.requestFocus() },
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.Login.PASSWORD)
            CfTextField(
                value = state.password,
                onValueChange = { onEvent(SignUpEvent.PasswordChanged(it)) },
                placeholder = Strings.Login.PASSWORD_PLACEHOLDER,
                leadingIcon = Icons.Rounded.Lock,
                modifier = Modifier.focusRequester(passwordField),
                keyboardType = KeyboardType.Password,
                error = state.passwordError,
                enabled = !state.isLoading,
                // Keyboard "Done" creates the account.
                imeAction = ImeAction.Done,
                onImeAction = submit,
                visualTransformation = if (state.passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailing = {
                    IconButton(onClick = { onEvent(SignUpEvent.TogglePasswordVisibility) }) {
                        Icon(
                            if (state.passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (state.passwordVisible) Strings.Login.HIDE_PASSWORD else Strings.Login.SHOW_PASSWORD,
                            tint = CfColors.TextSecondary,
                        )
                    }
                },
            )
        }

        ErrorText(state.formError)
        PrimaryButton(Strings.SignUp.CREATE_ACCOUNT, submit, loading = state.isLoading)
        Text(
            Strings.SignUp.TERMS,
            style = MaterialTheme.typography.bodySmall,
            color = CfColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(Strings.SignUp.HAVE_ACCOUNT, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
            LinkText(Strings.SignUp.LOG_IN, { onEvent(SignUpEvent.LogIn) }, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
