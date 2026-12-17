package com.clipforge.app.presentation.studio

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.CaptionLine
import com.clipforge.app.domain.model.CaptionLook
import com.clipforge.app.domain.model.CaptionMode
import com.clipforge.app.domain.model.EditTimeline
import com.clipforge.app.domain.model.EditVersion
import com.clipforge.app.domain.model.MusicMood
import com.clipforge.app.domain.model.OverlayPreset
import com.clipforge.app.domain.model.StudioTimeline
import com.clipforge.app.domain.model.TextOverlay
import com.clipforge.app.domain.repository.StudioRepository
import com.clipforge.app.domain.usecase.History
import com.clipforge.app.domain.usecase.TimelineEditing
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class StudioTab(val label: String) {
    Clips(Strings.Studio.TAB_CLIPS),
    Captions(Strings.Studio.TAB_CAPTIONS),
    Text(Strings.Studio.TAB_TEXT),
    Music(Strings.Studio.TAB_MUSIC),
}

data class StudioUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val studio: StudioTimeline? = null,
    /** The edit as the user is changing it. */
    val timeline: EditTimeline? = null,
    val selectedClip: Int = 0,
    val tab: StudioTab = StudioTab.Clips,
    /** Shows the original footage instead of the edit. */
    val showBefore: Boolean = false,
    /** Where the player is, in seconds of what it shows (footage when [showBefore], else the edit). */
    val playheadSeconds: Double = 0.0,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isRendering: Boolean = false,
    val versions: List<EditVersion> = emptyList(),
    val showVersions: Boolean = false,
    val isLoadingVersions: Boolean = false,
    /** This account collects caption training data: show "These captions are correct". */
    val trainingEnabled: Boolean = false,
    val isConfirming: Boolean = false,
) {
    /** Changed since it was loaded (or last rendered). */
    val isDirty: Boolean get() = studio != null && timeline != null && timeline != studio.timeline
    val playerUrl: String? get() = if (showBefore) studio?.sourceUrl else studio?.editUrl ?: studio?.sourceUrl
    /** Caption lines with the user's corrections shown. */
    val captionLines: List<CaptionLine>
        get() {
            val lines = studio?.captions.orEmpty()
            val edits = timeline?.captionEdits.orEmpty()
            return lines.map { line -> edits.firstOrNull { it.start == line.start && it.end == line.end } ?: line }
        }
}

sealed interface StudioEvent {
    data object Retry : StudioEvent
    data class SelectTab(val tab: StudioTab) : StudioEvent
    data class SelectClip(val index: Int) : StudioEvent
    data class TrimStart(val delta: Double) : StudioEvent
    data class TrimEnd(val delta: Double) : StudioEvent
    data object Split : StudioEvent
    data object Delete : StudioEvent
    data class Move(val by: Int) : StudioEvent
    data class Speed(val speed: Double) : StudioEvent
    data object ToggleZoom : StudioEvent
    data object AddMoreAfter : StudioEvent
    data class CaptionText(val line: CaptionLine, val text: String) : StudioEvent
    data class CaptionModeChanged(val mode: CaptionMode) : StudioEvent
    data class CaptionLookChanged(val look: CaptionLook) : StudioEvent
    data class AddOverlay(val preset: OverlayPreset) : StudioEvent
    data class OverlayText(val index: Int, val text: String) : StudioEvent
    data class OverlayPresetChanged(val index: Int, val preset: OverlayPreset) : StudioEvent
    /** Moves text item [index] to start at the playhead (keeping its length). */
    data class OverlayToPlayhead(val index: Int) : StudioEvent
    data class OverlayLength(val index: Int, val seconds: Double) : StudioEvent
    data class RemoveOverlay(val index: Int) : StudioEvent
    data class MusicMoodChanged(val mood: MusicMood) : StudioEvent
    data class MusicVolume(val volume: Double) : StudioEvent
    data object MusicStartsHere : StudioEvent
    data object ToggleBefore : StudioEvent
    data class Playhead(val seconds: Double) : StudioEvent
    data object Undo : StudioEvent
    data object Redo : StudioEvent
    data object Render : StudioEvent
    data object OpenVersions : StudioEvent
    data object CloseVersions : StudioEvent
    data class RestoreVersion(val id: String) : StudioEvent
    /** Keep every caption line of this version as training data. */
    data object ConfirmCaptions : StudioEvent
}

sealed interface StudioEffect {
    data class OpenProcessing(val jobId: String) : StudioEffect
    data class ShowMessage(val message: String) : StudioEffect
    /** Jump the player to this second of what it shows. */
    data class SeekTo(val seconds: Double) : StudioEffect
}

