package com.clipforge.app.data.upload

import com.clipforge.app.domain.model.PickedVideo
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.domain.repository.MediaRepository
import com.clipforge.app.domain.repository.UploadQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Uploads in the app's own [scope] (which lives as long as the app), not in a screen's
 * ViewModel. Leaving the New Project screen no longer cancels the upload; closing the app does.
 *
 * Used on iOS and in tests. Android uses WorkManagerUploadQueue, which also survives closing
 * the app.
 */
class InAppUploadQueue(
    private val media: MediaRepository,
    private val scope: CoroutineScope,
) : UploadQueue {
    private val state = MutableStateFlow<UploadState?>(null)
    override val current: StateFlow<UploadState?> = state.asStateFlow()
    private var job: Job? = null

    override fun start(video: PickedVideo) {
        job?.cancel()
        state.value = UploadState.InProgress(video, 0)
        job = scope.launch { media.upload(video).collect { state.value = it } }
    }

    override fun cancel() {
        job?.cancel()
        job = null
        state.value = null
    }

    override fun clear() {
        if (state.value is UploadState.Done) state.value = null
    }
}
