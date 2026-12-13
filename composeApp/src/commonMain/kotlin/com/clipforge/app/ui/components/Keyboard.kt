package com.clipforge.app.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager

/**
 * Tapping empty space (not a button or field) closes the keyboard, as users expect on both platforms.
 * Buttons and text fields handle their own taps first, so they are unaffected.
 */
fun Modifier.hideKeyboardOnTap(): Modifier = composed {
    val focus = LocalFocusManager.current
    pointerInput(focus) { detectTapGestures { focus.clearFocus() } }
}
