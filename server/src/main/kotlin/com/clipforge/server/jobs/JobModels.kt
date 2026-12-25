package com.clipforge.server.jobs

import com.clipforge.server.engine.CaptionStyle
import com.clipforge.server.engine.EditRequest
import com.clipforge.server.engine.EditSummary
import com.clipforge.server.engine.EditTimeline
import com.clipforge.server.engine.OutputQuality
import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

/** queued → running → done or failed. */
@Serializable
enum class JobStatus(val dbValue: String) {
    @SerialName("queued") Queued("queued"),
    @SerialName("running") Running("running"),
    @SerialName("done") Done("done"),
    @SerialName("failed") Failed("failed"),
    /** Stopped by the user before it finished. */
    @SerialName("cancelled") Cancelled("cancelled"),
}

/** An AI edit, or an export (the same edit rendered again in another size or frame rate). */
@Serializable
enum class JobKind(val dbValue: String) {
    @SerialName("edit") Edit("edit"),
    @SerialName("export") Export("export"),
    ;

    companion object {
        fun fromDb(value: String) = entries.firstOrNull { it.dbValue == value } ?: Edit
    }
}

/**
 * The steps of an edit, in order, with the share of the total progress each one ends at.
 * The app shows one row per step.
 */
@Serializable
enum class JobStage(val dbValue: String, val endsAt: Int) {
    @SerialName("queued") Queued("queued", 0),
    /** Loudness, motion, silences and scene changes. */
    @SerialName("analysing") Analysing("analysing", 15),
    /** Speech-to-text, word by word. */
    @SerialName("transcribing") Transcribing("transcribing", 45),
    /** Scoring moments and deciding the edit. */
    @SerialName("planning") Planning("planning", 50),
    @SerialName("rendering") Rendering("rendering", 95),
    @SerialName("saving") Saving("saving", 100),
    @SerialName("done") Done("done", 100),
    ;

    val startsAt: Int get() = if (ordinal == 0) 0 else entries[ordinal - 1].endsAt

    /** Overall progress (0–100) when this stage is [fraction] (0–1) done. */
    fun overall(fraction: Double): Int =
        (startsAt + (endsAt - startsAt) * fraction.coerceIn(0.0, 1.0)).toInt()

    companion object {
        /** Stages from before the engine (finding_silences, cutting, captions) read as "analysing". */
        fun fromDb(value: String) = entries.firstOrNull { it.dbValue == value } ?: Analysing
    }
}

/**
 * The tools of an edit besides shape, length and silence removal. Stored in one text column as
 * `key=value;key=value`, so adding a tool doesn't need a database change.
 */
data class JobOptions(
    val removeFillers: Boolean = true,
    val captionStyle: CaptionStyle = CaptionStyle.Auto,
    val hypeFx: Boolean = true,
    val music: Boolean = false,
    val colorGrade: Boolean = true,
    val cleanAudio: Boolean = true,
    val quality: OutputQuality = OutputQuality.FullHD,
    val fps: Int = 30,
    /** More clips joined after the main one, in order (several clips in one project). */
    val extraMediaIds: List<String> = emptyList(),
    /** Speech-to-text language: "auto" or a code like "en", "hi". */
    val language: String = "auto",
    /** "Make 10 clips": how many separate Shorts (2–20); null makes one edit. */
    val shortsCount: Int? = null,
    /** How long each of those is, in seconds; null: the usual length. */
    val shortSeconds: Int? = null,
    /** A montage of these moments ("kills", "funny", "hype", "mix"); null: not chosen in the app. */
    val montageStyle: String? = null,
    /** The montage's order ("buildup", "best_first", "story"). */
    val montageOrder: String? = null,
) {
    fun encode(): String = listOfNotNull(
        "fillers=$removeFillers", "captionStyle=${captionStyle.dbValue}", "hypeFx=$hypeFx", "music=$music",
        "colorGrade=$colorGrade", "cleanAudio=$cleanAudio", "quality=${quality.dbValue}", "fps=$fps",
        "more=${extraMediaIds.joinToString(",")}", "lang=$language",
        shortsCount?.let { "clips=$it" }, shortSeconds?.let { "clipSec=$it" },
        montageStyle?.let { "mStyle=$it" }, montageOrder?.let { "mOrder=$it" },
    ).joinToString(";")

    companion object {
        fun decode(text: String): JobOptions {
            val map = text.split(';').mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            val d = JobOptions()
            return JobOptions(
                removeFillers = map["fillers"]?.toBooleanStrictOrNull() ?: d.removeFillers,
                captionStyle = CaptionStyle.fromDb(map["captionStyle"]),
                hypeFx = map["hypeFx"]?.toBooleanStrictOrNull() ?: d.hypeFx,
                music = map["music"]?.toBooleanStrictOrNull() ?: d.music,
                colorGrade = map["colorGrade"]?.toBooleanStrictOrNull() ?: d.colorGrade,
                cleanAudio = map["cleanAudio"]?.toBooleanStrictOrNull() ?: d.cleanAudio,
                quality = OutputQuality.fromDb(map["quality"]),
                fps = map["fps"]?.toIntOrNull()?.takeIf { it == 30 || it == 60 } ?: d.fps,
                extraMediaIds = map["more"]?.split(',')?.filter { it.isNotBlank() } ?: emptyList(),
                language = map["lang"]?.takeIf { it.isNotBlank() } ?: "auto",
                shortsCount = map["clips"]?.toIntOrNull(),
                shortSeconds = map["clipSec"]?.toIntOrNull(),
                montageStyle = map["mStyle"]?.takeIf { com.clipforge.server.engine.MontageStyle.fromId(it) != null },
                montageOrder = map["mOrder"]?.takeIf { com.clipforge.server.engine.MontageOrder.fromId(it) != null },
            )
        }
    }
}

