package com.clipforge.server

import com.clipforge.server.auth.LoginResponse
import com.clipforge.server.auth.RegisterRequest
import com.clipforge.server.config.AppConfig
import com.clipforge.server.config.JwtConfig
import com.clipforge.server.config.RateLimitConfig
import com.clipforge.server.config.StorageConfig
import com.clipforge.server.config.UploadConfig
import com.clipforge.server.db.TestDatabase
import com.clipforge.server.media.CreateUploadRequest
import com.clipforge.server.media.CreateUploadResponse
import com.clipforge.server.media.MediaDto
import com.clipforge.server.media.MediaStatus
import com.clipforge.server.routes.ApiError
import com.clipforge.server.routes.ErrorCodes
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** API tests for the upload flow: create → PUT the file → complete → read. Files go to a temp folder. */
class UploadsApiTest {

    private val uploadDir: Path = Files.createTempDirectory("clipforge-uploads")

    private fun apiTest(maxUploadBytes: Long = 1_000, block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) =
        testApplication {
            application {
                module(
                    AppConfig(
                        host = "localhost",
                        port = 0,
                        jwt = JwtConfig("test-secret", "test-issuer", "test-audience", accessTokenTtlSeconds = 3600),
                        loginRateLimit = RateLimitConfig(maxAttempts = 100, perSeconds = 60),
                        database = TestDatabase.config(),
                        uploads = UploadConfig(
                            maxUploadBytes = maxUploadBytes,
                            linkTtlSeconds = 600,
                            storage = StorageConfig.Local(uploadDir.toString(), "test-upload-secret"),
                        ),
                    ),
                )
            }
            block(createClient { install(ContentNegotiation) { json() } })
        }

    private suspend fun HttpClient.signUp(email: String): String = post("/api/v1/auth/register") {
        contentType(ContentType.Application.Json)
        setBody(RegisterRequest("Test User", email, "secret-123"))
    }.body<LoginResponse>().accessToken

