package com.clipforge.app.ui.screens

import com.clipforge.app.presentation.export.ExportSuccess
import com.clipforge.app.ui.components.Motion
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import com.clipforge.app.ui.components.HapticOnChange
import com.clipforge.app.ui.components.pressable
import com.clipforge.app.ui.components.animatedColor
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.togetherWith
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.clipforge.app.platform.VideoPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipforge.app.domain.model.Destination
import com.clipforge.app.domain.model.FrameRate
import com.clipforge.app.domain.model.VideoQuality
import com.clipforge.app.presentation.editor.EditorEffect
import com.clipforge.app.presentation.editor.EditorEvent
import com.clipforge.app.presentation.editor.EditorTool
import com.clipforge.app.ui.components.LinkText
import com.clipforge.app.ui.components.CfTextField
import com.clipforge.app.ui.components.Meter
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import com.clipforge.app.platform.rememberVideoSharer
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.DeleteOutline
import com.clipforge.app.ui.components.ConfirmDialog
import com.clipforge.app.presentation.editor.CaptionsStatus
import com.clipforge.app.domain.model.Caption
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.ui.components.ToggleRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import com.clipforge.app.presentation.editor.EditorUiState
import com.clipforge.app.presentation.editor.EditorViewModel
import com.clipforge.app.presentation.export.ExportEffect
import com.clipforge.app.presentation.export.ExportEvent
import com.clipforge.app.presentation.export.ExportUiState
import com.clipforge.app.presentation.export.ExportViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.components.ChoicePills
import com.clipforge.app.ui.components.CollectEffects
import com.clipforge.app.ui.components.ErrorText
import com.clipforge.app.ui.components.FieldLabel
import com.clipforge.app.ui.components.GroupedCard
import com.clipforge.app.ui.components.HeaderIconButton
import com.clipforge.app.ui.components.IconTile
import com.clipforge.app.ui.components.SkeletonLine
import com.clipforge.app.ui.components.SkeletonListRows
import com.clipforge.app.ui.components.loadingSemantics
import com.clipforge.app.ui.components.LocalSnackbarHostState
import com.clipforge.app.ui.components.PrimaryButton
import com.clipforge.app.ui.components.RowDivider
import com.clipforge.app.ui.components.ScreenColumn
import com.clipforge.app.ui.components.ScreenHeader
import com.clipforge.app.ui.components.ScreenWithBottomBar
import com.clipforge.app.ui.components.SecondaryButton
import com.clipforge.app.ui.theme.CfBrush
import com.clipforge.app.ui.theme.CfColors
import com.clipforge.app.ui.theme.color
import com.clipforge.app.ui.theme.mark
import com.clipforge.app.ui.theme.thumbnailColors
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Editor

private val EditorTool.icon: ImageVector
    get() = when (this) {
        EditorTool.AI -> Icons.Rounded.AutoAwesome
        EditorTool.Trim -> Icons.Rounded.ContentCut
        EditorTool.Captions -> Icons.Rounded.ClosedCaption
        EditorTool.Music -> Icons.Rounded.MusicNote
        EditorTool.Text -> Icons.Rounded.TextFields
        EditorTool.Crop -> Icons.Rounded.Crop
    }

@Composable
fun EditorRoute(viewModel: EditorViewModel, onBack: () -> Unit, onExport: (String) -> Unit, onOpenProcessing: (String) -> Unit = {}, onOpenStudio: (String) -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val sharer = rememberVideoSharer()
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is EditorEffect.ShareVideo -> sharer.share(effect.uri, null, effect.text)
            is EditorEffect.OpenExport -> onExport(effect.projectId)
            is EditorEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
            is EditorEffect.OpenProcessing -> onOpenProcessing(effect.jobId)
            EditorEffect.Closed -> onBack()
            is EditorEffect.OpenStudio -> onOpenStudio(effect.projectId)
        }
    }
    if (state.confirmDelete) {
        ConfirmDialog(
            title = Strings.Editor.DELETE_TITLE,
            body = Strings.Editor.DELETE_BODY,
            confirmLabel = Strings.Editor.DELETE,
            onConfirm = { viewModel.onEvent(EditorEvent.DeleteConfirmed) },
            onDismiss = { viewModel.onEvent(EditorEvent.DeleteDismissed) },
        )
    }
    state.confirmRemoveSeen?.let { label ->
        ConfirmDialog(
            title = Strings.Editor.removeSeenTitle(label),
            body = Strings.Editor.removeSeenBody(label),
            confirmLabel = Strings.Editor.REMOVE_SEEN,
            onConfirm = { viewModel.onEvent(EditorEvent.RemoveSeenConfirmed) },
            onDismiss = { viewModel.onEvent(EditorEvent.RemoveSeenDismissed) },
        )
    }
    EditorScreen(state, viewModel::onEvent, onBack)
}

