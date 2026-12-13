package com.clipforge.app.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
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
