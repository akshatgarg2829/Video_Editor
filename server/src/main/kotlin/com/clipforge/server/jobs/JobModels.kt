package com.clipforge.server.jobs

import com.clipforge.server.projects.AspectRatio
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
}

/**
 * The steps of an edit, in order, with the share of the total progress each one ends at.
 * The app shows one row per step.
 */
@Serializable
enum class JobStage(val dbValue: String, val endsAt: Int) {
    @SerialName("queued") Queued("queued", 0),
    @SerialName("analysing") Analysing("analysing", 5),
    @SerialName("finding_silences") FindingSilences("finding_silences", 25),
    @SerialName("cutting") Cutting("cutting", 30),
    @SerialName("rendering") Rendering("rendering", 90),
    @SerialName("captions") Captions("captions", 97),
    @SerialName("saving") Saving("saving", 100),
    @SerialName("done") Done("done", 100),
    ;

    val startsAt: Int get() = if (ordinal == 0) 0 else entries[ordinal - 1].endsAt

    /** Overall progress (0–100) when this stage is [fraction] (0–1) done. */
    fun overall(fraction: Double): Int =
        (startsAt + (endsAt - startsAt) * fraction.coerceIn(0.0, 1.0)).toInt()

    companion object {
        fun fromDb(value: String) = entries.first { it.dbValue == value }
    }
}

/** One AI edit, as the server keeps it. */
data class EditJob(
    val id: String,
    val userId: String,
    val projectId: String,
    val mediaId: String,
    val aspectRatio: AspectRatio,
    /** Longest the result may be, in seconds; null keeps everything. */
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
)

/** Body of `POST /api/v1/jobs`. */
@Serializable
data class CreateJobRequest(
    val projectId: String,
    val mediaId: String,
    val aspectRatio: AspectRatio = AspectRatio.Landscape,
    val targetSeconds: Int? = null,
    val removeSilences: Boolean = true,
    val captions: Boolean = false,
    val brief: String = "",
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
)
