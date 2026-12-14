package com.clipforge.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody

/**
 * Talks to the server's `/projects` endpoints. They all need a login, so every call goes
 * through [authorizedCall]: an expired access token is renewed and the call repeated.
 */
class ProjectsApi(
    private val client: HttpClient,
    private val refresher: TokenRefresher,
) {
    private val base = "${ApiConfig.API_PREFIX}/projects"

    /** `GET /api/v1/projects`: my projects, most recently changed first. */
    suspend fun list(): List<ProjectDto> =
        authorizedCall<ProjectListResponseDto>(refresher) { client.get(base) }.projects

    /** `GET /api/v1/projects/{id}` */
    suspend fun get(id: String): ProjectDto = authorizedCall(refresher) { client.get("$base/$id") }

    /** `POST /api/v1/projects` */
    suspend fun create(request: CreateProjectRequestDto): ProjectDto = authorizedCall(refresher) {
        client.post(base) { setBody(request) }
    }

    /** `PATCH /api/v1/projects/{id}`: sends only the fields that changed. */
    suspend fun update(id: String, request: UpdateProjectRequestDto): ProjectDto = authorizedCall(refresher) {
        client.patch("$base/$id") { setBody(request) }
    }

    /** `DELETE /api/v1/projects/{id}` (no screen uses this yet). */
    suspend fun delete(id: String) {
        authorizedCall<Unit>(refresher) { client.delete("$base/$id") }
    }
}
