package com.clipforge.app.data.upload

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.clipforge.app.domain.model.PickedVideo
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.domain.repository.UploadQueue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Android's [UploadQueue]: the upload runs in [UploadWorker], scheduled with **WorkManager**.
 *
 * Why WorkManager? Android stops an app's work soon after the user leaves it. WorkManager runs
 * the upload as a "foreground service" with a notification, which Android lets keep going after
 * the app is closed. If Android still ends the app's process, WorkManager starts the work again
 * later (the upload then starts over from the beginning).
 *
 * The worker reports each step back through [publish], so the screen shows the same progress
 * as the notification.
 */
class WorkManagerUploadQueue(private val context: Context) : UploadQueue {
    private val state = MutableStateFlow<UploadState?>(null)
    override val current: StateFlow<UploadState?> = state.asStateFlow()

    /** Which upload the screen is showing. Reports from an older, replaced upload are ignored. */
    @Volatile private var currentId: String? = null

    override fun start(video: PickedVideo) {
        val id = UUID.randomUUID().toString()
        currentId = id
        state.value = UploadState.InProgress(video, 0)
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setInputData(video.toWorkData(id))
            // Start right away (Android allows a few of these); otherwise run as normal work.
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        // One upload at a time: a new one replaces (cancels) the old one.
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    override fun cancel() {
        currentId = null
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        state.value = null
    }

    override fun clear() {
        if (state.value is UploadState.Done) state.value = null
    }

    /** Called by [UploadWorker]. After the app was restarted, nothing is current yet: take it. */
    internal fun publish(uploadId: String, upload: UploadState) {
        if (currentId == null) currentId = uploadId
        if (uploadId == currentId) state.value = upload
    }

    companion object {
        const val WORK_NAME = "clipforge-upload"
    }
}

// What the worker needs to know, as WorkManager "input data" (simple key/value pairs that it
// saves on disk, so the work can be restarted after the app's process has ended).
private const val KEY_ID = "id"
private const val KEY_URI = "uri"
private const val KEY_NAME = "name"
private const val KEY_SIZE = "size"
private const val KEY_MIME = "mime"
private const val KEY_DURATION = "duration"

internal fun PickedVideo.toWorkData(uploadId: String): Data = workDataOf(
    KEY_ID to uploadId,
    KEY_URI to uri,
    KEY_NAME to fileName,
    KEY_SIZE to sizeBytes,
    KEY_MIME to mimeType,
    KEY_DURATION to durationSeconds,
)

internal fun Data.uploadId(): String? = getString(KEY_ID)

internal fun Data.toPickedVideo(): PickedVideo? {
    val uri = getString(KEY_URI) ?: return null
    return PickedVideo(
        uri = uri,
        fileName = getString(KEY_NAME) ?: "video.mp4",
        sizeBytes = getLong(KEY_SIZE, 0),
        mimeType = getString(KEY_MIME) ?: "video/mp4",
        durationSeconds = getInt(KEY_DURATION, 0),
    )
}
