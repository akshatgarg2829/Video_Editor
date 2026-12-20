package com.clipforge.app.ui.screens

import androidx.compose.runtime.rememberCoroutineScope

import com.clipforge.app.ui.components.RemoteImage

import com.clipforge.app.platform.rememberImagePicker

import androidx.compose.material.icons.rounded.Tune

import androidx.compose.material.icons.rounded.MarkEmailUnread

import androidx.compose.foundation.rememberScrollState

import androidx.compose.foundation.verticalScroll

import androidx.compose.animation.AnimatedVisibility

import androidx.compose.runtime.setValue

import androidx.compose.runtime.mutableStateOf

import com.clipforge.app.ui.components.HeaderIconButton

import com.clipforge.app.ui.components.SecondaryButton

import com.clipforge.app.ui.components.ConfirmDialog

import com.clipforge.app.presentation.projects.ProjectsDialog

import com.clipforge.app.presentation.projects.ProjectSort

import androidx.compose.material.icons.rounded.Close

import androidx.compose.material.icons.rounded.CloudOff

import androidx.compose.material.icons.automirrored.rounded.Sort

import androidx.compose.material3.TextButton

import androidx.compose.material3.AlertDialog

import androidx.compose.material3.DropdownMenuItem

import androidx.compose.material3.DropdownMenu

import androidx.compose.material3.pulltorefresh.PullToRefreshBox

import androidx.compose.material3.ExperimentalMaterial3Api

import com.clipforge.app.ui.components.pressable
import com.clipforge.app.ui.components.loadingSemantics
import com.clipforge.app.ui.components.hideKeyboardOnTap
import com.clipforge.app.ui.components.animatedColor
import com.clipforge.app.ui.components.SkeletonProjectList
import com.clipforge.app.ui.components.SkeletonCard
import com.clipforge.app.ui.components.Motion
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.Report
import com.clipforge.app.domain.model.ReportPeriod
import com.clipforge.app.domain.util.oneDecimal
import com.clipforge.app.presentation.profile.Preference
import com.clipforge.app.presentation.profile.ProfileEffect
import com.clipforge.app.presentation.profile.ProfileEvent
import com.clipforge.app.presentation.profile.ProfileUiState
import com.clipforge.app.presentation.profile.ProfileViewModel
import com.clipforge.app.presentation.profile.SettingsLink
import com.clipforge.app.presentation.projects.ProjectsEffect
import com.clipforge.app.presentation.projects.ProjectsEvent
import com.clipforge.app.presentation.projects.ProjectsUiState
import com.clipforge.app.presentation.projects.ProjectsViewModel
import com.clipforge.app.presentation.reports.ReportsEvent
import com.clipforge.app.presentation.reports.ReportsUiState
import com.clipforge.app.presentation.reports.ReportsViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.components.CfCard
import com.clipforge.app.ui.components.CfTextField
import com.clipforge.app.ui.components.CollectEffects
import com.clipforge.app.ui.components.FilterChips
import com.clipforge.app.ui.components.GroupedCard
import com.clipforge.app.ui.components.IconTile
import com.clipforge.app.ui.components.LinkText
import com.clipforge.app.ui.components.LogoutConfirmDialog
import com.clipforge.app.ui.components.LocalSnackbarHostState
import com.clipforge.app.ui.components.Meter
import com.clipforge.app.ui.components.ProjectRow
import com.clipforge.app.ui.components.RowDivider
import com.clipforge.app.ui.components.ScreenColumn
import com.clipforge.app.ui.components.ToggleRow
import com.clipforge.app.ui.theme.CfBrush
import com.clipforge.app.ui.theme.CfColors
import com.clipforge.app.ui.theme.color
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Projects

@Composable
fun ProjectsRoute(viewModel: ProjectsViewModel, onOpenEditor: (String) -> Unit, onOpenProcessing: (String) -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is ProjectsEffect.OpenEditor -> onOpenEditor(effect.projectId)
            is ProjectsEffect.OpenProcessing -> onOpenProcessing(effect.jobId)
            is ProjectsEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
        }
    }
    ProjectsScreen(state, viewModel::onEvent)
    ProjectsDialogs(state, viewModel::onEvent)
}

