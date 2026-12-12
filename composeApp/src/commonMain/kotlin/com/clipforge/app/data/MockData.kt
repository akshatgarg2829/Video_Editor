package com.clipforge.app.data

import androidx.compose.ui.graphics.Color
import com.clipforge.app.theme.CfColors

/** Sample content until the backend is connected. */
object MockData {
    val projects = listOf(
        Project("1", "Minecraft Hardcore Ep. 4", EditType.Gaming, "Gaming · 2h ago", "10:24", ProjectStatus.Ready,
            listOf(Color(0xFF1F6B3B), Color(0xFF2B1F6B))),
        Project("2", "Morning Routine Vlog", EditType.YouTube, "YouTube Long · 68%", "12:48", ProjectStatus.Editing,
            listOf(Color(0xFF6B3B1F), Color(0xFF6B1F45))),
        Project("3", "Top 5 AI Tools — Shorts ×6", EditType.Shorts, "Shorts · Yesterday", "0:58", ProjectStatus.Ready,
            listOf(Color(0xFF1F4B6B), Color(0xFF3B2A8C))),
        Project("4", "Valorant Ace Montage", EditType.Gaming, "Gaming · 3 days ago", "3:12", ProjectStatus.Ready,
            listOf(Color(0xFF6B1F2E), Color(0xFF3B2A8C))),
        Project("5", "Creator Talk #12", EditType.Podcast, "Podcast · 5 days ago", "48:30", ProjectStatus.Ready,
            listOf(Color(0xFF145B5B), Color(0xFF1F2E6B))),
        Project("6", "Budget Desk Setup 2026", EditType.YouTube, "YouTube Long · Not started", "22:05", ProjectStatus.Draft,
            listOf(Color(0xFF4B4B1F), Color(0xFF6B3B1F))),
    )

    val aiTools = listOf(
        AiTool("silence", "Remove silences & mistakes", "Cuts dead air, retakes, menus", CfColors.Cyan, true),
        AiTool("captions", "Auto captions", "Bold animated subtitles, 40+ languages", CfColors.Lime, true),
        AiTool("fx", "Hype moments & FX", "Zooms, slow-mo and hit sounds", CfColors.Accent, true),
        AiTool("music", "Background music", "Royalty-free, auto-ducked under voice", CfColors.PrimaryText, true),
        AiTool("broll", "B-roll & stock clips", "Adds visuals that match what you say", CfColors.Amber, false),
        AiTool("color", "Color grade", "Vivid look, balanced exposure", CfColors.Success, true),
    )

    data class Period(
        val name: String,
        val unit: String,
        val chartTitle: String,
        val labels: List<String>,
        val values: List<Int>,
        val kpis: List<Triple<String, String, String>>,
        val byType: List<Pair<EditType, Int>>,
    )

    val periods = listOf(
        Period("Week", "Day", "Videos edited per day",
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"), listOf(2, 1, 3, 2, 4, 6, 3),
            listOf(Triple("Videos edited", "21", "this week"), Triple("Time saved", "15h", "vs manual editing"),
                Triple("Shorts made", "46", "from 9 long videos"), Triple("Avg. render", "3.8 min", "per video")),
            listOf(EditType.Gaming to 9, EditType.Shorts to 7, EditType.YouTube to 3, EditType.Podcast to 2)),
        Period("Month", "Week", "Videos edited per week",
            listOf("W1", "W2", "W3", "W4"), listOf(8, 11, 13, 16),
            listOf(Triple("Videos edited", "48", "+12 vs last month"), Triple("Time saved", "36h", "about 45 min per video"),
                Triple("Shorts made", "112", "+38 vs last month"), Triple("Avg. render", "4.1 min", "per video")),
            listOf(EditType.Gaming to 19, EditType.Shorts to 14, EditType.YouTube to 10, EditType.Podcast to 5)),
        Period("Year", "Month", "Videos edited per month",
            listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D"),
            listOf(6, 9, 12, 10, 15, 18, 22, 25, 31, 38, 42, 48),
            listOf(Triple("Videos edited", "276", "since January"), Triple("Time saved", "207h", "about 26 workdays"),
                Triple("Shorts made", "640", "across 3 platforms"), Triple("Avg. render", "4.6 min", "per video")),
            listOf(EditType.Gaming to 104, EditType.Shorts to 88, EditType.YouTube to 56, EditType.Podcast to 28)),
    )
}
