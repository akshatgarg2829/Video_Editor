package com.clipforge.app.ui.screens

import com.clipforge.app.ui.components.LinkText

import com.clipforge.app.ui.components.ConfirmDialog

import androidx.compose.runtime.remember

import com.clipforge.app.ui.components.FilterChips

import com.clipforge.app.domain.usecase.EditTemplate

import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Visibility

import com.clipforge.app.platform.rememberMultiVideoPicker

import com.clipforge.app.ui.components.pressable
import com.clipforge.app.ui.components.animatedFraction
import com.clipforge.app.ui.components.animatedCount
import com.clipforge.app.ui.components.animatedColor
import com.clipforge.app.ui.components.HapticOnChange
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.spring
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipforge.app.domain.model.AiTool
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.EditSettings
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.TargetLength
import com.clipforge.app.presentation.aisettings.AiSettingsEffect
import com.clipforge.app.presentation.aisettings.AiSettingsEvent
import com.clipforge.app.presentation.aisettings.AiSettingsUiState
import com.clipforge.app.presentation.aisettings.AiSettingsViewModel
import com.clipforge.app.presentation.newproject.NewProjectEffect
import com.clipforge.app.presentation.newproject.NewProjectEvent
import com.clipforge.app.presentation.newproject.NewProjectUiState
import com.clipforge.app.presentation.newproject.NewProjectViewModel
import com.clipforge.app.presentation.newproject.UploadSource
import com.clipforge.app.presentation.newproject.UploadUi
import com.clipforge.app.presentation.processing.ProcessingEffect
import com.clipforge.app.presentation.processing.ProcessingEvent
import com.clipforge.app.presentation.processing.ProcessingUiState
import com.clipforge.app.presentation.processing.ProcessingViewModel
import com.clipforge.app.presentation.processing.StepStatus
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.components.CardShape
import com.clipforge.app.ui.components.CfTextField
import com.clipforge.app.ui.components.ChoicePills
import com.clipforge.app.ui.components.CollectEffects
import com.clipforge.app.ui.components.ErrorText
import com.clipforge.app.ui.components.FieldLabel
import com.clipforge.app.ui.components.GradientProgress
import com.clipforge.app.ui.components.GroupedCard
import com.clipforge.app.ui.components.HeaderIconButton
import com.clipforge.app.ui.components.IconTile
import com.clipforge.app.ui.components.LocalSnackbarHostState
import com.clipforge.app.ui.components.PrimaryButton
import com.clipforge.app.ui.components.RowDivider
import com.clipforge.app.ui.components.ScreenHeader
import com.clipforge.app.ui.components.ScreenWithBottomBar
import com.clipforge.app.ui.components.SecondaryButton
import com.clipforge.app.ui.components.ToggleRow
import com.clipforge.app.ui.theme.CfBrush
import com.clipforge.app.ui.theme.CfColors
import com.clipforge.app.ui.theme.color
import com.clipforge.app.ui.theme.icon
import com.clipforge.app.ui.theme.thumbnailColors
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.TextButton
import com.clipforge.app.platform.rememberVideoPicker
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- New project

@Composable
fun NewProjectRoute(viewModel: NewProjectViewModel, onBack: () -> Unit, onContinue: (EditType, String, List<String>) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    // The system picker; its answer goes back to the ViewModel as an event.
    val picker = rememberVideoPicker(
        onResult = { video -> viewModel.onEvent(NewProjectEvent.VideoPicked(video)) },
        onUnavailable = { scope.launch { snackbar.showSnackbar(Strings.NewProject.PICKER_UNAVAILABLE) } },
    )
    // Several at once, the camera, and the Files browser (Google Drive appears there).
    val multi = rememberMultiVideoPicker(
        onResult = { videos -> viewModel.onEvent(NewProjectEvent.VideosPicked(videos)) },
        onUnavailable = { scope.launch { snackbar.showSnackbar(Strings.NewProject.PICKER_UNAVAILABLE) } },
    )
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is NewProjectEffect.LaunchPicker -> when (effect.source) {
                UploadSource.Gallery -> picker.launch(fromFiles = false)
                UploadSource.Files -> picker.launch(fromFiles = true)
                UploadSource.Drive -> multi.browse()
                UploadSource.Record -> multi.record()
            }
            NewProjectEffect.LaunchMultiPicker -> multi.pickMany()
            is NewProjectEffect.OpenAiSettings -> onContinue(effect.type, effect.mediaId, effect.extraMediaIds)
            is NewProjectEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
        }
    }
    NewProjectScreen(state, viewModel::onEvent, onBack)
}

