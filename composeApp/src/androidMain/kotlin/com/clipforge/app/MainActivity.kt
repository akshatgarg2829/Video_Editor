package com.clipforge.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.lifecycleScope
import com.clipforge.app.platform.IncomingShares
import com.clipforge.app.platform.readVideoInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Dark app: light status/navigation bar icons.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val container = (application as ClipforgeApplication).container
        receiveShared(intent)
        // Opened by tapping a push notification (only the first time, not after a rotation).
        if (savedInstanceState == null) com.clipforge.app.push.PushNotifications.readTap(intent)
        setContent { App(container) }
    }

    // The app was already open when the user shared videos to it.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveShared(intent)
        com.clipforge.app.push.PushNotifications.readTap(intent)
    }

    /** "Share → Clipforge": reads the shared videos and hands them to the app (it opens New project). */
    private fun receiveShared(intent: Intent?) {
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.streamUri())
            Intent.ACTION_SEND_MULTIPLE -> intent.streamUris()
            else -> return
        }.filter { it.isSharedByAnotherApp() }
        if (uris.isEmpty()) return
        lifecycleScope.launch {
            val videos = withContext(Dispatchers.IO) { uris.take(com.clipforge.app.presentation.newproject.NewProjectUiState.MAX_CLIPS).mapNotNull { readVideoInfo(this@MainActivity, it) } }
            IncomingShares.offer(videos)
        }
    }

    /**
     * Only content:// links that another app shares. Any app can send us a share, so a file:// path
     * or a link to our own files could otherwise trick the app into uploading its private data
     * (like the saved login) as if it were a video.
     */
    private fun Uri.isSharedByAnotherApp(): Boolean =
        scheme == "content" && authority != null && authority != "$packageName.files"

    private fun Intent.streamUri(): Uri? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") getParcelableExtra(Intent.EXTRA_STREAM)

    private fun Intent.streamUris(): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") getParcelableArrayListExtra(Intent.EXTRA_STREAM))
            .orEmpty()
}
