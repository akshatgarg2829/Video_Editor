package com.clipforge.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.clipforge.app.domain.model.PickedVideo

/** Not built yet on iOS (it needs PHPickerViewController): tells the screen so it can say so. */
@Composable
actual fun rememberVideoPicker(onResult: (PickedVideo?) -> Unit, onUnavailable: () -> Unit): VideoPicker {
    val unavailable by rememberUpdatedState(onUnavailable)
    val result by rememberUpdatedState(onResult)
    return remember { VideoPicker { unavailable(); result(null) } }
}
