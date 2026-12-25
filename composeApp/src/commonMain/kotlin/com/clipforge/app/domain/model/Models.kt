package com.clipforge.app.domain.model

import com.clipforge.app.strings.Strings

/*
 * Domain models. Pure Kotlin: no Compose, no platform types, so they can be
 * shared with a future Ktor backend and unit-tested anywhere.
 */

enum class EditType(val label: String, val shortLabel: String, val description: String) {
    YouTube(Strings.EditTypes.YOUTUBE, Strings.EditTypes.YOUTUBE_SHORT, Strings.EditTypes.YOUTUBE_DESC),
    Shorts(Strings.EditTypes.SHORTS, Strings.EditTypes.SHORTS_SHORT, Strings.EditTypes.SHORTS_DESC),
    Gaming(Strings.EditTypes.GAMING, Strings.EditTypes.GAMING_SHORT, Strings.EditTypes.GAMING_DESC),
    Podcast(Strings.EditTypes.PODCAST, Strings.EditTypes.PODCAST_SHORT, Strings.EditTypes.PODCAST_DESC),
}

enum class ProjectStatus(val label: String) {
    Ready(Strings.ProjectStatuses.READY),
    Editing(Strings.ProjectStatuses.EDITING),
    Draft(Strings.ProjectStatuses.DRAFT),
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
    /** Picks one of the placeholder thumbnail gradients, shown until (or instead of) the real picture. */
    val thumbnailIndex: Int = 0,
    /** A frame of the video, once the server has made one. Null: the gradient only. */
    val thumbnailUrl: String? = null,
    /** The folder it's filed in on the Projects screen, or null. */
    val folder: String? = null,
    /** What to post with, as the user set it on the Export screen (null: use the AI's). */
    val publishTitle: String? = null,
    val publishDescription: String? = null,
    val publishTags: List<String>? = null,
    /** When it last changed, for sorting (epoch milliseconds; 0 when unknown). */
    val updatedAtMillis: Long = 0,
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

/** Result of asking the server whether the saved login is still valid. */
enum class SessionCheck {
    /** The server accepted the token. */
    Active,
    /** The server rejected the token (expired or account gone); the user was logged out. */
    Expired,
    /** The server couldn't be reached; the saved login is kept and checked next time. */
    Offline,
    /** There was no saved login to check. */
    SignedOut,
}

enum class AuthProvider(val label: String) { Google(Strings.AuthProviders.GOOGLE), Apple(Strings.AuthProviders.APPLE) }

/** A video file chosen for upload. */
/**
 * A video the Editor can play: [url] streams it (it works for a limited time, about an hour).
 * [edited] is false while only the original footage exists (the AI edit isn't finished).
 */
data class VideoSource(
    val url: String,
    val durationSeconds: Int,
    val edited: Boolean,
    /** The captions are drawn into the picture by the AI edit (the app then doesn't draw them again). */
    val burnedCaptions: Boolean = false,
    /** The server's id for this video file. Captions belong to a file, so they're looked up by it. */
    val mediaId: String = "",
)

/**
 * One line of captions: [text] is on screen from [startMillis] until [endMillis],
 * measured on the video it belongs to.
 */
data class Caption(
    val startMillis: Long,
    val endMillis: Long,
    val text: String,
)

/** The caption showing at [positionMillis], or null in a pause between lines. */
fun List<Caption>.at(positionMillis: Long): Caption? =
    firstOrNull { positionMillis >= it.startMillis && positionMillis < it.endMillis }

data class MediaFile(
    val id: String,
    val fileName: String,
    val sizeBytes: Long,
    val durationSeconds: Int,
)

/**
 * A video the user chose on the phone, before it's uploaded.
 *
 * [uri] is the platform's address for the file (Android: a `content://` URI from the picker).
 * The app never copies the file: it reads it straight from there while uploading.
 */
data class PickedVideo(
    val uri: String,
    val fileName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val durationSeconds: Int,
)

sealed interface UploadState {
    data class InProgress(val video: PickedVideo, val uploadedBytes: Long) : UploadState {
        val fraction: Float get() = if (video.sizeBytes == 0L) 0f else uploadedBytes.toFloat() / video.sizeBytes
    }
    /** Uploaded and confirmed by the server: [file] has the server's media id. */
    data class Done(val file: MediaFile) : UploadState
    data class Failed(val video: PickedVideo, val message: String) : UploadState
}

// ----------------------------------------------------------------- AI edit settings

enum class AspectRatio(val label: String) { Landscape(Strings.AspectRatios.LANDSCAPE), Portrait(Strings.AspectRatios.PORTRAIT), Square(Strings.AspectRatios.SQUARE) }

enum class TargetLength(val label: String, val seconds: Int?) {
    Auto(Strings.TargetLengths.AUTO, null),
    OneMinute(Strings.TargetLengths.ONE_MINUTE, 60),
    TenMinutes(Strings.TargetLengths.TEN_MINUTES, 600),
    Full(Strings.TargetLengths.FULL, null),
}

enum class AiTool(val title: String, val description: String, val enabledByDefault: Boolean) {
    RemoveSilences(Strings.AiTools.REMOVE_SILENCES, Strings.AiTools.REMOVE_SILENCES_DESC, true),
    RemoveFillers(Strings.AiTools.REMOVE_FILLERS, Strings.AiTools.REMOVE_FILLERS_DESC, true),
    Captions(Strings.AiTools.CAPTIONS, Strings.AiTools.CAPTIONS_DESC, true),
    HypeFx(Strings.AiTools.HYPE_FX, Strings.AiTools.HYPE_FX_DESC, true),
    Music(Strings.AiTools.MUSIC, Strings.AiTools.MUSIC_DESC, true),
    ColorGrade(Strings.AiTools.COLOR_GRADE, Strings.AiTools.COLOR_GRADE_DESC, true),
    CleanAudio(Strings.AiTools.CLEAN_AUDIO, Strings.AiTools.CLEAN_AUDIO_DESC, true),
    ;

