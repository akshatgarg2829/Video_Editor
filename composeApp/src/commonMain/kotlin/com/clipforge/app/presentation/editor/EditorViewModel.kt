package com.clipforge.app.presentation.editor

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.AiSuggestion
import com.clipforge.app.domain.model.Caption
import com.clipforge.app.domain.model.EditReport
import com.clipforge.app.domain.repository.EditJobRepository
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.model.VideoSource
import com.clipforge.app.domain.model.at
import com.clipforge.app.domain.repository.MediaRepository
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class EditorTool(val label: String) { AI(Strings.Editor.TOOL_AI), Trim(Strings.Editor.TOOL_TRIM), Captions(Strings.Editor.TOOL_CAPTIONS), Music(Strings.Editor.TOOL_MUSIC), Text(Strings.Editor.TOOL_TEXT), Crop(Strings.Editor.TOOL_CROP) }

data class SuggestionUi(val suggestion: AiSuggestion, val applied: Boolean)

/**
 * "Jump to [positionMillis]". [id] changes with every request, so asking for the same
 * position twice still makes the player seek.
 */
data class SeekRequest(val positionMillis: Long, val id: Int)

/** Where the captions are: shown in the Captions panel. */
enum class CaptionsStatus {
    /** The project has no real video, so there is nothing to caption. */
    NoVideo,
    Loading,
    Ready,
    /** The video has no captions (they weren't asked for, or speech-to-text is off on the server). */
    None,
    Failed,
}

data class EditorUiState(
    val isLoading: Boolean = true,
    val title: String = "",
    val subtitle: String = "",
    val durationSeconds: Int = 0,
    val positionMillis: Long = 0,
    val isPlaying: Boolean = false,
    /** The real video, when the project has one. Null: the gradient placeholder with simulated playback. */
    val video: VideoSource? = null,
    val isVideoLoading: Boolean = false,
    val seek: SeekRequest? = null,
    val selectedTool: EditorTool = EditorTool.AI,
    val suggestions: List<SuggestionUi> = emptyList(),
    /** Suggestion ids in the order they were applied, newest last. */
    val history: List<String> = emptyList(),
    val stillRendering: Boolean = false,
    val notFound: Boolean = false,
    val captions: List<Caption> = emptyList(),
    val captionsStatus: CaptionsStatus = CaptionsStatus.NoVideo,
    /** The "Show on video" switch: draw the current caption over the player. */
    val showCaptions: Boolean = true,
    /** What the AI did in this edit; null for drafts and sample projects. */
    val report: EditReport? = null,
    /** The seen thing the user may remove (the confirm dialog is open); null: no dialog. */
    val confirmRemoveSeen: String? = null,
    /** Which of several Shorts is in the player (1…N); null: the project's own video. */
    val playingShort: Int? = null,
    /** Shorts being saved to the gallery right now. */
    val savingShorts: Set<Int> = emptySet(),
    /** A new edit with the applied suggestions is being started. */
    val isUpdating: Boolean = false,
    val confirmDelete: Boolean = false,
    /** The video's shape, so a 9:16 Short is shown upright in the player. */
    val aspectRatio: com.clipforge.app.domain.model.AspectRatio = com.clipforge.app.domain.model.AspectRatio.Landscape,
) {
    val appliedCount: Int get() = suggestions.count { it.applied }
    /** The applied suggestions' changes, merged (later ones win). */
    val pendingChanges: Map<String, String> get() = suggestions.filter { it.applied }.fold(emptyMap()) { acc, s -> acc + s.suggestion.changes }
    val canUndo: Boolean get() = history.isNotEmpty()
    val remainingSuggestions: Int get() = suggestions.count { !it.applied }
    val positionSeconds: Int get() = (positionMillis / 1000).toInt()
    val timeLabel: String get() = Strings.Editor.time(formatDuration(positionSeconds), formatDuration(durationSeconds))
    /** The caption line under the playhead, or null in a pause between lines. */
    val activeCaption: Caption? get() = captions.at(positionMillis)

    /** The text to draw over the video right now, if any. */
    val captionOnVideo: String? get() = if (showCaptions) activeCaption?.text else null

    val playheadFraction: Float
        get() = if (durationSeconds == 0) 0f else (positionMillis / (durationSeconds * 1000f)).coerceIn(0f, 1f)
}

