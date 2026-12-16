package com.clipforge.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipforge.app.domain.model.AppNotification
import com.clipforge.app.domain.model.NotificationKind
import com.clipforge.app.presentation.account.AccountEffect
import com.clipforge.app.presentation.account.AccountEvent
import com.clipforge.app.presentation.account.AccountUiState
import com.clipforge.app.presentation.account.AccountViewModel
import com.clipforge.app.presentation.account.ForgotPasswordEffect
import com.clipforge.app.presentation.account.ForgotPasswordEvent
import com.clipforge.app.presentation.account.ForgotPasswordUiState
import com.clipforge.app.presentation.account.ForgotPasswordViewModel
import com.clipforge.app.presentation.notifications.NotificationsEffect
import com.clipforge.app.presentation.notifications.NotificationsEvent
import com.clipforge.app.presentation.notifications.NotificationsUiState
import com.clipforge.app.presentation.notifications.NotificationsViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.components.CfTextField
import com.clipforge.app.ui.components.CollectEffects
import com.clipforge.app.ui.components.ConfirmDialog
import com.clipforge.app.ui.components.ErrorText
import com.clipforge.app.ui.components.FieldLabel
import com.clipforge.app.ui.components.GroupedCard
import com.clipforge.app.ui.components.IconTile
import com.clipforge.app.ui.components.LinkText
import com.clipforge.app.ui.components.LocalSnackbarHostState
import com.clipforge.app.ui.components.PrimaryButton
import com.clipforge.app.ui.components.RowDivider
import com.clipforge.app.ui.components.ScreenColumn
import com.clipforge.app.ui.components.ScreenHeader
import com.clipforge.app.ui.components.SecondaryButton
import com.clipforge.app.ui.components.SkeletonListRows
import com.clipforge.app.ui.components.pressable
import com.clipforge.app.ui.theme.CfColors
import kotlinx.coroutines.launch

// =====================================================================================
// Notifications
// =====================================================================================

@Composable
fun NotificationsRoute(viewModel: NotificationsViewModel, onBack: () -> Unit, onOpenProject: (String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is NotificationsEffect.OpenProject -> onOpenProject(effect.projectId)
        }
    }
    NotificationsScreen(state, viewModel::onEvent, onBack)
}