@Composable
fun EditorScreen(state: EditorUiState, onEvent: (EditorEvent) -> Unit, onBack: () -> Unit) {
    if (state.notFound) {
        ScreenColumn {
            ScreenHeader(Strings.Editor.TITLE, onBack)
            Text(Strings.Errors.PROJECT_GONE, style = MaterialTheme.typography.bodyLarge, color = CfColors.TextSecondary)
        }
        return
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderIconButton(Icons.AutoMirrored.Rounded.ArrowBack, Strings.Common.BACK, onBack)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(state.title, style = MaterialTheme.typography.titleSmall, color = CfColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(state.subtitle, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary, maxLines = 1)
            }
            HeaderIconButton(Icons.Rounded.DeleteOutline, Strings.Editor.DELETE_PROJECT, { onEvent(EditorEvent.DeleteClicked) })
            Spacer(Modifier.width(10.dp))
            HeaderIconButton(Icons.AutoMirrored.Rounded.Undo, Strings.Editor.UNDO, { onEvent(EditorEvent.Undo) }, enabled = state.canUndo)
            Spacer(Modifier.width(10.dp))
            Text(
                Strings.Editor.EXPORT,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                modifier = Modifier
                    .pressable(RoundedCornerShape(12.dp), pressedScale = 0.94f) { onEvent(EditorEvent.ExportClicked) }
                    .background(CfBrush.Brand)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }

        AnimatedVisibility(state.stillRendering, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Row(
                Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp)).background(CfColors.Amber.copy(alpha = 0.14f)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.HourglassTop, contentDescription = null, tint = CfColors.Amber, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(Strings.Editor.STILL_RENDERING, style = MaterialTheme.typography.bodySmall, color = CfColors.TextPrimary)
            }
        }

        // Preview: the real video when the project has one, otherwise a gradient placeholder.
        val video = state.video
        Box(
            Modifier
                .padding(horizontal = 20.dp)
                // Shorts are shown upright (limited in height so the tools stay on screen).
                .then(
                    when (state.aspectRatio) {
                        com.clipforge.app.domain.model.AspectRatio.Landscape -> Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        com.clipforge.app.domain.model.AspectRatio.Portrait ->
                            Modifier.align(Alignment.CenterHorizontally).height(340.dp).aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)
                        com.clipforge.app.domain.model.AspectRatio.Square ->
                            Modifier.align(Alignment.CenterHorizontally).height(300.dp).aspectRatio(1f, matchHeightConstraintsFirst = true)
                    },
                )
                .clip(RoundedCornerShape(18.dp))
                .then(
                    if (video != null) Modifier.background(Color.Black)
                    else Modifier.background(Brush.linearGradient(listOf(Color(0xFF1F6B3B), Color(0xFF14324B), Color(0xFF2B1F6B)))),
                ),
        ) {
            if (video != null) {
                VideoPlayer(
                    url = video.url,
                    playing = state.isPlaying,
                    seekToMillis = state.seek?.positionMillis,
                    seekId = state.seek?.id ?: 0,
                    onProgress = { position, duration -> onEvent(EditorEvent.PlayerProgress(position, duration)) },
                    onEnded = { onEvent(EditorEvent.PlayerEnded) },
                    onPausedBySystem = { onEvent(EditorEvent.PlayerPaused) },
                    onError = { onEvent(EditorEvent.PlayerFailed) },
                    modifier = Modifier.fillMaxSize(),
                )
                // The caption under the playhead, drawn over the video (not burned into it).
                CaptionOverlay(
                    state.captionOnVideo,
                    Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = 40.dp),
                )
                Text(
                    if (video.edited) Strings.Editor.EDITED_VIDEO else Strings.Editor.ORIGINAL_FOOTAGE,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                        .clip(RoundedCornerShape(6.dp)).background(CfColors.Scrim).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            } else Text(
                buildAnnotatedString {
                    append(Strings.Editor.CAPTION_PREVIEW_START)
                    withStyle(SpanStyle(color = CfColors.Lime)) { append(Strings.Editor.CAPTION_PREVIEW_HIGHLIGHT) }
                },
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp)
                    .clip(RoundedCornerShape(8.dp)).background(CfColors.Scrim).padding(horizontal = 10.dp, vertical = 4.dp),
            )
            Box(
                Modifier.align(Alignment.Center).size(58.dp)
                    .pressable(CircleShape, pressedScale = 0.88f, haptic = HapticFeedbackType.ContextClick) { onEvent(EditorEvent.TogglePlay) }
                    .background(CfColors.Scrim),
                contentAlignment = Alignment.Center,
            ) {
                Crossfade(state.isPlaying, label = "playPause") { playing ->
                    Icon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) Strings.Editor.PAUSE else Strings.Editor.PLAY,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Text(
                state.timeLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)
                    .clip(RoundedCornerShape(6.dp)).background(CfColors.Scrim).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }

        // Timeline
        Column(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp).fillMaxWidth()
                .clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
                .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BoxWithConstraints(
                // Tap the tracks to jump to that moment.
                Modifier.pointerInput(Unit) {
                    detectTapGestures { tap ->
                        val start = 44.dp.toPx()
                        val travel = size.width - start
                        if (travel > 0f) onEvent(EditorEvent.SeekTo((tap.x - start) / travel))
                    }
                }.semantics { contentDescription = Strings.Editor.SEEK },
            ) {
                val trackStart = 44.dp
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Track(Strings.Editor.TRACK_VIDEO, 30.dp) {
                        Clip(2f, CfColors.Primary); Clip(1f, Color(0xFF5B44C2)); Clip(3f, CfColors.Primary, selected = true); Clip(1.4f, Color(0xFF5B44C2))
                    }
                    Track(Strings.Editor.TRACK_TEXT, 20.dp) {
                        Clip(1.2f, CfColors.Lime.copy(alpha = 0.45f)); Gap(0.4f); Clip(2f, CfColors.Lime.copy(alpha = 0.45f)); Clip(1.6f, CfColors.Lime.copy(alpha = 0.45f))
                    }
                    Track(Strings.Editor.TRACK_MUSIC, 20.dp) { Clip(1f, CfColors.Cyan.copy(alpha = 0.4f)) }
                    Track(Strings.Editor.TRACK_FX, 20.dp) {
                        Gap(3.2f); Clip(0.35f, CfColors.Accent.copy(alpha = 0.6f)); Gap(2f); Clip(0.35f, CfColors.Accent.copy(alpha = 0.6f)); Gap(1f)
                    }
                }
                // Playhead glides between position updates (every 200 ms from the real player, every
                // second when simulated). The position is read in the offset lambda, so it moves at
                // 60 fps without recomposing the editor. Jumps (seeking, starting over) snap.
                val playhead = remember { Animatable(state.playheadFraction) }
                val tick = if (state.video != null) PLAYER_TICK_MS else PLAYBACK_TICK_MS
                LaunchedEffect(state.playheadFraction) {
                    val target = state.playheadFraction
                    val jump = state.durationSeconds * (target - playhead.value) * 1000 > tick * 2.5f
                    if (target < playhead.value || jump || !state.isPlaying) playhead.snapTo(target)
                    else playhead.animateTo(target, tween(tick, easing = LinearEasing))
                }
                val travel = maxWidth - trackStart
                Box(
                    Modifier
                        .offset { IntOffset((trackStart + travel * playhead.value).roundToPx(), 0) }
                        .width(2.dp).height(114.dp).background(Color.White),
                )
            }
        }

        // The panel under the timeline: captions when that tool is chosen, else AI suggestions.
        if (state.selectedTool == EditorTool.Captions) {
            CaptionsPanel(state, onEvent, Modifier.weight(1f))
        } else Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(Strings.Editor.AI_SUGGESTIONS, style = MaterialTheme.typography.titleSmall, color = CfColors.TextPrimary)
                if (!state.isLoading) {
                    Text(
                        if (state.remainingSuggestions > 0) Strings.Editor.toReview(state.remainingSuggestions) else Strings.Editor.ALL_APPLIED,
                        style = MaterialTheme.typography.bodySmall,
                        color = CfColors.TextSecondary,
                    )
                }
            }
            if (state.isLoading) SkeletonListRows(3)
            if (!state.isLoading) {
                val report = state.report
                when {
                    report == null -> Text(Strings.Editor.NO_EDIT_YET, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
                    state.suggestions.isEmpty() -> Text(Strings.Editor.NO_SUGGESTIONS, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
                }
            }
            AnimatedVisibility(state.appliedCount > 0, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                PrimaryButton(
                    text = Strings.Editor.updateEdit(state.appliedCount),
                    onClick = { onEvent(EditorEvent.UpdateEditClicked) },
                    icon = Icons.Rounded.AutoAwesome,
                    loading = state.isUpdating,
                )
            }
            SecondaryButton(
                Strings.Editor.HAND_EDIT,
                { onEvent(EditorEvent.HandEditClicked) },
                modifier = Modifier.fillMaxWidth(),
                leading = { Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = CfColors.TextPrimary, modifier = Modifier.size(18.dp)) },
            )
            state.report?.let { report ->
                if (report.shorts.size > 1) YourShorts(report.shorts, state.playingShort, state.savingShorts, onEvent)
                WhatTheAiDid(report)
                if (report.seen.isNotEmpty()) WhatsInYourVideo(report.seen, enabled = !state.isUpdating) { onEvent(EditorEvent.SeenTapped(it)) }
            }
            state.suggestions.forEach { item ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
                        .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconTile(Icons.Rounded.AutoAwesome, CfColors.PrimaryText, size = 34.dp, iconSize = 16.dp, corner = 10.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.suggestion.title, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = CfColors.TextPrimary)
                        Text(item.suggestion.detail, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
                    }
                    Spacer(Modifier.width(8.dp))
                    AnimatedContent(
                        targetState = item.applied,
                        transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.8f)).togetherWith(fadeOut() + scaleOut(targetScale = 0.8f)) },
                        label = "applied",
                    ) { applied ->
                        if (applied) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = CfColors.Success, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(Strings.Editor.APPLIED, color = CfColors.Success, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                            }
                        } else {
                            Text(
                                Strings.Editor.APPLY,
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier
                                    .pressable(RoundedCornerShape(10.dp), pressedScale = 0.92f, haptic = HapticFeedbackType.Confirm) {
                                        onEvent(EditorEvent.ApplySuggestion(item.suggestion.id))
                                    }
                                    .background(CfColors.PrimaryStrong)
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        // Tool bar
        Column(Modifier.fillMaxWidth().background(CfColors.Surface)) {
            RowDivider()
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 12.dp, vertical = 8.dp)) {
                EditorTool.entries.forEach { tool ->
                    val on = state.selectedTool == tool
                    val color by animatedColor(if (on) CfColors.PrimaryText else CfColors.TextSecondary)
                    Column(
                        Modifier.weight(1f)
                            .pressable(RoundedCornerShape(10.dp), role = Role.Tab, pressedScale = 0.92f, haptic = HapticFeedbackType.SegmentTick) {
                                onEvent(EditorEvent.ToolSelected(tool))
                            }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(tool.icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.height(5.dp))
                        Text(tool.label, color = color, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** The AI's own account of the edit: what it cut and added, and its best moments. */
@Composable
private fun WhatTheAiDid(report: com.clipforge.app.domain.model.EditReport) {
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
            .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp))
            .pressable(RoundedCornerShape(16.dp), pressedScale = 0.99f) { open = !open }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.Insights, CfColors.Lime, size = 34.dp, iconSize = 16.dp, corner = 10.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(Strings.Editor.WHAT_AI_DID, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = CfColors.TextPrimary)
                Text(
                    report.understood?.let { Strings.Editor.understood(it) }
                        ?: report.actions.firstOrNull { it.startsWith("Cut") || it.startsWith("Picked") }
                        ?: report.actions.firstOrNull().orEmpty(),
                    style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary, maxLines = if (open) 3 else 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = CfColors.TextSecondary)
        }
        AnimatedVisibility(open) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (report.planner == "claude") Text(Strings.Editor.PLANNED_BY_CLAUDE, style = MaterialTheme.typography.labelSmall, color = CfColors.PrimaryText)
                report.videoKind?.let { Text(Strings.Editor.videoKind(it), style = MaterialTheme.typography.labelSmall, color = CfColors.PrimaryText) }
                report.actions.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = CfColors.TextPrimary) }
                report.highlights.forEach { Text("★ $it", style = MaterialTheme.typography.bodySmall, color = CfColors.Lime) }
            }
        }
    }
}

