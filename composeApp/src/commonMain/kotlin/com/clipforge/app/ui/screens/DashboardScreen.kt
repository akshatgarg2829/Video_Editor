package com.clipforge.app.ui.screens

import androidx.compose.foundation.border

import com.clipforge.app.ui.components.RemoteImage

import com.clipforge.app.ui.components.LinkText

import androidx.compose.material.icons.rounded.MarkEmailUnread

import androidx.compose.animation.AnimatedVisibility

import com.clipforge.app.ui.components.pressable
import com.clipforge.app.ui.components.SkeletonStatRow
import com.clipforge.app.ui.components.SkeletonProjectList
import androidx.compose.runtime.key
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.Kpi
import com.clipforge.app.presentation.dashboard.DashboardEffect
import com.clipforge.app.presentation.dashboard.DashboardEvent
import com.clipforge.app.presentation.dashboard.DashboardUiState
import com.clipforge.app.presentation.dashboard.DashboardViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.components.CfCard
import com.clipforge.app.ui.components.CollectEffects
import com.clipforge.app.ui.components.HeaderIconButton
import com.clipforge.app.ui.components.IconTile
import com.clipforge.app.ui.components.LocalSnackbarHostState
import com.clipforge.app.ui.components.ProjectRow
import com.clipforge.app.ui.components.ScreenColumn
import com.clipforge.app.ui.components.SectionHeader
import com.clipforge.app.ui.theme.CfBrush
import com.clipforge.app.ui.theme.CfColors
import com.clipforge.app.ui.theme.color
import com.clipforge.app.ui.theme.icon
import kotlinx.coroutines.launch

/**
 * Home tab. [frame] wraps the screen in the tab scaffold (bottom navigation); the side drawer goes
 * around that frame so it covers the bottom navigation as well.
 */
@Composable
fun DashboardRoute(
    viewModel: DashboardViewModel,
    onNewProject: (EditType?) -> Unit,
    onOpenEditor: (String) -> Unit,
    onOpenProjects: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenProfile: () -> Unit,
    onLoggedOut: () -> Unit,
    frame: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
    onOpenNotifications: () -> Unit = {},
    onOpenHelp: () -> Unit = {},
    onOpenVerifyEmail: () -> Unit = {},
    onOpenPlans: () -> Unit = {},
    onOpenEditingSettings: () -> Unit = {},
    onOpenProcessing: (String) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is DashboardEffect.OpenNewProject -> onNewProject(effect.preset)
            is DashboardEffect.OpenEditor -> onOpenEditor(effect.projectId)
            is DashboardEffect.OpenProcessing -> onOpenProcessing(effect.jobId)
            DashboardEffect.OpenProjects -> onOpenProjects()
            DashboardEffect.OpenReports -> onOpenReports()
            DashboardEffect.OpenProfile -> onOpenProfile()
            DashboardEffect.OpenNotifications -> onOpenNotifications()
            DashboardEffect.OpenHelp -> onOpenHelp()
            DashboardEffect.LoggedOut -> onLoggedOut()
            is DashboardEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
            DashboardEffect.OpenVerifyEmail -> onOpenVerifyEmail()
            DashboardEffect.OpenPlans -> onOpenPlans()
            DashboardEffect.OpenEditingSettings -> onOpenEditingSettings()
        }
    }
    HomeDrawer(state, viewModel::onEvent) {
        frame { DashboardScreen(state, viewModel::onEvent) }
    }
}