@Composable
fun NotificationsScreen(state: NotificationsUiState, onEvent: (NotificationsEvent) -> Unit, onBack: () -> Unit) {
    ScreenColumn(spacing = 14.dp) {
        ScreenHeader(Strings.Notifications.TITLE, onBack) {
            if (state.unread > 0) LinkText(Strings.Notifications.MARK_ALL_READ, { onEvent(NotificationsEvent.MarkAllRead) })
            else Spacer(Modifier.size(44.dp))
        }
        when {
            state.isLoading -> SkeletonListRows(4)
            state.error != null -> {
                Text(state.error, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
                SecondaryButton(Strings.Common.TRY_AGAIN, { onEvent(NotificationsEvent.Retry) }, Modifier.fillMaxWidth())
            }
            state.items.isEmpty() -> EmptyNote(Icons.Rounded.Notifications, Strings.Notifications.EMPTY)
            else -> state.items.forEach { n -> NotificationRow(n) { onEvent(NotificationsEvent.Opened(n)) } }
        }
    }
}

@Composable
private fun NotificationRow(n: AppNotification, onClick: () -> Unit) {
    val (icon, color) = when (n.kind) {
        NotificationKind.EditReady -> Icons.Rounded.CheckCircle to CfColors.Success
        NotificationKind.EditFailed -> Icons.Rounded.ErrorOutline to CfColors.Error
        NotificationKind.ExportReady -> Icons.Rounded.SaveAlt to CfColors.Cyan
        NotificationKind.Welcome -> Icons.Rounded.Notifications to CfColors.PrimaryText
    }
    Row(
        Modifier.fillMaxWidth()
            .pressable(RoundedCornerShape(16.dp), enabled = n.projectId != null, onClick = onClick)
            .background(if (n.read) CfColors.Surface else CfColors.Primary.copy(alpha = 0.10f))
            .border(1.dp, if (n.read) CfColors.Border else CfColors.Primary.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        IconTile(icon, color, size = 36.dp, iconSize = 18.dp, corner = 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(n.title, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = CfColors.TextPrimary)
            Text(n.body, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
            Text(n.timeLabel, style = MaterialTheme.typography.labelSmall, color = CfColors.TextTertiary)
        }
        if (!n.read) Box(Modifier.padding(top = 4.dp).size(8.dp).clip(CircleShape).background(CfColors.Accent))
    }
}

@Composable
private fun EmptyNote(icon: ImageVector, text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IconTile(icon, CfColors.PrimaryText, size = 56.dp, iconSize = 28.dp, corner = 16.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
    }
}

// =====================================================================================
// Account: name, password, delete
// =====================================================================================

@Composable
fun AccountRoute(viewModel: AccountViewModel, onBack: () -> Unit, onAccountDeleted: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is AccountEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
            AccountEffect.AccountDeleted -> onAccountDeleted()
        }
    }
    if (state.confirmDelete) {
        ConfirmDialog(
            title = Strings.Account.DELETE_CONFIRM_TITLE,
            body = Strings.Account.DELETE_CONFIRM_BODY,
            confirmLabel = Strings.Account.DELETE_CONFIRM,
            confirmEnabled = state.deletePassword.isNotEmpty() && !state.isDeleting,
            onConfirm = { viewModel.onEvent(AccountEvent.DeleteConfirmed) },
            onDismiss = { viewModel.onEvent(AccountEvent.DeleteDismissed) },
        ) {
            CfTextField(
                value = state.deletePassword,
                onValueChange = { viewModel.onEvent(AccountEvent.DeletePasswordChanged(it)) },
                placeholder = Strings.Login.PASSWORD,
                leadingIcon = Icons.Rounded.Lock,
                keyboardType = KeyboardType.Password,
                visualTransformation = PasswordVisualTransformation(),
                error = state.deleteError,
            )
        }
    }
    AccountScreen(state, viewModel::onEvent, onBack)
}

@Composable
fun AccountScreen(state: AccountUiState, onEvent: (AccountEvent) -> Unit, onBack: () -> Unit) {
    ScreenColumn(spacing = 16.dp) {
        ScreenHeader(Strings.Account.TITLE, onBack)

        FieldLabel(Strings.Account.NAME)
        CfTextField(
            value = state.name,
            onValueChange = { onEvent(AccountEvent.NameChanged(it)) },
            leadingIcon = Icons.Rounded.Person,
            capitalization = KeyboardCapitalization.Words,
            error = state.nameError,
            imeAction = ImeAction.Done,
            onImeAction = { onEvent(AccountEvent.SaveName) },
        )
        FieldLabel(Strings.Account.EMAIL)
        CfTextField(value = state.email, onValueChange = {}, leadingIcon = Icons.Rounded.Email, enabled = false)
        PrimaryButton(Strings.Account.SAVE, { onEvent(AccountEvent.SaveName) }, loading = state.isSavingName)

        SectionTitle(Strings.Account.PASSWORD_SECTION)
        CfTextField(
            value = state.currentPassword,
            onValueChange = { onEvent(AccountEvent.CurrentPasswordChanged(it)) },
            placeholder = Strings.Account.CURRENT_PASSWORD,
            leadingIcon = Icons.Rounded.Lock,
            keyboardType = KeyboardType.Password,
            visualTransformation = PasswordVisualTransformation(),
            imeAction = ImeAction.Next,
        )
        CfTextField(
            value = state.newPassword,
            onValueChange = { onEvent(AccountEvent.NewPasswordChanged(it)) },
            placeholder = Strings.Account.NEW_PASSWORD,
            leadingIcon = Icons.Rounded.Password,
            keyboardType = KeyboardType.Password,
            visualTransformation = PasswordVisualTransformation(),
            error = state.passwordError,
            supportingText = Strings.Login.PASSWORD_PLACEHOLDER,
            imeAction = ImeAction.Done,
            onImeAction = { onEvent(AccountEvent.ChangePassword) },
        )
        SecondaryButton(
            Strings.Account.CHANGE_PASSWORD,
            { onEvent(AccountEvent.ChangePassword) },
            Modifier.fillMaxWidth(),
            loading = state.isChangingPassword,
            enabled = state.canChangePassword,
        )

        SectionTitle(Strings.Account.DANGER_SECTION)
        Text(Strings.Account.DELETE_EXPLAIN, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
        Text(
            Strings.Account.DELETE_ACCOUNT,
            color = CfColors.Error,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.fillMaxWidth()
                .pressable(RoundedCornerShape(14.dp)) { onEvent(AccountEvent.DeleteClicked) }
                .border(1.dp, CfColors.Error.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                .padding(14.dp),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = CfColors.TextTertiary,
        modifier = Modifier.padding(top = 12.dp),
    )
}

// =====================================================================================
// Forgot password
// =====================================================================================

@Composable
fun ForgotPasswordRoute(viewModel: ForgotPasswordViewModel, onBack: () -> Unit, onDone: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is ForgotPasswordEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
            ForgotPasswordEffect.Done -> onDone()
        }
    }
    ForgotPasswordScreen(state, viewModel::onEvent, onBack)
}

@Composable
fun ForgotPasswordScreen(state: ForgotPasswordUiState, onEvent: (ForgotPasswordEvent) -> Unit, onBack: () -> Unit) {
    ScreenColumn(spacing = 16.dp) {
        ScreenHeader(Strings.Account.FORGOT_TITLE, onBack)
        Text(
            if (state.codeSent) Strings.Account.CODE_SENT else Strings.Account.FORGOT_SUBTITLE,
            style = MaterialTheme.typography.bodyMedium,
            color = CfColors.TextSecondary,
        )
        CfTextField(
            value = state.email,
            onValueChange = { onEvent(ForgotPasswordEvent.EmailChanged(it)) },
            placeholder = Strings.Login.EMAIL_PLACEHOLDER,
            leadingIcon = Icons.Rounded.Email,
            keyboardType = KeyboardType.Email,
            enabled = !state.codeSent && !state.isBusy,
            imeAction = ImeAction.Done,
            onImeAction = { onEvent(ForgotPasswordEvent.SendCode) },
        )
        AnimatedVisibility(state.codeSent) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CfTextField(
                    value = state.code,
                    onValueChange = { onEvent(ForgotPasswordEvent.CodeChanged(it)) },
                    placeholder = Strings.Account.CODE,
                    leadingIcon = Icons.Rounded.Password,
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                )
                CfTextField(
                    value = state.newPassword,
                    onValueChange = { onEvent(ForgotPasswordEvent.NewPasswordChanged(it)) },
                    placeholder = Strings.Account.NEW_PASSWORD,
                    leadingIcon = Icons.Rounded.Lock,
                    keyboardType = KeyboardType.Password,
                    visualTransformation = PasswordVisualTransformation(),
                    supportingText = Strings.Login.PASSWORD_PLACEHOLDER,
                    imeAction = ImeAction.Done,
                    onImeAction = { onEvent(ForgotPasswordEvent.Reset) },
                )
            }
        }
        ErrorText(state.error, Modifier.fillMaxWidth())
        if (state.codeSent) {
            PrimaryButton(Strings.Account.RESET, { onEvent(ForgotPasswordEvent.Reset) }, loading = state.isBusy)
            LinkText(Strings.Account.RESEND, { onEvent(ForgotPasswordEvent.Resend) }, Modifier.align(Alignment.CenterHorizontally))
        } else {
            PrimaryButton(Strings.Account.SEND_CODE, { onEvent(ForgotPasswordEvent.SendCode) }, loading = state.isBusy)
        }
    }
}

