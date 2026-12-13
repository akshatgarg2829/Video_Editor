package com.clipforge.app.ui.screens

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
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.clipforge.app.ui.components.LoadingBlock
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
fun ProjectsRoute(viewModel: ProjectsViewModel, onOpenEditor: (String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is ProjectsEffect.OpenEditor -> onOpenEditor(effect.projectId)
        }
    }
    ProjectsScreen(state, viewModel::onEvent)
}

@Composable
fun ProjectsScreen(state: ProjectsUiState, onEvent: (ProjectsEvent) -> Unit) {
    ScreenColumn(spacing = 14.dp, bottomInset = false) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(Strings.Projects.TITLE, style = MaterialTheme.typography.headlineMedium, color = CfColors.TextPrimary)
            if (!state.isLoading) Text(state.countLabel, style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
        }
        CfTextField(
            value = state.query,
            onValueChange = { onEvent(ProjectsEvent.QueryChanged(it)) },
            placeholder = Strings.Projects.SEARCH,
            leadingIcon = Icons.Rounded.Search,
        )
        val filters: List<EditType?> = listOf(null) + EditType.entries
        FilterChips(filters, state.filter, { it?.shortLabel ?: Strings.Common.ALL }) { onEvent(ProjectsEvent.FilterSelected(it)) }
        when {
            state.isLoading -> LoadingBlock()
            state.isEmpty -> Text(
                state.emptyMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = CfColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
            )
            else -> state.visible.forEach { project ->
                ProjectRow(project, onClick = { onEvent(ProjectsEvent.ProjectClicked(project)) })
            }
        }
    }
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

        // Period switch
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CfColors.Surface)
                .border(1.dp, CfColors.Border, RoundedCornerShape(14.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ReportPeriod.entries.forEach { p ->
                val on = p == state.period
                Box(
                    Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (on) CfColors.PrimaryStrong else Color.Transparent)
                        .clickable(role = Role.Tab) { onEvent(ReportsEvent.PeriodSelected(p)) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(p.label, color = if (on) CfColors.OnColor else CfColors.TextSecondary, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                }
            }
        }

        val report = state.report
        if (report == null) {
            LoadingBlock()
            return@ScreenColumn
        }
        // Dim the old numbers slightly while the next period loads.
        Column(Modifier.alpha(if (state.isLoading) 0.6f else 1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            KpiGrid(report)
            ChartCard(report, state, onEvent)
            EditsByType(report)
            StorageCard(report)
        }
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
    CfCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(report.chartTitle, style = MaterialTheme.typography.titleSmall, color = CfColors.TextPrimary)
            LinkText(if (state.showTable) Strings.Reports.SHOW_CHART else Strings.Reports.SHOW_TABLE, { onEvent(ReportsEvent.ToggleTable) }, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(8.dp))
        val max = (report.chart.maxOfOrNull { it.value } ?: 1).coerceAtLeast(1).toFloat()
        if (state.showTable) {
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
                            .clickable(role = Role.Button) { onEvent(ReportsEvent.BarSelected(i)) }
                            .semantics { contentDescription = Strings.Reports.barDescription(point.label, point.value) },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(
                            Modifier.width(22.dp).fillMaxHeight(point.value / max)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(if (selected) CfColors.PrimaryText else CfColors.Primary),
                        )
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
        SettingsLink.ConnectedAccounts -> Icons.Rounded.Link
        SettingsLink.ExportQuality -> Icons.Rounded.Movie
        SettingsLink.Captions -> Icons.Rounded.ClosedCaption
        SettingsLink.Storage -> Icons.Rounded.Storage
        SettingsLink.Help -> Icons.AutoMirrored.Rounded.HelpOutline
    }

private val SettingsLink.tint: Color
    get() = when (this) {
        SettingsLink.ConnectedAccounts -> CfColors.AccentText
        SettingsLink.ExportQuality -> CfColors.Amber
        SettingsLink.Captions -> CfColors.Lime
        SettingsLink.Storage -> CfColors.Cyan
        SettingsLink.Help -> CfColors.PrimaryText
    }

@Composable
fun ProfileRoute(viewModel: ProfileViewModel, onLoggedOut: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            ProfileEffect.LoggedOut -> onLoggedOut()
            is ProfileEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
        }
    }
    ProfileScreen(state, viewModel::onEvent)
}

@Composable
fun ProfileScreen(state: ProfileUiState, onEvent: (ProfileEvent) -> Unit) {
    if (state.confirmLogout) {
        AlertDialog(
            onDismissRequest = { onEvent(ProfileEvent.LogoutDismissed) },
            containerColor = CfColors.Elevated,
            titleContentColor = CfColors.TextPrimary,
            textContentColor = CfColors.TextSecondary,
            title = { Text(Strings.Profile.LOG_OUT_TITLE) },
            text = { Text(Strings.Profile.LOG_OUT_BODY) },
            confirmButton = {
                TextButton(onClick = { onEvent(ProfileEvent.LogoutConfirmed) }) {
                    Text(Strings.Profile.LOG_OUT, color = CfColors.Error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { onEvent(ProfileEvent.LogoutDismissed) }) {
                    Text(Strings.Common.CANCEL, color = CfColors.TextPrimary)
                }
            },
        )
    }

    ScreenColumn(spacing = 16.dp, bottomInset = false) {
        Text(Strings.Profile.TITLE, style = MaterialTheme.typography.headlineMedium, color = CfColors.TextPrimary)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(CfBrush.BrandDiagonal),
                contentAlignment = Alignment.Center,
            ) { Text(state.user?.initials.orEmpty(), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(state.user?.name.orEmpty(), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = CfColors.TextPrimary)
                Text(state.user?.email.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
            }
            LinkText(Strings.Common.EDIT, { onEvent(ProfileEvent.EditProfileClicked) })
        }

        // Plan card
        val plan = state.plan
        if (plan != null) {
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
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CfBrush.Brand)
                        .clickable(role = Role.Button) { onEvent(ProfileEvent.UpgradeClicked) }.padding(vertical = 13.dp),
                )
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
            SettingsLink.entries.forEachIndexed { i, link ->
                if (i > 0) RowDivider()
                SettingsRow(link, state.linkValue(link)) { onEvent(ProfileEvent.LinkClicked(link)) }
            }
        }

        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp))
                .background(CfColors.Error.copy(alpha = 0.12f))
                .border(1.dp, CfColors.Error.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .clickable(enabled = !state.isLoggingOut, role = Role.Button) { onEvent(ProfileEvent.LogoutClicked) },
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
