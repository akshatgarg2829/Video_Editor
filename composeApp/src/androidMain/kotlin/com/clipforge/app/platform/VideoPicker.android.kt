package com.clipforge.app.platform

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.clipforge.app.domain.model.PickedVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
actual fun rememberVideoPicker(onResult: (PickedVideo?) -> Unit, onUnavailable: () -> Unit): VideoPicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnResult by rememberUpdatedState(onResult)

    // Android 13+: the upload notification needs permission. Asked once, when a video is picked.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // Called when the picker closes: the chosen file's address, or null if the user backed out.
    val handleUri: (Uri?) -> Unit = { uri ->
        if (uri == null) {
            latestOnResult(null)
        } else {
            // Normally the app may read the picked file only until it closes. The upload can
            // continue (or restart) after that, so ask to keep reading it. Not every source allows it.
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: SecurityException) {
                // Fine: the upload works while the app is open.
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            // Reading name, size and length touches the disk: do it off the main thread.
            scope.launch { latestOnResult(withContext(Dispatchers.IO) { readVideoInfo(context, uri) }) }
        }
    }

    // The Photo Picker: no storage permission needed, shows only videos.
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), handleUri)
    // The Files app: for videos kept outside the gallery (Downloads, SD card, cloud drives).
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), handleUri)

    return remember(gallery, files) {
        VideoPicker { fromFiles ->
            if (fromFiles) {
                files.launch(arrayOf("video/*"))
            } else {
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
        }
    }
}

/** Name, size, type and length of the video at [uri], or null if it can't be read. */
internal fun readVideoInfo(context: Context, uri: Uri): PickedVideo? = try {
    val resolver = context.contentResolver
    var name: String? = null
    var size: Long? = null
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            name = cursor.getString(0)
            if (!cursor.isNull(1)) size = cursor.getLong(1)
        }
    }
    // Some providers don't report the size: ask the file itself.
    val bytes = size ?: resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
    val type = resolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
    if (bytes == null || bytes <= 0) {
        null
    } else {
        PickedVideo(
            uri = uri.toString(),
            fileName = name ?: "video.mp4",
            sizeBytes = bytes,
            mimeType = type,
            durationSeconds = durationSeconds(context, uri),
        )
    }
} catch (e: Exception) {
    println("ClipforgeApi: can't read the picked video: ${e.message}")
    null
}

private fun durationSeconds(context: Context, uri: Uri): Int {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val millis = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        (millis / 1000).toInt()
    } catch (e: Exception) {
        0 // unknown length; the upload still works
    } finally {
        retriever.release()
    }
}
