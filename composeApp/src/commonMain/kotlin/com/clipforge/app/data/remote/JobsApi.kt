package com.clipforge.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody

/** Talks to the server's AI edit endpoints (`/api/v1/jobs`). Both need a login. */
class JobsApi(
    private val client: HttpClient,
    private val refresher: TokenRefresher,
) {
    private val base = "${ApiConfig.API_PREFIX}/jobs"

    /** `POST /api/v1/jobs`: queues the edit; the server answers at once with a "queued" job. */
    suspend fun create(request: CreateJobRequestDto): JobDto = authorizedCall(refresher) {
        client.post(base) { setBody(request) }
    }

    /** `GET /api/v1/jobs/{id}`: where the edit is now. */
    suspend fun get(id: String): JobDto = authorizedCall(refresher) { client.get("$base/$id") }

    /** `GET /api/v1/projects/{id}/active-job`: the edit of that project running now (404: none). */
    suspend fun activeForProject(projectId: String): JobDto =
        authorizedCall(refresher) { client.get("${ApiConfig.API_PREFIX}/projects/$projectId/active-job") }

    /** `GET /api/v1/jobs/{id}/live`: what the server is doing with it right now. */
    suspend fun live(id: String): LiveDto = authorizedCall(refresher) { client.get("$base/$id/live") }

    /** `GET /api/v1/jobs/{id}/live/frame`: the latest picture looked at (JPEG). */
    suspend fun liveFrame(id: String): ByteArray = authorizedCall(refresher) { client.get("$base/$id/live/frame") }

    /** `GET /api/v1/jobs/{id}/live/link`: a browser link (path) valid 2 hours. */
    suspend fun liveLink(id: String): LiveLinkDto = authorizedCall(refresher) { client.get("$base/$id/live/link") }
}
