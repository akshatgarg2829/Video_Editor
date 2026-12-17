package com.clipforge.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.CaptionLook
import com.clipforge.app.domain.model.CaptionMode
import com.clipforge.app.domain.model.CaptionPosition
import com.clipforge.app.domain.model.EditTimeline
import com.clipforge.app.domain.model.MusicMood
import com.clipforge.app.domain.model.OverlayPreset
import com.clipforge.app.domain.model.StudioTimeline
import com.clipforge.app.domain.usecase.TimelineEditing
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.platform.VideoPlayer
import com.clipforge.app.ui.components.CollectEffects
import com.clipforge.app.presentation.studio.StudioEffect
import com.clipforge.app.presentation.studio.StudioEvent
import com.clipforge.app.presentation.studio.StudioTab
import com.clipforge.app.presentation.studio.StudioUiState
import com.clipforge.app.presentation.studio.StudioViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.components.CfTextField
import com.clipforge.app.ui.components.ChoicePills
import com.clipforge.app.ui.components.FieldLabel
import com.clipforge.app.ui.components.FilterChips
import com.clipforge.app.ui.components.HeaderIconButton
import com.clipforge.app.ui.components.LocalSnackbarHostState
import com.clipforge.app.ui.components.PrimaryButton
import com.clipforge.app.ui.components.RemoteImage
import com.clipforge.app.ui.components.SecondaryButton
import com.clipforge.app.ui.components.StatusBadge
import com.clipforge.app.ui.components.pressable
import com.clipforge.app.ui.theme.CfColors
import kotlin.math.roundToInt

@Composable
fun StudioRoute(viewModel: StudioViewModel, onBack: () -> Unit, onOpenProcessing: (String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    var seekTo by remember { mutableStateOf<Long?>(null) }
    var seekId by remember { mutableIntStateOf(0) }
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is StudioEffect.OpenProcessing -> onOpenProcessing(effect.jobId)
            is StudioEffect.ShowMessage -> snackbar.showSnackbar(effect.message)
            is StudioEffect.SeekTo -> {
                seekTo = (effect.seconds * 1000).toLong()
                seekId++
            }
        }
    }
    StudioScreen(state, viewModel::onEvent, onBack, seekTo, seekId)
}

@Composable
fun StudioScreen(state: StudioUiState, onEvent: (StudioEvent) -> Unit, onBack: () -> Unit, seekTo: Long? = null, seekId: Int = 0) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            HeaderIconButton(Icons.AutoMirrored.Rounded.ArrowBack, Strings.Common.BACK, onBack)
            Spacer(Modifier.width(10.dp))
            Text(Strings.Studio.TITLE, style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary, modifier = Modifier.weight(1f))
            HeaderIconButton(Icons.AutoMirrored.Rounded.Undo, Strings.Editor.UNDO, { onEvent(StudioEvent.Undo) }, enabled = state.canUndo)
            Spacer(Modifier.width(8.dp))
            HeaderIconButton(Icons.AutoMirrored.Rounded.Redo, Strings.Studio.REDO, { onEvent(StudioEvent.Redo) }, enabled = state.canRedo)
            Spacer(Modifier.width(8.dp))
            HeaderIconButton(Icons.Rounded.History, Strings.Studio.VERSIONS, { onEvent(StudioEvent.OpenVersions) })
        }
        val studio = state.studio
        val timeline = state.timeline
        when {
            state.isLoading -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CfColors.PrimaryText) }
            studio == null || timeline == null -> Column(Modifier.fillMaxWidth().weight(1f).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(state.error ?: Strings.Errors.REQUEST_FAILED, style = MaterialTheme.typography.bodyLarge, color = CfColors.TextSecondary)
                SecondaryButton(Strings.Common.TRY_AGAIN, { onEvent(StudioEvent.Retry) })
            }
            else -> {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    StudioPlayer(state, studio, onEvent, seekTo, seekId)
                    FootageOverview(studio, timeline, state.selectedClip)
                    ClipStrip(timeline, state.selectedClip) { onEvent(StudioEvent.SelectClip(it)) }
                    FilterChips(StudioTab.entries, state.tab, { it.label }) { onEvent(StudioEvent.SelectTab(it)) }
                    when (state.tab) {
                        StudioTab.Clips -> ClipsPanel(timeline, state.selectedClip, onEvent)
                        StudioTab.Captions -> CaptionsPanel(state, timeline, onEvent)
                        StudioTab.Text -> TextPanel(timeline, onEvent)
                        StudioTab.Music -> MusicPanel(timeline, onEvent)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(
                        if (state.isDirty) Strings.Studio.renderNote(formatDuration(timeline.outputSeconds.roundToInt())) else Strings.Studio.NO_CHANGES_YET,
                        style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton(Strings.Studio.RENDER, { onEvent(StudioEvent.Render) }, enabled = state.isDirty, loading = state.isRendering)
                }
            }
        }
    }
    if (state.showVersions) VersionsDialog(state, onEvent)
}

