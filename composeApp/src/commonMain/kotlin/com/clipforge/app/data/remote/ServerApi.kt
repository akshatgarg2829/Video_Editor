package com.clipforge.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.encodeURLPathPart

/** The AI edit's summary, re-edits and exports (`/api/v1/projects/{id}/...`) and downloads. All need a login. */
class EngineApi(
    private val client: HttpClient,
    private val refresher: TokenRefresher,
    private val baseUrl: String,
) {
    private val projects = "${ApiConfig.API_PREFIX}/projects"

    /** `GET /projects/{id}/edit`: what the AI did. 404 (NO_EDIT) when there's no finished edit. */
    suspend fun edit(projectId: String): EditSummaryDto = authorizedCall(refresher) { client.get("$projects/$projectId/edit") }

    /** `POST /projects/{id}/reedit`: edit again with a suggestion's changes. */
    suspend fun reEdit(projectId: String, changes: Map<String, String>): JobDto = authorizedCall(refresher) {
        client.post("$projects/$projectId/reedit") { setBody(ReEditRequestDto(changes)) }
    }

    /** `POST /projects/{id}/export`: render the edit at another size or frame rate. */
    suspend fun export(projectId: String, request: ExportRequestDto): JobDto = authorizedCall(refresher) {
        client.post("$projects/$projectId/export") { setBody(request) }
    }

    /** `GET /media/{id}/download`: a link to the file (made absolute) and its name. */
    suspend fun download(mediaId: String): DownloadDto =
        authorizedCall<DownloadDto>(refresher) { client.get("${ApiConfig.API_PREFIX}/media/$mediaId/download") }
            .let { it.copy(url = absoluteUrl(baseUrl, it.url)) }
}

/** The phones this user gets push notifications on. */
class DevicesApi(
    private val client: HttpClient,
    private val refresher: TokenRefresher,
) : com.clipforge.app.data.push.DeviceRegistry {
    override suspend fun register(token: String, platform: String) {
        authorizedCall<Unit>(refresher) { client.post("${ApiConfig.API_PREFIX}/me/devices") { setBody(RegisterDeviceRequestDto(token, platform)) } }
    }

    override suspend fun unregister(token: String) {
        authorizedCall<Unit>(refresher) { client.delete("${ApiConfig.API_PREFIX}/me/devices/${token.encodeURLPathPart()}") }
    }
}

@kotlinx.serialization.Serializable
data class RegisterDeviceRequestDto(val token: String, val platform: String)

/** Account, notifications, reports and plan usage. */
class AccountApi(
    private val client: HttpClient,
    private val refresher: TokenRefresher,
) {
    private val api = ApiConfig.API_PREFIX

    suspend fun updateName(name: String): UserDto = authorizedCall(refresher) {
        client.patch("$api/me") { setBody(UpdateProfileRequestDto(name)) }
    }

    suspend fun changePassword(current: String, new: String) {
        authorizedCall<Unit>(refresher) { client.post("$api/me/password") { setBody(ChangePasswordRequestDto(current, new)) } }
    }

    suspend fun deleteAccount(password: String) {
        authorizedCall<Unit>(refresher) { client.delete("$api/me") { setBody(DeleteAccountRequestDto(password)) } }
    }

    /** No login needed: the user forgot their password. */
    suspend fun forgotPassword(email: String) {
        apiCall<Unit> { client.post("$api/auth/forgot-password") { attributes.put(SkipAuth, true); setBody(ForgotPasswordRequestDto(email)) } }
    }

    suspend fun resetPassword(email: String, code: String, newPassword: String) {
        apiCall<Unit> {
            client.post("$api/auth/reset-password") { attributes.put(SkipAuth, true); setBody(ResetPasswordRequestDto(email, code, newPassword)) }
        }
    }

    suspend fun notifications(): NotificationListDto = authorizedCall(refresher) { client.get("$api/notifications") }

    suspend fun markNotificationsRead() {
        authorizedCall<Unit>(refresher) { client.post("$api/notifications/read") }
    }

    /** period: "week", "month" or "year". */
    suspend fun report(period: String): ReportDto = authorizedCall(refresher) { client.get("$api/reports?period=$period") }

    suspend fun usage(): UsageDto = authorizedCall(refresher) { client.get("$api/me/usage") }
}
