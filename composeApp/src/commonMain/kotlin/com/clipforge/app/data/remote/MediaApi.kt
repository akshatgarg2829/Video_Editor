package com.clipforge.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.onUpload
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.OutgoingContent
import io.ktor.http.contentType
import io.ktor.utils.io.ByteReadChannel

/**
 * Talks to the server's upload endpoints. An upload is three calls:
 *
 * 1. [createUpload]: "I'm about to upload this file" → the server answers with an upload link.
 * 2. [uploadFile]: sends the file itself to that link, reporting progress.
 * 3. [complete]: "it's there" → the server checks the file and marks it ready.
 */
class MediaApi(
    private val client: HttpClient,
    private val refresher: TokenRefresher,
    /** The server address, for upload links that are a path on our own server. */
    private val baseUrl: String,
) {
    /** `POST /api/v1/uploads` */
    suspend fun createUpload(request: CreateUploadRequestDto): CreateUploadResponseDto = authorizedCall(refresher) {
        client.post("${ApiConfig.API_PREFIX}/uploads") { setBody(request) }
    }

    /**
     * Sends the file to the upload link. [body] is read bit by bit, so the whole video is never
     * in memory. [onProgress] gets the number of bytes sent so far.
     *
     * No login token here ([SkipAuth]): the link's signature is the permission, and the link may
     * point at a storage service (S3) that must never see our token.
     */
    suspend fun uploadFile(
        ticket: UploadTicketDto,
        body: ByteReadChannel,
        sizeBytes: Long,
        contentType: String,
        onProgress: suspend (Long) -> Unit,
    ) {
        apiCall<Unit> {
            client.request(absoluteUrl(ticket.url)) {
                method = HttpMethod.parse(ticket.method)
                attributes.put(SkipAuth, true)
                ticket.headers.forEach { (name, value) ->
                    if (!name.equals(HttpHeaders.ContentType, ignoreCase = true)) header(name, value)
                }
                contentType(ContentType.parse(contentType))
                setBody(StreamContent(body, sizeBytes, ContentType.parse(contentType)))
                // A big video takes minutes: no overall time limit, only "no bytes moved for 60 s".
                timeout {
                    requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    socketTimeoutMillis = 60_000
                }
                onUpload { sent, _ -> onProgress(sent) }
            }
        }
    }

    /** `POST /api/v1/uploads/{id}/complete` */
    suspend fun complete(mediaId: String): MediaDto = authorizedCall(refresher) {
        client.post("${ApiConfig.API_PREFIX}/uploads/$mediaId/complete")
    }

    /** `GET /api/v1/media/{id}` */
    suspend fun get(mediaId: String): MediaDto = authorizedCall(refresher) {
        client.get("${ApiConfig.API_PREFIX}/media/$mediaId")
    }

    /**
     * `GET /api/v1/projects/{id}/playback`: where to stream the project's video from.
     * The returned link is made absolute, ready for the player.
     */
    suspend fun playback(projectId: String): PlaybackDto =
        authorizedCall<PlaybackDto>(refresher) { client.get("${ApiConfig.API_PREFIX}/projects/$projectId/playback") }
            .let { it.copy(url = absoluteUrl(it.url)) }

    /** `GET /api/v1/media/{id}/captions`. A 404 (NO_CAPTIONS) means the video has none. */
    suspend fun captions(mediaId: String): CaptionsDto = authorizedCall(refresher) {
        client.get("${ApiConfig.API_PREFIX}/media/$mediaId/captions")
    }

    /** "/api/v1/storage/..." (local storage) → "http://10.0.2.2:8080/api/v1/storage/..."; full URLs stay as they are. */
    private fun absoluteUrl(url: String): String = absoluteUrl(baseUrl, url)

    /** A request body read from a stream, with its exact length (storage needs to know it up front). */
    private class StreamContent(
        private val channel: ByteReadChannel,
        override val contentLength: Long,
        override val contentType: ContentType,
    ) : OutgoingContent.ReadChannelContent() {
        override fun readFrom(): ByteReadChannel = channel
    }
}