private enum class ProjectsPhase { Loading, Empty, List }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsScreen(state: ProjectsUiState, onEvent: (ProjectsEvent) -> Unit) {
    val focus = LocalFocusManager.current
    var sortMenu by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .hideKeyboardOnTap(),
    ) {
        // Header, search and filters stay put; only the list scrolls.
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state.isSelecting) {
                val count = state.selection.orEmpty().size
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    HeaderIconButton(Icons.Rounded.Close, Strings.Common.CANCEL, { onEvent(ProjectsEvent.StopSelecting) })
                    Spacer(Modifier.width(12.dp))
                    Text(Strings.Projects.selected(count), style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary, modifier = Modifier.weight(1f))
                    LinkText(Strings.Projects.SELECT_ALL, { onEvent(ProjectsEvent.SelectAll) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton(Strings.Projects.MOVE_TO_FOLDER, { onEvent(ProjectsEvent.MoveClicked(null)) }, Modifier.weight(1f), enabled = count > 0)
                    SecondaryButton(Strings.Projects.DELETE, { onEvent(ProjectsEvent.DeleteClicked(null)) }, Modifier.weight(1f), enabled = count > 0)
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(Strings.Projects.TITLE, style = MaterialTheme.typography.headlineMedium, color = CfColors.TextPrimary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AnimatedContent(
                            targetState = if (state.isLoading) "" else state.countLabel,
                            transitionSpec = { (fadeIn() + slideInVertically { it / 2 }).togetherWith(fadeOut() + slideOutVertically { -it / 2 }) },
                            label = "projectCount",
                        ) { label ->
                            Text(label, style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
                        }
                        Spacer(Modifier.width(10.dp))
                        Box {
                            HeaderIconButton(Icons.AutoMirrored.Rounded.Sort, Strings.Projects.SORT, { sortMenu = true })
                            DropdownMenu(sortMenu, onDismissRequest = { sortMenu = false }, containerColor = CfColors.Elevated) {
                                ProjectSort.entries.forEach { sort ->
                                    DropdownMenuItem(
                                        text = { Text(sort.label, color = if (sort == state.sort) CfColors.PrimaryText else CfColors.TextPrimary) },
                                        onClick = { sortMenu = false; onEvent(ProjectsEvent.SortSelected(sort)) },
                                    )
                                }
                            }
                        }
                    }
                }
                CfTextField(
                    value = state.query,
                    onValueChange = { onEvent(ProjectsEvent.QueryChanged(it)) },
                    placeholder = Strings.Projects.SEARCH,
                    leadingIcon = Icons.Rounded.Search,
                    imeAction = ImeAction.Search,
                    onImeAction = { focus.clearFocus() },
                )
            }
            val filters: List<EditType?> = listOf(null) + EditType.entries
            FilterChips(filters, state.filter, { it?.shortLabel ?: Strings.Common.ALL }) { onEvent(ProjectsEvent.FilterSelected(it)) }
            if (state.folders.isNotEmpty()) {
                FilterChips(listOf<String?>(null) + state.folders, state.folder, { it ?: Strings.Projects.ALL_FOLDERS }) { onEvent(ProjectsEvent.FolderSelected(it)) }
            }
            AnimatedVisibility(state.offline) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CfColors.Amber.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = CfColors.Amber, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(Strings.Projects.OFFLINE, style = MaterialTheme.typography.bodySmall, color = CfColors.TextPrimary, modifier = Modifier.weight(1f))
                    LinkText(Strings.Common.TRY_AGAIN, { onEvent(ProjectsEvent.Refresh) })
                }
            }
        }
        val phase = when {
            state.isLoading -> ProjectsPhase.Loading
            state.isEmpty -> ProjectsPhase.Empty
            else -> ProjectsPhase.List
        }
        // Pull down to reload the list from the server.
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { onEvent(ProjectsEvent.Refresh) },
            modifier = Modifier.weight(1f),
        ) {
            Crossfade(phase, Modifier.fillMaxSize(), label = "projectsPhase") { current ->
                when (current) {
                    ProjectsPhase.Loading -> SkeletonProjectList(count = 4, modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp))
                    // Scrollable so pulling down works on an empty list too.
                    ProjectsPhase.Empty -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Text(
                            state.emptyMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CfColors.TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 46.dp),
                        )
                    }
                    ProjectsPhase.List -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Stable keys: only visible rows are built, and rows slide into place when the filter changes.
                        items(state.visible, key = { it.id }) { project ->
                            ProjectRow(
                                project,
                                onClick = { onEvent(ProjectsEvent.ProjectClicked(project)) },
                                modifier = Modifier.animateItem(),
                                selected = state.selection?.let { project.id in it },
                                onMore = { onEvent(ProjectsEvent.MoreClicked(project)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectsDialogs(state: ProjectsUiState, onEvent: (ProjectsEvent) -> Unit) {
    when (val d = state.dialog) {
        null -> Unit
        is ProjectsDialog.Actions -> AlertDialog(
            onDismissRequest = { onEvent(ProjectsEvent.DialogDismissed) },
            containerColor = CfColors.Surface,
            title = { Text(d.project.title, color = CfColors.TextPrimary, maxLines = 2) },
            text = {
                Column {
                    listOf(
                        Strings.Projects.RENAME to ProjectsEvent.RenameClicked(d.project),
                        Strings.Projects.DUPLICATE to ProjectsEvent.DuplicateClicked(d.project),
                        Strings.Projects.MOVE_TO_FOLDER to ProjectsEvent.MoveClicked(d.project),
                        Strings.Projects.SELECT to ProjectsEvent.StartSelecting(d.project),
                        Strings.Projects.DELETE to ProjectsEvent.DeleteClicked(d.project),
                    ).forEach { (label, event) ->
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (event is ProjectsEvent.DeleteClicked) CfColors.Error else CfColors.TextPrimary,
                            modifier = Modifier.fillMaxWidth().pressable(RoundedCornerShape(10.dp)) { onEvent(event) }.padding(vertical = 14.dp, horizontal = 4.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { onEvent(ProjectsEvent.DialogDismissed) }) { Text(Strings.Common.CLOSE, color = CfColors.PrimaryText) } },
        )
        is ProjectsDialog.Rename -> TextDialog(Strings.Projects.RENAME_TITLE, d.text, Strings.Projects.SAVE, "", onEvent)
        is ProjectsDialog.MoveToFolder -> TextDialog(Strings.Projects.FOLDER_TITLE, d.text, Strings.Projects.MOVE, Strings.Projects.FOLDER_HINT, onEvent, state.folders)
        is ProjectsDialog.ConfirmDelete -> ConfirmDialog(
            title = Strings.Projects.deleteTitle(d.ids.size),
            body = Strings.Projects.DELETE_BODY,
            confirmLabel = Strings.Projects.DELETE,
            onConfirm = { onEvent(ProjectsEvent.DialogConfirmed) },
            onDismiss = { onEvent(ProjectsEvent.DialogDismissed) },
        )
    }
}

@Composable
private fun TextDialog(title: String, text: String, confirm: String, hint: String, onEvent: (ProjectsEvent) -> Unit, suggestions: List<String> = emptyList()) {
    AlertDialog(
        onDismissRequest = { onEvent(ProjectsEvent.DialogDismissed) },
        containerColor = CfColors.Surface,
        title = { Text(title, color = CfColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CfTextField(text, { onEvent(ProjectsEvent.DialogTextChanged(it)) }, placeholder = hint, imeAction = ImeAction.Done, onImeAction = { onEvent(ProjectsEvent.DialogConfirmed) })
                if (suggestions.isNotEmpty()) FilterChips(suggestions, text, { it }) { onEvent(ProjectsEvent.DialogTextChanged(it)) }
            }
        },
        confirmButton = { TextButton(onClick = { onEvent(ProjectsEvent.DialogConfirmed) }) { Text(confirm, color = CfColors.PrimaryText) } },
        dismissButton = { TextButton(onClick = { onEvent(ProjectsEvent.DialogDismissed) }) { Text(Strings.Common.CANCEL, color = CfColors.TextSecondary) } },
    )
}

// ---------------------------------------------------------------- Reports

@Composable
fun ReportsRoute(viewModel: ReportsViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReportsScreen(state, viewModel::onEvent)
}

@Composable
fun ReportsScreen(state: ReportsUiState, onEvent: (ReportsEvent) -> Unit) {
    ScreenColumn(spacing = 16.dp, bottomInset = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Strings.Reports.TITLE, style = MaterialTheme.typography.headlineMedium, color = CfColors.TextPrimary, modifier = Modifier.weight(1f))
            if (state.isLoading && state.report != null) {
                CircularProgressIndicator(color = CfColors.PrimaryText, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            }
        }

        PeriodSwitch(state.period) { onEvent(ReportsEvent.PeriodSelected(it)) }

        val report = state.report
        if (report == null) {
            ReportsSkeleton()
            return@ScreenColumn
        }
        // Dim the old numbers slightly while the next period loads.
        val dim by animateFloatAsState(if (state.isLoading) 0.6f else 1f, tween(Motion.MEDIUM_MS), label = "reportDim")
        Column(Modifier.graphicsLayer { alpha = dim }, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            KpiGrid(report)
            ChartCard(report, state, onEvent)
            EditsByType(report)
            StorageCard(report)
        }
    }
}

/** Week / Month / Year with a highlight that slides to the selected period. */
@Composable
private fun PeriodSwitch(selected: ReportPeriod, onSelect: (ReportPeriod) -> Unit) {
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CfColors.Surface)
            .border(1.dp, CfColors.Border, RoundedCornerShape(14.dp)).padding(4.dp),
    ) {
        val gap = 4.dp
        val count = ReportPeriod.entries.size
        val segment = (maxWidth - gap * (count - 1)) / count
        val indicatorX by animateDpAsState(
            targetValue = (segment + gap) * ReportPeriod.entries.indexOf(selected),
            animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
            label = "periodIndicator",
        )
        Box(
            Modifier.offset { IntOffset(indicatorX.roundToPx(), 0) }.width(segment).height(38.dp)
                .clip(RoundedCornerShape(10.dp)).background(CfColors.PrimaryStrong),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            ReportPeriod.entries.forEach { p ->
                val ink by animatedColor(if (p == selected) CfColors.OnColor else CfColors.TextSecondary)
                Box(
                    Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Tab) {
                            if (p != selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(p)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(p.label, color = ink, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                }
            }
        }
    }
}

@Composable
private fun ReportsSkeleton() {
    Column(Modifier.loadingSemantics(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SkeletonCard(Modifier.weight(1f))
                SkeletonCard(Modifier.weight(1f))
            }
        }
        SkeletonCard(Modifier.fillMaxWidth(), lines = 1, height = 220.dp)
        SkeletonCard(Modifier.fillMaxWidth(), lines = 2, height = 160.dp)
    }
}

@Composable
private fun KpiGrid(report: Report) {
    report.kpis.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { kpi ->
                CfCard(Modifier.weight(1f), contentPadding = PaddingValues(14.dp)) {
                    Text(kpi.label, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
                    Text(kpi.value, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = CfColors.TextPrimary)
                    Text(kpi.note, style = MaterialTheme.typography.labelSmall, color = if (kpi.note.startsWith("+")) CfColors.Success else CfColors.TextSecondary)
                }
            }
        }
    }
}

/** Single-series bar chart (so no legend), with a table view for accessibility. */
@Composable
private fun ChartCard(report: Report, state: ReportsUiState, onEvent: (ReportsEvent) -> Unit) {
    val haptics = LocalHapticFeedback.current
    CfCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(report.chartTitle, style = MaterialTheme.typography.titleSmall, color = CfColors.TextPrimary)
            LinkText(if (state.showTable) Strings.Reports.SHOW_CHART else Strings.Reports.SHOW_TABLE, { onEvent(ReportsEvent.ToggleTable) }, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(8.dp))
        val max = (report.chart.maxOfOrNull { it.value } ?: 1).coerceAtLeast(1).toFloat()
        AnimatedContent(state.showTable, transitionSpec = { fadeIn(tween(Motion.MEDIUM_MS)).togetherWith(fadeOut(tween(Motion.SHORT_MS))) }, label = "chartOrTable") { showTable ->
        Column {
        if (showTable) {
            report.chart.forEachIndexed { i, point ->
                if (i > 0) RowDivider()
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(point.label, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextPrimary)
                    Text(Strings.Reports.videos(point.value), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = CfColors.TextPrimary)
                }
            }
        } else {
            Text(state.selectedLabel, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().height(130.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                report.chart.forEachIndexed { i, point ->
                    val selected = state.selectedBar == i
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .clickable(role = Role.Button) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onEvent(ReportsEvent.BarSelected(i))
                            }
                            .semantics { contentDescription = Strings.Reports.barDescription(point.label, point.value) },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        ChartBar(point.value / max, i, selected)
                    }
                }
            }
            RowDivider()
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                report.chart.forEach {
                    Text(it.label, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = CfColors.TextSecondary)
                }
            }
        }
        }
        }
    }
}

