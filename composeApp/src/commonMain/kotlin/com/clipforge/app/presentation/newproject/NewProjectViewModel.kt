package com.clipforge.app.presentation.newproject

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.PickedVideo
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.domain.repository.MediaRepository
import com.clipforge.app.domain.util.formatBytes
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class UploadSource(val label: String) { Gallery(Strings.NewProject.SOURCE_GALLERY), Files(Strings.NewProject.SOURCE_FILES), Drive(Strings.NewProject.SOURCE_DRIVE), Record(Strings.NewProject.SOURCE_RECORD) }

data class UploadUi(
    val mediaId: String?,
    val fileName: String,
    val fraction: Float,
    val detail: String,
    val isDone: Boolean,
    val isFailed: Boolean = false,
) {
    val percent: Int get() = (fraction * 100).toInt()
}

data class NewProjectUiState(
    val selectedType: EditType = EditType.Gaming,
    val upload: UploadUi? = null,
    /** True while the system picker is open. */
    val isPicking: Boolean = false,
) {
    val canContinue: Boolean get() = upload?.isDone == true
    val continueHint: String
        get() = when {
            upload == null -> Strings.NewProject.HINT_UPLOAD_FIRST
            upload.isFailed -> Strings.NewProject.UPLOAD_FAILED
            !upload.isDone -> Strings.NewProject.HINT_UPLOADING
            else -> ""
        }
}

sealed interface NewProjectEvent {
    /** The user tapped the drop zone or a source chip. */
    data class PickVideo(val source: UploadSource = UploadSource.Gallery) : NewProjectEvent
    /** The system picker closed: [video] is what the user chose, or null if they backed out. */
    data class VideoPicked(val video: PickedVideo?) : NewProjectEvent
    data class TypeSelected(val type: EditType) : NewProjectEvent
    data object CancelUpload : NewProjectEvent
    data object RetryUpload : NewProjectEvent
    data object Continue : NewProjectEvent
}

sealed interface NewProjectEffect {
    /** Open the platform's video picker; the screen answers with [NewProjectEvent.VideoPicked]. */
    data class LaunchPicker(val source: UploadSource) : NewProjectEffect
    data class OpenAiSettings(val type: EditType, val mediaId: String) : NewProjectEffect
    data class ShowMessage(val message: String) : NewProjectEffect
}

/**
 * The New Project screen: pick a video, upload it, choose what to make.
 *
 * Picking is done by the screen (it needs the platform's picker), so the flow is:
 * PickVideo → effect LaunchPicker → the screen opens the picker → event VideoPicked → upload.
 */
class NewProjectViewModel(
    private val media: MediaRepository,
    preset: EditType? = null,
) : MviViewModel<NewProjectUiState, NewProjectEvent, NewProjectEffect>(
    NewProjectUiState(selectedType = preset ?: EditType.Gaming),
) {
    private var uploadJob: Job? = null
    private var lastVideo: PickedVideo? = null

    override fun onEvent(event: NewProjectEvent) {
        when (event) {
            is NewProjectEvent.PickVideo -> pick(event.source)
            is NewProjectEvent.VideoPicked -> {
                setState { copy(isPicking = false) }
                event.video?.let(::startUpload)
            }
            is NewProjectEvent.TypeSelected -> setState { copy(selectedType = event.type) }
            NewProjectEvent.CancelUpload -> {
                uploadJob?.cancel()
                lastVideo = null
                setState { copy(upload = null) }
            }
            NewProjectEvent.RetryUpload -> lastVideo?.let(::startUpload)
            NewProjectEvent.Continue -> {
                val upload = currentState.upload
                val mediaId = upload?.mediaId
                if (upload == null || !upload.isDone || mediaId == null) {
                    sendEffect(NewProjectEffect.ShowMessage(currentState.continueHint))
                } else {
                    sendEffect(NewProjectEffect.OpenAiSettings(currentState.selectedType, mediaId))
                }
            }
        }
    }

    private fun pick(source: UploadSource) {
        val upload = currentState.upload
        if (currentState.isPicking || (upload != null && !upload.isDone && !upload.isFailed)) return
        if (source == UploadSource.Drive || source == UploadSource.Record) {
            sendEffect(NewProjectEffect.ShowMessage(Strings.NewProject.sourceSoon(source.label)))
            return
        }
        setState { copy(isPicking = true) }
        sendEffect(NewProjectEffect.LaunchPicker(source))
    }

    private fun startUpload(video: PickedVideo) {
        lastVideo = video
        uploadJob?.cancel()
        uploadJob = viewModelScope.launch {
            media.upload(video).collect { state ->
                setState { copy(upload = state.toUi()) }
                if (state is UploadState.Failed) sendEffect(NewProjectEffect.ShowMessage(state.message))
            }
        }
    }

    private fun UploadState.toUi(): UploadUi = when (this) {
        is UploadState.InProgress -> UploadUi(
            mediaId = null,
            fileName = video.fileName,
            fraction = fraction,
            detail = Strings.NewProject.uploadProgress(formatBytes(uploadedBytes), formatBytes(video.sizeBytes), formatDuration(video.durationSeconds)),
            isDone = false,
        )
        is UploadState.Done -> UploadUi(
            mediaId = file.id,
            fileName = file.fileName,
            fraction = 1f,
            detail = Strings.NewProject.uploadDone(formatBytes(file.sizeBytes), formatDuration(file.durationSeconds)),
            isDone = true,
        )
        is UploadState.Failed -> UploadUi(
            mediaId = null,
            fileName = video.fileName,
            fraction = 0f,
            detail = message,
            isDone = false,
            isFailed = true,
        )
    }
}