/** "Make 10 Shorts": each Short with Play, Save and Share, and Save all. */
@Composable
private fun YourShorts(shorts: List<com.clipforge.app.domain.model.ShortClip>, playing: Int?, saving: Set<Int>, onEvent: (EditorEvent) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
            .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Strings.Editor.yourShorts(shorts.size), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = CfColors.TextPrimary)
                Text(Strings.Editor.SHORTS_HINT, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
            }
            SecondaryButton(
                Strings.Editor.SAVE_ALL, { onEvent(EditorEvent.SaveAllShorts) },
                loading = saving.isNotEmpty() && saving.size > 1, enabled = saving.isEmpty(),
            )
        }
        shorts.forEach { short ->
            val isPlaying = playing == short.index
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (isPlaying) CfColors.Elevated else CfColors.Surface)
                    .border(1.dp, if (isPlaying) CfColors.Primary else CfColors.Border, RoundedCornerShape(12.dp))
                    .pressable(RoundedCornerShape(12.dp)) { onEvent(EditorEvent.PlayShort(short.index)) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = Strings.Editor.PLAY, tint = if (isPlaying) CfColors.PrimaryText else CfColors.TextPrimary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        Strings.Editor.shortLabel(short.index) + if (isPlaying) "  ·  " + Strings.Editor.PLAYING else "",
                        style = MaterialTheme.typography.labelMedium, color = CfColors.TextPrimary,
                    )
                    Text(Strings.Editor.shortDetail(short.length, short.from), style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
                }
                if (short.index in saving) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = CfColors.PrimaryText)
                } else {
                    androidx.compose.material3.TextButton(onClick = { onEvent(EditorEvent.SaveShort(short.index)) }) {
                        Text(Strings.Editor.SAVE, style = MaterialTheme.typography.labelMedium, color = CfColors.PrimaryText)
                    }
                    androidx.compose.material3.TextButton(onClick = { onEvent(EditorEvent.ShareShort(short.index)) }) {
                        Text(Strings.Editor.SHARE, style = MaterialTheme.typography.labelMedium, color = CfColors.PrimaryText)
                    }
                }
            }
        }
    }
}

