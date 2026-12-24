package com.clipforge.server

import com.clipforge.server.account.ChangePasswordRequest
import com.clipforge.server.account.DeleteAccountRequest
import com.clipforge.server.account.ForgotPasswordRequest
import com.clipforge.server.account.Mailer
import com.clipforge.server.account.ResetPasswordRequest
import com.clipforge.server.account.UpdateProfileRequest
import com.clipforge.server.auth.LoginRequest
import com.clipforge.server.auth.LoginResponse
import com.clipforge.server.auth.RegisterRequest
import com.clipforge.server.auth.UserDto
import com.clipforge.server.config.AppConfig
import com.clipforge.server.config.JobConfig
import com.clipforge.server.config.JwtConfig
import com.clipforge.server.config.RateLimitConfig
import com.clipforge.server.config.StorageConfig
import com.clipforge.server.config.UploadConfig
import com.clipforge.server.db.TestDatabase
import com.clipforge.server.engine.Analysis
import com.clipforge.server.engine.EditRequest
import com.clipforge.server.engine.EditSummary
import com.clipforge.server.engine.OutputQuality
import com.clipforge.server.engine.Suggestion
import com.clipforge.server.engine.Timeline
import com.clipforge.server.engine.VideoInfo
import com.clipforge.server.jobs.CreateJobRequest
import com.clipforge.server.jobs.JobDto
import com.clipforge.server.jobs.JobKind
import com.clipforge.server.jobs.JobStatus
import com.clipforge.server.media.CreateUploadRequest
import com.clipforge.server.media.CreateUploadResponse
import com.clipforge.server.media.DownloadDto
import com.clipforge.server.media.PlaybackDto
import com.clipforge.server.notifications.NotificationKind
import com.clipforge.server.notifications.NotificationListDto
import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.CreateProjectRequest
import com.clipforge.server.projects.ProjectDto
import com.clipforge.server.projects.ProjectType
import com.clipforge.server.reports.ReportDto
import com.clipforge.server.reports.UsageDto
import com.clipforge.server.routes.ExportRequest
import com.clipforge.server.routes.ReEditRequest
import com.clipforge.server.video.ProcessedVideo
import com.clipforge.server.video.ProcessingStep
import com.clipforge.server.video.VideoProcessor
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** API tests for suggestions, re-edits, exports, downloads, notifications, reports and accounts. */
class AppApiTest {

    private class FakeEngine : VideoProcessor {
        val requests = mutableListOf<EditRequest>()
        val cached = mutableListOf<Boolean>()

        override suspend fun process(
            input: Path, output: Path, request: EditRequest, workDir: Path, cached: Analysis?,
            onProgress: suspend (ProcessingStep, Double) -> Unit,
        ): ProcessedVideo {
            requests += request
            this.cached += cached != null
            Files.write(output, ByteArray(30))
            return ProcessedVideo(
                durationSeconds = 20, sizeBytes = 30,
                summary = EditSummary(
                    title = "Best moments", tags = listOf("gaming"), actions = listOf("Cut 0:40 (67%): 1:00 → 0:20."),
                    suggestions = listOf(Suggestion("music", "Add background music", "Royalty-free.", mapOf("music" to "true"))),
                    sourceSeconds = 60.0, outputSeconds = 20.0,
                ),
                analysis = Analysis(VideoInfo(60.0, 1920, 1080, true), Timeline.Empty, Timeline.Empty, emptyList(), emptyList(), emptyList(), "en"),
            )
        }

