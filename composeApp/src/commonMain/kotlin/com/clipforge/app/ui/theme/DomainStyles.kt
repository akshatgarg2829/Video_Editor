package com.clipforge.app.ui.theme

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.clipforge.app.domain.model.AiTool
import com.clipforge.app.domain.model.Destination
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.strings.Strings

/*
 * How domain values look on screen. Kept in the UI layer so the domain stays
 * free of Compose types.
 */

val EditType.color: Color
    get() = when (this) {
        EditType.YouTube -> CfColors.AccentText
        EditType.Shorts -> CfColors.PrimaryText
        EditType.Gaming -> CfColors.Lime
        EditType.Podcast -> CfColors.Cyan
    }

val EditType.icon: ImageVector
    get() = when (this) {
        EditType.YouTube -> Icons.Rounded.SmartDisplay
        EditType.Shorts -> Icons.Rounded.Smartphone
        EditType.Gaming -> Icons.Rounded.SportsEsports
        EditType.Podcast -> Icons.Rounded.Mic
    }

val ProjectStatus.color: Color
    get() = when (this) {
        ProjectStatus.Ready -> CfColors.Success
        ProjectStatus.Editing -> CfColors.Amber
        ProjectStatus.Draft -> CfColors.TextSecondary
    }

val AiTool.color: Color
    get() = when (this) {
        AiTool.RemoveSilences -> CfColors.Cyan
        AiTool.Captions -> CfColors.Lime
        AiTool.HypeFx -> CfColors.AccentText
        AiTool.Music -> CfColors.PrimaryText
        AiTool.RemoveFillers -> CfColors.Amber
        AiTool.ColorGrade -> CfColors.Success
        AiTool.CleanAudio -> CfColors.Cyan
    }

val AiTool.icon: ImageVector
    get() = when (this) {
        AiTool.RemoveSilences -> Icons.Rounded.ContentCut
        AiTool.Captions -> Icons.Rounded.ClosedCaption
        AiTool.HypeFx -> Icons.Rounded.Bolt
        AiTool.Music -> Icons.Rounded.MusicNote
        AiTool.RemoveFillers -> Icons.Rounded.ContentCut
        AiTool.ColorGrade -> Icons.Rounded.Palette
        AiTool.CleanAudio -> Icons.Rounded.GraphicEq
    }

val Destination.color: Color
    get() = when (this) {
        Destination.YouTube -> CfColors.AccentText
        Destination.YouTubeShorts -> CfColors.PrimaryText
        Destination.InstagramReels -> CfColors.Amber
        Destination.Device -> CfColors.Cyan
    }

val Destination.mark: String
    get() = when (this) {
        Destination.YouTube -> Strings.Destinations.YOUTUBE_MARK
        Destination.YouTubeShorts -> Strings.Destinations.YOUTUBE_SHORTS_MARK
        Destination.InstagramReels -> Strings.Destinations.INSTAGRAM_REELS_MARK
        Destination.Device -> "↓"
    }

/** Placeholder thumbnail gradients until real thumbnails come from the backend. */
private val thumbnailPalettes = listOf(
    listOf(Color(0xFF1F6B3B), Color(0xFF2B1F6B)),
    listOf(Color(0xFF6B3B1F), Color(0xFF6B1F45)),
    listOf(Color(0xFF1F4B6B), Color(0xFF3B2A8C)),
    listOf(Color(0xFF6B1F2E), Color(0xFF3B2A8C)),
    listOf(Color(0xFF145B5B), Color(0xFF1F2E6B)),
    listOf(Color(0xFF4B4B1F), Color(0xFF6B3B1F)),
)

fun thumbnailColors(index: Int): List<Color> = thumbnailPalettes[index.mod(thumbnailPalettes.size)]
