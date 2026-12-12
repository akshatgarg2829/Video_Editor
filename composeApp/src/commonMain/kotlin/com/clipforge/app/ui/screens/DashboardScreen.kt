package com.clipforge.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipforge.app.data.EditType
import com.clipforge.app.data.MockData
import com.clipforge.app.theme.CfBrush
import com.clipforge.app.theme.CfColors
import com.clipforge.app.ui.components.CfCard
import com.clipforge.app.ui.components.IconTile
import com.clipforge.app.ui.components.ProjectRow
import com.clipforge.app.ui.components.ScreenColumn
import com.clipforge.app.ui.components.SectionHeader

@Composable
fun DashboardScreen(
    onCreate: () -> Unit,
    onOpenProject: () -> Unit,
    onSeeAllProjects: () -> Unit,
    onViewReport: () -> Unit,
) {
    ScreenColumn(spacing = 22.dp, bottomInset = false) {
        // Greeting
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(CfColors.Cyan, CfColors.Primary))),
                contentAlignment = Alignment.Center,
            ) { Text("AG", fontWeight = FontWeight.Bold, fontSize = 15.sp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Good evening", style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
                Text("Ready to create?", style = MaterialTheme.typography.headlineSmall)
            }
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(CfColors.Surface)
                    .border(1.dp, CfColors.Border, RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button, onClickLabel = "Notifications") { },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Notifications, contentDescription = "Notifications", tint = CfColors.TextPrimary, modifier = Modifier.size(20.dp))
                Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(8.dp).clip(CircleShape).background(CfColors.Accent))
            }
        }

        // Create CTA
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(24.dp, RoundedCornerShape(24.dp), ambientColor = CfColors.Primary, spotColor = CfColors.Primary)
                .clip(RoundedCornerShape(24.dp))
                .background(CfBrush.BrandDiagonal)
                .clickable(role = Role.Button, onClick = onCreate)
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Start a new AI edit", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                Text(
                    "Upload footage — AI cuts, captions and exports it for you.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.9f),
                )
            }
            Spacer(Modifier.width(16.dp))
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp)) }
        }

        // Stats
        SectionHeader("This month", "View report", onViewReport)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("Videos edited", "48", "+12 vs last", CfColors.Success, Modifier.weight(1f))
            StatCard("Hours saved", "36h", "45 min / video", CfColors.Cyan, Modifier.weight(1f))
            StatCard("Shorts made", "112", "+38 vs last", CfColors.Success, Modifier.weight(1f))
        }

        // Quick presets
        SectionHeader("Edit for…")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EditType.entries.forEach { type ->
                CfCard(
                    modifier = Modifier.weight(1f),
                    onClick = onCreate,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 14.dp, bottom = 12.dp),
                ) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        IconTile(type.icon(), type.color)
                        Spacer(Modifier.size(8.dp))
                        Text(type.shortLabel, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp))
                    }
                }
            }
        }

        // Recent projects
        SectionHeader("Recent projects", "See all", onSeeAllProjects)
        MockData.projects.take(3).forEach { project ->
            ProjectRow(project, onClick = onOpenProject)
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, delta: String, deltaColor: Color, modifier: Modifier) {
    CfCard(modifier = modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 14.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary, maxLines = 1)
        Spacer(Modifier.size(6.dp))
        Text(value, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.size(6.dp))
        Text(delta, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = deltaColor, maxLines = 1)
    }
}