@Composable
private fun StudioPlayer(state: StudioUiState, studio: StudioTimeline, onEvent: (StudioEvent) -> Unit, seekTo: Long?, seekId: Int) {
    var playing by remember { mutableStateOf(false) }
    val ratio = when (studio.aspectRatio) {
        AspectRatio.Landscape -> 16f / 9f
        AspectRatio.Portrait -> 9f / 16f
        AspectRatio.Square -> 1f
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    // Shorts are tall: limit the height so the timeline stays on screen.
                    .heightIn(max = 360.dp)
                    .aspectRatio(ratio)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black),
            ) {
                val url = state.playerUrl
                if (url != null) {
                    VideoPlayer(
                        url = url,
                        playing = playing,
                        seekToMillis = seekTo,
                        seekId = seekId,
                        onProgress = { position, _ -> onEvent(StudioEvent.Playhead(position / 1000.0)) },
                        onEnded = { playing = false },
                        onPausedBySystem = { playing = false },
                        onError = { playing = false },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    Modifier.align(Alignment.Center).size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))
                        .pressable(CircleShape) { playing = !playing },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) Strings.Editor.PAUSE else Strings.Editor.PLAY, tint = Color.White)
                }
                Text(
                    if (state.showBefore) Strings.Studio.BEFORE else Strings.Studio.AFTER,
                    color = Color.White, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatDuration(state.playheadSeconds.roundToInt()), style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary, modifier = Modifier.weight(1f))
            ChoicePillsSmall(listOf(false, true), state.showBefore, { if (it) Strings.Studio.BEFORE else Strings.Studio.AFTER }) {
                if (it != state.showBefore) onEvent(StudioEvent.ToggleBefore)
            }
        }
        if (state.isDirty) Text(Strings.Studio.PREVIEW_NOTE, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
    }
}

/** The whole footage: filmstrip pictures, the sound wave, and which parts the edit keeps (bright) or cuts (dim). */
@Composable
private fun FootageOverview(studio: StudioTimeline, timeline: EditTimeline, selected: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(Strings.Studio.footage(formatDuration(studio.sourceSeconds.roundToInt()), formatDuration(timeline.outputSeconds.roundToInt())))
        Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(10.dp)).background(CfColors.Elevated)) {
            studio.filmstripUrl?.let { RemoteImage(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
            Canvas(Modifier.fillMaxSize()) {
                val total = studio.sourceSeconds.coerceAtLeast(0.1)
                // Dim everything, then light up what's kept.
                drawRect(Color.Black.copy(alpha = 0.62f))
                timeline.clips.forEachIndexed { i, c ->
                    val x = (c.start / total * size.width).toFloat()
                    val w = ((c.end - c.start) / total * size.width).toFloat().coerceAtLeast(2f)
                    drawRect(if (i == selected) CfColors.Primary.copy(alpha = 0.45f) else CfColors.Primary.copy(alpha = 0.18f), Offset(x, 0f), Size(w, size.height))
                    if (i == selected) drawRect(CfColors.PrimaryText, Offset(x, size.height - 4f), Size(w, 4f))
                }
                // The sound wave along the bottom.
                val wave = studio.waveform
                if (wave.isNotEmpty()) {
                    val step = size.width / wave.size
                    wave.forEachIndexed { i, v ->
                        val h = v * size.height * 0.5f
                        drawRect(Color.White.copy(alpha = 0.55f), Offset(i * step, size.height - h), Size(step.coerceAtLeast(1f), h))
                    }
                }
            }
        }
    }
}

