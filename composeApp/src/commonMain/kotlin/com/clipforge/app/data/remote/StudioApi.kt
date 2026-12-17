package com.clipforge.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable

// ---------------------------------------------------------------- JSON shapes (same as the server's)

@Serializable data class TimelineClipDto(val start: Double, val end: Double, val speed: Double = 1.0, val zoom: Double = 1.0, val flash: Boolean = false)
@Serializable data class CaptionLineDto(val start: Double, val end: Double, val text: String)
@Serializable data class CaptionLookDto(
    val font: String = "Arial",
    val color: String = "#FFFFFF",
    val highlight: String = "#FFFF00",
    val size: Double = 1.0,
    val position: String = "bottom",
)
@Serializable data class TextOverlayDto(val text: String, val start: Double, val end: Double, val preset: String = "title")
@Serializable data class MusicChoiceDto(val mood: String = "none", val volume: Double = 0.3, val start: Double = 0.0)
@Serializable data class EditTimelineDto(
    val clips: List<TimelineClipDto>,
    val captionStyle: String = "auto",
    val captionLook: CaptionLookDto = CaptionLookDto(),
    val captionEdits: List<CaptionLineDto> = emptyList(),
    val overlays: List<TextOverlayDto> = emptyList(),
    val music: MusicChoiceDto = MusicChoiceDto(),
)
@Serializable data class TimelineDto(
    val projectId: String,
    val versionId: String,
    val aspectRatio: String,
    val sourceSeconds: Double,
    val outputSeconds: Double,
    val waveform: List<Float> = emptyList(),
    val waveformStep: Double = 0.5,
    val filmstripUrl: String? = null,
    val filmstripFrames: Int = 0,
    val sourceUrl: String? = null,
    val editUrl: String? = null,
    val burnedCaptions: Boolean = false,
    val timeline: EditTimelineDto,
    val captions: List<CaptionLineDto> = emptyList(),
)
@Serializable data class VersionDto(
    val id: String,
    val createdAt: String,
    val label: String,
    val detail: String,
    val durationSeconds: Int,
    val current: Boolean,
    val thumbnailUrl: String? = null,
)
@Serializable data class VersionListDto(val versions: List<VersionDto>)
@Serializable data class DeleteProjectsRequestDto(val ids: List<String>)
@Serializable data class DeletedDto(val deleted: Int)
@Serializable data class VariantRequestDto(val type: String)
@Serializable data class VariantDto(val project: ProjectDto, val job: JobDto)
@Serializable data class CoverRequestDto(val atSeconds: Double, val text: String, val look: String)
@Serializable data class EstimateDto(val footageSeconds: Int, val minutes: Int, val minutesLeft: Int, val fits: Boolean, val estimatedSeconds: Int)

@Serializable data class UserSettingsDto(
    val emailNotifications: Boolean = true,
    val pushNotifications: Boolean = true,
    val wifiOnlyUploads: Boolean = true,
    val defaultQuality: String = "fullhd",
    val defaultFps: Int = 30,
    val captionStyle: String = "auto",
    val captionLanguage: String = "auto",
    val onboardingDone: Boolean = false,
)
@Serializable data class ProfileDto(
    val user: UserDto,
    val emailVerified: Boolean,
    val avatarUrl: String? = null,
    val plan: String,
    val planLabel: String,
    val planExpiresAt: String? = null,
    val minutesUsed: Int,
    val minutesTotal: Int,
    val storageBytes: Long,
    val storageFiles: Int,
    val storageLimitGb: Int,
    val googleLinked: Boolean,
    val settings: UserSettingsDto,
    val trainingEnabled: Boolean = false,
)
@Serializable data class TrainingStatsDto(val enabled: Boolean = false, val samples: Int = 0, val corrected: Int = 0, val confirmed: Int = 0, val seconds: Double = 0.0)
@Serializable data class ConfirmedDto(val added: Int, val stats: TrainingStatsDto)
@Serializable data class VerifyEmailRequestDto(val code: String)
@Serializable data class AuthConfigDto(val googleClientId: String? = null, val billingEnabled: Boolean = false, val productIds: List<String> = emptyList())
@Serializable data class VerifyPurchaseRequestDto(val productId: String, val purchaseToken: String)
@Serializable data class GoogleSignInRequestDto(val idToken: String)

// ---------------------------------------------------------------- calls

