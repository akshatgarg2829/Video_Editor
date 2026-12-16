package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.User
import kotlinx.serialization.Serializable

// JSON shapes of the Clipforge API. They mirror the server's DTOs
// (server/src/main/kotlin/com/clipforge/server/auth/AuthModels.kt), field for field.

@Serializable
data class LoginRequestDto(
    val email: String,
    val password: String,
)

@Serializable
data class RegisterRequestDto(
    val name: String,
    val email: String,
    val password: String,
)

/** Body of `POST /auth/refresh` and `POST /auth/logout`. */
@Serializable
data class RefreshRequestDto(
    val refreshToken: String,
)

/**
 * Reply to login (200), sign-up (201) and refresh (200).
 * `accessToken` lasts `expiresIn` seconds (1 hour); `refreshToken` lasts `refreshExpiresIn` (30 days).
 */
@Serializable
data class LoginResponseDto(
    val accessToken: String,
    val tokenType: String,
    val expiresIn: Long,
    val refreshToken: String? = null,
    val refreshExpiresIn: Long? = null,
    val user: UserDto,
)

@Serializable
data class UserDto(
    val id: String,
    val name: String,
    val email: String,
)

// ---------------------------------------------------------------- Projects
// Enum values travel as lowercase text ("gaming", "editing"); see ProjectMapping.kt.

@Serializable
data class ProjectDto(
    val id: String,
    val title: String,
    val type: String,
    val status: String,
    val aspectRatio: String,
    val durationSeconds: Int,
    val sourceDurationSeconds: Int,
    val createdAt: String,
    val updatedAt: String,
    val thumbnailUrl: String? = null,
)

@Serializable
data class ProjectListResponseDto(
    val projects: List<ProjectDto>,
)

@Serializable
data class CreateProjectRequestDto(
    val title: String,
    val type: String,
    val sourceDurationSeconds: Int,
    val durationSeconds: Int,
    val aspectRatio: String,
    val status: String,
)

/** PATCH body: only the fields that changed are sent (null fields are left out of the JSON). */
@Serializable
data class UpdateProjectRequestDto(
    val title: String? = null,
    val status: String? = null,
    val durationSeconds: Int? = null,
)

/** Body of `POST /api/v1/uploads`: the file the app is about to upload. */
@Serializable
data class CreateUploadRequestDto(
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val durationSeconds: Int,
)

/** A media file as the server describes it. `status` is "pending" or "ready". */
@Serializable
data class MediaDto(
    val id: String,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val durationSeconds: Int,
    val status: String,
)

/**
 * Where and how to send the file: [method] to [url] with these [headers]. [url] is absolute
 * (S3 storage) or a path on our server (local storage).
 */
@Serializable
data class UploadTicketDto(
    val url: String,
    val method: String,
    val headers: Map<String, String> = emptyMap(),
)

/** Reply to `POST /api/v1/uploads`. */
@Serializable
data class CreateUploadResponseDto(
    val media: MediaDto,
    val upload: UploadTicketDto,
)

/** Body of `POST /api/v1/jobs`: start an AI edit of an uploaded video. */
@Serializable
data class CreateJobRequestDto(
    val projectId: String,
    val mediaId: String,
    val aspectRatio: String,
    val targetSeconds: Int? = null,
    val removeSilences: Boolean,
    /** Make captions with speech-to-text after the edit. */
    val captions: Boolean = false,
    val brief: String,
)

/**
 * An AI edit as the server reports it. `status`: queued, running, done or failed.
 * `progress` is 0–100; `stage` names the current step (e.g. "finding_silences").
 */
@Serializable
data class JobDto(
    val id: String,
    val projectId: String,
    val status: String,
    val stage: String,
    val progress: Int,
    val error: String? = null,
    val outputMediaId: String? = null,
    val outputDurationSeconds: Int? = null,
)

/** The server's single error shape, e.g. `{"code":"INVALID_CREDENTIALS","message":"..."}`. */
@Serializable
data class ApiErrorDto(
    val code: String,
    val message: String,
    val fieldErrors: Map<String, String>? = null,
)

/** Error codes the server can send (see server/.../routes/ApiError.kt). */
object ApiErrorCodes {
    const val VALIDATION_FAILED = "VALIDATION_FAILED"
    const val INVALID_CREDENTIALS = "INVALID_CREDENTIALS"
    const val EMAIL_TAKEN = "EMAIL_TAKEN"
    const val TOO_MANY_REQUESTS = "TOO_MANY_REQUESTS"
    const val UNAUTHORIZED = "UNAUTHORIZED"
    const val INVALID_REFRESH_TOKEN = "INVALID_REFRESH_TOKEN"
    const val PROJECT_NOT_FOUND = "PROJECT_NOT_FOUND"
    const val MEDIA_NOT_FOUND = "MEDIA_NOT_FOUND"
    const val UPLOAD_INCOMPLETE = "UPLOAD_INCOMPLETE"
    const val INVALID_UPLOAD_LINK = "INVALID_UPLOAD_LINK"
    const val FILE_TOO_LARGE = "FILE_TOO_LARGE"
    const val JOB_NOT_FOUND = "JOB_NOT_FOUND"
    const val MEDIA_NOT_READY = "MEDIA_NOT_READY"
}

/** Converts the API's user into the app's own domain model. */
fun UserDto.toDomain() = User(id = id, name = name, email = email)

/** Reply to `GET /api/v1/projects/{id}/playback`. */
@Serializable
data class PlaybackDto(
    val mediaId: String,
    val url: String,
    val contentType: String,
    val durationSeconds: Int,
    val edited: Boolean,
    val expiresAt: String,
)

/** `GET /api/v1/media/{id}/captions`: the captions of one video file, in order. Times are in milliseconds. */
@Serializable
data class CaptionsDto(
    val mediaId: String,
    val language: String,
    val segments: List<CaptionSegmentDto>,
)

@Serializable
data class CaptionSegmentDto(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)