// =====================================================================================
// Help & FAQ, privacy policy, terms
// =====================================================================================

@Composable
fun HelpScreen(onBack: () -> Unit) {
    ScreenColumn(spacing = 12.dp) {
        ScreenHeader(Strings.Help.TITLE, onBack)
        GroupedCard {
            Strings.Help.FAQ.forEachIndexed { i, (question, answer) ->
                if (i > 0) RowDivider()
                FaqRow(question, answer)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = null, tint = CfColors.TextSecondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(Strings.Help.CONTACT, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
        }
    }
}

@Composable
private fun FaqRow(question: String, answer: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().pressable(onClick = { open = !open }).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(question, style = MaterialTheme.typography.titleSmall, color = CfColors.TextPrimary, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = CfColors.TextSecondary)
        }
        AnimatedVisibility(open) {
            Text(answer, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
        }
    }
}

@Composable
fun LegalScreen(privacy: Boolean, onBack: () -> Unit) {
    ScreenColumn(spacing = 16.dp) {
        ScreenHeader(if (privacy) Strings.Legal.PRIVACY_TITLE else Strings.Legal.TERMS_TITLE, onBack)
        Text(
            if (privacy) Strings.Legal.PRIVACY else Strings.Legal.TERMS,
            style = MaterialTheme.typography.bodyMedium,
            color = CfColors.TextPrimary,
        )
    }
}
