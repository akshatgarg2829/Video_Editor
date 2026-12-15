package com.clipforge.app.data.sample

import com.clipforge.app.domain.model.AiSuggestion
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.ChartPoint
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.Kpi
import com.clipforge.app.domain.model.MediaFile
import com.clipforge.app.domain.model.PickedVideo
import com.clipforge.app.domain.model.Plan
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.model.PublishMetadata
import com.clipforge.app.domain.model.Report
import com.clipforge.app.domain.model.ReportPeriod
import com.clipforge.app.domain.model.User

/** Sample content served by the fake repositories until the backend exists. */
object SampleData {
    val user = User(id = "u1", name = "Alex Rivera", email = "alex@creator.studio")

    /** Any account works in the fake backend except this one, which simulates a wrong password. */
    const val WRONG_PASSWORD_EMAIL = "wrong@clipforge.ai"

    val projects = listOf(
        Project("1", "Minecraft Hardcore Ep. 4", EditType.Gaming, ProjectStatus.Ready, 624, 2526, "2h ago", thumbnailIndex = 0),
        Project("2", "Morning Routine Vlog", EditType.YouTube, ProjectStatus.Editing, 768, 1940, "10 min ago", progressPercent = 68, thumbnailIndex = 1),
        Project("3", "Top 5 AI Tools — Shorts ×6", EditType.Shorts, ProjectStatus.Ready, 58, 1310, "Yesterday", aspectRatio = AspectRatio.Portrait, thumbnailIndex = 2),
        Project("4", "Valorant Ace Montage", EditType.Gaming, ProjectStatus.Ready, 192, 3605, "3 days ago", thumbnailIndex = 3),
        Project("5", "Creator Talk #12", EditType.Podcast, ProjectStatus.Ready, 2910, 4020, "5 days ago", thumbnailIndex = 4),
        Project("6", "Budget Desk Setup 2026", EditType.YouTube, ProjectStatus.Draft, 1325, 1325, "1 week ago", thumbnailIndex = 5),
    )

    val pickedVideo = PickedVideo(
        uri = "content://sample/gameplay_raw_0412.mp4",
        fileName = "gameplay_raw_0412.mp4",
        sizeBytes = 2_400_000_000,
        mimeType = "video/mp4",
        durationSeconds = 2526,
    )

    fun suggestionsFor(type: EditType): List<AiSuggestion> = when (type) {
        EditType.Gaming -> listOf(
            AiSuggestion("slow", "Slow-mo on the clutch at 03:42", "Hype moment · +1.2 s"),
            AiSuggestion("zoom", "Punch-in zoom on the final kill", "05:10 · face-cam focus"),
            AiSuggestion("hook", "Start with the boss fight as a hook", "Improves first 30 s retention"),
        )
        EditType.Shorts -> listOf(
            AiSuggestion("hook", "Open with the strongest line", "First 2 s decide the swipe"),
            AiSuggestion("captions", "Bigger captions on key words", "Better for silent viewing"),
            AiSuggestion("loop", "Make the ending loop to the start", "Boosts replays"),
        )
        EditType.YouTube -> listOf(
            AiSuggestion("chapters", "Add 6 chapters from your topics", "Shown in the YouTube progress bar"),
            AiSuggestion("broll", "B-roll when you mention the desk lamp", "07:15 · stock clip"),
            AiSuggestion("hook", "Tease the final result in the intro", "Improves first 30 s retention"),
        )
        EditType.Podcast -> listOf(
            AiSuggestion("speaker", "Switch camera to the active speaker", "42 switches found"),
            AiSuggestion("clips", "Make 3 Shorts from the best answers", "Ready to publish"),
            AiSuggestion("filler", "Remove 128 filler words", "“um”, “like”, “you know”"),
        )
    }

    fun metadataFor(project: Project) = PublishMetadata(
        title = when (project.type) {
            EditType.Gaming -> "I Survived 100 Days in Hardcore… Episode 4 Was INSANE"
            EditType.Shorts -> "5 AI Tools You Need in 2026 🤯"
            EditType.YouTube -> "${project.title} — Full Breakdown"
            EditType.Podcast -> "${project.title}: The Honest Conversation"
        },
        tags = when (project.type) {
            EditType.Gaming -> listOf("#minecraft", "#hardcore", "#gaming", "#survival")
            EditType.Shorts -> listOf("#shorts", "#ai", "#tech")
            EditType.YouTube -> listOf("#vlog", "#setup", "#creator")
            EditType.Podcast -> listOf("#podcast", "#creators", "#interview")
        },
        thumbnailOptions = 3,
    )

    val plan = Plan(name = "Free plan", minutesUsed = 84, minutesTotal = 120, renewsLabel = "Renews 1 Jan")

    fun report(period: ReportPeriod): Report = when (period) {
        ReportPeriod.Week -> Report(
            period, "Videos edited per day",
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").zip(listOf(2, 1, 3, 2, 4, 6, 3)).map { ChartPoint(it.first, it.second) },
            listOf(
                Kpi("Videos edited", "21", "this week"),
                Kpi("Time saved", "15h", "vs manual editing"),
                Kpi("Shorts made", "46", "from 9 long videos"),
                Kpi("Avg. render", "3.8 min", "per video"),
            ),
            listOf(EditType.Gaming to 9, EditType.Shorts to 7, EditType.YouTube to 3, EditType.Podcast to 2),
            12.4, 50.0,
        )
        ReportPeriod.Month -> Report(
            period, "Videos edited per week",
            listOf("W1", "W2", "W3", "W4").zip(listOf(8, 11, 13, 16)).map { ChartPoint(it.first, it.second) },
            listOf(
                Kpi("Videos edited", "48", "+12 vs last month"),
                Kpi("Time saved", "36h", "about 45 min per video"),
                Kpi("Shorts made", "112", "+38 vs last month"),
                Kpi("Avg. render", "4.1 min", "per video"),
            ),
            listOf(EditType.Gaming to 19, EditType.Shorts to 14, EditType.YouTube to 10, EditType.Podcast to 5),
            12.4, 50.0,
        )
        ReportPeriod.Year -> Report(
            period, "Videos edited per month",
            listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")
                .zip(listOf(6, 9, 12, 10, 15, 18, 22, 25, 31, 38, 42, 48)).map { ChartPoint(it.first, it.second) },
            listOf(
                Kpi("Videos edited", "276", "since January"),
                Kpi("Time saved", "207h", "about 26 workdays"),
                Kpi("Shorts made", "640", "across 3 platforms"),
                Kpi("Avg. render", "4.6 min", "per video"),
            ),
            listOf(EditType.Gaming to 104, EditType.Shorts to 88, EditType.YouTube to 56, EditType.Podcast to 28),
            12.4, 50.0,
        )
    }
}
