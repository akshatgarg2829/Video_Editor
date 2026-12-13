package com.clipforge.app.domain.model

/*
 * Domain models. Pure Kotlin: no Compose, no platform types, so they can be
 * shared with a future Ktor backend and unit-tested anywhere.
 */

enum class EditType(val label: String, val shortLabel: String, val description: String) {
    YouTube("YouTube Long", "YouTube", "Smart cuts, chapters, B-roll and captions"),
    Shorts("Shorts / Reels", "Shorts", "Best moments auto-clipped to 9:16"),
    Gaming("Gaming Montage", "Gaming", "Kills, clutches and hype moments + FX"),
    Podcast("Podcast / Talk", "Podcast", "Speaker focus and filler-word removal"),
}

enum class ProjectStatus(val label: String) {
    Ready("Ready"),
    Editing("Editing"),
    Draft("Draft"),
}

data class Project(
    val id: String,
    val title: String,
    val type: EditType,
    val status: ProjectStatus,
    /** Length of the edited video (or of the source footage while still a draft). */
    val durationSeconds: Int,
    /** Length of the raw footage the edit was made from. */
    val sourceDurationSeconds: Int,
    /** Human-friendly "last changed" text, e.g. "2h ago". Replaced by a timestamp once the backend exists. */
    val updatedLabel: String,
    /** 0–100 while the AI edit is running. */
    val progressPercent: Int = 0,
    val aspectRatio: AspectRatio = AspectRatio.Landscape,
    /** Picks one of the placeholder thumbnail gradients until real thumbnails exist. */
    val thumbnailIndex: Int = 0,
)

data class User(
    val id: String,
    val name: String,
    val email: String,
) {
    val initials: String
        get() = name.split(' ')
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifEmpty { email.take(1).uppercase() }
}

enum class AuthProvider(val label: String) { Google("Google"), Apple("Apple") }

/** A video file chosen for upload. */
data class MediaFile(
    val id: String,
    val fileName: String,
    val sizeBytes: Long,
    val durationSeconds: Int,
)

sealed interface UploadState {
    data class InProgress(val file: MediaFile, val uploadedBytes: Long) : UploadState {
        val fraction: Float get() = if (file.sizeBytes == 0L) 0f else uploadedBytes.toFloat() / file.sizeBytes
    }
    data class Done(val file: MediaFile) : UploadState
}

// ----------------------------------------------------------------- AI edit settings

enum class AspectRatio(val label: String) { Landscape("16:9"), Portrait("9:16"), Square("1:1") }

enum class TargetLength(val label: String, val seconds: Int?) {
    Auto("Auto", null),
    OneMinute("60 s", 60),
    TenMinutes("10 min", 600),
    Full("Full", null),
}

enum class AiTool(val title: String, val description: String, val enabledByDefault: Boolean) {
    RemoveSilences("Remove silences & mistakes", "Cuts dead air, retakes, menus", true),
    Captions("Auto captions", "Bold animated subtitles, 40+ languages", true),
    HypeFx("Hype moments & FX", "Zooms, slow-mo and hit sounds", true),
    Music("Background music", "Royalty-free, auto-ducked under voice", true),
    BRoll("B-roll & stock clips", "Adds visuals that match what you say", false),
    ColorGrade("Color grade", "Vivid look, balanced exposure", true),
    ;

    companion object {
        val defaults: Set<AiTool> get() = entries.filter { it.enabledByDefault }.toSet()
    }
}

data class EditSettings(
    val type: EditType,
    val brief: String,
    val aspectRatio: AspectRatio,
    val targetLength: TargetLength,
    val tools: Set<AiTool>,
)

// ----------------------------------------------------------------- AI edit job

enum class JobStage(val label: String, val endsAt: Float) {
    Analysing("Uploading & analysing footage", 0.12f),
    Transcribing("Transcribing speech", 0.28f),
    Highlights("Finding highlights & best moments", 0.50f),
    Cutting("Cutting silences & dead time", 0.66f),
    Polishing("Captions, music & FX", 0.86f),
    Rendering("Rendering 1080p", 1.00f),
    ;

    val startsAt: Float get() = if (ordinal == 0) 0f else entries[ordinal - 1].endsAt
}

data class EditJob(
    val id: String,
    val projectId: String,
    val projectTitle: String,
    val settings: EditSettings,
    val sourceDurationSeconds: Int,
    /** 0f..1f */
    val progress: Float,
) {
    val isComplete: Boolean get() = progress >= 1f
}

// ----------------------------------------------------------------- Editor

data class AiSuggestion(
    val id: String,
    val title: String,
    val detail: String,
)

// ----------------------------------------------------------------- Export

enum class VideoQuality(val label: String, val gigabytesPerTenMinutes: Double) {
    HD("720p", 0.6),
    FullHD("1080p", 1.2),
    UltraHD("4K", 3.9),
}

enum class FrameRate(val label: String, val sizeMultiplier: Double) {
    Fps30("30 fps", 0.7),
    Fps60("60 fps", 1.0),
}

enum class Destination(val label: String, val isPlatform: Boolean) {
    YouTube("YouTube", true),
    YouTubeShorts("YouTube Shorts", true),
    InstagramReels("Instagram Reels", true),
    Device("Save to device", false),
}

data class ExportSettings(
    val quality: VideoQuality,
    val frameRate: FrameRate,
    val destinations: Set<Destination>,
)

data class PublishMetadata(
    val title: String,
    val tags: List<String>,
    val thumbnailOptions: Int,
)

data class ExportResult(
    val projectId: String,
    val quality: VideoQuality,
    val sizeGigabytes: Double,
    val publishedTo: Set<Destination>,
)

// ----------------------------------------------------------------- Reports

enum class ReportPeriod(val label: String) { Week("Week"), Month("Month"), Year("Year") }

data class Kpi(val label: String, val value: String, val note: String)

data class ChartPoint(val label: String, val value: Int)

data class Report(
    val period: ReportPeriod,
    val chartTitle: String,
    val chart: List<ChartPoint>,
    val kpis: List<Kpi>,
    val editsByType: List<Pair<EditType, Int>>,
    val storageUsedGb: Double,
    val storageTotalGb: Double,
)

// ----------------------------------------------------------------- Profile

data class Plan(
    val name: String,
    val minutesUsed: Int,
    val minutesTotal: Int,
    val renewsLabel: String,
)

data class Preferences(
    val notifyWhenReady: Boolean = true,
    val uploadOnWifiOnly: Boolean = true,
    val autoPublish: Boolean = false,
)