/** The edit's clips in order; tap one to change it. Widths follow how long each plays. */
@Composable
private fun ClipStrip(timeline: EditTimeline, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        timeline.clips.forEachIndexed { i, clip ->
            val on = i == selected
            Column(
                Modifier
                    .width((40 + clip.outputLength * 8).coerceIn(56.0, 180.0).dp)
                    .pressable(RoundedCornerShape(10.dp)) { onSelect(i) }
                    .background(if (on) CfColors.PrimaryStrong else CfColors.Surface)
                    .border(1.dp, if (on) CfColors.PrimaryText else CfColors.Border, RoundedCornerShape(10.dp))
                    .padding(8.dp),
            ) {
                Text("${i + 1}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = CfColors.TextPrimary)
                Text(formatSeconds(clip.outputLength), style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary, maxLines = 1)
                if (clip.speed != 1.0) Text(speedLabel(clip.speed), style = MaterialTheme.typography.labelSmall, color = CfColors.Amber)
            }
        }
    }
}

@Composable
private fun ClipsPanel(timeline: EditTimeline, index: Int, onEvent: (StudioEvent) -> Unit) {
    val clip = timeline.clips.getOrNull(index) ?: return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            Strings.Studio.clipInfo(index + 1, formatSeconds(clip.start), formatSeconds(clip.end), formatSeconds(clip.outputLength)),
            style = MaterialTheme.typography.bodyMedium, color = CfColors.TextPrimary,
        )
        FieldLabel(Strings.Studio.TRIM_START)
        NudgeRow { onEvent(StudioEvent.TrimStart(it)) }
        FieldLabel(Strings.Studio.TRIM_END)
        NudgeRow { onEvent(StudioEvent.TrimEnd(it)) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButton(Icons.Rounded.ContentCut, Strings.Studio.SPLIT) { onEvent(StudioEvent.Split) }
            ToolButton(Icons.Rounded.DeleteOutline, Strings.Studio.DELETE) { onEvent(StudioEvent.Delete) }
            ToolButton(Icons.Rounded.ChevronLeft, Strings.Studio.MOVE_EARLIER) { onEvent(StudioEvent.Move(-1)) }
            ToolButton(Icons.Rounded.ChevronRight, Strings.Studio.MOVE_LATER) { onEvent(StudioEvent.Move(1)) }
            ToolButton(Icons.Rounded.ZoomIn, if (clip.zoom > 1.0) Strings.Studio.ZOOM_OFF else Strings.Studio.ZOOM_ON) { onEvent(StudioEvent.ToggleZoom) }
            ToolButton(Icons.Rounded.Add, Strings.Studio.ADD_MORE) { onEvent(StudioEvent.AddMoreAfter) }
        }
        FieldLabel(Strings.Studio.SPEED)
        ChoicePillsSmall(TimelineEditing.SPEEDS, clip.speed, ::speedLabel) { onEvent(StudioEvent.Speed(it)) }
        Text(Strings.Studio.SPLIT_HINT, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
    }
}

@Composable
private fun NudgeRow(onNudge: (Double) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(-1.0, -0.1, 0.1, 1.0).forEach { d ->
            Text(
                (if (d > 0) "+" else "−") + formatSeconds(kotlin.math.abs(d)),
                style = MaterialTheme.typography.labelMedium, color = CfColors.TextPrimary,
                modifier = Modifier.weight(1f).pressable(RoundedCornerShape(10.dp)) { onNudge(d) }
                    .background(CfColors.Elevated).border(1.dp, CfColors.Border, RoundedCornerShape(10.dp)).padding(vertical = 10.dp),
                maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.widthIn(min = 72.dp).pressable(RoundedCornerShape(12.dp), onClick = onClick)
            .background(CfColors.Surface).border(1.dp, CfColors.Border, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = CfColors.TextPrimary, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary, maxLines = 1)
    }
}

@Composable
private fun CaptionsPanel(state: StudioUiState, timeline: EditTimeline, onEvent: (StudioEvent) -> Unit) {
    val look = timeline.captionLook
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FieldLabel(Strings.Studio.CAPTION_STYLE)
        ChoicePills(CaptionMode.entries, timeline.captionMode, ::captionModeLabel) { onEvent(StudioEvent.CaptionModeChanged(it)) }
        if (timeline.captionMode != CaptionMode.None) {
            FieldLabel(Strings.Studio.FONT)
            FilterChips(CaptionLook.FONTS, look.font, { it }) { onEvent(StudioEvent.CaptionLookChanged(look.copy(font = it))) }
            FieldLabel(Strings.Studio.COLOR)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CaptionLook.COLORS.forEach { hex ->
                    val on = hex.equals(look.color, ignoreCase = true)
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(hexColor(hex))
                            .border(if (on) 3.dp else 1.dp, if (on) CfColors.PrimaryText else CfColors.Border, CircleShape)
                            .pressable(CircleShape) { onEvent(StudioEvent.CaptionLookChanged(look.copy(color = hex))) },
                    )
                }
            }
            FieldLabel(Strings.Studio.sizePercent((look.size * 100).roundToInt()))
            CfSlider(look.size.toFloat(), 0.6f..1.8f) { onEvent(StudioEvent.CaptionLookChanged(look.copy(size = (it * 10).roundToInt() / 10.0))) }
            FieldLabel(Strings.Studio.POSITION)
            ChoicePills(CaptionPosition.entries, look.position, ::positionLabel) { onEvent(StudioEvent.CaptionLookChanged(look.copy(position = it))) }
        }
        FieldLabel(Strings.Studio.CAPTION_LINES)
        val lines = state.captionLines
        if (state.trainingEnabled && lines.isNotEmpty()) {
            SecondaryButton(Strings.Studio.CONFIRM_CAPTIONS, { onEvent(StudioEvent.ConfirmCaptions) }, Modifier.fillMaxWidth(), loading = state.isConfirming)
            Text(Strings.Studio.CONFIRM_NOTE, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
        }
        if (lines.isEmpty()) {
            Text(Strings.Studio.NO_SPEECH, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
        }
        // Edits are keyed by the original line, so look the original up by its times.
        val originals = state.studio?.captions.orEmpty()
        lines.take(200).forEachIndexed { i, line ->
            val original = originals.getOrNull(i) ?: line
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(formatSeconds(line.start), style = MaterialTheme.typography.labelSmall, color = CfColors.TextTertiary)
                CfTextField(line.text, { onEvent(StudioEvent.CaptionText(original, it)) }, singleLine = false, placeholder = Strings.Studio.HIDDEN_LINE)
            }
        }
    }
}