        override suspend fun thumbnail(video: Path, atSeconds: Double, output: Path) {
            Files.write(output, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1))
        }
    }

    private class FakeMailer : Mailer {
        val sent = mutableListOf<Pair<String, String>>()
        val subjects = mutableListOf<String>()
        val html = mutableListOf<String?>()
        override suspend fun send(to: String, subject: String, body: String, html: String?) {
            sent += to to body
            subjects += subject
            this.html += html
        }
    }

    private val fakeEngine = FakeEngine()
    private val mailer = FakeMailer()
    private val dir: Path = Files.createTempDirectory("app-test")

    private fun apiTest(block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) = testApplication {
        application {
            module(
                AppConfig(
                    host = "localhost", port = 0,
                    jwt = JwtConfig("test-secret", "test-issuer", "test-audience", accessTokenTtlSeconds = 3600),
                    loginRateLimit = RateLimitConfig(maxAttempts = 100, perSeconds = 60),
                    database = TestDatabase.config(),
                    uploads = UploadConfig(1_000, 600, StorageConfig.Local(dir.resolve("uploads").toString(), "secret")),
                    jobs = JobConfig(workDir = dir.resolve("work").toString()),
                ),
                videoProcessor = fakeEngine,
                mailer = mailer,
            )
        }
        block(createClient { install(ContentNegotiation) { json() } })
    }

    private suspend fun HttpClient.signUp(email: String, password: String = "secret-123"): String = post("/api/v1/auth/register") {
        contentType(ContentType.Application.Json); setBody(RegisterRequest("Test User", email, password))
    }.body<LoginResponse>().accessToken

    private suspend fun HttpClient.login(email: String, password: String) = post("/api/v1/auth/login") {
        contentType(ContentType.Application.Json); setBody(LoginRequest(email, password))
    }

    /** Uploads footage, makes a Gaming project and runs an edit to the end. Returns (projectId, job). */
    private suspend fun HttpClient.editedProject(token: String): Pair<String, JobDto> {
        val ticket = post("/api/v1/uploads") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(CreateUploadRequest("clip.mp4", "video/mp4", 10, 60))
        }.body<CreateUploadResponse>()
        put(ticket.upload.url) { header(HttpHeaders.ContentType, "video/mp4"); setBody(ByteArray(10)) }
        post("/api/v1/uploads/${ticket.media.id}/complete") { bearerAuth(token) }
        val projectId = post("/api/v1/projects") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(CreateProjectRequest("Ranked game", ProjectType.Gaming, sourceDurationSeconds = 60))
        }.body<ProjectDto>().id
        val job = post("/api/v1/jobs") {
            bearerAuth(token); contentType(ContentType.Application.Json)
            setBody(CreateJobRequest(projectId, ticket.media.id, AspectRatio.Portrait, brief = "best kills", music = false))
        }.body<JobDto>()
        return projectId to waitFor(token, job.id)
    }

    private suspend fun HttpClient.waitFor(token: String, id: String): JobDto {
        repeat(100) {
            val job = get("/api/v1/jobs/$id") { bearerAuth(token) }.body<JobDto>()
            if (job.status == JobStatus.Done || job.status == JobStatus.Failed) return job
            delay(50)
        }
        error("job $id didn't finish")
    }

    @Test
    fun `the edit type and tools reach the engine, and the summary comes back`() = apiTest { client ->
        val token = client.signUp("engine@test.dev")
        val (projectId, done) = client.editedProject(token)
        val request = fakeEngine.requests.single()
        assertEquals(ProjectType.Gaming, request.type) // from the project
        assertEquals("best kills", request.brief)
        assertFalse(request.music)
        assertEquals("Best moments", done.summary?.title)

        val summary = client.get("/api/v1/projects/$projectId/edit") { bearerAuth(token) }.body<EditSummary>()
        assertEquals("music", summary.suggestions.single().id)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/projects/$projectId/edit") { bearerAuth(client.signUp("x@test.dev")) }.status)
    }

    @Test
    fun `applying a suggestion edits again with the change, reusing the analysis`() = apiTest { client ->
        val token = client.signUp("reedit@test.dev")
        val (projectId, _) = client.editedProject(token)
        val response = client.post("/api/v1/projects/$projectId/reedit") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(ReEditRequest(mapOf("music" to "true", "target" to "30")))
        }
        assertEquals(HttpStatusCode.Created, response.status)
        client.waitFor(token, response.body<JobDto>().id)
        val second = fakeEngine.requests.last()
        assertTrue(second.music)
        assertEquals(30, second.targetSeconds)
        assertEquals("best kills", second.brief) // everything else as before
        assertEquals(listOf(false, true), fakeEngine.cached) // the second edit skipped analysis
    }

    @Test
    fun `a re-edit can carry a new description (tapping a seen object in the app)`() = apiTest { client ->
        val token = client.signUp("rebrief@test.dev")
        val (projectId, _) = client.editedProject(token)
        val response = client.post("/api/v1/projects/$projectId/reedit") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(ReEditRequest(mapOf("brief" to "remove the parts with a car")))
        }
        assertEquals(HttpStatusCode.Created, response.status)
        client.waitFor(token, response.body<JobDto>().id)
        assertEquals("remove the parts with a car", fakeEngine.requests.last().brief)
    }

    @Test
    fun `an export renders the edit again in another size and can be downloaded`() = apiTest { client ->
        val token = client.signUp("export@test.dev")
        val (projectId, edit) = client.editedProject(token)
        // 4K is part of Pro.
        val fourK = client.post("/api/v1/projects/$projectId/export") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(ExportRequest(OutputQuality.UltraHD, 60))
        }
        assertEquals(HttpStatusCode.PaymentRequired, fourK.status)
        val response = client.post("/api/v1/projects/$projectId/export") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(ExportRequest(OutputQuality.HD, 60))
        }
        assertEquals(HttpStatusCode.Created, response.status)
        val export = client.waitFor(token, response.body<JobDto>().id)
        assertEquals(JobKind.Export, export.kind)
        assertEquals(OutputQuality.HD, fakeEngine.requests.last().quality)
        assertEquals(60, fakeEngine.requests.last().fps)

        val link = client.get("/api/v1/media/${export.outputMediaId}/download") { bearerAuth(token) }.body<DownloadDto>()
        assertEquals("Ranked game_720p.mp4", link.fileName)
        assertEquals(30, client.get(link.url).body<ByteArray>().size)
        // Playback still shows the edit, not the export.
        assertEquals(edit.outputMediaId, client.get("/api/v1/projects/$projectId/playback") { bearerAuth(token) }.body<PlaybackDto>().mediaId)
        // Someone else gets nothing.
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/media/${export.outputMediaId}/download") { bearerAuth(client.signUp("y@test.dev")) }.status)
        val bad = client.post("/api/v1/projects/$projectId/export") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(ExportRequest(OutputQuality.HD, 25))
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
    }

    @Test
    fun `finished edits leave a notification`() = apiTest { client ->
        val token = client.signUp("notify@test.dev")
        val (projectId, _) = client.editedProject(token)
        val list = client.get("/api/v1/notifications") { bearerAuth(token) }.body<NotificationListDto>()
        assertEquals(1, list.unread)
        val n = list.notifications.single()
        assertEquals(NotificationKind.EditReady, n.kind)
        assertEquals(projectId, n.projectId)
        assertTrue("Ranked game" in n.title)
        assertEquals(HttpStatusCode.NoContent, client.post("/api/v1/notifications/read") { bearerAuth(token) }.status)
        assertEquals(0, client.get("/api/v1/notifications") { bearerAuth(token) }.body<NotificationListDto>().unread)
    }

    @Test
    fun `reports and usage count the real edits`() = apiTest { client ->
        val token = client.signUp("reports@test.dev")
        client.editedProject(token)
        val week = client.get("/api/v1/reports?period=week") { bearerAuth(token) }.body<ReportDto>()
        assertEquals(7, week.chart.size)
        assertEquals(1, week.chart.sumOf { it.value })
        assertEquals("1", week.kpis.first { it.label == "Videos edited" }.value)
        assertEquals("1", week.kpis.first { it.label == "Shorts made" }.value) // portrait
        assertEquals(1, week.editsByType.first { it.type == ProjectType.Gaming }.count)
        assertEquals(12, client.get("/api/v1/reports?period=year") { bearerAuth(token) }.body<ReportDto>().chart.size)

        val usage = client.get("/api/v1/me/usage") { bearerAuth(token) }.body<UsageDto>()
        assertEquals(1, usage.minutesUsed) // 60 s of footage
        assertEquals(120, usage.minutesTotal)
    }

    @Test
    fun `change name and password, and the old password stops working`() = apiTest { client ->
        val token = client.signUp("account@test.dev")
        val renamed = client.patch("/api/v1/me") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(UpdateProfileRequest("Akshat G")) }
        assertEquals("Akshat G", renamed.body<UserDto>().name)

        val wrong = client.post("/api/v1/me/password") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(ChangePasswordRequest("nope-nope", "new-secret-1")) }
        assertEquals(HttpStatusCode.Forbidden, wrong.status)
        val short = client.post("/api/v1/me/password") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(ChangePasswordRequest("secret-123", "short")) }
        assertEquals(HttpStatusCode.BadRequest, short.status)
        val ok = client.post("/api/v1/me/password") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(ChangePasswordRequest("secret-123", "new-secret-1")) }
        assertEquals(HttpStatusCode.NoContent, ok.status)
        assertEquals(HttpStatusCode.Unauthorized, client.login("account@test.dev", "secret-123").status)
        assertEquals(HttpStatusCode.OK, client.login("account@test.dev", "new-secret-1").status)
    }

    @Test
    fun `forgot password emails a code that sets a new password once`() = apiTest { client ->
        client.signUp("forgot@test.dev")
        mailer.sent.clear() // the "confirm your email" code from sign-up
        // Unknown emails get the same answer, and no email.
        assertEquals(HttpStatusCode.OK, client.post("/api/v1/auth/forgot-password") { contentType(ContentType.Application.Json); setBody(ForgotPasswordRequest("nobody@test.dev")) }.status)
        assertTrue(mailer.sent.isEmpty())

        client.post("/api/v1/auth/forgot-password") { contentType(ContentType.Application.Json); setBody(ForgotPasswordRequest("Forgot@Test.dev")) }
        val code = Regex("\\b(\\d{6})\\b").find(mailer.sent.single().second)!!.groupValues[1]
        val wrong = client.post("/api/v1/auth/reset-password") { contentType(ContentType.Application.Json); setBody(ResetPasswordRequest("forgot@test.dev", "000000", "brand-new-1")) }
        assertEquals(HttpStatusCode.BadRequest, wrong.status)
        val ok = client.post("/api/v1/auth/reset-password") { contentType(ContentType.Application.Json); setBody(ResetPasswordRequest("forgot@test.dev", code, "brand-new-1")) }
        assertEquals(HttpStatusCode.NoContent, ok.status)
        assertEquals(HttpStatusCode.OK, client.login("forgot@test.dev", "brand-new-1").status)
        // Asking again straight away sends nothing (one code a minute), but answers the same.
        mailer.sent.clear()
        assertEquals(HttpStatusCode.OK, client.post("/api/v1/auth/forgot-password") { contentType(ContentType.Application.Json); setBody(ForgotPasswordRequest("forgot@test.dev")) }.status)
        assertTrue(mailer.sent.isEmpty())
        // The code works only once.
        val again = client.post("/api/v1/auth/reset-password") { contentType(ContentType.Application.Json); setBody(ResetPasswordRequest("forgot@test.dev", code, "another-one-1")) }
        assertEquals(HttpStatusCode.BadRequest, again.status)
    }

    @Test
    fun `deleting the account removes everything`() = apiTest { client ->
        val token = client.signUp("delete@test.dev")
        val (projectId, _) = client.editedProject(token)
        assertEquals(HttpStatusCode.Forbidden, client.delete("/api/v1/me") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(DeleteAccountRequest("wrong-pass")) }.status)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/me") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(DeleteAccountRequest("secret-123")) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.login("delete@test.dev", "secret-123").status)
        // The same email can sign up again, with nothing left from before.
        val fresh = client.signUp("delete@test.dev")
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/projects/$projectId") { bearerAuth(fresh) }.status)
        assertNotNull(fresh)
    }
}
