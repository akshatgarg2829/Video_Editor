package com.clipforge.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipforge.app.data.EditType
import com.clipforge.app.data.MockData
import com.clipforge.app.theme.CfBrush
import com.clipforge.app.theme.CfColors
import com.clipforge.app.ui.components.CardShape
import com.clipforge.app.ui.components.ChoicePills
import com.clipforge.app.ui.components.GradientProgress
import com.clipforge.app.ui.components.HeaderIconButton
import com.clipforge.app.ui.components.IconTile
import com.clipforge.app.ui.components.PrimaryButton
import com.clipforge.app.ui.components.RowDivider
import com.clipforge.app.ui.components.ScreenHeader
import com.clipforge.app.ui.components.ScreenWithBottomBar
import com.clipforge.app.ui.components.SecondaryButton
import com.clipforge.app.ui.components.ToggleRow
import kotlinx.coroutines.delay

// ---------------------------------------------------------------- New project

@Composable
fun NewProjectScreen(onBack: () -> Unit, onContinue: (EditType) -> Unit) {
    var selected by remember { mutableStateOf(EditType.Gaming) }

    ScreenWithBottomBar(
        spacing = 16.dp,
        bottomBar = { PrimaryButton("Continue", { onContinue(selected) }) },
    ) {
        ScreenHeader("New project", onBack)

        // Upload drop zone
        // TODO: open the platform picker (Android: PickVisualMedia, iOS: PHPicker) via expect/actual.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(CfColors.Primary.copy(alpha = 0.07f))
                .drawBehind {
                    drawRoundRect(
                        color = CfColors.Primary.copy(alpha = 0.6f),
                        cornerRadius = CornerRadius(24.dp.toPx()),
                        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f))),
                    )
                }
                .clickable(role = Role.Button) { }
                .padding(vertical = 18.dp, horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(CfBrush.BrandDiagonal),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp)) }
            Text("Tap to upload footage", style = MaterialTheme.typography.titleMedium)
            Text("MP4, MOV, MKV · up to 4 GB · 4K", style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                listOf("Gallery", "Files", "Drive", "Record").forEach { source ->
                    Text(
                        source,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = Color(0xFFC9C9D6),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(CfColors.Elevated)
                            .border(1.dp, CfColors.Border, CircleShape)
                            .clickable(role = Role.Button) { }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }

        // Upload in progress
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
                .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF1F6B3B), Color(0xFF2B1F6B)))),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Movie, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("gameplay_raw_0412.mp4", style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp))
                GradientProgress(0.76f)
                Text("1.8 of 2.4 GB · 42 min footage", style = MaterialTheme.typography.labelSmall, color = CfColors.TextSecondary)
            }
            Spacer(Modifier.width(12.dp))
            Text("76%", color = CfColors.PrimaryText, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
        }

        Text("What are you making?", style = MaterialTheme.typography.titleMedium)
        EditType.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { type ->
                    PresetCard(type, selected == type, Modifier.weight(1f)) { selected = type }
                }
            }
        }
    }
}

@Composable
private fun PresetCard(type: EditType, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .heightIn(min = 140.dp)
            .clip(CardShape)
            .background(if (selected) type.color.copy(alpha = 0.08f) else CfColors.Surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) type.color else CfColors.Border, CardShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconTile(type.icon(), type.color, size = 44.dp, iconSize = 22.dp, corner = 14.dp)
        Text(type.label, style = MaterialTheme.typography.titleSmall)
        Text(type.description, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
    }
}

// ---------------------------------------------------------------- AI settings

private fun toolIcon(id: String): ImageVector = when (id) {
    "silence" -> Icons.Rounded.ContentCut
    "captions" -> Icons.Rounded.ClosedCaption
    "fx" -> Icons.Rounded.Bolt
    "music" -> Icons.Rounded.MusicNote
    "broll" -> Icons.Rounded.Movie
    "color" -> Icons.Rounded.Palette
    else -> Icons.Rounded.AutoFixHigh
}