@Composable
private fun TextPanel(timeline: EditTimeline, onEvent: (StudioEvent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FieldLabel(Strings.Studio.ADD_TEXT)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OverlayPreset.entries.forEach { p -> ToolButton(Icons.Rounded.Add, presetLabel(p)) { onEvent(StudioEvent.AddOverlay(p)) } }
        }
        Text(Strings.Studio.TEXT_HINT, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
        timeline.overlays.forEachIndexed { i, o ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CfColors.Surface).border(1.dp, CfColors.Border, RoundedCornerShape(14.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusBadge(presetLabel(o.preset), CfColors.PrimaryText)
                    Spacer(Modifier.width(8.dp))
                    Text(Strings.Studio.overlayTime(formatSeconds(o.start), formatSeconds(o.end)), style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.Close, Strings.Studio.REMOVE, tint = CfColors.TextSecondary, modifier = Modifier.size(28.dp).pressable(CircleShape) { onEvent(StudioEvent.RemoveOverlay(i)) }.padding(4.dp))
                }
                CfTextField(o.text, { onEvent(StudioEvent.OverlayText(i, it)) })
                FilterChips(OverlayPreset.entries, o.preset, ::presetLabel) { onEvent(StudioEvent.OverlayPresetChanged(i, it)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SecondaryButton(Strings.Studio.START_HERE, { onEvent(StudioEvent.OverlayToPlayhead(i)) })
                    ChoicePillsSmall(listOf(2.0, 3.0, 5.0), (o.end - o.start).let { d -> listOf(2.0, 3.0, 5.0).minBy { kotlin.math.abs(it - d) } }, { formatSeconds(it) }) {
                        onEvent(StudioEvent.OverlayLength(i, it))
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicPanel(timeline: EditTimeline, onEvent: (StudioEvent) -> Unit) {
    val music = timeline.music
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FieldLabel(Strings.Studio.MUSIC_MOOD)
        ChoicePills(MusicMood.entries, music.mood, ::moodLabel) { onEvent(StudioEvent.MusicMoodChanged(it)) }
        if (music.mood != MusicMood.None) {
            FieldLabel(Strings.Studio.volumePercent((music.volume * 100).roundToInt()))
            CfSlider(music.volume.toFloat(), 0f..1f) { onEvent(StudioEvent.MusicVolume((it * 20).roundToInt() / 20.0)) }
            Text(Strings.Studio.musicStarts(formatSeconds(music.start)), style = MaterialTheme.typography.bodyMedium, color = CfColors.TextPrimary)
            SecondaryButton(Strings.Studio.START_MUSIC_HERE, { onEvent(StudioEvent.MusicStartsHere) }, modifier = Modifier.fillMaxWidth())
            Text(Strings.Studio.MUSIC_NOTE, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
        }
    }
}

@Composable
private fun VersionsDialog(state: StudioUiState, onEvent: (StudioEvent) -> Unit) {
    AlertDialog(
        onDismissRequest = { onEvent(StudioEvent.CloseVersions) },
        containerColor = CfColors.Surface,
        title = { Text(Strings.Studio.VERSIONS, color = CfColors.TextPrimary) },
        text = {
            if (state.isLoadingVersions) {
                Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CfColors.PrimaryText) }
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state.versions.isEmpty()) Text(Strings.Studio.NO_VERSIONS, color = CfColors.TextSecondary)
                    state.versions.forEach { v ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CfColors.Elevated).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(v.label, style = MaterialTheme.typography.titleSmall, color = CfColors.TextPrimary)
                                Text("${v.timeLabel} · ${formatDuration(v.durationSeconds)}", style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
                                if (v.detail.isNotBlank()) Text(v.detail, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            if (v.current) {
                                StatusBadge(Strings.Studio.CURRENT, CfColors.Success)
                            } else {
                                TextButton(onClick = { onEvent(StudioEvent.RestoreVersion(v.id)) }) { Text(Strings.Studio.USE_THIS, color = CfColors.PrimaryText) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onEvent(StudioEvent.CloseVersions) }) { Text(Strings.Common.CLOSE, color = CfColors.PrimaryText) } },
    )
}

/** Compact pills that size to their text (for speeds, lengths and Before/After). */
@Composable
private fun <T> ChoicePillsSmall(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { option ->
            val on = option == selected
            Text(
                label(option),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = if (on) CfColors.OnColor else CfColors.TextSecondary,
                modifier = Modifier.pressable(RoundedCornerShape(10.dp)) { onSelect(option) }
                    .background(if (on) CfColors.PrimaryStrong else CfColors.Surface)
                    .border(1.dp, if (on) CfColors.PrimaryStrong else CfColors.BorderStrong, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
internal fun CfSlider(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Slider(
        value = value.coerceIn(range),
        onValueChange = onChange,
        valueRange = range,
        colors = SliderDefaults.colors(thumbColor = CfColors.PrimaryText, activeTrackColor = CfColors.Primary, inactiveTrackColor = CfColors.Elevated),
    )
}

private fun formatSeconds(s: Double): String {
    val tenths = (s * 10).roundToInt()
    val minutes = tenths / 600
    val secs = (tenths % 600) / 10.0
    return if (minutes > 0) "$minutes:${if (secs < 10) "0" else ""}${secs.toString().take(4)}" else "${(tenths / 10.0)}s"
}

private fun speedLabel(speed: Double) = (if (speed == speed.roundToInt().toDouble()) speed.roundToInt().toString() else speed.toString()) + "×"

private fun captionModeLabel(m: CaptionMode) = when (m) {
    CaptionMode.Auto -> Strings.Studio.CAPTIONS_AUTO
    CaptionMode.Bold -> Strings.Studio.CAPTIONS_BOLD
    CaptionMode.Classic -> Strings.Studio.CAPTIONS_CLASSIC
    CaptionMode.None -> Strings.Studio.CAPTIONS_OFF
}

private fun positionLabel(p: CaptionPosition) = when (p) {
    CaptionPosition.Bottom -> Strings.Studio.POSITION_BOTTOM
    CaptionPosition.Middle -> Strings.Studio.POSITION_MIDDLE
    CaptionPosition.Top -> Strings.Studio.POSITION_TOP
}

internal fun presetLabel(p: OverlayPreset) = when (p) {
    OverlayPreset.Title -> Strings.Studio.PRESET_TITLE
    OverlayPreset.Subscribe -> Strings.Studio.PRESET_SUBSCRIBE
    OverlayPreset.LowerThird -> Strings.Studio.PRESET_LOWER_THIRD
    OverlayPreset.Arrow -> Strings.Studio.PRESET_ARROW
    OverlayPreset.Label -> Strings.Studio.PRESET_LABEL
}

private fun moodLabel(m: MusicMood) = when (m) {
    MusicMood.None -> Strings.Studio.MUSIC_NONE
    MusicMood.Energetic -> Strings.Studio.MUSIC_ENERGETIC
    MusicMood.Chill -> Strings.Studio.MUSIC_CHILL
    MusicMood.Calm -> Strings.Studio.MUSIC_CALM
}

private fun hexColor(hex: String): Color = Color(("FF" + hex.removePrefix("#")).toLong(16))