@Composable
fun NewProjectScreen(state: NewProjectUiState, onEvent: (NewProjectEvent) -> Unit, onBack: () -> Unit) {
    ScreenWithBottomBar(
        spacing = 16.dp,
        bottomBar = {
            if (state.continueHint.isNotEmpty()) {
                Text(
                    state.continueHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = CfColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            PrimaryButton(Strings.Common.CONTINUE, { onEvent(NewProjectEvent.Continue) }, enabled = state.canContinue)
        },
    ) {
        ScreenHeader(Strings.NewProject.TITLE, onBack)

        val upload = state.upload
        if (upload == null) {
            DropZone(isPicking = state.isPicking, onEvent = onEvent)
        } else {
            UploadCard(
                upload,
                onCancel = { onEvent(NewProjectEvent.CancelUpload) },
                onRetry = { onEvent(NewProjectEvent.RetryUpload) },
            )
            state.extraClips.forEachIndexed { i, clip ->
                FieldLabel(Strings.NewProject.clipNumber(i + 2))
                UploadCard(
                    clip,
                    onCancel = { onEvent(NewProjectEvent.RemoveClip(i)) },
                    onRetry = { onEvent(NewProjectEvent.RetryClip(i)) },
                )
            }
            if (state.canAddMore) {
                SecondaryButton(
                    Strings.NewProject.ADD_CLIP,
                    { onEvent(NewProjectEvent.AddClips) },
                    modifier = Modifier.fillMaxWidth(),
                    leading = { Icon(Icons.Rounded.Add, contentDescription = null, tint = CfColors.TextPrimary, modifier = Modifier.size(18.dp)) },
                )
                Text(Strings.NewProject.ADD_CLIP_NOTE, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
            }
        }

        Text(Strings.NewProject.WHAT_ARE_YOU_MAKING, style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary)
        EditType.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { type ->
                    PresetCard(type, state.selectedType == type, Modifier.weight(1f)) {
                        onEvent(NewProjectEvent.TypeSelected(type))
                    }
                }
            }
        }
    }
}

@Composable
private fun DropZone(isPicking: Boolean, onEvent: (NewProjectEvent) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(RoundedCornerShape(24.dp), enabled = !isPicking, pressedScale = 0.98f) { onEvent(NewProjectEvent.PickVideo()) }
            .background(CfColors.Primary.copy(alpha = 0.08f))
            .drawBehind {
                drawRoundRect(
                    color = CfColors.Primary.copy(alpha = 0.7f),
                    cornerRadius = CornerRadius(24.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f))),
                )
            }
            .padding(vertical = 20.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(CfBrush.BrandDiagonal),
            contentAlignment = Alignment.Center,
        ) {
            if (isPicking) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(24.dp))
            } else {
                Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }
        Text(Strings.NewProject.TAP_TO_UPLOAD, style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary)
        Text(Strings.NewProject.FORMATS, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            UploadSource.entries.forEach { source ->
                Text(
                    source.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = CfColors.TextPrimary,
                    modifier = Modifier
                        .pressable(CircleShape, enabled = !isPicking, pressedScale = 0.92f) { onEvent(NewProjectEvent.PickVideo(source)) }
                        .background(CfColors.Elevated)
                        .border(1.dp, CfColors.BorderStrong, CircleShape)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun UploadCard(upload: UploadUi, onCancel: () -> Unit, onRetry: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
            .border(
                1.dp,
                when {
                    upload.isDone -> CfColors.Success.copy(alpha = 0.6f)
                    upload.isFailed -> CfColors.Error.copy(alpha = 0.6f)
                    else -> CfColors.Border
                },
                RoundedCornerShape(16.dp),
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(thumbnailColors(0))),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Movie, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                upload.fileName,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                color = CfColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!upload.isFailed) GradientProgress(upload.fraction)
            Text(
                upload.detail,
                style = MaterialTheme.typography.labelSmall,
                color = if (upload.isFailed) CfColors.Error else CfColors.TextSecondary,
            )
        }
        Spacer(Modifier.width(8.dp))
        HapticOnChange(upload.isDone, HapticFeedbackType.Confirm)
        HapticOnChange(upload.isFailed, HapticFeedbackType.Reject)
        AnimatedContent(
            targetState = when {
                upload.isDone -> UploadCardEnd.Done
                upload.isFailed -> UploadCardEnd.Failed
                else -> UploadCardEnd.Progress
            },
            transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.6f)).togetherWith(fadeOut()) },
            label = "uploadEnd",
        ) { end ->
            if (end == UploadCardEnd.Done) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = Strings.NewProject.UPLOADED, tint = CfColors.Success, modifier = Modifier.size(24.dp))
            } else if (end == UploadCardEnd.Failed) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onRetry) { Text(Strings.NewProject.RETRY, color = CfColors.PrimaryText) }
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Rounded.Close, contentDescription = Strings.NewProject.CANCEL_UPLOAD, tint = CfColors.TextSecondary)
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val percent by animatedCount(upload.percent)
                    Text(Strings.Common.percent(percent), color = CfColors.PrimaryText, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Rounded.Close, contentDescription = Strings.NewProject.CANCEL_UPLOAD, tint = CfColors.TextSecondary)
                    }
                }
            }
        }
    }
}

