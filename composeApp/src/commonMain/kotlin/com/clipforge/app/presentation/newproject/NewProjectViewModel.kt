package com.clipforge.app.presentation.newproject

import com.clipforge.app.domain.repository.MediaRepository
import kotlinx.coroutines.Job

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.PickedVideo
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.domain.repository.UploadQueue
import com.clipforge.app.domain.util.formatBytes
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.flow.filterNotNull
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
    /** More clips, joined after the first one in this order (several clips in one project). */
    val extraClips: List<UploadUi> = emptyList(),
    /** True while the system picker is open. */
    val isPicking: Boolean = false,
) {
    val canContinue: Boolean get() = upload?.isDone == true && extraClips.all { it.isDone }
    val canAddMore: Boolean get() = upload != null && 1 + extraClips.size < MAX_CLIPS
    val continueHint: String
        get() = when {
            upload == null -> Strings.NewProject.HINT_UPLOAD_FIRST
            upload.isFailed || extraClips.any { it.isFailed } -> Strings.NewProject.UPLOAD_FAILED
            !upload.isDone || extraClips.any { !it.isDone } -> Strings.NewProject.HINT_UPLOADING
            else -> ""
        }

    companion object {
        const val MAX_CLIPS = 20
    }
}

sealed interface NewProjectEvent {
    /** The user tapped the drop zone or a source chip. */
    data class PickVideo(val source: UploadSource = UploadSource.Gallery) : NewProjectEvent
    /** The system picker closed: [video] is what the user chose, or null if they backed out. */
    data class VideoPicked(val video: PickedVideo?) : NewProjectEvent
    /** Several videos chosen (gallery multi-select, camera, Files/Drive): the first is the main clip if there's none yet. */
    data class VideosPicked(val videos: List<PickedVideo>) : NewProjectEvent
    /** "Add another clip": pick more videos to join after the first. */
    data object AddClips : NewProjectEvent
    data class RemoveClip(val index: Int) : NewProjectEvent
    data class RetryClip(val index: Int) : NewProjectEvent
    data class TypeSelected(val type: EditType) : NewProjectEvent
    data object CancelUpload : NewProjectEvent
    data object RetryUpload : NewProjectEvent
    data object Continue : NewProjectEvent
}

sealed interface NewProjectEffect {
    /** Open the platform's video picker; the screen answers with [NewProjectEvent.VideoPicked] or [NewProjectEvent.VideosPicked]. */
    data class LaunchPicker(val source: UploadSource) : NewProjectEffect
    /** The gallery, choosing several videos ([NewProjectEvent.VideosPicked]). */
    data object LaunchMultiPicker : NewProjectEffect
    data class OpenAiSettings(val type: EditType, val mediaId: String, val extraMediaIds: List<String> = emptyList()) : NewProjectEffect
    data class ShowMessage(val message: String) : NewProjectEffect
}

/**
 * The New Project screen: pick a video, upload it, choose what to make.
 *
 * Picking is done by the screen (it needs the platform's picker), so the flow is:
 * PickVideo → effect LaunchPicker → the screen opens the picker → event VideoPicked → upload.
 */