/** One bar that grows to its value (staggered by [index]) and re-grows when the period changes. */
@Composable
private fun ChartBar(fraction: Float, index: Int, selected: Boolean) {
    val height = remember { Animatable(0f) }
    LaunchedEffect(fraction) {
        height.animateTo(fraction, tween(Motion.LONG_MS + 80, delayMillis = index * 25, easing = FastOutSlowInEasing))
    }
    val color by animatedColor(if (selected) CfColors.PrimaryText else CfColors.Primary)
    Box(
        Modifier.width(22.dp).fillMaxHeight()
            .drawBehind {
                val h = size.height * height.value
                val r = 4.dp.toPx()
                drawRoundRect(color, topLeft = Offset(0f, size.height - h), size = Size(size.width, h), cornerRadius = CornerRadius(r, r))
                // Square off the bottom corners so the bar sits flat on the baseline.
                if (h > r) drawRect(color, topLeft = Offset(0f, size.height - r), size = Size(size.width, r))
            },
    )
}

@Composable
private fun EditsByType(report: Report) {
    CfCard(Modifier.fillMaxWidth()) {
        Text(Strings.Reports.EDITS_BY_TYPE, style = MaterialTheme.typography.titleSmall, color = CfColors.TextPrimary)
        val total = report.editsByType.sumOf { it.second }.coerceAtLeast(1)
        val top = (report.editsByType.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1).toFloat()
        report.editsByType.forEach { (type, n) ->
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(type.label, style = MaterialTheme.typography.labelMedium, color = CfColors.TextPrimary)
                Text(Strings.Reports.share(n, n * 100 / total), style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
            }
            Spacer(Modifier.height(6.dp))
            // One measure, one color: identity is carried by the row label, not by hue.
            Meter(n / top, CfColors.Primary)
        }
    }
}

