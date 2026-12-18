package com.clipforge.app.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.clipforge.app.MainActivity
import com.clipforge.app.R
import com.clipforge.app.platform.PushEvents
import com.clipforge.app.platform.PushTokenSource
import com.clipforge.app.strings.Strings
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * This install's Firebase Cloud Messaging token. Null when Firebase isn't set up (no
 * google-services.json when the app was built) or the phone has no Google Play services.
 */
class FirebasePushTokens(private val context: Context) : PushTokenSource {
    override val platform = "android"

    override suspend fun token(): String? {
        if (FirebaseApp.getApps(context).isEmpty()) return null
        return try {
            suspendCancellableCoroutine { continuation ->
                FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                    continuation.resume(if (task.isSuccessful) task.result else null)
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Receives pushes from Firebase.
 * - App in the background or closed: Android shows the notification itself (from the message's
 *   "notification" part, on the "edits" channel); tapping it opens MainActivity with the data.
 * - App open: [onMessageReceived] runs instead, and shows the same notification here.
 */
class ClipforgeMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        PushEvents.newToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val title = message.notification?.title ?: message.data["title"] ?: return
        val body = message.notification?.body ?: message.data["body"].orEmpty()
        PushNotifications.show(this, title, body, message.data["projectId"], message.data["kind"])
    }
}

object PushNotifications {
    const val CHANNEL_ID = "edits"
    const val EXTRA_PROJECT_ID = "projectId"
    const val EXTRA_KIND = "kind"

    /** The "Finished edits" channel (Android 8+); the server's messages name it. Safe to call often. */
    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(CHANNEL_ID, Strings.PushNotification.CHANNEL, NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = Strings.PushNotification.CHANNEL_DESCRIPTION }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun show(context: Context, title: String, body: String, projectId: String?, kind: String?) {
        createChannel(context)
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            projectId?.let { putExtra(EXTRA_PROJECT_ID, it) }
            kind?.let { putExtra(EXTRA_KIND, it) }
        }
        val tap = PendingIntent.getActivity(
            context, (projectId ?: title).hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_clipforge)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        // Without the notifications permission (Android 13+) this is silently skipped.
        try {
            NotificationManagerCompat.from(context).notify((projectId ?: title).hashCode(), notification)
        } catch (_: SecurityException) {
        }
    }

    /** A tapped notification opened the app: Firebase's own or ours put the data in the intent's extras. */
    fun readTap(intent: Intent?) {
        val extras = intent?.extras ?: return
        val projectId = extras.getString(EXTRA_PROJECT_ID)
        val kind = extras.getString(EXTRA_KIND)
        if (projectId == null && kind == null) return
        PushEvents.open(com.clipforge.app.platform.PushTarget(projectId, kind))
        intent.removeExtra(EXTRA_PROJECT_ID)
        intent.removeExtra(EXTRA_KIND)
    }
}
