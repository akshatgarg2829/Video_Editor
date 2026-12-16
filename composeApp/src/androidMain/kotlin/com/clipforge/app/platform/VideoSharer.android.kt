package com.clipforge.app.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.clipforge.app.domain.model.Destination

/**
 * Opens Android's share sheet with the saved video, or the YouTube / Instagram app straight away
 * when one was chosen and is installed. The app's own upload screen then takes over (title, privacy,
 * posting). [text] (the AI's title and tags) is passed along; apps that accept text prefill it.
 */
@Composable
actual fun rememberVideoSharer(): VideoSharer {
    val context = LocalContext.current
    return remember(context) { VideoSharer { uri, destination, text -> share(context, uri, destination, text) } }
}

private fun share(context: Context, uri: String, destination: Destination?, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))
        putExtra(Intent.EXTRA_TEXT, text)
        putExtra(Intent.EXTRA_TITLE, text.lineSequence().firstOrNull().orEmpty())
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val app = when (destination) {
        Destination.YouTube, Destination.YouTubeShorts -> "com.google.android.youtube"
        Destination.InstagramReels -> "com.instagram.android"
        else -> null
    }
    if (app != null) {
        try {
            context.startActivity(Intent(send).setPackage(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (e: ActivityNotFoundException) {
            // Not installed: fall back to the share sheet.
        }
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
