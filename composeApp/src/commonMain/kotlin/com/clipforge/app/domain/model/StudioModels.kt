package com.clipforge.app.domain.model

// ----------------------------------------------------------------- The Editor's timeline
// Clip and caption-line times are seconds of the ORIGINAL footage; text items and music are
// seconds of the EDITED video. Same shapes as the server's (engine/Studio.kt).

/** One kept piece of the footage, played at [speed] (0.25–4×). */
data class TimelineClip(
    val start: Double,
    val end: Double,
    val speed: Double = 1.0,
    val zoom: Double = 1.0,
    val flash: Boolean = false,
) {
    val length: Double get() = end - start
    val outputLength: Double get() = length / speed
}

data class CaptionLine(val start: Double, val end: Double, val text: String)

enum class CaptionMode(val apiValue: String) { Auto("auto"), Bold("bold"), Classic("classic"), None("none") }

enum class CaptionPosition(val apiValue: String) { Bottom("bottom"), Middle("middle"), Top("top") }

data class CaptionLook(
    val font: String = "Arial",
    val color: String = "#FFFFFF",
    val highlight: String = "#FFFF00",
    val size: Double = 1.0,
    val position: CaptionPosition = CaptionPosition.Bottom,
) {
    companion object {
        val FONTS = listOf("Arial", "Impact", "Georgia", "Verdana", "Courier New", "Comic Sans MS")
        val COLORS = listOf("#FFFFFF", "#FFFF00", "#FFD400", "#00E5FF", "#FF4D8D", "#A3E635")
    }
}

enum class OverlayPreset(val apiValue: String) { Title("title"), Subscribe("subscribe"), LowerThird("lower_third"), Arrow("arrow"), Label("label") }

data class TextOverlay(val text: String, val start: Double, val end: Double, val preset: OverlayPreset = OverlayPreset.Title)

enum class MusicMood(val apiValue: String) { None("none"), Energetic("energetic"), Chill("chill"), Calm("calm") }

data class MusicChoice(val mood: MusicMood = MusicMood.None, val volume: Double = 0.3, val start: Double = 0.0)

/** The whole edit as the Editor shows it; changed and sent back to render a hand-made version. */
data class EditTimeline(
    val clips: List<TimelineClip>,
    val captionMode: CaptionMode = CaptionMode.Auto,
    val captionLook: CaptionLook = CaptionLook(),
    val captionEdits: List<CaptionLine> = emptyList(),
    val overlays: List<TextOverlay> = emptyList(),
    val music: MusicChoice = MusicChoice(),
) {
    val outputSeconds: Double get() = clips.sumOf { it.outputLength }

    /** Where clip [index] starts in the edited video. */
    fun outputStartOf(index: Int): Double = clips.take(index).sumOf { it.outputLength }
}

/** Everything the Editor's timeline needs, from the server. */
data class StudioTimeline(
    val versionId: String,
    val aspectRatio: AspectRatio,
    val sourceSeconds: Double,
    /** Loudness 0–1, one value every [waveformStep] seconds of footage. */
    val waveform: List<Float>,
    val waveformStep: Double,
    val filmstripUrl: String?,
    val filmstripFrames: Int,
    /** "Before": the original footage. */
    val sourceUrl: String?,
    /** "After": the current edit. */
    val editUrl: String?,
    val burnedCaptions: Boolean,
    val timeline: EditTimeline,
    /** What's said, line by line (footage times, the user's corrections included). */
    val captions: List<CaptionLine>,
)

/** One version of a project's edit. */
data class EditVersion(
    val id: String,
    val label: String,
    val detail: String,
    val durationSeconds: Int,
    val current: Boolean,
    val timeLabel: String,
    val thumbnailUrl: String? = null,
)

/** What an edit will cost in AI minutes and roughly how long it takes. */
data class EditEstimate(val minutes: Int, val minutesLeft: Int, val fits: Boolean, val estimatedSeconds: Int)

/** A cover picture made on the server: [url] to load it, [fileName] to save it with. */
data class CoverPicture(val url: String, val fileName: String)

// ----------------------------------------------------------------- Account extras

enum class PlanTier { Free, Pro }

/** The user's settings, kept on the server (so they follow the account to a new phone). */
data class AccountSettings(
    val emailNotifications: Boolean = true,
    val pushNotifications: Boolean = true,
    val wifiOnlyUploads: Boolean = true,
    val defaultQuality: VideoQuality = VideoQuality.FullHD,
    val defaultFrameRate: FrameRate = FrameRate.Fps30,
    val captionMode: CaptionMode = CaptionMode.Auto,
    /** "auto", or a language code such as "en" or "hi". */
    val captionLanguage: String = "auto",
    val onboardingDone: Boolean = false,
)

data class Profile(
    val user: User,
    val emailVerified: Boolean,
    val avatarUrl: String?,
    val plan: PlanTier,
    val planLabel: String,
    val minutesUsed: Int,
    val minutesTotal: Int,
    val storageBytes: Long,
    val storageFiles: Int,
    val storageLimitGb: Int,
    val googleLinked: Boolean,
    val settings: AccountSettings,
    /** Caption fixes are kept to train better captions (turned on for this account on the server). */
    val trainingEnabled: Boolean = false,
)

/** How much caption training data this account has given. */
data class TrainingStats(val samples: Int, val corrected: Int, val confirmed: Int, val seconds: Double)

/** A picture chosen on the phone (profile photo). */
data class PickedImage(val bytes: ByteArray, val mimeType: String)
