package com.clipforge.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipforge.app.data.MockData
import com.clipforge.app.theme.CfColors
import com.clipforge.app.ui.components.CardShape
import com.clipforge.app.ui.components.CfCard
import com.clipforge.app.ui.components.FilterChips
import com.clipforge.app.ui.components.IconTile
import com.clipforge.app.ui.components.ProjectRow
import com.clipforge.app.ui.components.RowDivider
import com.clipforge.app.ui.components.ScreenColumn
import com.clipforge.app.ui.components.ToggleRow

// ---------------------------------------------------------------- Projects

@Composable
fun ProjectsScreen(onOpenProject: () -> Unit) {
    var filter by remember { mutableStateOf("All") }
    var query by remember { mutableStateOf("") }
    val projects = MockData.projects
        .filter { filter == "All" || it.type.shortLabel == filter }
        .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }

    ScreenColumn(spacing = 14.dp, bottomInset = false) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Projects", style = MaterialTheme.typography.headlineMedium)
            Text("${projects.size} ${if (projects.size == 1) "video" else "videos"}", style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Search projects", color = CfColors.TextTertiary) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = CfColors.TextSecondary) },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = CfColors.Surface,
                unfocusedContainerColor = CfColors.Surface,
                focusedBorderColor = CfColors.Primary,
                unfocusedBorderColor = CfColors.Border,
                focusedTextColor = CfColors.TextPrimary,
                unfocusedTextColor = CfColors.TextPrimary,
                cursorColor = CfColors.Primary,
            ),
        )
        FilterChips(listOf("All", "YouTube", "Shorts", "Gaming", "Podcast"), filter) { filter = it }
        if (projects.isEmpty()) {
            Text(
                "No projects match. Try another filter.",
                style = MaterialTheme.typography.bodyMedium,
                color = CfColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
            )
        }
        projects.forEach { ProjectRow(it, onClick = onOpenProject) }
    }
}

// ---------------------------------------------------------------- Reports

