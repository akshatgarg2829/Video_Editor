package com.clipforge.app.data.upload

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.clipforge.app.ClipforgeApplication
import com.clipforge.app.MainActivity
import com.clipforge.app.domain.model.PickedVideo
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException

/**
 * Uploads one video in the background, showing its progress in a notification.
 *
 * WorkManager creates this class and calls [doWork] on a background thread. It does the same
 * upload as before (the app's MediaRepository); only *where* it runs has changed.
 */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val video: PickedVideo? = inputData.toPickedVideo()

    override suspend fun doWork(): Result {
        val container = (applicationContext as ClipforgeApplication).container
        val queue = container.uploadQueue as? WorkManagerUploadQueue
        val uploadId = inputData.uploadId()
        val video = video
        if (queue == null || uploadId == null || video == null) return Result.failure()

        createChannel()
        // Become a foreground service: Android keeps it running while the notification is shown.
        // This can be refused (e.g. Android 12+ when the app is in the background and the work
        // was not expedited); the upload then simply runs as normal background work.
        try {
            setForeground(foregroundInfo(video, percent = 0))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("ClipforgeUpload", "Couldn't show the upload notification: ${e.message}")
        }

        var last: UploadState? = null
        var shownPercent = -1
        container.mediaRepository.upload(video).collect { state ->
            queue.publish(uploadId, state)
            last = state
            if (state is UploadState.InProgress) {
                val percent = (state.fraction * 100).toInt()
                if (percent >= shownPercent + 2) { // updating a notification is slow: every 2% is enough
                    shownPercent = percent
                    runCatching { setForeground(foregroundInfo(video, percent)) }
                }
            }
        }

        // The progress notification disappears with the work; leave a short "done"/"failed" one.
        return when (val result = last) {
            is UploadState.Done -> {
                notifyFinished(Strings.UploadNotification.DONE_TITLE, Strings.UploadNotification.DONE_TEXT)
                Result.success()
            }
            is UploadState.Failed -> {
                notifyFinished(Strings.UploadNotification.FAILED_TITLE, result.message)
                Result.failure()
            }
            else -> Result.failure()
        }
    }

    /** Used by WorkManager on Android 11 and older, before expedited work starts. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        createChannel()
        return foregroundInfo(video ?: PickedVideo("", "video", 0, "video/mp4", 0), percent = 0)
    }

    private fun foregroundInfo(video: PickedVideo, percent: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(Strings.UploadNotification.uploading(video.fileName))
            .setContentText(Strings.UploadNotification.percent(percent))
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true) // no sound or vibration on every update
            .setContentIntent(openApp())
            .build()
        // Android 10+ wants to know what kind of work the service does ("data sync").
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(PROGRESS_ID, notification)
        }
    }

    private fun notifyFinished(title: String, text: String) {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
        try {
            NotificationManagerCompat.from(applicationContext).notify(FINISHED_ID, notification)
        } catch (e: SecurityException) {
            // Android 13+ and notifications not allowed: nothing to show, the app still knows.
        }
    }

    /** Tapping the notification brings the app back as it was (like tapping its icon). */
    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        applicationContext,
        0,
        applicationContext.packageManager.getLaunchIntentForPackage(applicationContext.packageName)
            ?: Intent(applicationContext, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Android 8+ groups notifications in channels the user can switch off one by one. */
    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, Strings.UploadNotification.CHANNEL, NotificationManager.IMPORTANCE_LOW)
            .apply { description = Strings.UploadNotification.CHANNEL_DESCRIPTION }
        applicationContext.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private companion object {
        const val CHANNEL_ID = "uploads"
        const val PROGRESS_ID = 1001
        const val FINISHED_ID = 1002
    }
}