@Composable
private fun StorageCard(report: Report) {
    CfCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.Storage, CfColors.Cyan)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(Strings.Reports.CLOUD_STORAGE, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = CfColors.TextPrimary)
                    Text(
                        Strings.Reports.storage(oneDecimal(report.storageUsedGb), oneDecimal(report.storageTotalGb)),
                        style = MaterialTheme.typography.labelMedium,
                        color = CfColors.TextSecondary,
                    )
                }
                Meter((report.storageUsedGb / report.storageTotalGb).toFloat(), CfColors.Cyan)
            }
        }
    }
}

// ---------------------------------------------------------------- Profile

private val SettingsLink.icon: ImageVector
    get() = when (this) {
        SettingsLink.Account -> Icons.Rounded.Person
        SettingsLink.VerifyEmail -> Icons.Rounded.MarkEmailUnread
        SettingsLink.Plans -> Icons.Rounded.WorkspacePremium
        SettingsLink.Editing -> Icons.Rounded.Tune
        SettingsLink.Help -> Icons.AutoMirrored.Rounded.HelpOutline
        SettingsLink.Privacy -> Icons.Rounded.Lock
        SettingsLink.Terms -> Icons.Rounded.Description
    }

private val SettingsLink.tint: Color
    get() = when (this) {
        SettingsLink.Account -> CfColors.PrimaryText
        SettingsLink.VerifyEmail -> CfColors.Amber
        SettingsLink.Plans -> CfColors.Amber
        SettingsLink.Editing -> CfColors.Accent
        SettingsLink.Help -> CfColors.Cyan
        SettingsLink.Privacy -> CfColors.Lime
        SettingsLink.Terms -> CfColors.Amber
    }

