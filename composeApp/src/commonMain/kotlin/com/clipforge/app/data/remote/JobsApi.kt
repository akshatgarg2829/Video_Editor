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
}
