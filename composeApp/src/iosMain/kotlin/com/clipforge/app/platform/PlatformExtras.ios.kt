package com.clipforge.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.clipforge.app.domain.model.PickedImage
import com.clipforge.app.domain.model.PickedVideo

// iPhone versions come with the Xcode project (see the README): for now each says "not available".

@Composable
actual fun rememberMultiVideoPicker(onResult: (List<PickedVideo>) -> Unit, onUnavailable: () -> Unit): MultiVideoPicker {
    val unavailable = rememberUpdatedState(onUnavailable)
    return remember {
        object : MultiVideoPicker {
            override fun pickMany() = unavailable.value()
            override fun record() = unavailable.value()
            override fun browse() = unavailable.value()
        }
    }
}

@Composable
actual fun rememberImagePicker(onResult: (PickedImage?) -> Unit, onUnavailable: () -> Unit): ImagePicker {
    val unavailable = rememberUpdatedState(onUnavailable)
    return remember { ImagePicker { unavailable.value() } }
}

@Composable
actual fun rememberGoogleSignIn(): GoogleSignIn? = null

@Composable
actual fun rememberPlayBilling(): PlayBilling? = null