    companion object {
        val defaults: Set<AiTool> get() = entries.filter { it.enabledByDefault }.toSet()
    }
}

/** What a montage is made of. [apiValue] is what the server expects; null: no montage. */
enum class MontageType(val label: String, val hint: String, val apiValue: String?) {
    None(Strings.Montage.OFF, "", null),
    Kills(Strings.Montage.KILLS, Strings.Montage.KILLS_HINT, "kills"),
    Funny(Strings.Montage.FUNNY, Strings.Montage.FUNNY_HINT, "funny"),
    Hype(Strings.Montage.HYPE, Strings.Montage.HYPE_HINT, "hype"),
    Mix(Strings.Montage.MIX, Strings.Montage.MIX_HINT, "mix"),
}

/** The order of a montage's plays. */
enum class MontageOrder(val label: String, val apiValue: String) {
    BuildUp(Strings.Montage.BUILD_UP, "buildup"),
    BestFirst(Strings.Montage.BEST_FIRST, "best_first"),
    Story(Strings.Montage.STORY, "story"),
}

data class EditSettings(
    val type: EditType,
    val brief: String,
    val aspectRatio: AspectRatio,
    val targetLength: TargetLength,
    val tools: Set<AiTool>,
    /** More uploaded clips to join after the main one (several clips in one project). */
    val extraMediaIds: List<String> = emptyList(),
    /** How many videos to make: 1 is one edit; 2–20 are separate Shorts of the best moments. */
    val shortsCount: Int = 1,
    /** How long each of those Shorts is, in seconds. */
    val shortSeconds: Int = 30,
    /** Make a montage, and of what (None: a normal edit). */
    val montage: MontageType = MontageType.None,
    /** The montage's order. */
    val montageOrder: MontageOrder = MontageOrder.BuildUp,
) {
    val makesShorts: Boolean get() = shortsCount >= 2 && montage == MontageType.None
    val makesMontage: Boolean get() = montage != MontageType.None

    companion object {
        const val MAX_SHORTS = 20
        /** The lengths offered for each clip, in seconds. */
        val SHORT_LENGTHS = listOf(10, 15, 30, 60)
    }
}

// ----------------------------------------------------------------- AI edit job

/** The steps of an AI edit, with the share of the total progress each one ends at (same as the server's). */
enum class JobStage(val label: String, val endsAt: Float) {
    // The server's stages and where each ends (see server jobs/JobModels.kt).
    Analysing(Strings.JobStages.ANALYSING, 0.15f),
    Transcribing(Strings.JobStages.TRANSCRIBING, 0.45f),
    Planning(Strings.JobStages.PLANNING, 0.50f),
    Rendering(Strings.JobStages.RENDERING, 0.95f),
    Saving(Strings.JobStages.SAVING, 1.00f),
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
    /** Why the edit failed, or null while it's running or once it's done. */
    val error: String? = null,
) {
    val isComplete: Boolean get() = error == null && progress >= 1f
    val isFailed: Boolean get() = error != null
    val isFinished: Boolean get() = isComplete || isFailed
}

// ----------------------------------------------------------------- Editor

/**
 * A change the AI suggests for another version of the edit. [changes] go to the server as they
 * are (e.g. `music=true`, `target=45`) when the user applies it.
 */
data class AiSuggestion(
    val id: String,
    val title: String,
    val detail: String,
    val changes: Map<String, String> = emptyMap(),
)

/** What the AI edit engine did, in plain words, plus publishing text and ideas for another version. */
data class EditReport(
    val title: String,
    val description: String,
    val tags: List<String>,
    /** "Cut 1:12 (40%): 3:00 → 1:48." */
    val actions: List<String>,
    /** "0:42 \"Let's go\" moment" */
    val highlights: List<String>,
    val suggestions: List<AiSuggestion>,
    /** "claude" when the Claude planner chose the moments, otherwise "local". */
    val planner: String = "local",
    /** What kind of footage the AI found it to be: "gaming", "talking", "vlog", "street", "daily". */
    val videoKind: String? = null,
    /** The description as the AI understood it ("Remove every part with bike"). */
    val understood: String? = null,
    /** What's in the video, most seen first. */
    val seen: List<SeenThing> = emptyList(),
    /** "Make 10 Shorts": each Short (best first) with its own video; empty for a normal edit. */
    val shorts: List<ShortClip> = emptyList(),
)

/** One of several Shorts made from the same footage. */
data class ShortClip(val index: Int, val title: String, val sourceStart: Double, val seconds: Double, val mediaId: String) {
    private fun clock(s: Double) = s.toInt().let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }
    /** "0:10" */
    val length: String get() = clock(seconds)
    /** Where it comes from in the footage: "12:05". */
    val from: String get() = clock(sourceStart)
}

