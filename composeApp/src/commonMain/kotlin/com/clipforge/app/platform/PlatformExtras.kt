package com.clipforge.app.platform

import androidx.compose.runtime.Composable
import com.clipforge.app.domain.model.PickedImage
import com.clipforge.app.domain.model.PickedVideo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Videos shared into Clipforge from another app ("Share → Clipforge" in the gallery or YouTube).
 * The Android activity puts them here; the app opens New Project with them.
 */
object IncomingShares {
    private val state = MutableStateFlow<List<PickedVideo>>(emptyList())
    val videos: StateFlow<List<PickedVideo>> = state.asStateFlow()

    fun offer(videos: List<PickedVideo>) {
        if (videos.isNotEmpty()) state.value = videos
    }

    /** Hands the shared videos over once (the next caller gets none). */
    fun take(): List<PickedVideo> = state.value.also { state.value = emptyList() }
}

/** The user closed a system sheet (Google sign-in, purchase) without finishing: not an error. */
class UserCancelledException : Exception("Cancelled")

/** Several videos at once, the camera, or the system file browser (which includes Google Drive). */
interface MultiVideoPicker {
    /** The gallery, choosing up to 20 videos. */
    fun pickMany()
    /** Records a new video with the camera app. */
    fun record()
    /** The system's file browser: phone storage, Downloads, Google Drive and other cloud drives. */
    fun browse()
}

/**
 * - Android: the Photo Picker (several at once), the camera app, and the Files browser (Google
 *   Drive shows up in it when the Drive app is installed).
 * - iOS: not built yet ([onUnavailable]).
 */
@Composable
expect fun rememberMultiVideoPicker(onResult: (List<PickedVideo>) -> Unit, onUnavailable: () -> Unit): MultiVideoPicker

fun interface ImagePicker {
    fun launch()
}

/** A picture from the gallery (profile photo), shrunk to at most 1024 px and saved as JPEG. */
@Composable
expect fun rememberImagePicker(onResult: (PickedImage?) -> Unit, onUnavailable: () -> Unit): ImagePicker

/** Google's sign-in sheet. Returns an ID token for [serverClientId]; throws [UserCancelledException] if closed. */
fun interface GoogleSignIn {
    suspend fun idToken(serverClientId: String): String
}

/** Null where Google sign-in isn't available (iOS for now). */
@Composable
expect fun rememberGoogleSignIn(): GoogleSignIn?

/** Google Play Billing: buys a subscription and returns its purchase token for the server to check. */
fun interface PlayBilling {
    suspend fun buy(productId: String): String
}

/** Null where Google Play purchases aren't available (iOS). */
@Composable
expect fun rememberPlayBilling(): PlayBilling?