@Composable
fun ReportsScreen() {
    var periodIndex by remember { mutableIntStateOf(1) }
    var hovered by remember { mutableIntStateOf(-1) }
    var showTable by remember { mutableStateOf(false) }
    val period = MockData.periods[periodIndex]

    ScreenColumn(spacing = 16.dp, bottomInset = false) {
        Text("Reports", style = MaterialTheme.typography.headlineMedium)

        // Period switch
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CfColors.Surface)
                .border(1.dp, CfColors.Border, RoundedCornerShape(14.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MockData.periods.forEachIndexed { i, p ->
                val on = i == periodIndex
                Box(
                    Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (on) CfColors.Primary else Color.Transparent)
                        .clickable(role = Role.Tab) { periodIndex = i; hovered = -1 },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(p.name, color = if (on) Color.White else CfColors.TextSecondary, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                }
            }
        }

        // KPI grid
        period.kpis.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (label, value, note) ->
                    CfCard(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                        Text(label, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
                        Text(value, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Text(note, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
                    }
                }
            }
        }

        // Bar chart (single series, so no legend) with a table view for accessibility
        CfCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(period.chartTitle, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (showTable) "Show chart" else "Show table",
                    color = CfColors.PrimaryText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    modifier = Modifier.clickable(role = Role.Button) { showTable = !showTable }.padding(vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            val max = period.values.max().toFloat()
            if (showTable) {
                period.labels.zip(period.values).forEachIndexed { i, (label, v) ->
                    if (i > 0) RowDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                        Text("$v videos", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }
            } else {
                Text(
                    if (hovered >= 0) "${period.labels[hovered]} · ${period.values[hovered]} videos" else "Tap a bar to see the number",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = Color(0xFFC9C9D6),
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().height(130.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    period.values.forEachIndexed { i, v ->
                        Box(
                            Modifier.weight(1f).fillMaxHeight()
                                .clickable(role = Role.Button) { hovered = i }
                                .semantics { contentDescription = "${period.labels[i]}: $v videos" },
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                Modifier.width(22.dp).fillMaxHeight(v / max)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(if (hovered == i) CfColors.PrimaryText else CfColors.Primary),
                            )
                        }
                    }
                }
                RowDivider()
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    period.labels.forEach {
                        Text(it, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = CfColors.TextSecondary)
                    }
                }
            }
        }

        // Edits by type
        CfCard(Modifier.fillMaxWidth()) {
            Text("Edits by type", style = MaterialTheme.typography.titleSmall)
            val total = period.byType.sumOf { it.second }
            val top = period.byType.maxOf { it.second }.toFloat()
            period.byType.forEach { (type, n) ->
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(type.label, style = MaterialTheme.typography.labelMedium)
                    Text("$n · ${n * 100 / total}%", style = MaterialTheme.typography.labelMedium, color = Color(0xFFC9C9D6))
                }
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(CfColors.Elevated)) {
                    Box(Modifier.fillMaxWidth(n / top).height(8.dp).clip(RoundedCornerShape(4.dp)).background(CfColors.Primary))
                }
            }
        }

        // Storage
        CfCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.Storage, CfColors.Cyan)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Cloud storage", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                        Text("12.4 of 50 GB", style = MaterialTheme.typography.labelMedium, color = Color(0xFFC9C9D6))
                    }
                    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(CfColors.Elevated)) {
                        Box(Modifier.fillMaxWidth(0.25f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(CfColors.Cyan))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Profile

@Composable
fun ProfileScreen(onLogout: () -> Unit) {
    val prefs = remember { mutableStateMapOf("notify" to true, "wifi" to true, "auto" to false) }

    ScreenColumn(spacing = 16.dp, bottomInset = false) {
        Text("Profile", style = MaterialTheme.typography.headlineMedium)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(Brush.linearGradient(listOf(CfColors.Cyan, CfColors.Primary))),
                contentAlignment = Alignment.Center,
            ) { Text("AG", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Akshat Garg", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold))
                Text("you@creator.studio", style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
            }
            Text("Edit", color = CfColors.PrimaryText, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.clickable(role = Role.Button) { }.padding(8.dp))
        }

        // Plan card
        Column(
            Modifier.fillMaxWidth().clip(CardShape)
                .background(Brush.linearGradient(listOf(CfColors.Primary.copy(alpha = 0.22f), CfColors.AccentDeep.copy(alpha = 0.18f))))
                .border(1.dp, CfColors.Primary.copy(alpha = 0.45f), CardShape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.WorkspacePremium, contentDescription = null, tint = CfColors.Amber, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Free plan", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), modifier = Modifier.weight(1f))
                Text("Renews 1 Jan", style = MaterialTheme.typography.bodySmall, color = Color(0xFFC9C9D6))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("AI edit minutes", style = MaterialTheme.typography.bodySmall)
                Text("84 of 120 used", style = MaterialTheme.typography.bodySmall, color = Color(0xFFC9C9D6))
            }
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.35f))) {
                Box(Modifier.fillMaxWidth(0.7f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(CfColors.TextPrimary))
            }
            Text(
                "Upgrade to Pro — 4K, unlimited exports",
                color = CfColors.Background,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CfColors.TextPrimary)
                    .clickable(role = Role.Button) { }.padding(vertical = 13.dp),
            )
        }

        SettingsLabel("PREFERENCES")
        Column(Modifier.fillMaxWidth().clip(CardShape).background(CfColors.Surface).border(1.dp, CfColors.Border, CardShape)) {
            ToggleRow(Icons.Rounded.Notifications, CfColors.PrimaryText, "Notify when edit is ready", null, prefs["notify"] == true) { prefs["notify"] = it }
            RowDivider()
            ToggleRow(Icons.Rounded.CloudUpload, CfColors.Cyan, "Upload on Wi-Fi only", null, prefs["wifi"] == true) { prefs["wifi"] = it }
            RowDivider()
            ToggleRow(Icons.Rounded.Bolt, CfColors.Lime, "Auto-publish when ready", null, prefs["auto"] == true) { prefs["auto"] = it }
        }

        SettingsLabel("ACCOUNT")
        Column(Modifier.fillMaxWidth().clip(CardShape).background(CfColors.Surface).border(1.dp, CfColors.Border, CardShape)) {
            SettingsLink(Icons.Rounded.Link, CfColors.Accent, "Connected accounts", "YouTube, Instagram")
            RowDivider()
            SettingsLink(Icons.Rounded.Movie, CfColors.Amber, "Default export quality", "1080p 60")
            RowDivider()
            SettingsLink(Icons.Rounded.ClosedCaption, CfColors.Lime, "Caption style & language", "Bold · English")
            RowDivider()
            SettingsLink(Icons.Rounded.Storage, CfColors.Cyan, "Storage", "12.4 GB")
            RowDivider()
            SettingsLink(Icons.AutoMirrored.Rounded.HelpOutline, CfColors.PrimaryText, "Help & feedback", "")
        }

        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp))
                .background(CfColors.Error.copy(alpha = 0.1f))
                .border(1.dp, CfColors.Error.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClick = onLogout),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = CfColors.Error, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Log out", color = CfColors.Error, style = MaterialTheme.typography.titleSmall)
        }
        Text("Clipforge AI · version 1.0.0", style = MaterialTheme.typography.labelSmall, color = CfColors.TextTertiary,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SettingsLabel(text: String) {
    Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, color = CfColors.TextSecondary, modifier = Modifier.padding(start = 4.dp))
}

@Composable
private fun SettingsLink(icon: ImageVector, color: Color, title: String, value: String) {
    Row(
        Modifier.fillMaxWidth().clickable { }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, color, size = 32.dp, iconSize = 17.dp, corner = 10.dp)
        Spacer(Modifier.width(14.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) {
            Text(value, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
            Spacer(Modifier.width(4.dp))
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = CfColors.TextTertiary)
    }
}
