package com.clipforge.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.theme.CfColors

/** "Log out?" confirmation, shared by the Profile screen and the home drawer. */
@Composable
fun LogoutConfirmDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CfColors.Elevated,
        titleContentColor = CfColors.TextPrimary,
        textContentColor = CfColors.TextSecondary,
        title = { Text(Strings.Profile.LOG_OUT_TITLE) },
        text = { Text(Strings.Profile.LOG_OUT_BODY) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(Strings.Profile.LOG_OUT, color = CfColors.Error, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(Strings.Common.CANCEL, color = CfColors.TextPrimary) }
        },
    )
}

/**
 * A yes/no question, e.g. "Delete this project?". [destructive] makes the confirm button red.
 * [content] goes under the text (e.g. a password field); [confirmEnabled] can wait for it.
 */
@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = true,
    confirmEnabled: Boolean = true,
    content: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CfColors.Elevated,
        titleContentColor = CfColors.TextPrimary,
        textContentColor = CfColors.TextSecondary,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(body)
                content?.invoke()
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = confirmEnabled) {
                Text(confirmLabel, color = if (destructive) CfColors.Error else CfColors.PrimaryText, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(Strings.Common.CANCEL, color = CfColors.TextPrimary) }
        },
    )
}
