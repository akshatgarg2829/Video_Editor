package com.clipforge.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipforge.app.theme.CfBrush
import com.clipforge.app.theme.CfColors
import com.clipforge.app.ui.components.CardShape
import com.clipforge.app.ui.components.ChoicePills
import com.clipforge.app.ui.components.HeaderIconButton
import com.clipforge.app.ui.components.IconTile
import com.clipforge.app.ui.components.PrimaryButton
import com.clipforge.app.ui.components.RowDivider
import com.clipforge.app.ui.components.ScreenColumn
import com.clipforge.app.ui.components.ScreenHeader
import com.clipforge.app.ui.components.ScreenWithBottomBar
import com.clipforge.app.ui.components.SecondaryButton

// ---------------------------------------------------------------- Editor

private data class Suggestion(val id: String, val title: String, val detail: String)

private val suggestions = listOf(
    Suggestion("slow", "Slow-mo on the clutch at 03:42", "Hype moment · +1.2 s"),
    Suggestion("zoom", "Punch-in zoom on the final kill", "05:10 · face-cam focus"),
    Suggestion("hook", "Start with the boss fight as a hook", "Improves first 30 s retention"),
)

private val editorTools: List<Pair<String, ImageVector>> = listOf(
    "AI" to Icons.Rounded.AutoAwesome,
    "Trim" to Icons.Rounded.ContentCut,
    "Captions" to Icons.Rounded.ClosedCaption,
    "Music" to Icons.Rounded.MusicNote,
    "Text" to Icons.Rounded.TextFields,
    "Crop" to Icons.Rounded.Crop,
)

