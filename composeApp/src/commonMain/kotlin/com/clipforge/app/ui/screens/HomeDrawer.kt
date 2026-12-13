package com.clipforge.app.ui.screens

import com.clipforge.app.ui.components.pressable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipforge.app.platform.PlatformBackHandler
import com.clipforge.app.presentation.dashboard.DashboardEvent
import com.clipforge.app.presentation.dashboard.DashboardUiState
import com.clipforge.app.presentation.dashboard.DrawerItem
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.components.LogoutConfirmDialog
import com.clipforge.app.ui.components.Meter
import com.clipforge.app.ui.components.RowDivider
import com.clipforge.app.ui.theme.CfBrush
import com.clipforge.app.ui.theme.CfColors

/**
 * Side drawer for the home screen. It opens from the left when the avatar is tapped and covers the
 * bottom navigation too. Whether it is open lives in [DashboardUiState.isDrawerOpen]; this only mirrors it.
 */
@Composable
fun HomeDrawer(
    state: DashboardUiState,
    onEvent: (DashboardEvent) -> Unit,
    content: @Composable () -> Unit,
) {
    val drawerState = rememberDrawerState(if (state.isDrawerOpen) DrawerValue.Open else DrawerValue.Closed)
    val isOpenInState by rememberUpdatedState(state.isDrawerOpen)

    // ViewModel → drawer.
    LaunchedEffect(state.isDrawerOpen) {
        if (state.isDrawerOpen) drawerState.open() else drawerState.close()
    }
    // Drawer → ViewModel: the user closed it with a swipe or by tapping outside.
    LaunchedEffect(drawerState) {
        snapshotFlow { drawerState.currentValue }.collect { value ->
            if (value == DrawerValue.Closed && isOpenInState) onEvent(DashboardEvent.DrawerDismissed)
        }
    }
    PlatformBackHandler(enabled = state.isDrawerOpen) { onEvent(DashboardEvent.DrawerDismissed) }

    if (state.confirmLogout) {
        LogoutConfirmDialog(
            onConfirm = { onEvent(DashboardEvent.LogoutConfirmed) },
            onDismiss = { onEvent(DashboardEvent.LogoutDismissed) },
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        // Swipe only closes it; opening is from the avatar, so the system back gesture stays free.
        gesturesEnabled = state.isDrawerOpen,
        scrimColor = CfColors.Scrim,
        drawerContent = { DrawerSheet(state, onEvent) },
        content = content,
    )
}

@Composable
private fun DrawerSheet(state: DashboardUiState, onEvent: (DashboardEvent) -> Unit) {
    ModalDrawerSheet(
        modifier = Modifier.width(304.dp),
        drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
        drawerContainerColor = CfColors.Surface,
        drawerContentColor = CfColors.TextPrimary,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DrawerHeader(state)
            Spacer(Modifier.height(12.dp))
            PlanCard(state) { onEvent(DashboardEvent.DrawerItemClicked(DrawerItem.Upgrade)) }
            Spacer(Modifier.height(12.dp))

            SectionLabel(Strings.Drawer.SECTION_WORKSPACE)
            DrawerItem.workspace.forEach { item -> DrawerRow(item, state, onEvent) }

            Spacer(Modifier.height(8.dp))
            SectionLabel(Strings.Drawer.SECTION_ACCOUNT)
            DrawerItem.account.forEach { item -> DrawerRow(item, state, onEvent) }

            Spacer(Modifier.height(8.dp))
            RowDivider()
            Spacer(Modifier.height(4.dp))
            NavigationDrawerItem(
                label = { Text(Strings.Profile.LOG_OUT, fontWeight = FontWeight.SemiBold) },
                selected = false,
                onClick = { onEvent(DashboardEvent.LogoutClicked) },
                icon = { Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null) },
                colors = NavigationDrawerItemDefaults.colors(
                    unselectedContainerColor = Color.Transparent,
                    unselectedIconColor = CfColors.Error,
                    unselectedTextColor = CfColors.Error,
                ),
            )
            Text(
                Strings.App.VERSION_LABEL,
                style = MaterialTheme.typography.labelSmall,
                color = CfColors.TextTertiary,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp),
            )
        }
    }
}

@Composable
private fun DrawerHeader(state: DashboardUiState) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CfBrush.BrandDiagonal).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))
                .border(2.dp, Color.White.copy(alpha = 0.7f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text(state.userInitials, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                state.user?.name.orEmpty(),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                state.user?.email.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlanCard(state: DashboardUiState, onUpgrade: () -> Unit) {
    val plan = state.plan ?: return
    Column(
        Modifier.fillMaxWidth()
            .pressable(RoundedCornerShape(16.dp), pressedScale = 0.98f, onClick = onUpgrade)
            .background(CfColors.Elevated)
            .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WorkspacePremium, contentDescription = null, tint = CfColors.Amber, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(plan.name, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = CfColors.TextPrimary)
        }
        Meter(state.planFraction, CfColors.PrimaryText, track = CfColors.Background)
        Text(state.planUsage, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Strings.Drawer.UPGRADE, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = CfColors.PrimaryText)
                Text(Strings.Drawer.UPGRADE_NOTE, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
            }
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = CfColors.PrimaryText, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
        color = CfColors.TextTertiary,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun DrawerRow(item: DrawerItem, state: DashboardUiState, onEvent: (DashboardEvent) -> Unit) {
    NavigationDrawerItem(
        label = { Text(item.title, fontWeight = FontWeight.SemiBold) },
        selected = item == DrawerItem.Home,
        onClick = { onEvent(DashboardEvent.DrawerItemClicked(item)) },
        icon = { Icon(item.icon, contentDescription = null) },
        badge = { DrawerBadge(item, state) },
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = CfColors.Primary.copy(alpha = 0.22f),
            unselectedContainerColor = Color.Transparent,
            selectedIconColor = CfColors.PrimaryText,
            unselectedIconColor = CfColors.TextSecondary,
            selectedTextColor = CfColors.TextPrimary,
            unselectedTextColor = CfColors.TextPrimary,
            selectedBadgeColor = CfColors.TextSecondary,
            unselectedBadgeColor = CfColors.TextSecondary,
        ),
    )
}

@Composable
private fun DrawerBadge(item: DrawerItem, state: DashboardUiState) {
    when {
        item == DrawerItem.Projects && state.projectCount > 0 -> Text(
            state.projectCount.toString(),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = CfColors.TextPrimary,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(CfColors.Elevated).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        item == DrawerItem.Notifications && state.hasUnreadNotifications -> Box(
            Modifier.size(8.dp).clip(CircleShape).background(CfColors.Accent),
        )
    }
}

private val DrawerItem.icon: ImageVector
    get() = when (this) {
        DrawerItem.Home -> Icons.Rounded.Home
        DrawerItem.Projects -> Icons.Rounded.Folder
        DrawerItem.Reports -> Icons.Rounded.BarChart
        DrawerItem.Notifications -> Icons.Rounded.Notifications
        DrawerItem.NewEdit -> Icons.Rounded.AddCircle
        DrawerItem.Profile -> Icons.Rounded.Person
        DrawerItem.ConnectedAccounts -> Icons.Rounded.Link
        DrawerItem.Upgrade -> Icons.Rounded.WorkspacePremium
        DrawerItem.Help -> Icons.AutoMirrored.Rounded.HelpOutline
    }
