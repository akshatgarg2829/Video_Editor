package com.clipforge.app.presentation.editor

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.AiSuggestion
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class EditorTool(val label: String) { AI(Strings.Editor.TOOL_AI), Trim(Strings.Editor.TOOL_TRIM), Captions(Strings.Editor.TOOL_CAPTIONS), Music(Strings.Editor.TOOL_MUSIC), Text(Strings.Editor.TOOL_TEXT), Crop(Strings.Editor.TOOL_CROP) }

data class SuggestionUi(val suggestion: AiSuggestion, val applied: Boolean)

data class EditorUiState(
    val isLoading: Boolean = true,
    val title: String = "",
    val subtitle: String = "",
    val durationSeconds: Int = 0,
    val positionSeconds: Int = 0,
    val isPlaying: Boolean = false,
    val selectedTool: EditorTool = EditorTool.AI,
    val suggestions: List<SuggestionUi> = emptyList(),
    /** Suggestion ids in the order they were applied, newest last. */
    val history: List<String> = emptyList(),
    val stillRendering: Boolean = false,
    val notFound: Boolean = false,
) {
    val canUndo: Boolean get() = history.isNotEmpty()
    val remainingSuggestions: Int get() = suggestions.count { !it.applied }
    val timeLabel: String get() = Strings.Editor.time(formatDuration(positionSeconds), formatDuration(durationSeconds))
    val playheadFraction: Float get() = if (durationSeconds == 0) 0f else positionSeconds.toFloat() / durationSeconds
}

sealed interface EditorEvent {
    data object TogglePlay : EditorEvent
    data class ToolSelected(val tool: EditorTool) : EditorEvent
    data class ApplySuggestion(val id: String) : EditorEvent
    data object Undo : EditorEvent
    data object ExportClicked : EditorEvent
}

sealed interface EditorEffect {
    data class OpenExport(val projectId: String) : EditorEffect
    data class ShowMessage(val message: String) : EditorEffect
}

class EditorViewModel(
    private val projectId: String,
    private val projects: ProjectRepository,
) : MviViewModel<EditorUiState, EditorEvent, EditorEffect>(EditorUiState()) {

    private var playback: Job? = null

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
                    subtitle = Strings.Editor.savedSubtitle(formatDuration(project.durationSeconds), formatDuration(project.sourceDurationSeconds)),
                    durationSeconds = project.durationSeconds,
                    stillRendering = project.status == ProjectStatus.Editing,
                )
            }
            val suggestions = projects.getSuggestions(projectId)
            setState { copy(isLoading = false, suggestions = suggestions.map { SuggestionUi(it, applied = false) }) }
        }
    }

    override fun onEvent(event: EditorEvent) {
        when (event) {
            EditorEvent.TogglePlay -> if (currentState.isPlaying) pause() else play()
            is EditorEvent.ToolSelected -> {
                setState { copy(selectedTool = event.tool) }
                if (event.tool != EditorTool.AI) {
                    sendEffect(EditorEffect.ShowMessage(Strings.Editor.toolSoon(event.tool.label)))
                }
            }
            is EditorEvent.ApplySuggestion -> apply(event.id)
            EditorEvent.Undo -> undo()
            EditorEvent.ExportClicked -> {
                pause()
                sendEffect(EditorEffect.OpenExport(projectId))
            }
        }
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

    /** Simulated playback until a real player (ExoPlayer / AVPlayer) is wired in. */
    private fun play() {
        if (currentState.durationSeconds == 0) return
        if (currentState.positionSeconds >= currentState.durationSeconds) setState { copy(positionSeconds = 0) }
        setState { copy(isPlaying = true) }
        playback?.cancel()
        playback = viewModelScope.launch {
            while (isActive && currentState.positionSeconds < currentState.durationSeconds) {
                delay(1000)
                setState { copy(positionSeconds = positionSeconds + 1) }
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