sealed interface EditorEvent {
    data object TogglePlay : EditorEvent
    data class ToolSelected(val tool: EditorTool) : EditorEvent
    data class ApplySuggestion(val id: String) : EditorEvent
    data object Undo : EditorEvent
    /** The "Show on video" switch in the Captions panel. */
    data class ShowCaptionsChanged(val show: Boolean) : EditorEvent
    /** A line in the Captions panel was tapped: jump to where it starts. */
    data class CaptionTapped(val caption: Caption) : EditorEvent
    data object ExportClicked : EditorEvent
    /** Re-run the AI edit with the applied suggestions. */
    data object UpdateEditClicked : EditorEvent
    data object DeleteClicked : EditorEvent
    /** Open the hand editor (timeline, captions, text, music, versions). */
    data object HandEditClicked : EditorEvent
    data object DeleteConfirmed : EditorEvent
    /** A thing in "What's in your video" was tapped: ask whether to cut every part with it. */
    data class SeenTapped(val label: String) : EditorEvent
    data object RemoveSeenConfirmed : EditorEvent
    data object RemoveSeenDismissed : EditorEvent
    /** Several Shorts: play one in the player, save one, share one, or save them all. */
    data class PlayShort(val index: Int) : EditorEvent
    data class SaveShort(val index: Int) : EditorEvent
    data class ShareShort(val index: Int) : EditorEvent
    data object SaveAllShorts : EditorEvent
    data object DeleteDismissed : EditorEvent
    /** The timeline was tapped at [fraction] (0 = start, 1 = end). */
    data class SeekTo(val fraction: Float) : EditorEvent

    // Reported by the video player.
    data class PlayerProgress(val positionMillis: Long, val durationMillis: Long) : EditorEvent
    data object PlayerEnded : EditorEvent
    /** Paused by the system: the app went to the background, a call came in... */
    data object PlayerPaused : EditorEvent
    data object PlayerFailed : EditorEvent
}

sealed interface EditorEffect {
    data class OpenExport(val projectId: String) : EditorEffect
    /** A new edit started: follow it on the Processing screen. */
    data class OpenProcessing(val jobId: String) : EditorEffect
    /** The project was deleted. */
    data object Closed : EditorEffect
    data class ShowMessage(val message: String) : EditorEffect
    data class OpenStudio(val projectId: String) : EditorEffect
    /** Open the system share sheet for a saved video. */
    data class ShareVideo(val uri: String, val text: String) : EditorEffect
}