/**
 * The hand editor: the edit's clips on a timeline (trim, split, delete, reorder, speed, zoom),
 * caption corrections and look, text items, music, undo/redo, versions and before/after.
 * Nothing is rendered until the user taps Render; then the server makes a new version.
 */
class StudioViewModel(
    private val projectId: String,
    private val studio: StudioRepository,
    trainingEnabled: Boolean = false,
) : MviViewModel<StudioUiState, StudioEvent, StudioEffect>(StudioUiState(trainingEnabled = trainingEnabled)) {

    private var history: History<EditTimeline>? = null

    init {
        load()
    }

    override fun onEvent(event: StudioEvent) {
        val t = currentState.timeline
        val i = currentState.selectedClip
        val source = currentState.studio?.sourceSeconds ?: 0.0
        when (event) {
            StudioEvent.Retry -> load()
            is StudioEvent.SelectTab -> setState { copy(tab = event.tab) }
            is StudioEvent.SelectClip -> selectClip(event.index)
            is StudioEvent.TrimStart -> edit { TimelineEditing.trimStart(it, i, event.delta) }
            is StudioEvent.TrimEnd -> edit { TimelineEditing.trimEnd(it, i, event.delta, source) }
            StudioEvent.Split -> edit { TimelineEditing.split(it, i, playheadInFootage()) }
            StudioEvent.Delete -> {
                if ((t?.clips?.size ?: 0) <= 1) sendEffect(StudioEffect.ShowMessage(Strings.Studio.KEEP_ONE_CLIP)) else edit { TimelineEditing.delete(it, i) }
            }
            is StudioEvent.Move -> {
                edit { TimelineEditing.move(it, i, event.by) }
                setState { copy(selectedClip = (i + event.by).coerceIn(0, (timeline?.clips?.lastIndex ?: 0))) }
            }
            is StudioEvent.Speed -> edit { TimelineEditing.setSpeed(it, i, event.speed) }
            StudioEvent.ToggleZoom -> edit { TimelineEditing.toggleZoom(it, i) }
            StudioEvent.AddMoreAfter -> edit { TimelineEditing.addAfter(it, i, 3.0, source) }
            is StudioEvent.CaptionText -> edit { TimelineEditing.editCaption(it, event.line, event.text) }
            is StudioEvent.CaptionModeChanged -> edit { it.copy(captionMode = event.mode) }
            is StudioEvent.CaptionLookChanged -> edit { it.copy(captionLook = event.look) }
            is StudioEvent.AddOverlay -> edit {
                val start = outputPlayhead()
                TimelineEditing.addOverlay(it, TextOverlay(defaultText(event.preset), start, start + 3.0, event.preset))
            }
            is StudioEvent.OverlayText -> edit { TimelineEditing.updateOverlay(it, event.index) { o -> o.copy(text = event.text) } }
            is StudioEvent.OverlayPresetChanged -> edit { TimelineEditing.updateOverlay(it, event.index) { o -> o.copy(preset = event.preset) } }
            is StudioEvent.OverlayToPlayhead -> edit {
                val start = outputPlayhead()
                TimelineEditing.updateOverlay(it, event.index) { o -> o.copy(start = start, end = start + (o.end - o.start)) }
            }
            is StudioEvent.OverlayLength -> edit { TimelineEditing.updateOverlay(it, event.index) { o -> o.copy(end = o.start + event.seconds) } }
            is StudioEvent.RemoveOverlay -> edit { TimelineEditing.removeOverlay(it, event.index) }
            is StudioEvent.MusicMoodChanged -> edit { it.copy(music = it.music.copy(mood = event.mood)) }
            is StudioEvent.MusicVolume -> edit { it.copy(music = it.music.copy(volume = event.volume.coerceIn(0.0, 1.0))) }
            StudioEvent.MusicStartsHere -> edit { it.copy(music = it.music.copy(start = outputPlayhead())) }
            StudioEvent.ToggleBefore -> setState { copy(showBefore = !showBefore, playheadSeconds = 0.0) }
            is StudioEvent.Playhead -> setState { copy(playheadSeconds = event.seconds) }
            StudioEvent.Undo -> history?.let { h -> h.undo(); setFromHistory(h) }
            StudioEvent.Redo -> history?.let { h -> h.redo(); setFromHistory(h) }
            StudioEvent.Render -> render()
            StudioEvent.OpenVersions -> openVersions()
            StudioEvent.CloseVersions -> setState { copy(showVersions = false) }
            is StudioEvent.RestoreVersion -> restore(event.id)
            StudioEvent.ConfirmCaptions -> confirmCaptions()
        }
    }

    private fun load() {
        setState { copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val loaded = studio.timeline(projectId)
                history = History(loaded.timeline)
                setState {
                    copy(
                        isLoading = false, studio = loaded, timeline = loaded.timeline,
                        selectedClip = selectedClip.coerceIn(0, (loaded.timeline.clips.lastIndex).coerceAtLeast(0)),
                        canUndo = false, canRedo = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setState { copy(isLoading = false, error = e.message ?: Strings.Errors.REQUEST_FAILED) }
            }
        }
    }

    private fun edit(change: (EditTimeline) -> EditTimeline) {
        val h = history ?: return
        val next = change(h.current)
        h.push(next)
        setFromHistory(h)
    }

    private fun setFromHistory(h: History<EditTimeline>) = setState {
        copy(timeline = h.current, canUndo = h.canUndo, canRedo = h.canRedo, selectedClip = selectedClip.coerceIn(0, h.current.clips.lastIndex.coerceAtLeast(0)))
    }

    private fun selectClip(index: Int) {
        val t = currentState.timeline ?: return
        if (index !in t.clips.indices) return
        setState { copy(selectedClip = index) }
        // Show where it is: its start in the footage (Before) or in the edit (After, when unchanged).
        val at = if (currentState.showBefore) t.clips[index].start else t.outputStartOf(index)
        sendEffect(StudioEffect.SeekTo(at))
    }

    /** The playhead as a second of the footage, when it's inside the selected clip. */
    private fun playheadInFootage(): Double? {
        val s = currentState
        val t = s.timeline ?: return null
        return if (s.showBefore) s.playheadSeconds else TimelineEditing.toSource(s.studio?.timeline ?: t, s.playheadSeconds)?.second
    }

    /** The playhead as a second of the edit (text items and music are placed on the edit). */
    private fun outputPlayhead(): Double {
        val s = currentState
        val t = s.timeline ?: return 0.0
        return if (s.showBefore) TimelineEditing.toOutput(t, s.playheadSeconds) ?: 0.0 else s.playheadSeconds.coerceAtMost(t.outputSeconds)
    }

    private fun defaultText(preset: OverlayPreset) = when (preset) {
        OverlayPreset.Subscribe -> Strings.Studio.DEFAULT_SUBSCRIBE
        OverlayPreset.Arrow -> Strings.Studio.DEFAULT_ARROW
        OverlayPreset.LowerThird -> Strings.Studio.DEFAULT_LOWER_THIRD
        else -> Strings.Studio.DEFAULT_TITLE
    }

    private fun render() {
        val t = currentState.timeline ?: return
        if (currentState.isRendering) return
        if (!currentState.isDirty) {
            sendEffect(StudioEffect.ShowMessage(Strings.Studio.NOTHING_CHANGED))
            return
        }
        setState { copy(isRendering = true) }
        viewModelScope.launch {
            try {
                val jobId = studio.renderManual(projectId, t)
                setState { copy(isRendering = false) }
                sendEffect(StudioEffect.OpenProcessing(jobId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setState { copy(isRendering = false) }
                sendEffect(StudioEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            }
        }
    }

    private fun openVersions() {
        setState { copy(showVersions = true, isLoadingVersions = true) }
        viewModelScope.launch {
            try {
                val list = studio.versions(projectId)
                setState { copy(versions = list, isLoadingVersions = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setState { copy(isLoadingVersions = false, showVersions = false) }
                sendEffect(StudioEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            }
        }
    }

    private fun confirmCaptions() {
        if (currentState.isConfirming) return
        if (currentState.isDirty) {
            sendEffect(StudioEffect.ShowMessage(Strings.Studio.RENDER_BEFORE_CONFIRM))
            return
        }
        setState { copy(isConfirming = true) }
        viewModelScope.launch {
            try {
                val stats = studio.confirmCaptions(projectId)
                sendEffect(StudioEffect.ShowMessage(Strings.Studio.confirmed(stats.samples, (stats.seconds / 60).toInt())))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendEffect(StudioEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            } finally {
                setState { copy(isConfirming = false) }
            }
        }
    }

    private fun restore(id: String) {
        viewModelScope.launch {
            try {
                studio.restoreVersion(projectId, id)
                setState { copy(showVersions = false) }
                sendEffect(StudioEffect.ShowMessage(Strings.Studio.VERSION_RESTORED))
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendEffect(StudioEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            }
        }
    }
}