@Composable
fun ProfileRoute(viewModel: ProfileViewModel, onLoggedOut: () -> Unit, onOpen: (SettingsLink) -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val photoPicker = rememberImagePicker(
        onResult = { viewModel.onEvent(ProfileEvent.PhotoPicked(it)) },
        onUnavailable = { scope.launch { snackbar.showSnackbar(Strings.NewProject.PICKER_UNAVAILABLE) } },
    )
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            ProfileEffect.LoggedOut -> onLoggedOut()
            is ProfileEffect.Open -> onOpen(effect.link)
            is ProfileEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
            ProfileEffect.PickPhoto -> photoPicker.launch()
        }
    }
    ProfileScreen(state, viewModel::onEvent)
}

@Composable
fun ProfileScreen(state: ProfileUiState, onEvent: (ProfileEvent) -> Unit) {
    if (state.confirmLogout) {
        LogoutConfirmDialog(
            onConfirm = { onEvent(ProfileEvent.LogoutConfirmed) },
            onDismiss = { onEvent(ProfileEvent.LogoutDismissed) },
        )
    }

    ScreenColumn(spacing = 16.dp, bottomInset = false) {
        Text(Strings.Profile.TITLE, style = MaterialTheme.typography.headlineMedium, color = CfColors.TextPrimary)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(CfBrush.BrandDiagonal)
                    .pressable(CircleShape, enabled = !state.isUploadingPhoto) { onEvent(ProfileEvent.PhotoClicked) },
                contentAlignment = Alignment.Center,
            ) {
                Text(state.user?.initials.orEmpty(), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                state.profile?.avatarUrl?.let { RemoteImage(it, contentDescription = Strings.Profile.PHOTO, modifier = Modifier.matchParentSize()) }
                if (state.isUploadingPhoto) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(state.user?.name.orEmpty(), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = CfColors.TextPrimary)
                Text(state.user?.email.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
            }
            LinkText(Strings.Common.EDIT, { onEvent(ProfileEvent.EditProfileClicked) })
        }

        // Plan card
        Crossfade(state.plan, label = "plan") { plan ->
            if (plan == null) {
                SkeletonCard(Modifier.fillMaxWidth().loadingSemantics(), lines = 3, height = 168.dp)
            } else {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(CfColors.Elevated)
                        .border(1.dp, CfColors.Primary.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.WorkspacePremium, contentDescription = null, tint = CfColors.Amber, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(plan.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = CfColors.TextPrimary, modifier = Modifier.weight(1f))
                        Text(plan.renewsLabel, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(Strings.Profile.AI_MINUTES, style = MaterialTheme.typography.bodySmall, color = CfColors.TextPrimary)
                        Text(state.planUsage, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
                    }
                    Meter(state.planFraction, CfColors.PrimaryText, track = CfColors.Background)
                    Text(
                        Strings.Profile.UPGRADE,
                        color = CfColors.OnColor,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                        modifier = Modifier.fillMaxWidth()
                            .pressable(RoundedCornerShape(12.dp)) { onEvent(ProfileEvent.UpgradeClicked) }
                            .background(CfBrush.Brand).padding(vertical = 13.dp),
                    )
                }
            }
        }

        SettingsLabel(Strings.Profile.PREFERENCES)
        GroupedCard {
            val prefs = state.preferences
            ToggleRow(Icons.Rounded.Notifications, CfColors.PrimaryText, Strings.Profile.NOTIFY_WHEN_READY, null, prefs.notifyWhenReady) {
                onEvent(ProfileEvent.PreferenceToggled(Preference.NotifyWhenReady, it))
            }
            RowDivider()
            ToggleRow(Icons.Rounded.CloudUpload, CfColors.Cyan, Strings.Profile.UPLOAD_WIFI_ONLY, null, prefs.uploadOnWifiOnly) {
                onEvent(ProfileEvent.PreferenceToggled(Preference.UploadOnWifiOnly, it))
            }
            RowDivider()
            ToggleRow(Icons.Rounded.Bolt, CfColors.Lime, Strings.Profile.AUTO_PUBLISH, null, prefs.autoPublish) {
                onEvent(ProfileEvent.PreferenceToggled(Preference.AutoPublish, it))
            }
        }

        SettingsLabel(Strings.Profile.ACCOUNT)
        GroupedCard {
            state.links.forEachIndexed { i, link ->
                if (i > 0) RowDivider()
                SettingsRow(link, state.linkValue(link)) { onEvent(ProfileEvent.LinkClicked(link)) }
            }
        }

        Row(
            Modifier.fillMaxWidth().height(52.dp)
                .pressable(RoundedCornerShape(16.dp), enabled = !state.isLoggingOut) { onEvent(ProfileEvent.LogoutClicked) }
                .background(CfColors.Error.copy(alpha = 0.12f))
                .border(1.dp, CfColors.Error.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.isLoggingOut) {
                CircularProgressIndicator(color = CfColors.Error, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            } else {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = CfColors.Error, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(Strings.Profile.LOG_OUT, color = CfColors.Error, style = MaterialTheme.typography.titleSmall)
        }
        Text(
            Strings.App.VERSION_LABEL,
            style = MaterialTheme.typography.labelSmall,
            color = CfColors.TextTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SettingsLabel(text: String) {
    Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, color = CfColors.TextSecondary, modifier = Modifier.padding(start = 4.dp))
}

@Composable
private fun SettingsRow(link: SettingsLink, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(link.icon, link.tint, size = 32.dp, iconSize = 17.dp, corner = 10.dp)
        Spacer(Modifier.width(14.dp))
        Text(link.title, style = MaterialTheme.typography.bodyLarge, color = CfColors.TextPrimary, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) {
            Text(value, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
            Spacer(Modifier.width(4.dp))
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = CfColors.TextTertiary)
    }
}