/** Something seen in the video ("car") and how long it's on screen. */
data class SeenThing(val label: String, val seconds: Double) {
    val time: String get() = seconds.toInt().let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }
}

// ----------------------------------------------------------------- Notifications

enum class NotificationKind { EditReady, EditFailed, ExportReady, Welcome }

data class AppNotification(
    val id: String,
    val kind: NotificationKind,
    val title: String,
    val body: String,
    val projectId: String?,
    val timeLabel: String,
    val read: Boolean,
)

// ----------------------------------------------------------------- Export

enum class VideoQuality(val label: String, val gigabytesPerTenMinutes: Double) {
    HD(Strings.VideoQualities.HD, 0.6),
    FullHD(Strings.VideoQualities.FULL_HD, 1.2),
    UltraHD(Strings.VideoQualities.ULTRA_HD, 3.9),
}

enum class FrameRate(val label: String, val sizeMultiplier: Double) {
    Fps30(Strings.FrameRates.FPS_30, 0.7),
    Fps60(Strings.FrameRates.FPS_60, 1.0),
}

enum class Destination(val label: String, val isPlatform: Boolean) {
    YouTube(Strings.Destinations.YOUTUBE, true),
    YouTubeShorts(Strings.Destinations.YOUTUBE_SHORTS, true),
    InstagramReels(Strings.Destinations.INSTAGRAM_REELS, true),
    Device(Strings.Destinations.DEVICE, false),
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
    /** Where the video was saved on the phone (a content:// address on Android), for sharing. */
    val savedUri: String? = null,
    val fileName: String = "",
)

/** Where an export is. */
sealed interface ExportProgress {
    /** The server is rendering it at the chosen quality. */
    data class Rendering(val fraction: Float) : ExportProgress
    /** It's being saved to the phone's gallery. */
    data class Saving(val fraction: Float) : ExportProgress
}

// ----------------------------------------------------------------- Reports

enum class ReportPeriod(val label: String) { Week(Strings.ReportPeriods.WEEK), Month(Strings.ReportPeriods.MONTH), Year(Strings.ReportPeriods.YEAR) }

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

// ----------------------------------------------------------------- Live view

/** Something the server found in the live picture, in 0–1 coordinates of that picture. */
data class LiveBox(val label: String, val confidence: Double, val x1: Float, val y1: Float, val x2: Float, val y2: Float)

/** A stretch of the footage: kept, cut, a bad shot, or one of several Shorts. */
data class LiveSpan(val start: Double, val end: Double, val label: String = "")

/** What the server is doing with an edit right now. */
data class LiveView(
    val step: String,
    val progress: Int,
    val footageSeconds: Double,
    val frameAt: Double?,
    val frameVersion: Int,
    val frameWidth: Int,
    val frameHeight: Int,
    val boxes: List<LiveBox>,
    val sideways: Boolean,
    val brightness: Double?,
    val piecesLooked: Int,
    val seen: List<SeenThing>,
    val badShots: List<LiveSpan>,
    val kind: String?,
    val understood: String?,
    val kept: List<LiveSpan>,
    val cut: List<LiveSpan>,
    val shorts: List<LiveSpan>,
    val rendering: String?,
    val log: List<String>,
    val finished: Boolean,
    val error: String?,
)
