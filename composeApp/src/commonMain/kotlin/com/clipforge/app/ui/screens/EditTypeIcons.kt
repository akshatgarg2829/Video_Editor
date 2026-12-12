package com.clipforge.app.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.ui.graphics.vector.ImageVector
import com.clipforge.app.data.EditType

fun EditType.icon(): ImageVector = when (this) {
    EditType.YouTube -> Icons.Rounded.SmartDisplay
    EditType.Shorts -> Icons.Rounded.Smartphone
    EditType.Gaming -> Icons.Rounded.SportsEsports
    EditType.Podcast -> Icons.Rounded.Mic
}