@Composable
fun EditorScreen(onBack: () -> Unit, onExport: () -> Unit) {
    var playing by remember { mutableStateOf(false) }
    var tool by remember { mutableStateOf("AI") }
    val applied = remember { mutableStateMapOf<String, Boolean>() }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Minecraft Hardcore Ep. 4", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Saved · 10:24 edit from 42:06", style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
            }
            HeaderIconButton(Icons.AutoMirrored.Rounded.Undo, "Undo") { }
            Spacer(Modifier.width(10.dp))
            Text(
                "Export",
                color = Color.White,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(CfBrush.Brand)
                    .clickable(role = Role.Button, onClick = onExport)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }

        // Preview (placeholder until a real player is wired in)
        Box(
            Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF1F6B3B), Color(0xFF14324B), Color(0xFF2B1F6B)))),
        ) {
            Text(
                buildAnnotatedString {
                    append("THAT WAS ")
                    withStyle(SpanStyle(color = CfColors.Lime)) { append("INSANE!") }
                },
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp),
            )
            Box(
                Modifier.align(Alignment.Center).size(58.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.2f))
                    .clickable(role = Role.Button, onClickLabel = if (playing) "Pause" else "Play") { playing = !playing },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
            Text("03:42 / 10:24", fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart).padding(12.dp))
        }

        // Timeline
        Column(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp).fillMaxWidth()
                .clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
                .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 40.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("03:00", "03:30", "04:00", "04:30").forEach {
                    Text(it, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = CfColors.TextTertiary)
                }
            }
            Box {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Track("Video", 30.dp) {
                        Clip(2f, CfColors.Primary); Clip(1f, Color(0xFF5B44C2)); Clip(3f, CfColors.Primary, selected = true); Clip(1.4f, Color(0xFF5B44C2))
                    }
                    Track("Text", 20.dp) {
                        Clip(1.2f, CfColors.Lime.copy(alpha = 0.35f)); Gap(0.4f); Clip(2f, CfColors.Lime.copy(alpha = 0.35f)); Clip(1.6f, CfColors.Lime.copy(alpha = 0.35f))
                    }
                    Track("Music", 20.dp) { Clip(1f, CfColors.Cyan.copy(alpha = 0.3f)) }
                    Track("FX", 20.dp) {
                        Gap(3.2f); Clip(0.35f, CfColors.Accent.copy(alpha = 0.5f)); Gap(2f); Clip(0.35f, CfColors.Accent.copy(alpha = 0.5f)); Gap(1f)
                    }
                }
                // Playhead
                Box(Modifier.offset(x = 150.dp).width(2.dp).height(124.dp).background(Color.White))
            }
        }

        // AI suggestions
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val left = suggestions.count { applied[it.id] != true }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("AI suggestions", style = MaterialTheme.typography.titleSmall)
                Text(if (left > 0) "$left to review" else "All applied", style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
            }
            suggestions.forEach { s ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
                        .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconTile(Icons.Rounded.AutoAwesome, CfColors.PrimaryText, size = 34.dp, iconSize = 16.dp, corner = 10.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                        Text(s.detail, style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
                    }
                    if (applied[s.id] == true) {
                        Text("Applied", color = CfColors.Success, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    } else {
                        Text(
                            "Apply",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(CfColors.Primary)
                                .clickable(role = Role.Button) { applied[s.id] = true }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        // Tool bar
        Column(Modifier.fillMaxWidth().background(CfColors.Surface)) {
            RowDivider()
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 12.dp, vertical = 8.dp)) {
                editorTools.forEach { (label, icon) ->
                    val on = tool == label
                    val color = if (on) CfColors.PrimaryText else CfColors.TextSecondary
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Tab) { tool = label }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.height(5.dp))
                        Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun Track(label: String, height: Dp, clips: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(height), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CfColors.TextSecondary, modifier = Modifier.width(40.dp))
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

private data class Destination(val id: String, val label: String, val mark: String, val color: Color)

private val destinations = listOf(
    Destination("yt", "YouTube", "YT", CfColors.Accent),
    Destination("shorts", "YouTube Shorts (3 clips)", "S", CfColors.PrimaryText),
    Destination("ig", "Instagram Reels", "IG", CfColors.Amber),
    Destination("device", "Save to device", "↓", CfColors.Cyan),
)

@Composable
fun ExportScreen(onBack: () -> Unit, onHome: () -> Unit, onProjects: () -> Unit) {
    var quality by remember { mutableStateOf("1080p") }
    var fps by remember { mutableStateOf("60 fps") }
    var exported by remember { mutableStateOf(false) }
    val selected = remember { mutableStateMapOf("yt" to true, "shorts" to true, "ig" to false, "device" to true) }
    val size = when (quality) { "720p" -> "0.6 GB"; "4K" -> "3.9 GB"; else -> "1.2 GB" }

    if (exported) {
        val count = selected.filter { it.value && it.key != "device" }.size
        ScreenColumn(scrollable = false, spacing = 16.dp) {
            Spacer(Modifier.height(80.dp))
            Box(
                Modifier.align(Alignment.CenterHorizontally).size(96.dp).clip(CircleShape).background(CfColors.Success.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Check, contentDescription = null, tint = CfColors.Success, modifier = Modifier.size(48.dp)) }
            Text("Your video is live", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(
                "Exported in $quality · $size and published to $count ${if (count == 1) "platform" else "platforms"}. We saved a copy in Projects.",
                style = MaterialTheme.typography.bodyLarge,
                color = CfColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.weight(1f))
            PrimaryButton("Back to home", onHome)
            SecondaryButton("Open Projects", onProjects, Modifier.fillMaxWidth())
        }
        return
    }

    ScreenWithBottomBar(
        spacing = 16.dp,
        // TODO: call the render/export API and the YouTube / Instagram upload APIs.
        bottomBar = { PrimaryButton("Export & publish", { exported = true }) },
    ) {
        ScreenHeader("Export & share", onBack)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CfColors.Surface)
                .border(1.dp, CfColors.Border, RoundedCornerShape(18.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.width(110.dp).height(62.dp).clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF1F6B3B), Color(0xFF2B1F6B)))),
            )
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Minecraft Hardcore Ep. 4", style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp))
                Text("10:24 · 16:9 · $quality · $size", style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Quality", style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
            ChoicePills(listOf("720p", "1080p", "4K"), quality) { quality = it }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Frame rate", style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
            ChoicePills(listOf("30 fps", "60 fps"), fps) { fps = it }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Publish to", style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
            Column(Modifier.fillMaxWidth().clip(CardShape).background(CfColors.Surface).border(1.dp, CfColors.Border, CardShape)) {
                destinations.forEachIndexed { i, d ->
                    if (i > 0) RowDivider()
                    val on = selected[d.id] == true
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { selected[d.id] = !on }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(d.color.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) { Text(d.mark, color = d.color, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold) }
                        Spacer(Modifier.width(12.dp))
                        Text(d.label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp), modifier = Modifier.weight(1f))
                        Box(
                            Modifier.size(22.dp).clip(RoundedCornerShape(7.dp))
                                .background(if (on) CfColors.Primary else Color.Transparent)
                                .border(if (on) 0.dp else 2.dp, Color(0xFF3A3A4D), RoundedCornerShape(7.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (on) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CfColors.Primary.copy(alpha = 0.08f))
                .border(1.dp, CfColors.Primary.copy(alpha = 0.4f), RoundedCornerShape(18.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = CfColors.PrimaryText, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("AI-written title & tags", color = CfColors.PrimaryText, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold))
            }
            Text("I Survived 100 Days in Hardcore… Episode 4 Was INSANE", style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp))
            Text("#minecraft #hardcore #gaming #survival · Thumbnail: 3 options ready", style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
        }
    }
}
