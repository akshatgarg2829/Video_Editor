package com.clipforge.server

import com.clipforge.server.auth.LoginResponse
import com.clipforge.server.auth.RegisterRequest
import com.clipforge.server.captions.CaptionSegment
import com.clipforge.server.captions.CaptionsDto
import com.clipforge.server.captions.Transcript
import com.clipforge.server.config.AppConfig
import com.clipforge.server.config.JobConfig
import com.clipforge.server.config.JwtConfig
import com.clipforge.server.config.RateLimitConfig
import com.clipforge.server.config.StorageConfig
import com.clipforge.server.config.UploadConfig
import com.clipforge.server.db.TestDatabase
import com.clipforge.server.jobs.CreateJobRequest
import com.clipforge.server.jobs.JobDto
import com.clipforge.server.jobs.JobStage
import com.clipforge.server.jobs.JobStatus
import com.clipforge.server.media.CreateUploadRequest
import com.clipforge.server.media.CreateUploadResponse
import com.clipforge.server.media.MediaDto
import com.clipforge.server.media.PlaybackDto
import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.CreateProjectRequest
import com.clipforge.server.projects.ProjectDto
import com.clipforge.server.projects.ProjectStatus
import com.clipforge.server.projects.ProjectType
import com.clipforge.server.routes.ApiError
import com.clipforge.server.routes.ErrorCodes
import com.clipforge.server.engine.Analysis
import com.clipforge.server.engine.EditRequest
import com.clipforge.server.engine.EditSummary
import com.clipforge.server.engine.Suggestion
import com.clipforge.server.video.ProcessedVideo
import com.clipforge.server.video.ProcessingStep
import com.clipforge.server.video.VideoProcessingException
import com.clipforge.server.video.VideoProcessor
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.statement.readRawBytes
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
import kotlinx.coroutines.delay
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** API tests for `/api/v1/jobs`, with a fake video processor so no FFmpeg is needed. */
class JobsApiTest {

    /**
     * Pretends to be the AI edit engine: reports each step, then writes a small "video". With
     * captions asked for, it "hears" two lines; it always returns a summary with one suggestion.
     */
    private class FakeProcessor : VideoProcessor {
        var failWith: String? = null
        val requests = mutableListOf<EditRequest>()
        /** Whether each call got a saved analysis (re-edits should). */
        val hadCache = mutableListOf<Boolean>()

        override suspend fun process(
            input: Path, output: Path, request: EditRequest, workDir: Path, cached: Analysis?,
            onProgress: suspend (ProcessingStep, Double) -> Unit,
        ): ProcessedVideo {
            requests += request
            hadCache += cached != null
            ProcessingStep.entries.forEach { onProgress(it, 0.5); onProgress(it, 1.0) }
            failWith?.let { throw VideoProcessingException(it) }
            Files.write(output, ByteArray(42) { it.toByte() })
            return ProcessedVideo(
                durationSeconds = 7,
                sizeBytes = 42,
                captions = if (request.captions) Transcript("en", listOf(CaptionSegment(0, 1500, "Hello there"), CaptionSegment(1500, 3000, "and welcome"))) else null,
                burnedCaptions = request.captions,
                summary = EditSummary(
                    title = "Punchy edit",
                    actions = listOf("Cut 0:53 (88%): 1:00 → 0:07."),
                    suggestions = listOf(Suggestion("music", "Add background music", "Royalty-free.", mapOf("music" to "true"))),
                ),
                thumbnailAt = 2.0,
                analysis = com.clipforge.server.engine.Analysis(
                    com.clipforge.server.engine.VideoInfo(60.0, 1280, 720, true),
                    com.clipforge.server.engine.Timeline.Empty, com.clipforge.server.engine.Timeline.Empty,
                    emptyList(), emptyList(), emptyList(), "en",
                ),
            )
        }