/** The Editor's timeline, versions, project tools, estimates and cancelling. All need a login. */
class StudioApi(
    private val client: HttpClient,
    private val refresher: TokenRefresher,
    private val baseUrl: String,
) {
    private val api = ApiConfig.API_PREFIX
    private val projects = "$api/projects"

    suspend fun timeline(projectId: String): TimelineDto = authorizedCall<TimelineDto>(refresher) { client.get("$projects/$projectId/timeline") }
        .let { t -> t.copy(filmstripUrl = t.filmstripUrl?.let(::abs), sourceUrl = t.sourceUrl?.let(::abs), editUrl = t.editUrl?.let(::abs)) }

    suspend fun manual(projectId: String, timeline: EditTimelineDto): JobDto = authorizedCall(refresher) {
        client.post("$projects/$projectId/manual") { setBody(timeline) }
    }

    suspend fun versions(projectId: String): VersionListDto = authorizedCall<VersionListDto>(refresher) { client.get("$projects/$projectId/versions") }
        .let { list -> list.copy(versions = list.versions.map { it.copy(thumbnailUrl = it.thumbnailUrl?.let(::abs)) }) }

    suspend fun restore(projectId: String, versionId: String): ProjectDto = authorizedCall(refresher) {
        client.post("$projects/$projectId/versions/$versionId/restore")
    }

    suspend fun duplicate(projectId: String): ProjectDto = authorizedCall(refresher) { client.post("$projects/$projectId/duplicate") }

    suspend fun deleteMany(ids: List<String>): DeletedDto = authorizedCall(refresher) {
        client.post("$projects/delete") { setBody(DeleteProjectsRequestDto(ids)) }
    }

    suspend fun variant(projectId: String, type: String): VariantDto = authorizedCall(refresher) {
        client.post("$projects/$projectId/variants") { setBody(VariantRequestDto(type)) }
    }

    suspend fun cover(projectId: String, request: CoverRequestDto): DownloadDto = authorizedCall<DownloadDto>(refresher) {
        client.post("$projects/$projectId/cover") { setBody(request) }
    }.let { it.copy(url = abs(it.url)) }

    suspend fun estimate(mediaIds: List<String>, captions: Boolean): EstimateDto = authorizedCall(refresher) {
        client.get("$api/jobs/estimate?mediaIds=${mediaIds.joinToString(",")}&captions=$captions")
    }

    suspend fun cancel(jobId: String) {
        authorizedCall<Unit>(refresher) { client.post("$api/jobs/$jobId/cancel") }
    }

    suspend fun confirmCaptions(projectId: String): ConfirmedDto = authorizedCall(refresher) { client.post("$projects/$projectId/captions/confirm") }

    private fun abs(url: String) = absoluteUrl(baseUrl, url)
}

/** Profile, settings, photo, email confirmation, server features and purchases. */
class ProfileApi(
    private val client: HttpClient,
    private val refresher: TokenRefresher,
    private val baseUrl: String,
) {
    private val api = ApiConfig.API_PREFIX

    suspend fun profile(): ProfileDto = authorizedCall<ProfileDto>(refresher) { client.get("$api/me/profile") }.absolute()

    suspend fun saveSettings(settings: UserSettingsDto): UserSettingsDto = authorizedCall(refresher) {
        client.put("$api/me/settings") { setBody(settings) }
    }

    suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): ProfileDto = authorizedCall<ProfileDto>(refresher) {
        client.put("$api/me/avatar") {
            contentType(ContentType.parse(mimeType))
            setBody(bytes)
        }
    }.absolute()

    suspend fun removeAvatar(): ProfileDto = authorizedCall<ProfileDto>(refresher) { client.delete("$api/me/avatar") }.absolute()

    suspend fun sendVerification() {
        authorizedCall<Unit>(refresher) { client.post("$api/me/verify-email/send") }
    }

    suspend fun verifyEmail(code: String) {
        authorizedCall<Unit>(refresher) { client.post("$api/me/verify-email") { setBody(VerifyEmailRequestDto(code)) } }
    }

    suspend fun config(): AuthConfigDto = apiCall { client.get("$api/auth/config") }

    suspend fun trainingStats(): TrainingStatsDto = authorizedCall(refresher) { client.get("$api/training/captions") }

    suspend fun verifyPurchase(productId: String, token: String): ProfileDto = authorizedCall<ProfileDto>(refresher) {
        client.post("$api/billing/google") { setBody(VerifyPurchaseRequestDto(productId, token)) }
    }.absolute()

    private fun ProfileDto.absolute() = copy(avatarUrl = avatarUrl?.let { absoluteUrl(baseUrl, it) })
}

