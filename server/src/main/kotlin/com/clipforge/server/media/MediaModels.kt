package com.clipforge.server.media

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

/** A media file is created as [Pending] (waiting for the upload) and becomes [Ready] once it's checked. */
@Serializable
enum class MediaStatus(val dbValue: String) {
    @SerialName("pending") Pending("pending"),
    @SerialName("ready") Ready("ready"),
}

/** One uploaded (or being uploaded) video, as the server keeps it. */
data class Media(
    val id: String,
    val userId: String,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val durationSeconds: Int,
    /** Where the file lives in storage, e.g. "media/usr_1/med_2". Never sent to the app. */
    val storageKey: String,
    val status: MediaStatus,
    val createdAt: Instant,
    val uploadedAt: Instant?,
    /** Captions are drawn into the picture (an AI edit with burned-in captions). */
    val burnedCaptions: Boolean = false,
)

/** Body of `POST /api/v1/uploads`: what the app is about to upload. */
@Serializable
data class CreateUploadRequest(
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val durationSeconds: Int = 0,
)

/** A media file as the app sees it. */
@Serializable
data class MediaDto(
    val id: String,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val durationSeconds: Int,
    val status: MediaStatus,
    val createdAt: String,
    val uploadedAt: String? = null,
)

/**
 * How to upload the file: send [method] to [url] with exactly these [headers] and the file
 * as the body. The link stops working at [expiresAt].
 *
 * [url] is either absolute (S3 storage: "https://bucket.../key?X-Amz-Signature=...") or a
 * path on this server (local storage: "/api/v1/storage/...?signature=..."), which the app
 * joins with the server address it already uses.
 */
@Serializable
data class UploadTicketDto(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val expiresAt: String,
)

/** Reply to `POST /api/v1/uploads`. */
@Serializable
data class CreateUploadResponse(
    val media: MediaDto,
    val upload: UploadTicketDto,
)

fun Media.toDto() = MediaDto(
    id = id,
    fileName = fileName,
    contentType = contentType,
    sizeBytes = sizeBytes,
    durationSeconds = durationSeconds,
    status = status,
    createdAt = createdAt.toString(),
    uploadedAt = uploadedAt?.toString(),
)
