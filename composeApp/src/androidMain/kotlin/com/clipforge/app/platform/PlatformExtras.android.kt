package com.clipforge.app.platform

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.clipforge.app.domain.model.PickedImage
import com.clipforge.app.domain.model.PickedVideo
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** The Activity the composable runs in (needed by the sign-in and purchase sheets). */
private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
actual fun rememberMultiVideoPicker(onResult: (List<PickedVideo>) -> Unit, onUnavailable: () -> Unit): MultiVideoPicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onResult)

    fun read(uris: List<Uri>) {
        uris.forEach { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        scope.launch { latest(withContext(Dispatchers.IO) { uris.mapNotNull { readVideoInfo(context, it) } }) }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_CLIPS)) { read(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { read(it) }
    // The camera app writes the recording into a file we provide (in the app's cache folder).
    val recording = remember { arrayOfNulls<Uri>(1) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { saved ->
        val uri = recording[0]
        if (saved && uri != null) read(listOf(uri)) else latest(emptyList())
    }

    return remember(gallery, files, camera) {
        object : MultiVideoPicker {
            override fun pickMany() = gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            override fun browse() = files.launch(arrayOf("video/*"))
            override fun record() {
                val folder = File(context.cacheDir, "recordings").apply { mkdirs() }
                val file = File(folder, "clipforge_${System.currentTimeMillis()}.mp4")
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
                recording[0] = uri
                camera.launch(uri)
            }
        }
    }
}

@Composable
actual fun rememberImagePicker(onResult: (PickedImage?) -> Unit, onUnavailable: () -> Unit): ImagePicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) {
            latest(null)
        } else {
            scope.launch { latest(withContext(Dispatchers.IO) { readImage(context, uri) }) }
        }
    }
    return remember(launcher) { ImagePicker { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
}

/** Reads the picture, shrinks it to at most 1024 px on its long side, and encodes it as JPEG. */
private fun readImage(context: Context, uri: Uri): PickedImage? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1024) sample *= 2
    val bitmap = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: error("unreadable picture")
    val scale = minOf(1f, 1024f / maxOf(bitmap.width, bitmap.height))
    val sized = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true) else bitmap
    val out = ByteArrayOutputStream()
    sized.compress(Bitmap.CompressFormat.JPEG, 88, out)
    PickedImage(out.toByteArray(), "image/jpeg")
} catch (e: Exception) {
    null
}

@Composable
actual fun rememberGoogleSignIn(): GoogleSignIn? {
    val context = LocalContext.current
    return remember(context) {
        GoogleSignIn { serverClientId ->
            val activity = context.findActivity() ?: error("No screen to show Google sign-in on")
            val option = GetGoogleIdOption.Builder()
                .setServerClientId(serverClientId)
                .setFilterByAuthorizedAccounts(false) // any Google account on the phone, not only ones used before
                .setAutoSelectEnabled(false)
                .build()
            val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
            try {
                val credential = CredentialManager.create(activity).getCredential(activity, request).credential
                if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    GoogleIdTokenCredential.createFrom(credential.data).idToken
                } else {
                    error("Google didn't return an account")
                }
            } catch (e: GetCredentialCancellationException) {
                throw UserCancelledException()
            } catch (e: GetCredentialException) {
                throw IllegalStateException("Google sign-in didn't work: ${e.message ?: e.type}")
            }
        }
    }
}

@Composable
actual fun rememberPlayBilling(): PlayBilling? {
    val context = LocalContext.current
    val billing = remember(context) { AndroidPlayBilling(context.applicationContext) }
    DisposableEffect(billing) { onDispose { billing.close() } }
    return remember(billing, context) { PlayBilling { productId -> billing.buy(context.findActivity() ?: error("No screen to show the purchase on"), productId) } }
}

/** Google Play Billing: connect, find the subscription, show Google's purchase sheet, wait for the result. */
private class AndroidPlayBilling(context: Context) {
    private var pending: CompletableDeferred<Purchase>? = null
    private val client = BillingClient.newBuilder(context)
        .setListener { result, purchases ->
            val waiting = pending ?: return@setListener
            when {
                result.responseCode == BillingClient.BillingResponseCode.OK && !purchases.isNullOrEmpty() -> waiting.complete(purchases.first())
                result.responseCode == BillingClient.BillingResponseCode.USER_CANCELED -> waiting.completeExceptionally(UserCancelledException())
                else -> waiting.completeExceptionally(IllegalStateException(message(result)))
            }
        }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    suspend fun buy(activity: Activity, productId: String): String {
        connect()
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(productId).setProductType(BillingClient.ProductType.SUBS).build()),
        ).build()
        val details = client.queryProductDetails(params).productDetailsList?.firstOrNull()
            ?: error("This plan isn't available in Google Play yet.")
        val offer = details.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: error("This plan has no offer in Google Play.")
        val waiting = CompletableDeferred<Purchase>()
        pending = waiting
        val flow = BillingFlowParams.newBuilder().setProductDetailsParamsList(
            listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).setOfferToken(offer).build()),
        ).build()
        val launched = withContext(Dispatchers.Main) { client.launchBillingFlow(activity, flow) }
        if (launched.responseCode != BillingClient.BillingResponseCode.OK) error(message(launched))
        val purchase = waiting.await()
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) error("The payment is still pending. Pro starts when it's complete.")
        // Google refunds purchases that aren't acknowledged within 3 days.
        if (!purchase.isAcknowledged) {
            client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build())
        }
        return purchase.purchaseToken
    }

    private suspend fun connect() {
        if (client.isReady) return
        suspendCancellableCoroutine { cont ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (cont.isActive) {
                        if (result.responseCode == BillingClient.BillingResponseCode.OK) cont.resume(Unit)
                        else cont.resumeWith(Result.failure(IllegalStateException(message(result))))
                    }
                }

                override fun onBillingServiceDisconnected() {}
            })
        }
    }

    fun close() = client.endConnection()

    private fun message(result: BillingResult) = "Google Play: ${result.debugMessage.ifBlank { "error ${result.responseCode}" }}"
}

private const val MAX_CLIPS = com.clipforge.app.presentation.newproject.NewProjectUiState.MAX_CLIPS
