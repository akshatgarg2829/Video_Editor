package com.clipforge.app.presentation.newproject

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.MediaFile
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
    val mediaId: String,
    val fileName: String,
    val fraction: Float,
    val detail: String,
    val isDone: Boolean,
) {
    val percent: Int get() = (fraction * 100).toInt()
}

data class NewProjectUiState(
    val selectedType: EditType = EditType.Gaming,
    val upload: UploadUi? = null,
    val isPicking: Boolean = false,
) {
    val canContinue: Boolean get() = upload?.isDone == true
    val continueHint: String
        get() = when {
            upload == null -> Strings.NewProject.HINT_UPLOAD_FIRST
            !upload.isDone -> Strings.NewProject.HINT_UPLOADING
            else -> ""
        }
}

sealed interface NewProjectEvent {
    data class PickVideo(val source: UploadSource = UploadSource.Gallery) : NewProjectEvent
    data class TypeSelected(val type: EditType) : NewProjectEvent
    data object CancelUpload : NewProjectEvent
    data object Continue : NewProjectEvent
}

sealed interface NewProjectEffect {
    data class OpenAiSettings(val type: EditType, val mediaId: String) : NewProjectEffect
    data class ShowMessage(val message: String) : NewProjectEffect
}

class NewProjectViewModel(
    private val media: MediaRepository,
    preset: EditType? = null,
) : MviViewModel<NewProjectUiState, NewProjectEvent, NewProjectEffect>(
    NewProjectUiState(selectedType = preset ?: EditType.Gaming),
) {
    private var uploadJob: Job? = null

    override fun onEvent(event: NewProjectEvent) {
        when (event) {
            is NewProjectEvent.PickVideo -> pick(event.source)
            is NewProjectEvent.TypeSelected -> setState { copy(selectedType = event.type) }
            NewProjectEvent.CancelUpload -> {
                uploadJob?.cancel()
                setState { copy(upload = null) }
            }
            NewProjectEvent.Continue -> {
                val upload = currentState.upload
                if (upload == null || !upload.isDone) {
                    sendEffect(NewProjectEffect.ShowMessage(currentState.continueHint))
                } else {
                    sendEffect(NewProjectEffect.OpenAiSettings(currentState.selectedType, upload.mediaId))
                }
            }
        }
    }

    private fun pick(source: UploadSource) {
        if (currentState.isPicking || currentState.upload?.isDone == false) return
        if (source == UploadSource.Drive || source == UploadSource.Record) {
            sendEffect(NewProjectEffect.ShowMessage(Strings.NewProject.sourceSoon(source.label)))
        }
        setState { copy(isPicking = true) }
        viewModelScope.launch {
            val file = media.pickVideo()
            setState { copy(isPicking = false) }
            if (file != null) startUpload(file)
        }
    }

    private fun startUpload(file: MediaFile) {
        uploadJob?.cancel()
        uploadJob = viewModelScope.launch {
            media.upload(file).collect { state ->
                setState { copy(upload = state.toUi()) }
            }
        }
    }

    private fun UploadState.toUi(): UploadUi = when (this) {
        is UploadState.InProgress -> UploadUi(
            mediaId = file.id,
            fileName = file.fileName,
            fraction = fraction,
            detail = Strings.NewProject.uploadProgress(formatBytes(uploadedBytes), formatBytes(file.sizeBytes), formatDuration(file.durationSeconds)),
            isDone = false,
        )
        is UploadState.Done -> UploadUi(
            mediaId = file.id,
            fileName = file.fileName,
            fraction = 1f,
            detail = Strings.NewProject.uploadDone(formatBytes(file.sizeBytes), formatDuration(file.durationSeconds)),
            isDone = true,
        )
    }
}