    private suspend fun HttpClient.startUpload(token: String, size: Long = 10, name: String = "clip.mp4") =
        post("/api/v1/uploads") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(CreateUploadRequest(name, "video/mp4", size, durationSeconds = 42))
        }

    private suspend fun HttpClient.putFile(url: String, bytes: ByteArray) = put(url) {
        header(HttpHeaders.ContentType, "video/mp4")
        setBody(bytes)
    }

    @Test
    fun `full upload flow makes the media ready`() = apiTest { client ->
        val token = client.signUp("up1@test.dev")

        val created = client.startUpload(token)
        assertEquals(HttpStatusCode.Created, created.status)
        val ticket = created.body<CreateUploadResponse>()
        assertEquals(MediaStatus.Pending, ticket.media.status)
        assertEquals("PUT", ticket.upload.method)
        assertTrue(ticket.upload.url.startsWith("/api/v1/storage/media/"))

        // The upload itself needs no token: the signed link is the permission.
        assertEquals(HttpStatusCode.NoContent, client.putFile(ticket.upload.url, ByteArray(10) { it.toByte() }).status)

        val completed = client.post("/api/v1/uploads/${ticket.media.id}/complete") { bearerAuth(token) }
        assertEquals(HttpStatusCode.OK, completed.status)
        assertEquals(MediaStatus.Ready, completed.body<MediaDto>().status)

        val read = client.get("/api/v1/media/${ticket.media.id}") { bearerAuth(token) }.body<MediaDto>()
        assertEquals(MediaStatus.Ready, read.status)
        assertEquals(42, read.durationSeconds)
        assertTrue(read.uploadedAt != null)
    }

    @Test
    fun `completing twice is fine`() = apiTest { client ->
        val token = client.signUp("up2@test.dev")
        val ticket = client.startUpload(token).body<CreateUploadResponse>()
        client.putFile(ticket.upload.url, ByteArray(10))
        repeat(2) {
            assertEquals(HttpStatusCode.OK, client.post("/api/v1/uploads/${ticket.media.id}/complete") { bearerAuth(token) }.status)
        }
    }

    @Test
    fun `uploads need a login`() = apiTest { client ->
        val response = client.post("/api/v1/uploads") {
            contentType(ContentType.Application.Json)
            setBody(CreateUploadRequest("clip.mp4", "video/mp4", 10))
        }
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `bad file details are refused`() = apiTest(maxUploadBytes = 100) { client ->
        val token = client.signUp("up3@test.dev")
        val tooBig = client.startUpload(token, size = 101)
        assertEquals(HttpStatusCode.BadRequest, tooBig.status)
        assertEquals(ErrorCodes.VALIDATION_FAILED, tooBig.body<ApiError>().code)

        val notVideo = client.post("/api/v1/uploads") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(CreateUploadRequest("notes.txt", "text/plain", 10))
        }
        assertEquals(HttpStatusCode.BadRequest, notVideo.status)

        assertEquals(HttpStatusCode.BadRequest, client.startUpload(token, size = 0).status)
        assertEquals(HttpStatusCode.BadRequest, client.startUpload(token, name = "").status)
    }

    @Test
    fun `a changed link is refused`() = apiTest { client ->
        val token = client.signUp("up4@test.dev")
        val url = client.startUpload(token).body<CreateUploadResponse>().upload.url

        val wrongSignature = client.putFile(url.replace(Regex("signature=[^&]+"), "signature=abc"), ByteArray(10))
        assertEquals(HttpStatusCode.Forbidden, wrongSignature.status)
        assertEquals(ErrorCodes.INVALID_UPLOAD_LINK, wrongSignature.body<ApiError>().code)

        // Claiming a bigger size breaks the signature too.
        val biggerSize = client.putFile(url.replace("size=10", "size=999"), ByteArray(999))
        assertEquals(HttpStatusCode.Forbidden, biggerSize.status)

        // No query at all.
        assertEquals(HttpStatusCode.Forbidden, client.putFile(url.substringBefore('?'), ByteArray(10)).status)
    }

    @Test
    fun `sending more bytes than announced is refused`() = apiTest { client ->
        val token = client.signUp("up5@test.dev")
        val ticket = client.startUpload(token).body<CreateUploadResponse>()

        val response = client.putFile(ticket.upload.url, ByteArray(11))
        assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
        assertEquals(ErrorCodes.FILE_TOO_LARGE, response.body<ApiError>().code)

        // Nothing was kept, so completing says the upload isn't finished.
        val completed = client.post("/api/v1/uploads/${ticket.media.id}/complete") { bearerAuth(token) }
        assertEquals(HttpStatusCode.Conflict, completed.status)
    }

    @Test
    fun `completing before the file arrives or with too few bytes is refused`() = apiTest { client ->
        val token = client.signUp("up6@test.dev")
        val ticket = client.startUpload(token).body<CreateUploadResponse>()

        val early = client.post("/api/v1/uploads/${ticket.media.id}/complete") { bearerAuth(token) }
        assertEquals(HttpStatusCode.Conflict, early.status)
        assertEquals(ErrorCodes.UPLOAD_INCOMPLETE, early.body<ApiError>().code)

        val short = client.putFile(ticket.upload.url, ByteArray(5))
        assertEquals(HttpStatusCode.BadRequest, short.status) // a cut-off upload isn't kept
        assertEquals(ErrorCodes.UPLOAD_INCOMPLETE, short.body<ApiError>().code)
        assertEquals(HttpStatusCode.Conflict, client.post("/api/v1/uploads/${ticket.media.id}/complete") { bearerAuth(token) }.status)
    }

    @Test
    fun `other users can't see or complete your media`() = apiTest { client ->
        val owner = client.signUp("up7@test.dev")
        val stranger = client.signUp("up8@test.dev")
        val ticket = client.startUpload(owner).body<CreateUploadResponse>()
        client.putFile(ticket.upload.url, ByteArray(10))

        val read = client.get("/api/v1/media/${ticket.media.id}") { bearerAuth(stranger) }
        assertEquals(HttpStatusCode.NotFound, read.status)
        assertEquals(ErrorCodes.MEDIA_NOT_FOUND, read.body<ApiError>().code)
        assertEquals(HttpStatusCode.NotFound, client.post("/api/v1/uploads/${ticket.media.id}/complete") { bearerAuth(stranger) }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/media/med_missing") { bearerAuth(owner) }.status)
    }
}