private enum class UploadCardEnd { Progress, Done, Failed }

@Composable
private fun PresetCard(type: EditType, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val fill by animatedColor(if (selected) type.color.copy(alpha = 0.10f) else CfColors.Surface)
    val edge by animatedColor(if (selected) type.color else CfColors.Border)
    Column(
        modifier = modifier
            .heightIn(min = 148.dp)
            .pressable(CardShape, role = Role.RadioButton, haptic = HapticFeedbackType.SegmentTick, onClick = onClick)
            .background(fill)
            .border(if (selected) 2.dp else 1.dp, edge, CardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            IconTile(type.icon, type.color, size = 44.dp, iconSize = 22.dp, corner = 14.dp)
            AnimatedVisibility(selected, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(type.color), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Check, contentDescription = Strings.Common.SELECTED, tint = CfColors.Background, modifier = Modifier.size(15.dp))
                }
            }
        }
        Text(type.label, style = MaterialTheme.typography.titleSmall, color = CfColors.TextPrimary)
        Text(type.description, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
    }
}

// ---------------------------------------------------------------- AI settings

@Composable
fun AiSettingsRoute(viewModel: AiSettingsViewModel, onBack: () -> Unit, onStarted: (String) -> Unit, onOpenPlans: () -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is AiSettingsEffect.OpenProcessing -> onStarted(effect.jobId)
            AiSettingsEffect.OpenPlans -> onOpenPlans()
            is AiSettingsEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
        }
    }
    AiSettingsScreen(state, viewModel::onEvent, onBack)
}