@Composable
fun AiSettingsScreen(type: EditType, onBack: () -> Unit, onGenerate: () -> Unit) {
    var brief by remember {
        mutableStateOf(
            when (type) {
                EditType.Gaming -> "Make a 10-minute highlight video. Keep all the clutch fights, cut the looting and menus, add hype music and big captions."
                EditType.Shorts -> "Find the 5 most engaging moments and turn each into a 45-second vertical Short with captions."
                EditType.YouTube -> "Tighten the pacing, remove mistakes, add chapters and B-roll where I mention products."
                EditType.Podcast -> "Remove filler words and long pauses, keep the camera on whoever is speaking."
            },
        )
    }
    var format by remember { mutableStateOf(if (type == EditType.Shorts) "9:16" else "16:9") }
    var length by remember { mutableStateOf(if (type == EditType.Shorts) "60 s" else "10 min") }
    val tools = remember { mutableStateMapOf<String, Boolean>().apply { MockData.aiTools.forEach { put(it.id, it.enabledByDefault) } } }
    val enabledCount = tools.values.count { it }

    ScreenWithBottomBar(
        spacing = 18.dp,
        bottomBar = {
            Text(
                "$enabledCount AI tools on · $format · $length · about 4 min to render",
                style = MaterialTheme.typography.bodySmall,
                color = CfColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            PrimaryButton("Generate AI edit", onGenerate, icon = Icons.Rounded.AutoAwesome)
        },
    ) {
        ScreenHeader("AI edit settings", onBack, trailing = {
            Text(
                type.shortLabel,
                color = type.color,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).background(type.color.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        })

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Tell the AI what you want", style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
            OutlinedTextField(
                value = brief,
                onValueChange = { brief = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp),
                shape = RoundedCornerShape(16.dp),
                supportingText = { Text("AI understands plain language", color = CfColors.PrimaryText) },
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
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Output format", style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
            ChoicePills(listOf("16:9", "9:16", "1:1"), format) { format = it }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Target length", style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
            ChoicePills(listOf("Auto", "60 s", "10 min", "Full"), length) { length = it }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("AI tools", style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
            Column(Modifier.fillMaxWidth().clip(CardShape).background(CfColors.Surface).border(1.dp, CfColors.Border, CardShape)) {
                MockData.aiTools.forEachIndexed { i, tool ->
                    if (i > 0) RowDivider()
                    ToggleRow(
                        icon = toolIcon(tool.id),
                        color = tool.color,
                        title = tool.title,
                        description = tool.description,
                        checked = tools[tool.id] == true,
                        onCheckedChange = { tools[tool.id] = it },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Processing

private val processingSteps = listOf(
    "Uploading & analysing footage" to 0.12f,
    "Transcribing speech" to 0.28f,
    "Finding highlights & clutch moments" to 0.50f,
    "Cutting silences & menus" to 0.66f,
    "Captions, music & FX" to 0.86f,
    "Rendering 1080p" to 1.00f,
)

@Composable
fun ProcessingScreen(onClose: () -> Unit, onPreview: () -> Unit) {
    // Simulated progress — replace with real job status from the backend.
    var progress by remember { mutableFloatStateOf(0.08f) }
    LaunchedEffect(Unit) {
        while (progress < 1f) {
            delay(180)
            progress = (progress + 0.02f).coerceAtMost(1f)
        }
    }
    val done = progress >= 1f

    ScreenWithBottomBar(
        spacing = 18.dp,
        bottomBar = {
            if (done) {
                PrimaryButton("Preview your edit", onPreview)
            } else {
                SecondaryButton("Keep editing in background", onClose, Modifier.fillMaxWidth())
            }
            Text(
                "We'll notify you when it's ready — you can close the app.",
                style = MaterialTheme.typography.bodySmall,
                color = CfColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            HeaderIconButton(Icons.Rounded.Close, "Close", onClose)
            Text("AI is editing", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.size(44.dp))
        }

        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ProgressRing(progress, Modifier.size(200.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(progress * 100).toInt()}%", fontSize = 48.sp, fontWeight = FontWeight.ExtraBold)
                val minsLeft = ((1f - progress) * 4f).toInt() + 1
                Text(
                    if (done) "Ready to preview" else "About $minsLeft min left",
                    style = MaterialTheme.typography.labelMedium,
                    color = CfColors.TextSecondary,
                )
            }
        }

        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Minecraft Hardcore Ep. 4", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold))
            Text("Gaming · 16:9 · 10 min from 42 min", style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
        }

        Column(
            Modifier.fillMaxWidth().clip(CardShape).background(CfColors.Surface).border(1.dp, CfColors.Border, CardShape)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            var start = 0f
            processingSteps.forEachIndexed { i, (label, end) ->
                if (i > 0) RowDivider()
                val stepDone = progress >= end
                val active = !stepDone && progress >= start
                val local = if (active) (((progress - start) / (end - start)) * 100).toInt() else 0
                start = end
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(24.dp).clip(CircleShape)
                            .background(if (stepDone) CfColors.Success else Color.Transparent)
                            .border(
                                if (stepDone) 0.dp else 2.dp,
                                if (active) CfColors.PrimaryText else CfColors.Border,
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (stepDone) Icon(Icons.Rounded.Check, contentDescription = null, tint = CfColors.Background, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        label,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp),
                        color = if (stepDone || active) CfColors.TextPrimary else CfColors.TextTertiary,
                    )
                    Text(
                        when {
                            stepDone -> "Done"
                            active -> "$local%"
                            else -> ""
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (stepDone) CfColors.Success else CfColors.PrimaryText,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgressRing(progress: Float, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = 14.dp.toPx()
        val inset = stroke / 2
        val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
        val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
        drawArc(
            color = CfColors.Elevated,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(stroke),
        )
        rotate(-90f) {
            drawArc(
                brush = Brush.sweepGradient(listOf(CfColors.Primary, CfColors.Accent, CfColors.Primary)),
                startAngle = 0f,
                sweepAngle = 360f * progress,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}