class EditorViewModel(
    private val projectId: String,
    private val projects: ProjectRepository,
    private val media: MediaRepository,
    /** Re-edits with suggestions; null in tests that don't need it. */
    private val editJobs: EditJobRepository? = null,
    /** Saves Shorts to the gallery; null in tests that don't need it. */
    private val exports: com.clipforge.app.domain.repository.ExportRepository? = null,
) : MviViewModel<EditorUiState, EditorEvent, EditorEffect>(EditorUiState()) {

    /** Simulated playback, only while there is no real video. */
    private var playback: Job? = null
    private var nextSeekId = 0

    init {
        viewModelScope.launch {
            val project = projects.getProject(projectId)
            if (project == null) {
                setState { copy(isLoading = false, notFound = true) }
                return@launch
            }
            setState {
                copy(
                    title = project.title,
                    aspectRatio = project.aspectRatio,
                    subtitle = Strings.Editor.savedSubtitle(formatDuration(project.durationSeconds), formatDuration(project.sourceDurationSeconds)),
                    durationSeconds = project.durationSeconds,
                    stillRendering = project.status == ProjectStatus.Editing,
                )
            }
            launch { loadVideo() }
            val report = try {
                projects.getEditReport(projectId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            setState {
                copy(isLoading = false, report = report, suggestions = report?.suggestions.orEmpty().map { SuggestionUi(it, applied = false) })
            }
        }
    }

    private suspend fun loadVideo() {
        setState { copy(isVideoLoading = true) }
        val video = try {
            media.playbackFor(projectId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sendEffect(EditorEffect.ShowMessage(Strings.Editor.VIDEO_LOAD_FAILED))
            null
        }
        setState {
            if (video == null) copy(isVideoLoading = false)
            else copy(
                isVideoLoading = false,
                video = video,
                // The video's own length is the truth (the edit may differ from the project's estimate).
                durationSeconds = if (video.durationSeconds > 0) video.durationSeconds else durationSeconds,
                // Captions already drawn into the picture by the AI: don't draw them a second time.
                showCaptions = !video.burnedCaptions,
            )
        }
        if (video != null && video.mediaId.isNotEmpty()) loadCaptions(video.mediaId)
    }

    /**
     * Captions belong to one video file. The server makes them from the *edited* video, so
     * their times match what the player shows. The original footage has none.
     */
    private suspend fun loadCaptions(mediaId: String) {
        setState { copy(captionsStatus = CaptionsStatus.Loading) }
        val captions = try {
            media.captionsFor(mediaId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setState { copy(captionsStatus = CaptionsStatus.Failed) }
            return
        }
        setState {
            if (captions.isNullOrEmpty()) copy(captions = emptyList(), captionsStatus = CaptionsStatus.None)
            else copy(captions = captions, captionsStatus = CaptionsStatus.Ready)
        }
    }

    override fun onEvent(event: EditorEvent) {
        when (event) {
            EditorEvent.TogglePlay -> if (currentState.isPlaying) pause() else play()
            is EditorEvent.ToolSelected -> {
                setState { copy(selectedTool = event.tool) }
                // AI and Captions have panels; the other tools aren't built yet.
                if (event.tool != EditorTool.AI && event.tool != EditorTool.Captions) {
                    sendEffect(EditorEffect.ShowMessage(Strings.Editor.toolSoon(event.tool.label)))
                }
            }
            is EditorEvent.ShowCaptionsChanged -> setState { copy(showCaptions = event.show) }
            is EditorEvent.CaptionTapped -> seekToMillis(event.caption.startMillis)
            is EditorEvent.ApplySuggestion -> apply(event.id)
            EditorEvent.Undo -> undo()
            EditorEvent.ExportClicked -> {
                pause()
                sendEffect(EditorEffect.OpenExport(projectId))
            }
            EditorEvent.UpdateEditClicked -> updateEdit()
            is EditorEvent.PlayShort -> playShort(event.index)
            is EditorEvent.SaveShort -> saveShorts(listOf(event.index), share = false)
            is EditorEvent.ShareShort -> saveShorts(listOf(event.index), share = true)
            EditorEvent.SaveAllShorts -> saveShorts(currentState.report?.shorts.orEmpty().map { it.index }, share = false)
            is EditorEvent.SeenTapped -> setState { copy(confirmRemoveSeen = event.label) }
            EditorEvent.RemoveSeenDismissed -> setState { copy(confirmRemoveSeen = null) }
            EditorEvent.RemoveSeenConfirmed -> currentState.confirmRemoveSeen?.let { label ->
                setState { copy(confirmRemoveSeen = null) }
                reEdit(mapOf("brief" to Strings.Editor.removeSeenBrief(label)))
            }
            EditorEvent.DeleteClicked -> setState { copy(confirmDelete = true) }
            EditorEvent.HandEditClicked -> {
                pause()
                if (currentState.report == null && currentState.video?.edited != true) {
                    sendEffect(EditorEffect.ShowMessage(Strings.Editor.HAND_EDIT_NEEDS_EDIT))
                } else {
                    sendEffect(EditorEffect.OpenStudio(projectId))
                }
            }
            EditorEvent.DeleteDismissed -> setState { copy(confirmDelete = false) }
            EditorEvent.DeleteConfirmed -> delete()
            is EditorEvent.SeekTo -> seekTo(event.fraction)
            is EditorEvent.PlayerProgress -> setState {
                copy(
                    positionMillis = event.positionMillis.coerceAtLeast(0),
                    durationSeconds = if (event.durationMillis > 0) ((event.durationMillis + 500) / 1000).toInt() else durationSeconds,
                )
            }
            EditorEvent.PlayerEnded -> setState { copy(isPlaying = false, positionMillis = durationSeconds * 1000L) }
            EditorEvent.PlayerPaused -> setState { copy(isPlaying = false) }
            EditorEvent.PlayerFailed -> {
                setState { copy(isPlaying = false) }
                sendEffect(EditorEffect.ShowMessage(Strings.Editor.VIDEO_PLAY_FAILED))
            }
        }
    }

    private fun seekTo(fraction: Float) {
        if (currentState.durationSeconds == 0) return
        seekToMillis((fraction.coerceIn(0f, 1f) * currentState.durationSeconds * 1000).toLong())
    }

    private fun seekToMillis(positionMillis: Long) {
        val target = positionMillis.coerceIn(0, currentState.durationSeconds * 1000L)
        setState { copy(positionMillis = target, seek = SeekRequest(target, ++nextSeekId)) }
    }

    private fun apply(id: String) {
        val target = currentState.suggestions.firstOrNull { it.suggestion.id == id } ?: return
        if (target.applied) return
        setState {
            copy(
                suggestions = suggestions.map { if (it.suggestion.id == id) it.copy(applied = true) else it },
                history = history + id,
            )
        }
    }

    private fun undo() {
        val last = currentState.history.lastOrNull() ?: return
        setState {
            copy(
                suggestions = suggestions.map { if (it.suggestion.id == last) it.copy(applied = false) else it },
                history = history.dropLast(1),
            )
        }
    }

    /** Puts one of several Shorts in the player, from the start. */
    private fun playShort(index: Int) {
        val clip = currentState.report?.shorts?.firstOrNull { it.index == index } ?: return
        pause()
        viewModelScope.launch {
            val source = try {
                media.sourceFor(clip.mediaId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (source == null) {
                sendEffect(EditorEffect.ShowMessage(Strings.Editor.VIDEO_LOAD_FAILED))
                return@launch
            }
            setState {
                copy(
                    video = source,
                    playingShort = index,
                    positionMillis = 0,
                    durationSeconds = clip.seconds.toInt().coerceAtLeast(1),
                    captions = emptyList(),
                    showCaptions = false,
                    aspectRatio = com.clipforge.app.domain.model.AspectRatio.Portrait,
                    isPlaying = true,
                )
            }
        }
    }

    /** Saves Shorts to the gallery one after another; with [share], opens the share sheet for it. */
    private fun saveShorts(indexes: List<Int>, share: Boolean) {
        val repo = exports ?: return
        val clips = currentState.report?.shorts.orEmpty().filter { it.index in indexes && it.index !in currentState.savingShorts }
        if (clips.isEmpty()) return
        setState { copy(savingShorts = savingShorts + clips.map { it.index }) }
        viewModelScope.launch {
            var saved = 0
            var lastUri: String? = null
            for (clip in clips) {
                repo.saveVideo(clip.mediaId).onSuccess { saved++; lastUri = it }
                setState { copy(savingShorts = savingShorts - clip.index) }
            }
            val uri = lastUri
            when {
                saved == 0 -> sendEffect(EditorEffect.ShowMessage(Strings.Editor.SHORT_SAVE_FAILED))
                share && uri != null -> sendEffect(EditorEffect.ShareVideo(uri, Strings.Editor.shareShortText(clips.first().index)))
                clips.size == 1 -> sendEffect(EditorEffect.ShowMessage(Strings.Editor.savedShort(clips.first().index)))
                else -> sendEffect(EditorEffect.ShowMessage(Strings.Editor.savedShorts(saved)))
            }
        }
    }

    private fun updateEdit() {
        reEdit(currentState.pendingChanges)
    }

    /** Edits again on the server with [changes] (suggestions, or a new description), then shows the progress. */
    private fun reEdit(changes: Map<String, String>) {
        val jobs = editJobs ?: return
        if (changes.isEmpty() || currentState.isUpdating) return
        pause()
        setState { copy(isUpdating = true) }
        viewModelScope.launch {
            val project = projects.getProject(projectId)
            val jobId = try {
                project?.let { jobs.reEdit(it, changes) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            setState { copy(isUpdating = false) }
            if (jobId != null) sendEffect(EditorEffect.OpenProcessing(jobId)) else sendEffect(EditorEffect.ShowMessage(Strings.Editor.REEDIT_FAILED))
        }
    }

    private fun delete() {
        setState { copy(confirmDelete = false) }
        pause()
        viewModelScope.launch {
            try {
                projects.deleteProject(projectId)
                sendEffect(EditorEffect.Closed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendEffect(EditorEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            }
        }
    }

    private fun play() {
        if (currentState.durationSeconds == 0) return
        val atEnd = currentState.positionMillis >= currentState.durationSeconds * 1000L
        if (currentState.video != null) {
            // A real player: it plays when isPlaying is true and reports its position back.
            setState { copy(isPlaying = true, seek = if (atEnd) SeekRequest(0, ++nextSeekId) else seek, positionMillis = if (atEnd) 0 else positionMillis) }
            return
        }
        // No video: simulate playback, one second per second.
        if (atEnd) setState { copy(positionMillis = 0) }
        setState { copy(isPlaying = true) }
        playback?.cancel()
        playback = viewModelScope.launch {
            while (isActive && currentState.positionMillis < currentState.durationSeconds * 1000L) {
                delay(1000)
                setState { copy(positionMillis = positionMillis + 1000) }
            }
            setState { copy(isPlaying = false) }
        }
    }

    private fun pause() {
        playback?.cancel()
        playback = null
        setState { copy(isPlaying = false) }
    }
}