        override suspend fun thumbnail(video: Path, atSeconds: Double, output: Path) {
            Files.write(output, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)) // starts like a JPEG
        }
    }

    private val processor = FakeProcessor()
    private val dir: Path = Files.createTempDirectory("jobs-test")

    private fun apiTest(block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) = testApplication {
        application {
            module(
                AppConfig(
                    host = "localhost",
                    port = 0,
                    jwt = JwtConfig("test-secret", "test-issuer", "test-audience", accessTokenTtlSeconds = 3600),
                    loginRateLimit = RateLimitConfig(maxAttempts = 100, perSeconds = 60),
                    database = TestDatabase.config(),
                    uploads = UploadConfig(1_000, 600, StorageConfig.Local(dir.resolve("uploads").toString(), "secret")),
                    jobs = JobConfig(workDir = dir.resolve("work").toString()),
                ),
                videoProcessor = processor,
            )
        }
        block(createClient { install(ContentNegotiation) { json() } })
    }

    private suspend fun HttpClient.signUp(email: String): String = post("/api/v1/auth/register") {
        contentType(ContentType.Application.Json)
        setBody(RegisterRequest("Test User", email, "secret-123"))
    }.body<LoginResponse>().accessToken

    /** Uploads a 10-byte "video"; [finish] false leaves it pending. */
    private suspend fun HttpClient.upload(token: String, finish: Boolean = true): String {
        val ticket = post("/api/v1/uploads") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(CreateUploadRequest("raw.mp4", "video/mp4", 10, 60))
        }.body<CreateUploadResponse>()
        if (finish) {
            put(ticket.upload.url) { header(HttpHeaders.ContentType, "video/mp4"); setBody(ByteArray(10)) }
            post("/api/v1/uploads/${ticket.media.id}/complete") { bearerAuth(token) }
        }
        return ticket.media.id
    }

    private suspend fun HttpClient.project(token: String): String = post("/api/v1/projects") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(CreateProjectRequest("Raw", ProjectType.Shorts, sourceDurationSeconds = 60))
    }.body<ProjectDto>().id

    private suspend fun HttpClient.startJob(token: String, request: CreateJobRequest) = post("/api/v1/jobs") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(request)
    }

    /** Asks for the job until it has finished (or gives up after ~5 s). */
    private suspend fun HttpClient.waitForJob(token: String, id: String): JobDto {
        repeat(100) {
            val job = get("/api/v1/jobs/$id") { bearerAuth(token) }.body<JobDto>()
            if (job.status == JobStatus.Done || job.status == JobStatus.Failed) return job
            delay(50)
        }
        error("job $id didn't finish")
    }

    @Test
    fun `a job runs and the project becomes ready with the edited video`() = apiTest { client ->
        val token = client.signUp("job1@test.dev")
        val mediaId = client.upload(token)
        val projectId = client.project(token)

        val created = client.startJob(token, CreateJobRequest(projectId, mediaId, AspectRatio.Portrait, targetSeconds = 60, brief = "Make it punchy"))
        assertEquals(HttpStatusCode.Created, created.status)
        val job = created.body<JobDto>()
        assertEquals(JobStatus.Queued, job.status)
        assertEquals(ProjectStatus.Editing, client.get("/api/v1/projects/$projectId") { bearerAuth(token) }.body<ProjectDto>().status)

        val done = client.waitForJob(token, job.id)
        assertEquals(JobStatus.Done, done.status)
        assertEquals(JobStage.Done, done.stage)
        assertEquals(100, done.progress)
        assertEquals(7, done.outputDurationSeconds)
        // The project's type (Shorts) is used, with the tools' defaults.
        assertEquals(EditRequest(ProjectType.Shorts, AspectRatio.Portrait, 60, brief = "Make it punchy"), processor.requests.single())
        assertEquals("Punchy edit", done.summary?.title)

        val output = client.get("/api/v1/media/${done.outputMediaId}") { bearerAuth(token) }.body<MediaDto>()
        assertEquals("raw_edit.mp4", output.fileName)
        assertEquals(42, output.sizeBytes)
        val project = client.get("/api/v1/projects/$projectId") { bearerAuth(token) }.body<ProjectDto>()
        assertEquals(ProjectStatus.Ready, project.status)
        assertEquals(7, project.durationSeconds)

        // A thumbnail of the edit, loadable without a login, and the same link on every request
        // within the hour (so the app can cache the picture).
        val thumb = project.thumbnailUrl!!
        assertTrue("_edit?" in thumb)
        val picture = client.get(thumb)
        assertEquals(ContentType.Image.JPEG, picture.headers[HttpHeaders.ContentType]?.let(ContentType::parse))
        assertEquals(5, picture.readRawBytes().size)
        val list = client.get("/api/v1/projects") { bearerAuth(token) }.body<com.clipforge.server.projects.ProjectListResponse>()
        assertEquals(thumb, list.projects.single { it.id == projectId }.thumbnailUrl)
    }

    @Test
    fun `a failed edit says why and the project goes back to draft`() = apiTest { client ->
        processor.failWith = "This file has no video in it."
        val token = client.signUp("job2@test.dev")
        val projectId = client.project(token)
        val job = client.startJob(token, CreateJobRequest(projectId, client.upload(token))).body<JobDto>()

        val failed = client.waitForJob(token, job.id)
        assertEquals(JobStatus.Failed, failed.status)
        assertEquals("This file has no video in it.", failed.error)
        assertEquals(ProjectStatus.Draft, client.get("/api/v1/projects/$projectId") { bearerAuth(token) }.body<ProjectDto>().status)
    }

    @Test
    fun `the video must be uploaded and both must be yours`() = apiTest { client ->
        val owner = client.signUp("job3@test.dev")
        val stranger = client.signUp("job4@test.dev")
        val projectId = client.project(owner)

        val pending = client.startJob(owner, CreateJobRequest(projectId, client.upload(owner, finish = false)))
        assertEquals(HttpStatusCode.Conflict, pending.status)
        assertEquals(ErrorCodes.MEDIA_NOT_READY, pending.body<ApiError>().code)

        val mediaId = client.upload(owner)
        assertEquals(HttpStatusCode.NotFound, client.startJob(stranger, CreateJobRequest(projectId, client.upload(stranger))).status)
        assertEquals(HttpStatusCode.NotFound, client.startJob(stranger, CreateJobRequest(client.project(stranger), mediaId)).status)

        val job = client.startJob(owner, CreateJobRequest(projectId, mediaId)).body<JobDto>()
        val read = client.get("/api/v1/jobs/${job.id}") { bearerAuth(stranger) }
        assertEquals(HttpStatusCode.NotFound, read.status)
        assertEquals(ErrorCodes.JOB_NOT_FOUND, read.body<ApiError>().code)
    }

    @Test
    fun `bad settings are refused`() = apiTest { client ->
        val token = client.signUp("job5@test.dev")
        val response = client.startJob(token, CreateJobRequest(client.project(token), client.upload(token), targetSeconds = 1))
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.body<ApiError>().fieldErrors!!.containsKey("targetSeconds"))
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/v1/jobs").status)
    }

    @Test
    fun `playback streams the original first, then the edited video, with seeking`() = apiTest { client ->
        val token = client.signUp("play1@test.dev")
        val projectId = client.project(token)

        // Nothing uploaded for this project yet.
        val none = client.get("/api/v1/projects/$projectId/playback") { bearerAuth(token) }
        assertEquals(HttpStatusCode.NotFound, none.status)
        assertEquals(ErrorCodes.NO_VIDEO, none.body<ApiError>().code)

        processor.failWith = "Broken file" // the edit fails, so only the original exists
        val mediaId = client.upload(token)
        val failed = client.startJob(token, CreateJobRequest(projectId, mediaId)).body<JobDto>()
        client.waitForJob(token, failed.id)
        val original = client.get("/api/v1/projects/$projectId/playback") { bearerAuth(token) }.body<PlaybackDto>()
        assertEquals(mediaId, original.mediaId)
        assertEquals(false, original.edited)

        processor.failWith = null
        val job = client.startJob(token, CreateJobRequest(projectId, mediaId)).body<JobDto>()
        val done = client.waitForJob(token, job.id)
        val edited = client.get("/api/v1/projects/$projectId/playback") { bearerAuth(token) }.body<PlaybackDto>()
        assertEquals(done.outputMediaId, edited.mediaId)
        assertEquals(true, edited.edited)
        assertEquals(7, edited.durationSeconds)

        // The link works without a login, sends the whole file, or just the asked-for piece.
        val whole = client.get(edited.url)
        assertEquals(HttpStatusCode.OK, whole.status)
        assertEquals(ContentType.parse("video/mp4"), whole.headers[HttpHeaders.ContentType]?.let(ContentType::parse))
        assertEquals(42, whole.readRawBytes().size)
        val piece = client.get(edited.url) { header(HttpHeaders.Range, "bytes=10-19") }
        assertEquals(HttpStatusCode.PartialContent, piece.status)
        assertEquals((10..19).map { it.toByte() }, piece.readRawBytes().toList())

        // A changed link, or someone else's project, gets nothing.
        assertEquals(HttpStatusCode.Forbidden, client.get(edited.url.replace("signature=", "signature=x")).status)
        val other = client.signUp("play2@test.dev")
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/projects/$projectId/playback") { bearerAuth(other) }.status)
    }

    private suspend fun HttpClient.captions(token: String, mediaId: String) =
        get("/api/v1/media/$mediaId/captions") { bearerAuth(token) }

    @Test
    fun `asking for captions stores them for the edited video`() = apiTest { client ->
        val token = client.signUp("cap@example.com")
        val job = client.startJob(token, CreateJobRequest(client.project(token), client.upload(token), captions = true)).body<JobDto>()
        val done = client.waitForJob(token, job.id)
        assertEquals(JobStatus.Done, done.status)

        val response = client.captions(token, done.outputMediaId!!)
        assertEquals(HttpStatusCode.OK, response.status)
        val captions = response.body<CaptionsDto>()
        assertEquals("en", captions.language)
        assertEquals(listOf("Hello there", "and welcome"), captions.segments.map { it.text })
        assertEquals(1500, captions.segments[1].startMs)

        // Someone else can't read them: it looks exactly like "no captions".
        val other = client.signUp("other-cap@example.com")
        assertEquals(HttpStatusCode.NotFound, client.captions(other, done.outputMediaId!!).status)
    }

    @Test
    fun `no captions when they weren't asked for`() = apiTest { client ->
        val token = client.signUp("nocap@example.com")
        val job = client.startJob(token, CreateJobRequest(client.project(token), client.upload(token))).body<JobDto>()
        val done = client.waitForJob(token, job.id)
        val response = client.captions(token, done.outputMediaId!!)
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(ErrorCodes.NO_CAPTIONS, response.body<ApiError>().code)
    }
}