@Composable
fun DashboardScreen(state: DashboardUiState, onEvent: (DashboardEvent) -> Unit) {
    ScreenColumn(spacing = 22.dp, bottomInset = false) {
        // Greeting
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .pressable(CircleShape, onClickLabel = Strings.Drawer.OPEN_MENU, pressedScale = 0.9f) { onEvent(DashboardEvent.AvatarClicked) }
                    .background(CfBrush.BrandDiagonal)
                    .semantics { contentDescription = Strings.Drawer.OPEN_MENU },
                contentAlignment = Alignment.Center,
            ) {
                Text(state.userInitials, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
                state.avatarUrl?.let { RemoteImage(it, contentDescription = null, modifier = Modifier.matchParentSize().clip(CircleShape)) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(state.greeting, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
                Text(Strings.Dashboard.READY_TO_CREATE, style = MaterialTheme.typography.headlineSmall, color = CfColors.TextPrimary)
            }
            HeaderIconButton(
                Icons.Rounded.Notifications,
                if (state.hasUnreadNotifications) Strings.Dashboard.NOTIFICATIONS_UNREAD else Strings.Dashboard.NOTIFICATIONS,
                { onEvent(DashboardEvent.NotificationsClicked) },
                badge = state.hasUnreadNotifications,
            )
        }

        AnimatedVisibility(state.showVerifyBanner) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CfColors.Amber.copy(alpha = 0.14f)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.MarkEmailUnread, contentDescription = null, tint = CfColors.Amber, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(Strings.VerifyEmail.BANNER, style = MaterialTheme.typography.bodySmall, color = CfColors.TextPrimary, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                LinkText(Strings.VerifyEmail.BANNER_ACTION, { onEvent(DashboardEvent.VerifyEmailClicked) })
            }
        }
        AnimatedVisibility(state.showTips) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CfColors.Surface)
                    .border(1.dp, CfColors.Primary.copy(alpha = 0.5f), RoundedCornerShape(18.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(Strings.Tips.TITLE, style = MaterialTheme.typography.titleSmall, color = CfColors.PrimaryText)
                listOf(Strings.Tips.ONE, Strings.Tips.TWO, Strings.Tips.THREE).forEachIndexed { i, tip ->
                    Text("${i + 1}. $tip", style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
                }
                LinkText(Strings.Tips.DISMISS, { onEvent(DashboardEvent.TipsDismissed) }, Modifier.align(Alignment.End))
            }
        }

        // Create CTA
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(20.dp, RoundedCornerShape(24.dp), ambientColor = CfColors.Primary, spotColor = CfColors.Primary)
                .pressable(RoundedCornerShape(24.dp), pressedScale = 0.98f) { onEvent(DashboardEvent.CreateClicked) }
                .background(CfBrush.BrandDiagonal)
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(Strings.Dashboard.CTA_TITLE, style = MaterialTheme.typography.headlineSmall, color = Color.White)
                Text(
                    Strings.Dashboard.CTA_BODY,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
            }
            Spacer(Modifier.width(16.dp))
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp)) }
        }

        // Stats
        SectionHeader(Strings.Dashboard.THIS_MONTH, Strings.Dashboard.VIEW_REPORT) { onEvent(DashboardEvent.ViewReportClicked) }
        Crossfade(state.isLoadingStats, label = "stats") { loading ->
            if (loading) {
                SkeletonStatRow()
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    state.stats.forEach { StatCard(it, Modifier.weight(1f)) }
                }
            }
        }

        // Quick presets
        SectionHeader(Strings.Dashboard.EDIT_FOR)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EditType.entries.forEach { type ->
                CfCard(
                    modifier = Modifier.weight(1f),
                    onClick = { onEvent(DashboardEvent.PresetClicked(type)) },
                    contentPadding = PaddingValues(top = 14.dp, bottom = 12.dp),
                ) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        IconTile(type.icon, type.color)
                        Spacer(Modifier.size(8.dp))
                        Text(type.shortLabel, style = MaterialTheme.typography.labelSmall, color = CfColors.TextPrimary)
                    }
                }
            }
        }

        // Recent projects
        SectionHeader(Strings.Dashboard.RECENT_PROJECTS, Strings.Dashboard.SEE_ALL) { onEvent(DashboardEvent.SeeAllProjectsClicked) }
        Crossfade(state.isLoadingProjects, label = "recentProjects") { loading ->
            when {
                loading -> SkeletonProjectList()
                state.recentProjects.isEmpty() -> Text(
                    Strings.Dashboard.NO_PROJECTS,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CfColors.TextSecondary,
                )
                // animateContentSize: a new project slides the list open instead of jumping.
                else -> Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    state.recentProjects.forEach { project ->
                        key(project.id) {
                            ProjectRow(project, onClick = { onEvent(DashboardEvent.ProjectClicked(project)) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCard(kpi: Kpi, modifier: Modifier) {
    CfCard(modifier = modifier, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)) {
        Text(kpi.label, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary, maxLines = 1)
        Spacer(Modifier.size(6.dp))
        Text(kpi.value, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = CfColors.TextPrimary)
        Spacer(Modifier.size(6.dp))
        Text(
            kpi.note,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold,
            // Only real gains are green; plain notes stay neutral.
            color = if (kpi.note.startsWith("+")) CfColors.Success else CfColors.TextSecondary,
            maxLines = 2,
        )
    }
}