/** One AI edit, as the server keeps it. */
data class EditJob(
    val id: String,
    val userId: String,
    val projectId: String,
    /** The footage being edited (for an export: the original footage again). */
    val mediaId: String,
    val aspectRatio: AspectRatio,
    /** Longest the result may be, in seconds; null lets the engine decide. */
    val targetSeconds: Int?,
    val removeSilences: Boolean,
    /** Make captions (speech-to-text) for the edited video. */
    val captions: Boolean,
    val brief: String,
    val status: JobStatus,
    val stage: JobStage,
    val progress: Int,
    val error: String?,
    val outputMediaId: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
    val type: ProjectType = ProjectType.YouTube,
    val options: JobOptions = JobOptions(),
    val kind: JobKind = JobKind.Edit,
    /** What the engine did, once it's done. */
    val summary: EditSummary? = null,
    val startedAt: Instant? = null,
    val finishedAt: Instant? = null,
    /** A hand-made edit from the Editor (null: the AI plans it). */
    val manual: EditTimeline? = null,
) {
    fun toEditRequest() = EditRequest(
        type = type,
        aspectRatio = aspectRatio,
        targetSeconds = targetSeconds,
        brief = brief,
        removeSilences = removeSilences,
        removeFillers = options.removeFillers,
        captions = captions,
        captionStyle = options.captionStyle,
        hypeFx = options.hypeFx,
        music = options.music,
        colorGrade = options.colorGrade,
        cleanAudio = options.cleanAudio,
        quality = options.quality,
        fps = options.fps,
        manual = manual,
        language = options.language,
        shortsCount = options.shortsCount,
        shortSeconds = options.shortSeconds,
        montageStyle = com.clipforge.server.engine.MontageStyle.fromId(options.montageStyle),
        montageOrder = com.clipforge.server.engine.MontageOrder.fromId(options.montageOrder),
    )
}

/** Body of `POST /api/v1/jobs`. Everything but the ids may be left out. */
@Serializable
data class CreateJobRequest(
    val projectId: String,
    val mediaId: String,
    val aspectRatio: AspectRatio = AspectRatio.Landscape,
    val targetSeconds: Int? = null,
    val removeSilences: Boolean = true,
    val captions: Boolean = false,
    val brief: String = "",
    /** The edit type; left out, the project's type is used. */
    val type: ProjectType? = null,
    val removeFillers: Boolean = true,
    val captionStyle: CaptionStyle = CaptionStyle.Auto,
    val hypeFx: Boolean = true,
    val music: Boolean = false,
    val colorGrade: Boolean = true,
    val cleanAudio: Boolean = true,
    /** More uploaded clips to join after [mediaId], in order. */
    val extraMediaIds: List<String> = emptyList(),
    /** Speech-to-text language; left out, the user's setting is used. */
    val language: String? = null,
    /** Make this many separate Shorts (2–20) from the best moments; left out (or 1): one edit. */
    val shortsCount: Int? = null,
    /** How long each of those Shorts is, in seconds (3–180); left out: 30 s or the description's length. */
    val shortSeconds: Int? = null,
    /** Make a montage of: "kills", "funny", "hype" or "mix"; left out: not a montage unless the description asks. */
    val montageStyle: String? = null,
    /** The montage's order: "buildup" (best last), "best_first" or "story" (as it happened). */
    val montageOrder: String? = null,
)

/** A job as the app sees it. */
@Serializable
data class JobDto(
    val id: String,
    val projectId: String,
    val mediaId: String,
    val status: JobStatus,
    val stage: JobStage,
    val progress: Int,
    val error: String? = null,
    val outputMediaId: String? = null,
    /** Length of the edited video, once it's done. */
    val outputDurationSeconds: Int? = null,
    val createdAt: String,
    val updatedAt: String,
    val kind: JobKind = JobKind.Edit,
    /** What the engine did, once it's done. */
    val summary: EditSummary? = null,
)

fun EditJob.toDto(outputDurationSeconds: Int? = null) = JobDto(
    id = id,
    projectId = projectId,
    mediaId = mediaId,
    status = status,
    stage = stage,
    progress = progress,
    error = error,
    outputMediaId = outputMediaId,
    outputDurationSeconds = outputDurationSeconds,
    createdAt = createdAt.toString(),
    updatedAt = updatedAt.toString(),
    kind = kind,
    summary = summary,
)