class NewProjectViewModel(
    private val uploads: UploadQueue,
    preset: EditType? = null,
    /** Uploads the extra clips (the first goes through [uploads], so it survives leaving the screen). */
    private val media: MediaRepository? = null,
    /** Videos shared into the app ("Share → Clipforge"). */
    shared: List<PickedVideo> = emptyList(),
) : MviViewModel<NewProjectUiState, NewProjectEvent, NewProjectEffect>(
    NewProjectUiState(selectedType = preset ?: EditType.Gaming),
) {
    private var lastVideo: PickedVideo? = null
    private val extraVideos = mutableListOf<PickedVideo>()
    private val extraJobs = mutableListOf<Job?>()

    init {
        // The upload runs in the UploadQueue, outside this screen: coming back to the screen
        // shows an upload that is still running (or finished meanwhile).
        viewModelScope.launch {
            var previous: UploadState? = uploads.current.value.takeIf { it is UploadState.Failed } // don't repeat an old error
            uploads.current.filterNotNull().collect { upload ->
                lastVideo = upload.video ?: lastVideo
                setState { copy(upload = upload.toUi()) }
                if (upload is UploadState.Failed && previous !is UploadState.Failed) sendEffect(NewProjectEffect.ShowMessage(upload.message))
                previous = upload
            }
        }
    }

    init {
        if (shared.isNotEmpty()) addVideos(shared)
    }

    override fun onEvent(event: NewProjectEvent) {
        when (event) {
            is NewProjectEvent.PickVideo -> pick(event.source)
            is NewProjectEvent.VideosPicked -> {
                setState { copy(isPicking = false) }
                addVideos(event.videos)
            }
            NewProjectEvent.AddClips -> {
                if (!currentState.canAddMore) {
                    sendEffect(NewProjectEffect.ShowMessage(Strings.NewProject.maxClips(NewProjectUiState.MAX_CLIPS)))
                } else if (media == null) {
                    sendEffect(NewProjectEffect.ShowMessage(Strings.NewProject.sourceSoon(Strings.NewProject.ADD_CLIP)))
                } else {
                    setState { copy(isPicking = true) }
                    sendEffect(NewProjectEffect.LaunchMultiPicker)
                }
            }
            is NewProjectEvent.RemoveClip -> removeExtra(event.index)
            is NewProjectEvent.RetryClip -> extraVideos.getOrNull(event.index)?.let { uploadExtra(event.index, it) }
            is NewProjectEvent.VideoPicked -> {
                setState { copy(isPicking = false) }
                event.video?.let(::startUpload)
            }
            is NewProjectEvent.TypeSelected -> setState { copy(selectedType = event.type) }
            NewProjectEvent.CancelUpload -> {
                uploads.cancel()
                lastVideo = null
                setState { copy(upload = null) }
            }
            NewProjectEvent.RetryUpload -> lastVideo?.let(::startUpload)
            NewProjectEvent.Continue -> {
                val upload = currentState.upload
                val mediaId = upload?.mediaId
                val extras = currentState.extraClips.mapNotNull { it.mediaId }
                if (upload == null || !currentState.canContinue || mediaId == null || extras.size != currentState.extraClips.size) {
                    sendEffect(NewProjectEffect.ShowMessage(currentState.continueHint))
                } else {
                    uploads.clear() // used now: the next New Project starts empty
                    sendEffect(NewProjectEffect.OpenAiSettings(currentState.selectedType, mediaId, extras))
                }
            }
        }
    }

    private fun pick(source: UploadSource) {
        val upload = currentState.upload
        if (currentState.isPicking || (upload != null && !upload.isDone && !upload.isFailed)) return
        setState { copy(isPicking = true) }
        sendEffect(NewProjectEffect.LaunchPicker(source))
    }

    private fun startUpload(video: PickedVideo) {
        lastVideo = video
        uploads.start(video)
    }

    /** The first video becomes the main clip (if there's none yet); the rest are joined after it. */
    private fun addVideos(videos: List<PickedVideo>) {
        if (videos.isEmpty()) return
        var rest = videos
        if (currentState.upload == null) {
            startUpload(videos.first())
            rest = videos.drop(1)
        }
        val room = NewProjectUiState.MAX_CLIPS - 1 - extraVideos.size
        if (rest.size > room) sendEffect(NewProjectEffect.ShowMessage(Strings.NewProject.maxClips(NewProjectUiState.MAX_CLIPS)))
        rest.take(room.coerceAtLeast(0)).forEach { video ->
            if (media == null) return@forEach
            extraVideos += video
            extraJobs += null
            setState { copy(extraClips = extraClips + UploadUi(null, video.fileName, 0f, Strings.NewProject.WAITING, isDone = false)) }
            uploadExtra(extraVideos.lastIndex, video)
        }
    }

    /** Extra clips upload one after another, while this screen is open. */
    private fun uploadExtra(index: Int, video: PickedVideo) {
        val repo = media ?: return
        extraJobs.getOrNull(index)?.cancel()
        val job = viewModelScope.launch {
            // Wait for the clips before this one, so they don't compete for the connection.
            extraJobs.take(index).filterNotNull().forEach { it.join() }
            repo.upload(video).collect { s ->
                val ui = s.toUi()
                setState { copy(extraClips = extraClips.mapIndexed { i, c -> if (i == index) ui else c }) }
                if (s is UploadState.Failed) sendEffect(NewProjectEffect.ShowMessage(s.message))
            }
        }
        if (index < extraJobs.size) extraJobs[index] = job
    }

    private fun removeExtra(index: Int) {
        if (index !in extraVideos.indices) return
        extraJobs[index]?.cancel()
        extraJobs.removeAt(index)
        extraVideos.removeAt(index)
        setState { copy(extraClips = extraClips.filterIndexed { i, _ -> i != index }) }
    }

    private val UploadState.video: PickedVideo?
        get() = when (this) {
            is UploadState.InProgress -> video
            is UploadState.Failed -> video
            is UploadState.Done -> null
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
