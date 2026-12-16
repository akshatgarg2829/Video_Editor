package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.Caption
import com.clipforge.app.domain.model.PickedVideo
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.strings.Strings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The upload code against fake server replies (Ktor's MockEngine). */
class RemoteMediaRepositoryTest {

    private val sessions = InMemorySessionStore(StoredSession("access-1", "usr_1", "Asha", "asha@clipforge.ai", "refresh-1"))
    private val requests = mutableListOf<HttpRequestData>()
    private val uploadedBodies = mutableListOf<ByteArray>()
    private val fileBytes = ByteArray(5_000) { (it % 251).toByte() }
    private val video = PickedVideo("content://media/42", "clip.mp4", fileBytes.size.toLong(), "video/mp4", 12)

    private fun repository(
        reader: VideoFileReader = VideoFileReader { ByteReadChannel(fileBytes) },
        reply: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): RemoteMediaRepository {
        val client = HttpClientFactory.create(
            baseUrl = "http://test.local:8080",
            engine = MockEngine { request ->
                requests += request
                if (request.method == HttpMethod.Put) uploadedBodies += request.body.toByteArray()
                reply(request)
            },
            accessToken = { sessions.load()?.accessToken },
        )
        return RemoteMediaRepository(MediaApi(client, TokenRefresher(client, sessions), "http://test.local:8080"), reader)
    }

    private fun MockRequestHandleScope.json(status: HttpStatusCode, body: String) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun mediaJson(status: String) =
        """{"id":"med_1","fileName":"clip.mp4","contentType":"video/mp4","sizeBytes":5000,"durationSeconds":12,"status":"$status","createdAt":"2026-12-15T12:00:00Z"}"""

    private fun ticketJson(url: String) =
        """{"media":${mediaJson("pending")},"upload":{"url":"$url","method":"PUT","headers":{"Content-Type":"video/mp4"},"expiresAt":"2026-12-15T13:00:00Z"}}"""

    /** A server that accepts everything; [uploadUrl] is what it hands out as the upload link. */
    private fun happyServer(uploadUrl: String): suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { request ->
        when {
            request.url.encodedPath == "/api/v1/uploads" -> json(HttpStatusCode.Created, ticketJson(uploadUrl))
            request.method == HttpMethod.Put -> respond("", HttpStatusCode.NoContent)
            request.url.encodedPath == "/api/v1/uploads/med_1/complete" -> json(HttpStatusCode.OK, mediaJson("ready"))
            else -> json(HttpStatusCode.NotFound, """{"code":"NOT_FOUND","message":"?"}""")
        }
    }

    @Test
    fun uploadRunsTheThreeStepsAndEndsDone() = runTest {
        val repo = repository(reply = happyServer("/api/v1/storage/media/usr_1/med_1?expires=1&size=5000&type=video%2Fmp4&signature=abc"))

        val states = repo.upload(video).toList()

        val done = assertIs<UploadState.Done>(states.last())
        assertEquals("med_1", done.file.id)
        assertEquals(5_000L, done.file.sizeBytes)
        assertEquals(0L, (states.first() as UploadState.InProgress).uploadedBytes)

        assertEquals(listOf(HttpMethod.Post, HttpMethod.Put, HttpMethod.Post), requests.map { it.method })
        val create = requests[0]
        assertEquals("Bearer access-1", create.headers[HttpHeaders.Authorization])
        val createBody = create.body.toByteArray().decodeToString()
        assertTrue("\"sizeBytes\":5000" in createBody && "\"contentType\":\"video/mp4\"" in createBody, createBody)

        // The upload goes to the link, joined with our server address, without the login token.
        val put = requests[1]
        assertEquals("test.local", put.url.host)
        assertEquals("/api/v1/storage/media/usr_1/med_1", put.url.encodedPath)
        assertEquals("abc", put.url.parameters["signature"])
        assertEquals("video/mp4", put.url.parameters["type"])
        assertNull(put.headers[HttpHeaders.Authorization])
        assertEquals("video/mp4", put.body.contentType.toString())
        assertEquals(5_000L, put.body.contentLength)
        assertContentEquals(fileBytes, uploadedBodies.single())

        assertEquals("http://test.local:8080/api/v1/uploads/med_1/complete", requests[2].url.toString())
        assertEquals("med_1", repo.getMedia("med_1")?.id)
    }

    @Test
    fun absoluteStorageLinksAreUsedAsTheyAre() = runTest {
        val repo = repository(reply = happyServer("https://bucket.example.com/clips/media/usr_1/med_1?X-Amz-Signature=xyz"))

        assertIs<UploadState.Done>(repo.upload(video).toList().last())

        val put = requests[1]
        assertEquals("bucket.example.com", put.url.host)
        assertEquals("xyz", put.url.parameters["X-Amz-Signature"])
        assertNull(put.headers[HttpHeaders.Authorization]) // our token never goes to S3
    }

    @Test
    fun serverRefusingTheFileEndsFailedWithItsMessage() = runTest {
        val repo = repository { request ->
            json(HttpStatusCode.BadRequest, """{"code":"VALIDATION_FAILED","message":"Only video files can be uploaded.","fieldErrors":{"contentType":"Only video files can be uploaded."}}""")
        }
        val failed = assertIs<UploadState.Failed>(repo.upload(video).toList().last())
        assertEquals("Only video files can be uploaded.", failed.message)
        assertEquals(1, requests.size)
    }

    @Test
    fun incompleteUploadEndsFailed() = runTest {
        val repo = repository { request ->
            when (request.method) {
                HttpMethod.Put -> respond("", HttpStatusCode.NoContent)
                else -> if (request.url.encodedPath.endsWith("/complete")) {
                    json(HttpStatusCode.Conflict, """{"code":"UPLOAD_INCOMPLETE","message":"x"}""")
                } else {
                    json(HttpStatusCode.Created, ticketJson("/api/v1/storage/k?signature=a"))
                }
            }
        }
        val failed = assertIs<UploadState.Failed>(repo.upload(video).toList().last())
        assertEquals(Strings.Errors.UPLOAD_INCOMPLETE, failed.message)
    }

    @Test
    fun unreadableVideoEndsFailedWithoutUploading() = runTest {
        val repo = repository(
            reader = { error("permission revoked") },
            reply = happyServer("/api/v1/storage/k?signature=a"),
        )
        val failed = assertIs<UploadState.Failed>(repo.upload(video).toList().last())
        assertEquals(Strings.Errors.VIDEO_UNREADABLE, failed.message)
        assertTrue(requests.none { it.method == HttpMethod.Put })
    }

    @Test
    fun unknownMediaIsNull() = runTest {
        val repo = repository { json(HttpStatusCode.NotFound, """{"code":"MEDIA_NOT_FOUND","message":"x"}""") }
        assertNull(repo.getMedia("med_404"))
    }

    @Test
    fun playbackLinksAreMadeAbsoluteAndMissingVideosAreNull() = runTest {
        val repo = repository { request ->
            when (request.url.encodedPath) {
                "/api/v1/projects/prj_1/playback" -> json(
                    HttpStatusCode.OK,
                    """{"mediaId":"med_2","url":"/api/v1/storage/media/usr_1/med_2?signature=s","contentType":"video/mp4","durationSeconds":19,"edited":true,"expiresAt":"2026-12-15T13:00:00Z"}""",
                )
                "/api/v1/projects/prj_s3/playback" -> json(
                    HttpStatusCode.OK,
                    """{"mediaId":"med_3","url":"https://bucket.example/med_3?X-Amz-Signature=x","contentType":"video/mp4","durationSeconds":5,"edited":false,"expiresAt":"2026-12-15T13:00:00Z"}""",
                )
                "/api/v1/projects/prj_sample/playback" -> json(HttpStatusCode.NotFound, """{"code":"NO_VIDEO","message":"This project has no video yet."}""")
                else -> json(HttpStatusCode.InternalServerError, """{"code":"INTERNAL_ERROR","message":"Boom"}""")
            }
        }

        val local = repo.playbackFor("prj_1")!!
        assertEquals("med_2", local.mediaId)
        assertEquals("http://test.local:8080/api/v1/storage/media/usr_1/med_2?signature=s", local.url)
        assertEquals(19, local.durationSeconds)
        assertTrue(local.edited)
        assertEquals("Bearer access-1", requests.last().headers[HttpHeaders.Authorization])
        assertEquals("https://bucket.example/med_3?X-Amz-Signature=x", repo.playbackFor("prj_s3")!!.url)
        assertNull(repo.playbackFor("prj_sample"))
        val failure = runCatching { repo.playbackFor("prj_broken") }.exceptionOrNull()
        assertIs<ApiException>(failure)
    }

    @Test
    fun captionsAreReadAndMissingCaptionsAreNull() = runTest {
        val repo = repository { request ->
            when (request.url.encodedPath) {
                "/api/v1/media/med_out/captions" -> json(
                    HttpStatusCode.OK,
                    """{"mediaId":"med_out","language":"en","segments":[{"startMs":0,"endMs":1800,"text":"Welcome back."},{"startMs":2400,"endMs":4000,"text":"Let's go."}]}""",
                )
                "/api/v1/media/med_raw/captions" -> json(HttpStatusCode.NotFound, """{"code":"NO_CAPTIONS","message":"This video has no captions."}""")
                else -> json(HttpStatusCode.InternalServerError, """{"code":"INTERNAL_ERROR","message":"Boom"}""")
            }
        }
        assertEquals(
            listOf(Caption(0, 1_800, "Welcome back."), Caption(2_400, 4_000, "Let's go.")),
            repo.captionsFor("med_out"),
        )
        assertEquals("Bearer access-1", requests.last().headers[HttpHeaders.Authorization])
        assertNull(repo.captionsFor("med_raw"))
        assertIs<ApiException>(runCatching { repo.captionsFor("med_broken") }.exceptionOrNull())
    }
}