/**
 * "What's in your video": the things the AI saw, with their time on screen. Tapping one asks
 * whether to edit again without every part that has it.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WhatsInYourVideo(seen: List<com.clipforge.app.domain.model.SeenThing>, enabled: Boolean, onTap: (String) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
            .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(Strings.Editor.WHATS_IN_VIDEO, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = CfColors.TextPrimary)
        Text(Strings.Editor.TAP_TO_REMOVE, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            seen.forEach { thing ->
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(CfColors.Elevated)
                        .border(1.dp, CfColors.Border, RoundedCornerShape(50))
                        .then(if (enabled) Modifier.pressable(RoundedCornerShape(50)) { onTap(thing.label) } else Modifier)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(thing.label, style = MaterialTheme.typography.labelMedium, color = CfColors.TextPrimary)
                    Spacer(Modifier.width(6.dp))
                    Text(thing.time, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
                }
            }
        }
    }
}

/** The current caption line over the video. It fades between lines; null hides it. */
@Composable
private fun CaptionOverlay(caption: String?, modifier: Modifier) {
    // Remembers the last line, so it can keep showing while it fades out.
    var shown by remember { mutableStateOf("") }
    if (caption != null) shown = caption
    AnimatedVisibility(caption != null, modifier = modifier, enter = fadeIn(tween(120)), exit = fadeOut(tween(120))) {
        Text(
            shown,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            // Never cover the video: at most two lines, cut with "…".
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(CfColors.Scrim)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * The Captions tool: every line of the video's captions, with the one under the playhead
 * highlighted. Tapping a line jumps the video there.
 */
@Composable
private fun CaptionsPanel(state: EditorUiState, onEvent: (EditorEvent) -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(Strings.Editor.CAPTIONS_TITLE, style = MaterialTheme.typography.titleSmall, color = CfColors.TextPrimary)
            Text(
                Strings.Editor.BACK_TO_AI,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = CfColors.PrimaryText,
                modifier = Modifier.pressable(RoundedCornerShape(8.dp)) { onEvent(EditorEvent.ToolSelected(EditorTool.AI)) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        when (state.captionsStatus) {
            CaptionsStatus.Loading -> {
                Text(Strings.Editor.CAPTIONS_LOADING, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
                SkeletonListRows(3)
            }
            CaptionsStatus.NoVideo -> PanelNote(Strings.Editor.CAPTIONS_NO_VIDEO)
            CaptionsStatus.None -> PanelNote(Strings.Editor.CAPTIONS_NONE)
            CaptionsStatus.Failed -> PanelNote(Strings.Editor.CAPTIONS_LOAD_FAILED)
            CaptionsStatus.Ready -> {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
                        .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp)),
                ) {
                    ToggleRow(
                        icon = Icons.Rounded.ClosedCaption,
                        color = CfColors.Lime,
                        title = Strings.Editor.CAPTIONS_SHOW,
                        description = Strings.Editor.captionCount(state.captions.size),
                        checked = state.showCaptions,
                        onCheckedChange = { onEvent(EditorEvent.ShowCaptionsChanged(it)) },
                    )
                }
                Text(Strings.Editor.CAPTIONS_HINT, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
                CaptionList(state.captions, state.activeCaption, onEvent, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CaptionList(captions: List<Caption>, active: Caption?, onEvent: (EditorEvent) -> Unit, modifier: Modifier) {
    val listState = rememberLazyListState()
    // Keep the line being spoken in view while the video plays.
    val activeIndex = if (active == null) -1 else captions.indexOf(active)
    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) {
            val visible = listState.layoutInfo.visibleItemsInfo
            val onScreen = visible.any { it.index == activeIndex } && visible.lastOrNull()?.index != activeIndex
            if (!onScreen) listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
        }
    }
    LazyColumn(modifier.fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(captions, key = { index, _ -> index }) { _, caption ->
            val on = caption == active
            val background by animatedColor(if (on) CfColors.PrimaryStrong.copy(alpha = 0.22f) else CfColors.Surface)
            Row(
                Modifier.fillMaxWidth()
                    .pressable(RoundedCornerShape(12.dp), pressedScale = 0.98f, haptic = HapticFeedbackType.SegmentTick) {
                        onEvent(EditorEvent.CaptionTapped(caption))
                    }
                    .background(background)
                    .border(1.dp, if (on) CfColors.PrimaryText else CfColors.Border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    formatDuration((caption.startMillis / 1000).toInt()),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (on) CfColors.PrimaryText else CfColors.TextSecondary,
                    modifier = Modifier.width(44.dp),
                )
                Text(caption.text, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextPrimary, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PanelNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = CfColors.TextSecondary,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
            .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp)).padding(16.dp),
    )
}

@Composable
private fun Track(label: String, height: Dp, clips: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(height), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CfColors.TextSecondary, modifier = Modifier.width(44.dp))
        Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(3.dp), content = clips)
    }
}

@Composable
private fun RowScope.Clip(weight: Float, color: Color, selected: Boolean = false) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.weight(weight).fillMaxHeight().clip(shape).background(color)
            .then(if (selected) Modifier.border(2.dp, Color.White, shape) else Modifier),
    )
}

@Composable
private fun RowScope.Gap(weight: Float) {
    Spacer(Modifier.weight(weight))
}

// ---------------------------------------------------------------- Export

@Composable
fun ExportRoute(
    viewModel: ExportViewModel,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onProjects: () -> Unit,
    onOpenProcessing: (String) -> Unit = {},
    onOpenCover: (String) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val sharer = rememberVideoSharer()
    val clipboard = LocalClipboardManager.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            ExportEffect.GoHome -> onHome()
            ExportEffect.OpenProjects -> onProjects()
            is ExportEffect.Share -> sharer.share(effect.uri, effect.destination, effect.text)
            is ExportEffect.CopyText -> clipboard.setText(AnnotatedString(effect.text))
            is ExportEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
            is ExportEffect.OpenProcessing -> onOpenProcessing(effect.jobId)
            is ExportEffect.OpenCover -> onOpenCover(effect.projectId)
        }
    }
    ExportScreen(state, viewModel::onEvent, onBack)
}