@Composable
fun AiSettingsScreen(state: AiSettingsUiState, onEvent: (AiSettingsEvent) -> Unit, onBack: () -> Unit) {
    val settings = state.settings
    ScreenWithBottomBar(
        spacing = 18.dp,
        bottomBar = {
            Text(
                state.estimateLine ?: state.summary,
                style = MaterialTheme.typography.bodySmall,
                color = if (state.outOfMinutes) CfColors.Amber else CfColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.outOfMinutes) {
                SecondaryButton(Strings.AiSettings.SEE_PLANS, { onEvent(AiSettingsEvent.SeePlans) }, modifier = Modifier.fillMaxWidth())
            }
            PrimaryButton(
                Strings.AiSettings.GENERATE,
                { onEvent(AiSettingsEvent.Generate) },
                icon = Icons.Rounded.AutoAwesome,
                loading = state.isStarting,
                haptic = HapticFeedbackType.Confirm,
            )
        },
    ) {
        ScreenHeader(Strings.AiSettings.TITLE, onBack, trailing = {
            Text(
                state.type.shortLabel,
                color = state.type.color,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).background(state.type.color.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        })

        if (state.clipCount > 1) {
            Text(Strings.AiSettings.clipsJoined(state.clipCount), style = MaterialTheme.typography.bodySmall, color = CfColors.PrimaryText)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.AiSettings.TEMPLATES)
            val templates = remember(state.type) { EditTemplate.forType(state.type) }
            FilterChips(listOf<EditTemplate?>(null) + templates, state.selectedTemplate, { it?.name ?: Strings.Common.CUSTOM }) { t ->
                if (t != null) onEvent(AiSettingsEvent.TemplateSelected(t))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.AiSettings.BRIEF_LABEL)
            CfTextField(
                value = settings.brief,
                onValueChange = { onEvent(AiSettingsEvent.BriefChanged(it)) },
                modifier = Modifier.heightIn(min = 120.dp),
                singleLine = false,
                minLines = 4,
                placeholder = Strings.AiSettings.BRIEF_PLACEHOLDER,
                error = state.briefError,
                supportingText = Strings.AiSettings.BRIEF_SUPPORTING,
            )
        }

        // Montage: what it's made of, and in what order.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.Montage.LABEL)
            FilterChips(com.clipforge.app.domain.model.MontageType.entries, settings.montage, { it.label }) {
                onEvent(AiSettingsEvent.MontageSelected(it))
            }
            if (settings.makesMontage) {
                Text(settings.montage.hint, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
                FieldLabel(Strings.Montage.ORDER_LABEL)
                ChoicePills(com.clipforge.app.domain.model.MontageOrder.entries, settings.montageOrder, { it.label }) {
                    onEvent(AiSettingsEvent.MontageOrderSelected(it))
                }
            }
        }

        // How many videos, and how long each: separate Shorts of the best moments.
        if (settings.makesMontage) {
            Text(Strings.Montage.ONE_VIDEO, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.AiSettings.CLIPS_LABEL)
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.FilledTonalIconButton(
                    onClick = { onEvent(AiSettingsEvent.ShortsCountChanged(settings.shortsCount - 1)) },
                    enabled = settings.shortsCount > 1,
                ) { Icon(Icons.Rounded.Remove, contentDescription = Strings.AiSettings.FEWER_CLIPS) }
                Text(
                    Strings.AiSettings.clipsCount(settings.shortsCount),
                    style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary,
                    modifier = Modifier.width(96.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                androidx.compose.material3.FilledTonalIconButton(
                    onClick = { onEvent(AiSettingsEvent.ShortsCountChanged(settings.shortsCount + 1)) },
                    enabled = settings.shortsCount < EditSettings.MAX_SHORTS,
                ) { Icon(Icons.Rounded.Add, contentDescription = Strings.AiSettings.MORE_CLIPS) }
            }
            Text(Strings.AiSettings.CLIPS_HINT, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
        }
        if (settings.makesShorts) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(Strings.AiSettings.CLIP_LENGTH)
                ChoicePills(EditSettings.SHORT_LENGTHS, settings.shortSeconds, { Strings.AiSettings.clipSeconds(it) }) {
                    onEvent(AiSettingsEvent.ShortSecondsSelected(it))
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.AiSettings.OUTPUT_FORMAT)
            ChoicePills(AspectRatio.entries, settings.aspectRatio, { it.label }) { onEvent(AiSettingsEvent.AspectRatioSelected(it)) }
        }
        // Several clips have their own length (above); the target length is for one edit.
        if (!settings.makesShorts) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(Strings.AiSettings.TARGET_LENGTH)
                ChoicePills(TargetLength.entries, settings.targetLength, { it.label }) { onEvent(AiSettingsEvent.TargetLengthSelected(it)) }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.AiSettings.AI_TOOLS)
            ErrorText(state.toolsError)
            GroupedCard {
                AiTool.entries.forEachIndexed { i, tool ->
                    if (i > 0) RowDivider()
                    ToggleRow(
                        icon = tool.icon,
                        color = tool.color,
                        title = tool.title,
                        description = tool.description,
                        checked = tool in settings.tools,
                        onCheckedChange = { onEvent(AiSettingsEvent.ToolToggled(tool, it)) },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Processing

@Composable
fun ProcessingRoute(viewModel: ProcessingViewModel, onOpenEditor: (String) -> Unit, onHome: () -> Unit, onWatchLive: (String) -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is ProcessingEffect.OpenEditor -> onOpenEditor(effect.projectId)
            ProcessingEffect.GoHome -> onHome()
            is ProcessingEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
            is ProcessingEffect.OpenLive -> onWatchLive(effect.jobId)
        }
    }
    if (state.confirmCancel) {
        ConfirmDialog(
            title = Strings.Processing.CANCEL_TITLE,
            body = Strings.Processing.CANCEL_BODY,
            confirmLabel = Strings.Processing.CANCEL_CONFIRM,
            onConfirm = { viewModel.onEvent(ProcessingEvent.CancelConfirmed) },
            onDismiss = { viewModel.onEvent(ProcessingEvent.CancelDismissed) },
        )
    }
    ProcessingScreen(state, viewModel::onEvent)
}

@Composable
fun ProcessingScreen(state: ProcessingUiState, onEvent: (ProcessingEvent) -> Unit) {
    ScreenWithBottomBar(
        spacing = 18.dp,
        bottomBar = {
            AnimatedContent(
                targetState = state.isDone,
                transitionSpec = { (fadeIn() + slideInVertically { it / 2 }).togetherWith(fadeOut()) },
                label = "processingBar",
            ) { done ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (done) {
                        PrimaryButton(Strings.Processing.PREVIEW, { onEvent(ProcessingEvent.PreviewClicked) })
                    } else {
                        if (state.error == null) {
                            PrimaryButton(Strings.Live.WATCH_LIVE, { onEvent(ProcessingEvent.WatchLiveClicked) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Visibility)
                        }
                        SecondaryButton(Strings.Processing.KEEP_IN_BACKGROUND, { onEvent(ProcessingEvent.KeepInBackgroundClicked) }, Modifier.fillMaxWidth())
                        if (state.error == null) {
                            LinkText(
                                if (state.isCancelling) Strings.Processing.CANCELLING else Strings.Processing.CANCEL_EDIT,
                                { onEvent(ProcessingEvent.CancelClicked) },
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            )
                        }
                        Text(
                            Strings.Processing.NOTIFY_NOTE,
                            style = MaterialTheme.typography.bodySmall,
                            color = CfColors.TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
    ) {
        HapticOnChange(state.isDone, HapticFeedbackType.Confirm)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            HeaderIconButton(Icons.Rounded.Close, Strings.Common.CLOSE, { onEvent(ProcessingEvent.KeepInBackgroundClicked) })
            Crossfade(state.isDone, label = "processingTitle") { done ->
                Text(if (done) Strings.Processing.TITLE_DONE else Strings.Processing.TITLE_WORKING, style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary)
            }
            Spacer(Modifier.size(44.dp))
        }

        if (state.error != null) {
            ErrorText(state.error)
            return@ScreenWithBottomBar
        }

        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val ring by animatedFraction(state.progress)
            ProgressRing({ ring }, Modifier.size(200.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val percent by animatedCount(state.percent)
                Text(Strings.Common.percent(percent), fontSize = 48.sp, fontWeight = FontWeight.ExtraBold, color = CfColors.TextPrimary)
                Text(
                    if (state.isDone) Strings.Processing.READY_TO_PREVIEW else Strings.Processing.minutesLeft(state.minutesLeft),
                    style = MaterialTheme.typography.labelMedium,
                    color = CfColors.TextSecondary,
                )
            }
        }

        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(state.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = CfColors.TextPrimary)
            Text(state.subtitle, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary, textAlign = TextAlign.Center)
        }

        Column(
            Modifier.fillMaxWidth().clip(CardShape).background(CfColors.Surface).border(1.dp, CfColors.Border, CardShape)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            state.steps.forEachIndexed { i, step ->
                if (i > 0) RowDivider()
                val done = step.status == StepStatus.Done
                val active = step.status == StepStatus.Active
                val dot by animatedColor(if (done) CfColors.Success else Color.Transparent)
                val ring by animatedColor(if (done) CfColors.Success else if (active) CfColors.PrimaryText else CfColors.BorderStrong)
                val labelColor by animatedColor(if (done || active) CfColors.TextPrimary else CfColors.TextTertiary)
                Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(24.dp).clip(CircleShape).background(dot).border(2.dp, ring, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.animation.AnimatedVisibility(done, enter = scaleIn(spring(dampingRatio = 0.5f)) + fadeIn(), exit = fadeOut()) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = CfColors.Background, modifier = Modifier.size(16.dp))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        step.label,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        color = labelColor,
                    )
                    Text(
                        when (step.status) {
                            StepStatus.Done -> Strings.Common.DONE
                            StepStatus.Active -> Strings.Common.percent(step.percent)
                            StepStatus.Pending -> ""
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = if (done) CfColors.Success else CfColors.PrimaryText,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgressRing(progress: () -> Float, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = 14.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(inset, inset)
        drawArc(color = CfColors.Elevated, startAngle = 0f, sweepAngle = 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke))
        rotate(-90f) {
            drawArc(
                brush = Brush.sweepGradient(listOf(CfColors.Primary, CfColors.Accent, CfColors.Primary)),
                startAngle = 0f,
                // Read during drawing only, so the ring animates without recomposing the screen.
                sweepAngle = 360f * progress(),
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}
