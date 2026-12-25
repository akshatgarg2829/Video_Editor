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
    val folder: String? = null,
    val publishTitle: String? = null,
    val publishDescription: String? = null,
    val publishTags: List<String>? = null,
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
    val folder: String? = null,
    val publishTitle: String? = null,
    val publishDescription: String? = null,
    val publishTags: List<String>? = null,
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
    /** The edit type ("youtube", "shorts", "gaming", "podcast"): it changes how the AI edits. */
    val type: String? = null,
    val removeFillers: Boolean = true,
    val hypeFx: Boolean = true,
    val music: Boolean = false,
    val colorGrade: Boolean = true,
    val cleanAudio: Boolean = true,
    /** More uploaded clips joined after [mediaId], in order. */
    val extraMediaIds: List<String> = emptyList(),
    /** Make this many separate Shorts (2–20); null: one edit. */
    val shortsCount: Int? = null,
    /** Each Short's length in seconds. */
    val shortSeconds: Int? = null,
    /** Make a montage of: "kills", "funny", "hype", "mix"; null: no montage (unless the description asks). */
    val montageStyle: String? = null,
    /** The montage's order: "buildup", "best_first", "story". */
    val montageOrder: String? = null,
    /** Speech-to-text language; null: the user's setting. */
    val language: String? = null,
    val captionStyle: String? = null,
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
    const val WRONG_PASSWORD = "WRONG_PASSWORD"
    const val NO_EDIT = "NO_EDIT"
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
    val burnedCaptions: Boolean = false,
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

// ------------------------------------------------------------------ AI edit summary, re-edits, exports

@Serializable
data class HighlightDto(val atSeconds: Double, val label: String)

@Serializable
data class SuggestionDto(val id: String, val title: String, val detail: String, val changes: Map<String, String> = emptyMap())

/** `GET /api/v1/projects/{id}/edit`: what the AI edit engine did. */
@Serializable
data class EditSummaryDto(
    val title: String = "",
    val description: String = "",
    val tags: List<String> = emptyList(),
    val actions: List<String> = emptyList(),
    val highlights: List<HighlightDto> = emptyList(),
    val suggestions: List<SuggestionDto> = emptyList(),
    val planner: String = "local",
    /** gaming, talking, vlog, street, daily (null for older edits). */
    val videoKind: String? = null,
    /** What the description was understood as. */
    val understood: String? = null,
    /** What's in the video and for how long. */
    val seen: List<SeenLabelDto> = emptyList(),
    /** "Make 10 Shorts": every Short, best first, with its own video file. */
    val shorts: List<ShortClipDto> = emptyList(),
)

@Serializable
data class LiveBoxDto(val label: String, val confidence: Double, val x1: Double, val y1: Double, val x2: Double, val y2: Double)

@Serializable
data class LiveSpanDto(val start: Double, val end: Double, val label: String = "")

/** `GET /api/v1/jobs/{id}/live`. */
@Serializable
data class LiveDto(
    val step: String = "",
    val progress: Int = 0,
    val footageSeconds: Double = 0.0,
    val frameAt: Double? = null,
    val frameVersion: Int = 0,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val boxes: List<LiveBoxDto> = emptyList(),
    val sideways: Boolean = false,
    val brightness: Double? = null,
    val piecesLooked: Int = 0,
    val seen: List<SeenLabelDto> = emptyList(),
    val badShots: List<LiveSpanDto> = emptyList(),
    val kind: String? = null,
    val understood: String? = null,
    val kept: List<LiveSpanDto> = emptyList(),
    val cut: List<LiveSpanDto> = emptyList(),
    val shorts: List<LiveSpanDto> = emptyList(),
    val rendering: String? = null,
    val log: List<String> = emptyList(),
    val finished: Boolean = false,
    val error: String? = null,
)

@Serializable
data class LiveLinkDto(val path: String, val expiresAt: String = "")

@Serializable
data class ShortClipDto(val index: Int, val title: String = "", val sourceStart: Double = 0.0, val seconds: Double = 0.0, val mediaId: String? = null)

@Serializable
data class SeenLabelDto(val label: String, val seconds: Double)

@Serializable
data class ReEditRequestDto(val changes: Map<String, String>)

/** quality: "hd" (720p), "fullhd" (1080p) or "uhd" (4K); fps: 30 or 60. */
@Serializable
data class ExportRequestDto(val quality: String, val fps: Int)

@Serializable
data class DownloadDto(val url: String, val fileName: String, val sizeBytes: Long, val expiresAt: String)

// ------------------------------------------------------------------ notifications, reports, account

@Serializable
data class NotificationDto(
    val id: String,
    val kind: String,
    val title: String,
    val body: String,
    val projectId: String? = null,
    val createdAt: String,
    val read: Boolean,
)

@Serializable
data class NotificationListDto(val notifications: List<NotificationDto>, val unread: Int)

@Serializable data class ChartPointDto(val label: String, val value: Int)
@Serializable data class KpiDto(val label: String, val value: String, val note: String)
@Serializable data class TypeCountDto(val type: String, val count: Int)

@Serializable
data class ReportDto(
    val period: String,
    val chartTitle: String,
    val chart: List<ChartPointDto>,
    val kpis: List<KpiDto>,
    val editsByType: List<TypeCountDto>,
    val storageUsedGb: Double,
    val storageTotalGb: Double,
)

@Serializable
data class UsageDto(
    val plan: String,
    val minutesUsed: Int,
    val minutesTotal: Int,
    val renews: String,
    val storageUsedGb: Double = 0.0,
    val storageTotalGb: Double = 0.0,
)

@Serializable data class UpdateProfileRequestDto(val name: String)
@Serializable data class ChangePasswordRequestDto(val currentPassword: String, val newPassword: String)
@Serializable data class DeleteAccountRequestDto(val password: String)
@Serializable data class ForgotPasswordRequestDto(val email: String)
@Serializable data class ResetPasswordRequestDto(val email: String, val code: String, val newPassword: String)