@Composable
fun ExportScreen(state: ExportUiState, onEvent: (ExportEvent) -> Unit, onBack: () -> Unit) {
    AnimatedContent(
        targetState = state.success,
        contentKey = { it != null },
        transitionSpec = {
            (fadeIn(tween(Motion.MEDIUM_MS, delayMillis = 80)) + scaleIn(tween(Motion.MEDIUM_MS, delayMillis = 80), initialScale = 0.94f))
                .togetherWith(fadeOut(tween(Motion.SHORT_MS)))
        },
        label = "exportSuccess",
    ) { success ->
        if (success != null) ExportSuccessScreen(success, onEvent) else ExportForm(state, onEvent, onBack)
    }
}

@Composable
private fun ExportSuccessScreen(success: ExportSuccess, onEvent: (ExportEvent) -> Unit) {
    HapticOnChange(trigger = true, type = HapticFeedbackType.Confirm)
    // The check mark pops in with a little bounce once the screen has appeared.
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
    ScreenColumn(scrollable = false, spacing = 16.dp) {
        Spacer(Modifier.height(80.dp))
        Box(
            Modifier.align(Alignment.CenterHorizontally).size(96.dp)
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                .clip(CircleShape).background(CfColors.Success.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Check, contentDescription = null, tint = CfColors.Success, modifier = Modifier.size(48.dp)) }
        Text(Strings.Export.SUCCESS_TITLE, style = MaterialTheme.typography.headlineMedium, color = CfColors.TextPrimary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text(success.message, style = MaterialTheme.typography.bodyLarge, color = CfColors.TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.weight(1f))
        FieldLabel(Strings.Export.SHARE_TO)
        success.shareTargets.forEach { d ->
            SecondaryButton(Strings.Export.shareTo(d.label), { onEvent(ExportEvent.ShareClicked(d)) }, Modifier.fillMaxWidth())
        }
        SecondaryButton(Strings.Export.SHARE_MORE, { onEvent(ExportEvent.ShareClicked(null)) }, Modifier.fillMaxWidth())
        LinkText(Strings.Export.COPY_TITLE, { onEvent(ExportEvent.CopyMetadataClicked) }, Modifier.align(Alignment.CenterHorizontally))
        PrimaryButton(Strings.Export.BACK_TO_HOME, { onEvent(ExportEvent.BackToHomeClicked) })
    }
}

@Composable
private fun ExportForm(state: ExportUiState, onEvent: (ExportEvent) -> Unit, onBack: () -> Unit) {
    ScreenWithBottomBar(
        spacing = 16.dp,
        bottomBar = {
            ErrorText(state.error, Modifier.fillMaxWidth())
            AnimatedVisibility(state.isExporting) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(state.progressLabel, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
                    Meter(state.progressFraction, CfColors.PrimaryText)
                }
            }
            PrimaryButton(
                if (state.isExporting) Strings.Export.EXPORTING else Strings.Export.EXPORT_AND_PUBLISH,
                { onEvent(ExportEvent.ExportClicked) },
                enabled = state.canExport,
                loading = state.isExporting,
                haptic = HapticFeedbackType.Confirm,
            )
        },
    ) {
        ScreenHeader(Strings.Export.TITLE, onBack)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CfColors.Surface)
                .border(1.dp, CfColors.Border, RoundedCornerShape(18.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(110.dp).height(62.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(thumbnailColors(0))))
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(state.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp), color = CfColors.TextPrimary, maxLines = 2)
                Text(state.summary, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.Export.QUALITY)
            ChoicePills(VideoQuality.entries, state.quality, { it.label }) { onEvent(ExportEvent.QualitySelected(it)) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.Export.FRAME_RATE)
            ChoicePills(FrameRate.entries, state.frameRate, { it.label }) { onEvent(ExportEvent.FrameRateSelected(it)) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.Export.PUBLISH_TO)
            GroupedCard {
                Destination.entries.filter { it.isPlatform }.forEachIndexed { i, d ->
                    if (i > 0) RowDivider()
                    val on = d in state.destinations
                    val box by animatedColor(if (on) CfColors.PrimaryStrong else Color.Transparent)
                    val boxEdge by animatedColor(if (on) CfColors.PrimaryStrong else CfColors.BorderStrong)
                    val haptics = LocalHapticFeedback.current
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(role = Role.Checkbox) {
                                haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                                onEvent(ExportEvent.DestinationToggled(d))
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(d.color.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) { Text(d.mark, color = d.color, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold) }
                        Spacer(Modifier.width(12.dp))
                        Text(d.label, style = MaterialTheme.typography.labelMedium, color = CfColors.TextPrimary, modifier = Modifier.weight(1f))
                        Box(
                            Modifier.size(22.dp).clip(RoundedCornerShape(7.dp))
                                .background(box)
                                .border(2.dp, boxEdge, RoundedCornerShape(7.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.animation.AnimatedVisibility(on, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                                Icon(Icons.Rounded.Check, contentDescription = Strings.Common.SELECTED, tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }
        val metadata = state.metadata
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CfColors.Primary.copy(alpha = 0.10f))
                .border(1.dp, CfColors.Primary.copy(alpha = 0.5f), RoundedCornerShape(18.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = CfColors.PrimaryText, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(Strings.Export.AI_METADATA, color = CfColors.PrimaryText, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
            }
            if (metadata == null) {
                Column(Modifier.loadingSemantics(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkeletonLine(220.dp, 14.dp)
                    SkeletonLine(160.dp, 10.dp)
                }
            } else {
                FieldLabel(Strings.Export.POST_TITLE)
                CfTextField(state.publishTitle, { onEvent(ExportEvent.PublishTitleChanged(it)) }, supportingText = Strings.Export.titleCount(state.publishTitle.length))
                FieldLabel(Strings.Export.POST_DESCRIPTION)
                CfTextField(state.publishDescription, { onEvent(ExportEvent.PublishDescriptionChanged(it)) }, singleLine = false, minLines = 3)
                FieldLabel(Strings.Export.POST_TAGS)
                CfTextField(state.publishTags, { onEvent(ExportEvent.PublishTagsChanged(it)) }, singleLine = false, placeholder = Strings.Export.TAGS_HINT)
                LinkText(Strings.Export.COPY_TITLE, { onEvent(ExportEvent.CopyMetadataClicked) })
            }
        }
        FieldLabel(Strings.Export.MORE_FROM_THIS)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(Strings.Export.MAKE_SHORT, { onEvent(ExportEvent.MakeShortClicked) }, Modifier.weight(1f), loading = state.isMakingShort)
            SecondaryButton(Strings.Export.MAKE_COVER, { onEvent(ExportEvent.MakeCoverClicked) }, Modifier.weight(1f))
        }
    }
}

/** Matches the ViewModel's simulated playback tick; the playhead eases across each tick. */
private const val PLAYBACK_TICK_MS = 1_000
private const val PLAYER_TICK_MS = 200
