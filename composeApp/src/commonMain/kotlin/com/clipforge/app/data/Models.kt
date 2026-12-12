package com.clipforge.app.data

import androidx.compose.ui.graphics.Color
import com.clipforge.app.theme.CfColors

enum class EditType(val label: String, val shortLabel: String, val description: String, val color: Color) {
    YouTube("YouTube Long", "YouTube", "Smart cuts, chapters, B-roll and captions", CfColors.Accent),
    Shorts("Shorts / Reels", "Shorts", "Best moments auto-clipped to 9:16", CfColors.PrimaryText),
    Gaming("Gaming Montage", "Gaming", "Kills, clutches and hype moments + FX", CfColors.Lime),
    Podcast("Podcast / Talk", "Podcast", "Speaker focus and filler-word removal", CfColors.Cyan),
}

enum class ProjectStatus(val label: String, val color: Color) {
    Ready("Ready", CfColors.Success),
    Editing("Editing", CfColors.Amber),
    Draft("Draft", CfColors.TextSecondary),
}

data class Project(
    val id: String,
    val title: String,
    val type: EditType,
    val meta: String,
    val duration: String,
    val status: ProjectStatus,
    val thumbnail: List<Color>,
)

data class AiTool(
    val id: String,
    val title: String,
    val description: String,
    val color: Color,
    val enabledByDefault: Boolean,
)
