package com.clipforge.server

import com.clipforge.server.config.AccountConfig
import com.clipforge.server.account.GoogleIdentity
import com.clipforge.server.account.GoogleSignInRequest
import com.clipforge.server.account.Mailer
import com.clipforge.server.account.Plan
import com.clipforge.server.account.ProfileDto
import com.clipforge.server.account.UserSettings
import com.clipforge.server.account.VerifyEmailRequest
import com.clipforge.server.account.VerifyPurchaseRequest
import com.clipforge.server.auth.LoginResponse
import com.clipforge.server.auth.RegisterRequest
import com.clipforge.server.config.AppConfig
import com.clipforge.server.config.JobConfig
import com.clipforge.server.config.JwtConfig
import com.clipforge.server.config.RateLimitConfig
import com.clipforge.server.config.StorageConfig
import com.clipforge.server.config.UploadConfig
import com.clipforge.server.db.TestDatabase
import com.clipforge.server.engine.Analysis
import com.clipforge.server.engine.CaptionLine
import com.clipforge.server.engine.EditRequest
import com.clipforge.server.engine.EditSummary
import com.clipforge.server.engine.EditTimeline
import com.clipforge.server.engine.MusicChoice
import com.clipforge.server.engine.OverlayPreset
import com.clipforge.server.engine.TextOverlay
import com.clipforge.server.engine.Timeline
import com.clipforge.server.engine.TimelineClip
import com.clipforge.server.engine.VideoInfo
import com.clipforge.server.engine.Word
import com.clipforge.server.jobs.CreateJobRequest
import com.clipforge.server.jobs.EstimateDto
import com.clipforge.server.jobs.JobDto
import com.clipforge.server.jobs.JobStatus
import com.clipforge.server.media.CreateUploadRequest
import com.clipforge.server.media.CreateUploadResponse
import com.clipforge.server.media.DownloadDto
import com.clipforge.server.notifications.NotificationListDto
import com.clipforge.server.notifications.PushMessage
import com.clipforge.server.notifications.PushResult
import com.clipforge.server.notifications.PushSender
import com.clipforge.server.notifications.RegisterDeviceRequest
import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.CreateProjectRequest
import com.clipforge.server.projects.ProjectDto
import com.clipforge.server.projects.ProjectListResponse
import com.clipforge.server.projects.ProjectType
import com.clipforge.server.projects.UpdateProjectRequest
import com.clipforge.server.routes.AuthConfigDto
import com.clipforge.server.studio.CoverRequest
import com.clipforge.server.studio.DeleteProjectsRequest
import com.clipforge.server.studio.DeletedDto
import com.clipforge.server.studio.TimelineDto
import com.clipforge.server.studio.VariantDto
import com.clipforge.server.studio.VariantRequest
import com.clipforge.server.studio.VersionListDto
import com.clipforge.server.engine.ShortClip
import com.clipforge.server.video.ExtraVideo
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
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** API tests for email notifications, the Editor's timeline and hand-made edits, project tools and account extras. */
class StudioApiTest {

    private class FakeEngine : VideoProcessor {
        val requests = mutableListOf<EditRequest>()
        val joined = mutableListOf<Int>()
        /** When set, edits wait for it (to test cancelling a running edit). */
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun process(
            input: Path, output: Path, request: EditRequest, workDir: Path, cached: Analysis?,
            onProgress: suspend (ProcessingStep, Double) -> Unit,
        ): ProcessedVideo {
            requests += request
            // What the real engine reports for the live view, in short.
            com.clipforge.server.engine.liveState()?.let { live ->
                live.footage(60.0)
                live.frame(
                    1.5, 1.0, com.clipforge.server.engine.vision.Frame(4, 2, ByteArray(24)),
                    listOf(com.clipforge.server.engine.vision.Detection("car", 0.9, 0.1, 0.1, 0.5, 0.5)), false, 0.4,
                )
                live.log("Looking at the pictures")
                live.plan(listOf(com.clipforge.server.engine.LiveSpan(2.0, 10.0, "kept")), listOf(com.clipforge.server.engine.LiveSpan(0.0, 2.0, "cut")))
            }
            gate?.await()
            Files.write(output, ByteArray(40))
            val timeline = request.manual ?: EditTimeline(listOf(TimelineClip(2.0, 10.0), TimelineClip(20.0, 32.0, zoom = 1.2)))
            // "make 3 shorts": three videos, like the real engine's series.
            val series = "3 shorts" in request.brief || request.shortsCount == 3
            val extras = if (!series) emptyList() else (2..3).map { n ->
                ExtraVideo(workDir.resolve("short_$n.mp4").also { Files.write(it, ByteArray(30 + n)) }, 10, 30L + n)
            }
            return ProcessedVideo(
                extras = extras,
                durationSeconds = timeline.outputSeconds.toInt(), sizeBytes = 40,
                summary = EditSummary(
                    title = request.base?.title ?: "Best moments", tags = listOf("gaming"),
                    actions = listOf(if (request.manual != null) "Edited by hand" else "Cut 0:40"),
                    sourceSeconds = 60.0, outputSeconds = timeline.outputSeconds,
                    planner = if (request.manual != null) "manual" else "local",
                    timeline = timeline,
                    shorts = if (!series) emptyList() else (1..3).map { ShortClip(it, "Short $it", it * 10.0, 10.0) },
                ),
                analysis = Analysis(
                    VideoInfo(60.0, 1920, 1080, true), Timeline(0.5, List(120) { -30.0 + (it % 10) }), Timeline.Empty, emptyList(), emptyList(),
                    // Real commentary (gameplay with only a word or two counts as game sound); the
                    // second sentence is outside every clip, so only "what a shot." shows in the edits.
                    listOf(
                        Word(3.0, 3.4, "what"), Word(3.4, 3.9, "a"), Word(3.9, 4.6, "shot."),
                        Word(40.0, 40.4, "no"), Word(40.4, 40.8, "way"), Word(40.8, 41.3, "bro."),
                    ),
                    "en",
                ),
            )
        }

        override suspend fun thumbnail(video: Path, atSeconds: Double, output: Path) {
            Files.write(output, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1))
        }

        override suspend fun durationOf(video: Path): Double = 10.0

        override suspend fun join(inputs: List<Path>, output: Path) {
            joined += inputs.size
            Files.write(output, ByteArray(20))
        }

        override suspend fun filmstrip(video: Path, durationSeconds: Double, frames: Int, output: Path): Boolean {
            Files.write(output, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 2))
            return true
        }

        override suspend fun audioClip(video: Path, startSeconds: Double, endSeconds: Double, output: Path) {
            Files.write(output, "RIFF $startSeconds-$endSeconds".toByteArray())
        }

        override suspend fun cover(video: Path, atSeconds: Double, text: String, look: String, width: Int, height: Int, workDir: Path, output: Path) {
            Files.write(output, "$text|$look|${width}x$height".toByteArray())
        }
    }

    private class FakeMailer : Mailer {
        data class Mail(val to: String, val subject: String, val body: String, val html: String?)
        val sent = mutableListOf<Mail>()
        override suspend fun send(to: String, subject: String, body: String, html: String?) { sent += Mail(to, subject, body, html) }
    }

    private val fake = FakeEngine()
    private val mailer = FakeMailer()

    /** Pushes "sent" to phones; tokens starting with "gone-" no longer exist (app uninstalled). */
    private val pushes = mutableListOf<Pair<String, PushMessage>>()
    private val pushSender = PushSender { token, message ->
        pushes += token to message
        if (token.startsWith("gone-")) PushResult.TokenGone else PushResult.Sent
    }
    private val dir: Path = Files.createTempDirectory("studio-test")

    private fun apiTest(block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) = testApplication {
        application {
            module(
                AppConfig(
                    host = "localhost", port = 0,
                    jwt = JwtConfig("test-secret", "test-issuer", "test-audience", accessTokenTtlSeconds = 3600),
                    loginRateLimit = RateLimitConfig(maxAttempts = 100, perSeconds = 60),
                    database = TestDatabase.config(),
                    uploads = UploadConfig(10_000, 600, StorageConfig.Local(dir.resolve("uploads").toString(), "secret")),
                    jobs = JobConfig(workDir = dir.resolve("work").toString()),
                    account = AccountConfig(googleClientIds = listOf("web-client"), billingTestMode = true, trainingEmails = setOf("trainer@test.dev")),
                ),
                videoProcessor = fake,
                mailer = mailer,
                pushSender = pushSender,
                googleVerifier = { token ->
                    when (token) {
                        "google-ok" -> GoogleIdentity("g-123", "gina@gmail.com", true, "Gina Google")
                        "google-existing" -> GoogleIdentity("g-456", "studio@test.dev", true, "Someone")
                        else -> null
                    }
                },
            )
        }
        block(createClient { install(ContentNegotiation) { json() } })
    }

    private suspend fun HttpClient.login(email: String, password: String) = post("/api/v1/auth/login") {
        contentType(ContentType.Application.Json); setBody(com.clipforge.server.auth.LoginRequest(email, password))
    }

    private suspend fun HttpClient.signUp(email: String): String = post("/api/v1/auth/register") {
        contentType(ContentType.Application.Json); setBody(RegisterRequest("Test User", email, "secret-123"))
    }.body<LoginResponse>().accessToken

    private suspend fun HttpClient.upload(token: String, seconds: Int = 60): String {
        val ticket = post("/api/v1/uploads") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(CreateUploadRequest("clip.mp4", "video/mp4", 10, seconds))
        }.body<CreateUploadResponse>()
        put(ticket.upload.url) { header(HttpHeaders.ContentType, "video/mp4"); setBody(ByteArray(10)) }
        post("/api/v1/uploads/${ticket.media.id}/complete") { bearerAuth(token) }
        return ticket.media.id
    }

    private suspend fun HttpClient.project(token: String, title: String = "Ranked game"): String = post("/api/v1/projects") {
        bearerAuth(token); contentType(ContentType.Application.Json); setBody(CreateProjectRequest(title, ProjectType.Gaming, sourceDurationSeconds = 60))
    }.body<ProjectDto>().id

    private suspend fun HttpClient.startEdit(token: String, projectId: String, mediaId: String, extra: List<String> = emptyList()) = post("/api/v1/jobs") {
        bearerAuth(token); contentType(ContentType.Application.Json)
        setBody(CreateJobRequest(projectId, mediaId, AspectRatio.Landscape, captions = true, extraMediaIds = extra))
    }

    private suspend fun HttpClient.waitFor(token: String, id: String): JobDto {
        repeat(100) {
            val job = get("/api/v1/jobs/$id") { bearerAuth(token) }.body<JobDto>()
            if (job.status == JobStatus.Done || job.status == JobStatus.Failed || job.status == JobStatus.Cancelled) return job
            delay(50)
        }
        error("job $id didn't finish")
    }

    private suspend fun HttpClient.edited(token: String): Pair<String, JobDto> {
        val projectId = project(token)
        val job = startEdit(token, projectId, upload(token)).body<JobDto>()
        return projectId to waitFor(token, job.id)
    }

    // ------------------------------------------------------------------ email notifications

    @Test
    fun `a finished edit is emailed, unless emails are turned off`() = apiTest { client ->
        val token = client.signUp("mail@test.dev")
        assertTrue(mailer.sent.single().subject.contains("Confirm your email")) // sign-up sends a code
        mailer.sent.clear()
        client.edited(token)
        val mail = mailer.sent.single()
        assertEquals("mail@test.dev", mail.to)
        assertTrue(mail.subject.startsWith("Your edit is ready"), mail.subject)
        assertTrue("Hi Test," in mail.body)
        assertNotNull(mail.html).let { assertTrue("Open Clipforge" in it) }
        // The in-app notification is there too.
        assertEquals(1, client.get("/api/v1/notifications") { bearerAuth(token) }.body<NotificationListDto>().unread)

        client.put("/api/v1/me/settings") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(UserSettings(emailNotifications = false)) }
        mailer.sent.clear()
        client.edited(token)
        assertTrue(mailer.sent.isEmpty())
        assertEquals(2, client.get("/api/v1/notifications") { bearerAuth(token) }.body<NotificationListDto>().unread)
    }

    // ------------------------------------------------------------------ several Shorts

    @Test
    fun `asking for several Shorts saves every one as its own video`() = apiTest { client ->
        val token = client.signUp("series@test.dev")
        val projectId = client.project(token)
        val job = client.post("/api/v1/jobs") {
            bearerAuth(token); contentType(ContentType.Application.Json)
            setBody(CreateJobRequest(projectId, client.upload(token), AspectRatio.Landscape, brief = "make 3 shorts of 10s each"))
        }.body<JobDto>()
        assertEquals(JobStatus.Done, client.waitFor(token, job.id).status)
        val summary = client.get("/api/v1/projects/$projectId/edit") { bearerAuth(token) }.body<EditSummary>()
        assertEquals(listOf(1, 2, 3), summary.shorts.map { it.index })
        val ids = summary.shorts.map { assertNotNull(it.mediaId) }
        assertEquals(3, ids.toSet().size)
        for ((i, id) in ids.withIndex()) {
            val link = client.get("/api/v1/media/$id/download") { bearerAuth(token) }.body<DownloadDto>()
            assertTrue(link.fileName.endsWith("_short${i + 1}.mp4"), link.fileName)
        }
        // Someone else can't fetch them.
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/media/${ids[1]}/download") { bearerAuth(client.signUp("other@test.dev")) }.status)
    }

    @Test
    fun `the number and length of clips can be chosen as fields, and are checked`() = apiTest { client ->
        val token = client.signUp("fields@test.dev")
        val projectId = client.project(token)
        val mediaId = client.upload(token)
        val job = client.post("/api/v1/jobs") {
            bearerAuth(token); contentType(ContentType.Application.Json)
            setBody(CreateJobRequest(projectId, mediaId, AspectRatio.Landscape, shortsCount = 3, shortSeconds = 15))
        }.body<JobDto>()
        assertEquals(JobStatus.Done, client.waitFor(token, job.id).status)
        val sent = fake.requests.last()
        assertEquals(3, sent.shortsCount)
        assertEquals(15, sent.shortSeconds)
        assertEquals(3, client.get("/api/v1/projects/$projectId/edit") { bearerAuth(token) }.body<EditSummary>().shorts.size)

        val tooMany = client.post("/api/v1/jobs") {
            bearerAuth(token); contentType(ContentType.Application.Json)
            setBody(CreateJobRequest(projectId, mediaId, AspectRatio.Landscape, shortsCount = 50, shortSeconds = 1))
        }
        assertEquals(HttpStatusCode.BadRequest, tooMany.status)
    }

    @Test
    fun `the edit running in a project can be found, to show its progress`() = apiTest { client ->
        val token = client.signUp("active@test.dev")
        val projectId = client.project(token)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/projects/$projectId/active-job") { bearerAuth(token) }.status)
        fake.gate = kotlinx.coroutines.CompletableDeferred()
        val job = client.startEdit(token, projectId, client.upload(token)).body<JobDto>()
        val active = client.get("/api/v1/projects/$projectId/active-job") { bearerAuth(token) }
        assertEquals(HttpStatusCode.OK, active.status)
        assertEquals(job.id, active.body<JobDto>().id)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/projects/$projectId/active-job") { bearerAuth(client.signUp("other2@test.dev")) }.status)
        fake.gate!!.complete(Unit)
        client.waitFor(token, job.id)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/projects/$projectId/active-job") { bearerAuth(token) }.status)
        fake.gate = null
    }

    @Test
    fun `joined clips tell the engine where each starts, and 20 clips fit`() = apiTest { client ->
        val token = client.signUp("montage@test.dev")
        val projectId = client.project(token)
        val ids = (1..20).map { client.upload(token) }
        val job = client.startEdit(token, projectId, ids.first(), ids.drop(1)).body<JobDto>()
        assertEquals(JobStatus.Done, client.waitFor(token, job.id).status)
        val sent = fake.requests.last()
        assertEquals((0 until 20).map { it * 10.0 }, sent.clipStarts)
        // 21 clips is too many.
        val more = (1..1).map { client.upload(token) }
        val tooMany = client.startEdit(token, projectId, ids.first(), ids.drop(1) + more)
        assertEquals(HttpStatusCode.BadRequest, tooMany.status)
    }

    // ------------------------------------------------------------------ live view

    @Test
    fun `a running edit can be watched live, in the app and in a browser`() = apiTest { client ->
        val token = client.signUp("live@test.dev")
        val projectId = client.project(token)
        fake.gate = kotlinx.coroutines.CompletableDeferred()
        val job = client.startEdit(token, projectId, client.upload(token)).body<JobDto>()
        var live: com.clipforge.server.engine.LiveDto? = null
        repeat(100) {
            val r = client.get("/api/v1/jobs/${job.id}/live") { bearerAuth(token) }
            if (r.status == HttpStatusCode.OK) live = r.body<com.clipforge.server.engine.LiveDto>().takeIf { it.frameVersion > 0 }
            if (live != null) return@repeat
            delay(30)
        }
        val now = assertNotNull(live)
        assertFalse(now.finished)
        assertEquals(60.0, now.footageSeconds)
        assertEquals(1.5, now.frameAt)
        assertEquals("car", now.boxes.single().label)
        assertEquals("car", now.seen.single().label)
        assertTrue("Looking at the pictures" in now.log)
        assertEquals(listOf(2.0 to 10.0), now.kept.map { it.start to it.end })
        val frame = client.get("/api/v1/jobs/${job.id}/live/frame") { bearerAuth(token) }
        assertEquals(ContentType.Image.JPEG, frame.contentType()?.withoutParameters())
        assertTrue(frame.body<ByteArray>().size > 100)
        // Not someone else's.
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/jobs/${job.id}/live") { bearerAuth(client.signUp("peek@test.dev")) }.status)

        // The browser link works without logging in; a wrong token doesn't.
        val link = client.get("/api/v1/jobs/${job.id}/live/link") { bearerAuth(token) }.body<com.clipforge.server.routes.LiveLinkDto>()
        assertTrue(link.path.startsWith("/live/${job.id}?t="))
        val page = client.get(link.path)
        assertEquals(HttpStatusCode.OK, page.status)
        assertTrue("CLIPFORGE SERVER · LIVE EDIT" in page.bodyAsText())
        val query = link.path.substringAfter('?')
        assertEquals(1.5, client.get("/live/${job.id}/state?$query").body<com.clipforge.server.engine.LiveDto>().frameAt)
        assertEquals(HttpStatusCode.Forbidden, client.get("/live/${job.id}?t=wrong.99999999999").status)

        fake.gate!!.complete(Unit)
        client.waitFor(token, job.id)
        var end: com.clipforge.server.engine.LiveDto? = null
        repeat(50) {
            end = client.get("/api/v1/jobs/${job.id}/live") { bearerAuth(token) }.body<com.clipforge.server.engine.LiveDto>()
            if (end!!.finished) return@repeat
            delay(20)
        }
        assertTrue(end!!.finished)
        assertEquals("done", end!!.step)
        assertEquals(100, end!!.progress)
        fake.gate = null
    }

    // ------------------------------------------------------------------ push notifications

    private suspend fun HttpClient.addPhone(token: String, pushToken: String) = post("/api/v1/me/devices") {
        bearerAuth(token); contentType(ContentType.Application.Json); setBody(RegisterDeviceRequest(pushToken, "android"))
    }

    @Test
    fun `a finished edit is pushed to the user's phones, unless push is turned off`() = apiTest { client ->
        val token = client.signUp("push@test.dev")
        val phone = "phone-token-0123456789abcdef"
        assertEquals(HttpStatusCode.NoContent, client.addPhone(token, phone).status)
        assertEquals(HttpStatusCode.NoContent, client.addPhone(token, phone).status) // again: still one phone
        val (projectId, _) = client.edited(token)
        val (to, message) = pushes.single()
        assertEquals(phone, to)
        assertTrue(message.title.startsWith("Your edit is ready"), message.title)
        assertEquals(mapOf("kind" to "edit_ready", "projectId" to projectId), message.data)

        client.put("/api/v1/me/settings") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(UserSettings(pushNotifications = false)) }
        pushes.clear()
        client.edited(token)
        assertTrue(pushes.isEmpty())
    }

    @Test
    fun `phones that are gone are forgotten, and logging out stops pushes`() = apiTest { client ->
        val token = client.signUp("phones@test.dev")
        client.addPhone(token, "gone-token-0123456789abcdef")
        client.addPhone(token, "kept-token-0123456789abcdef")
        client.edited(token)
        assertEquals(setOf("gone-token-0123456789abcdef", "kept-token-0123456789abcdef"), pushes.map { it.first }.toSet())
        pushes.clear()
        client.edited(token)
        assertEquals(listOf("kept-token-0123456789abcdef"), pushes.map { it.first })

        // Logging out on that phone: the app removes its token first.
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/me/devices/kept-token-0123456789abcdef") { bearerAuth(token) }.status)
        pushes.clear()
        client.edited(token)
        assertTrue(pushes.isEmpty())
    }

    @Test
    fun `a phone moves to whoever logs in on it, and bad tokens are refused`() = apiTest { client ->
        val first = client.signUp("first@test.dev")
        val second = client.signUp("second@test.dev")
        val phone = "shared-phone-0123456789abcdef"
        client.addPhone(first, phone)
        client.addPhone(second, phone)
        client.edited(first)
        assertTrue(pushes.isEmpty(), "the first account logged out of that phone")
        client.edited(second)
        assertEquals(phone, pushes.single().first)

        assertEquals(HttpStatusCode.BadRequest, client.addPhone(first, "short").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/v1/me/devices") {
            contentType(ContentType.Application.Json); setBody(RegisterDeviceRequest(phone, "android"))
        }.status)
    }

    // ------------------------------------------------------------------ account extras

    @Test
    fun `sign-up emails a code that confirms the address`() = apiTest { client ->
        val token = client.signUp("verify@test.dev")
        assertFalse(client.get("/api/v1/me/profile") { bearerAuth(token) }.body<ProfileDto>().emailVerified)
        val code = Regex("\\b(\\d{6})\\b").find(mailer.sent.last().body)!!.groupValues[1]
        val wrong = client.post("/api/v1/me/verify-email") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(VerifyEmailRequest("000000")) }
        assertEquals(HttpStatusCode.BadRequest, wrong.status)
        val ok = client.post("/api/v1/me/verify-email") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(VerifyEmailRequest(code)) }
        assertEquals(HttpStatusCode.NoContent, ok.status)
        assertTrue(client.get("/api/v1/me/profile") { bearerAuth(token) }.body<ProfileDto>().emailVerified)
    }

    @Test
    fun `settings, profile photo and the profile`() = apiTest { client ->
        val token = client.signUp("profile@test.dev")
        val profile = client.get("/api/v1/me/profile") { bearerAuth(token) }.body<ProfileDto>()
        assertEquals(Plan.Free, profile.plan)
        assertEquals(120, profile.minutesTotal)
        assertNull(profile.avatarUrl)

        val saved = client.put("/api/v1/me/settings") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(UserSettings(captionLanguage = "HI", defaultFps = 45, onboardingDone = true))
        }.body<UserSettings>()
        assertEquals("hi", saved.captionLanguage)
        assertEquals(30, saved.defaultFps) // only 30 or 60
        assertTrue(client.get("/api/v1/me/settings") { bearerAuth(token) }.body<UserSettings>().onboardingDone)

        val photo = client.put("/api/v1/me/avatar") { bearerAuth(token); contentType(ContentType.Image.JPEG); setBody(ByteArray(500) { 1 }) }
        assertEquals(HttpStatusCode.OK, photo.status)
        val url = photo.body<ProfileDto>().avatarUrl!!
        assertEquals(500, client.get(url).body<ByteArray>().size)
        val wrongType = client.put("/api/v1/me/avatar") { bearerAuth(token); contentType(ContentType.Text.Plain); setBody("hi") }
        assertEquals(HttpStatusCode.BadRequest, wrongType.status)
        assertNull(client.delete("/api/v1/me/avatar") { bearerAuth(token) }.body<ProfileDto>().avatarUrl)
    }

    @Test
    fun `Google sign-in makes an account once, and links an existing one`() = apiTest { client ->
        assertEquals("web-client", client.get("/api/v1/auth/config").body<AuthConfigDto>().googleClientId)
        val first = client.post("/api/v1/auth/google") { contentType(ContentType.Application.Json); setBody(GoogleSignInRequest("google-ok")) }
        assertEquals(HttpStatusCode.OK, first.status)
        val user = first.body<LoginResponse>().user
        assertEquals("Gina Google", user.name)
        val again = client.post("/api/v1/auth/google") { contentType(ContentType.Application.Json); setBody(GoogleSignInRequest("google-ok")) }.body<LoginResponse>()
        assertEquals(user.id, again.user.id)
        val profile = client.get("/api/v1/me/profile") { bearerAuth(again.accessToken) }.body<ProfileDto>()
        assertTrue(profile.googleLinked && profile.emailVerified)

        val token = client.signUp("studio@test.dev")
        val linked = client.post("/api/v1/auth/google") { contentType(ContentType.Application.Json); setBody(GoogleSignInRequest("google-existing")) }.body<LoginResponse>()
        assertEquals(client.get("/api/v1/me/profile") { bearerAuth(token) }.body<ProfileDto>().user.id, linked.user.id)
        // The email was never confirmed, so the password set at sign-up (maybe by someone else) stops working.
        assertEquals(HttpStatusCode.Unauthorized, client.login("studio@test.dev", "secret-123").status)

        val bad = client.post("/api/v1/auth/google") { contentType(ContentType.Application.Json); setBody(GoogleSignInRequest("forged")) }
        assertEquals(HttpStatusCode.Unauthorized, bad.status)
    }

    @Test
    fun `a Play purchase makes the account Pro, once per purchase`() = apiTest { client ->
        val token = client.signUp("buyer@test.dev")
        val bad = client.post("/api/v1/billing/google") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(VerifyPurchaseRequest("clipforge_pro_monthly", "forged")) }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        val ok = client.post("/api/v1/billing/google") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(VerifyPurchaseRequest("clipforge_pro_monthly", "test-abc")) }
        assertEquals(HttpStatusCode.OK, ok.status)
        val pro = ok.body<ProfileDto>()
        assertEquals(Plan.Pro, pro.plan)
        assertEquals(1500, pro.minutesTotal)
        val other = client.signUp("other@test.dev")
        val reused = client.post("/api/v1/billing/google") { bearerAuth(other); contentType(ContentType.Application.Json); setBody(VerifyPurchaseRequest("clipforge_pro_monthly", "test-abc")) }
        assertEquals(HttpStatusCode.BadRequest, reused.status)
    }

    @Test
    fun `the Free plan's minutes run out, and an estimate says so first`() = apiTest { client ->
        val token = client.signUp("quota@test.dev")
        val long = client.upload(token, seconds = 100 * 60)
        val estimate = client.get("/api/v1/jobs/estimate?mediaIds=$long&captions=true") { bearerAuth(token) }.body<EstimateDto>()
        assertEquals(100, estimate.minutes)
        assertTrue(estimate.fits)
        client.waitFor(token, client.startEdit(token, client.project(token), long).body<JobDto>().id)
        val another = client.upload(token, seconds = 30 * 60)
        assertFalse(client.get("/api/v1/jobs/estimate?mediaIds=$another") { bearerAuth(token) }.body<EstimateDto>().fits)
        assertEquals(HttpStatusCode.PaymentRequired, client.startEdit(token, client.project(token), another).status)
    }

    // ------------------------------------------------------------------ the Editor

    @Test
    fun `the timeline comes back, and a hand-made edit renders it`() = apiTest { client ->
        val token = client.signUp("editor@test.dev")
        val (projectId, first) = client.edited(token)
        val tl = client.get("/api/v1/projects/$projectId/timeline") { bearerAuth(token) }.body<TimelineDto>()
        assertEquals(first.id, tl.versionId)
        assertEquals(2, tl.timeline.clips.size)
        assertEquals(60.0, tl.sourceSeconds)
        assertTrue(tl.waveform.isNotEmpty() && tl.waveform.all { it in 0f..1f })
        assertNotNull(tl.filmstripUrl)
        assertNotNull(tl.sourceUrl)
        assertNotNull(tl.editUrl)
        assertEquals("what a shot.", tl.captions.single().text)

        val mine = tl.timeline.copy(
            clips = listOf(TimelineClip(2.0, 6.0, speed = 0.5), TimelineClip(20.0, 25.0)),
            captionEdits = listOf(CaptionLine(3.0, 4.6, "what a SHOT")),
            overlays = listOf(TextOverlay("Subscribe", 1.0, 3.0, OverlayPreset.Subscribe)),
            music = MusicChoice("chill", 0.4, 2.0),
        )
        val job = client.post("/api/v1/projects/$projectId/manual") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(mine) }
        assertEquals(HttpStatusCode.Created, job.status)
        val done = client.waitFor(token, job.body<JobDto>().id)
        assertEquals(JobStatus.Done, done.status)
        val request = fake.requests.last()
        assertEquals(mine, request.manual)
        assertEquals("Best moments", request.base?.title) // started from the AI version
        val after = client.get("/api/v1/projects/$projectId/timeline") { bearerAuth(token) }.body<TimelineDto>()
        assertEquals(done.id, after.versionId)
        assertEquals(13.0, after.outputSeconds) // 4 s at half speed + 5 s
        assertEquals("what a SHOT", after.captions.single().text)

        val nonsense = mine.copy(clips = listOf(TimelineClip(50.0, 90.0)))
        assertEquals(HttpStatusCode.BadRequest, client.post("/api/v1/projects/$projectId/manual") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(nonsense) }.status)
    }

    @Test
    fun `versions list every edit, and an older one can be made current`() = apiTest { client ->
        val token = client.signUp("versions@test.dev")
        val (projectId, first) = client.edited(token)
        val tl = client.get("/api/v1/projects/$projectId/timeline") { bearerAuth(token) }.body<TimelineDto>()
        val second = client.waitFor(token, client.post("/api/v1/projects/$projectId/manual") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(tl.timeline.copy(clips = listOf(TimelineClip(0.0, 5.0))))
        }.body<JobDto>().id)
        val versions = client.get("/api/v1/projects/$projectId/versions") { bearerAuth(token) }.body<VersionListDto>().versions
        assertEquals(listOf(second.id, first.id), versions.map { it.id })
        assertEquals(listOf("Your edit", "AI edit"), versions.map { it.label })
        assertTrue(versions.first().current)

        val restored = client.post("/api/v1/projects/$projectId/versions/${first.id}/restore") { bearerAuth(token) }
        assertEquals(HttpStatusCode.OK, restored.status)
        assertEquals(first.id, client.get("/api/v1/projects/$projectId/timeline") { bearerAuth(token) }.body<TimelineDto>().versionId)
        assertEquals(first.outputMediaId, client.get("/api/v1/projects/$projectId/playback") { bearerAuth(token) }.body<com.clipforge.server.media.PlaybackDto>().mediaId)
    }

    // ------------------------------------------------------------------ create flow

    @Test
    fun `several clips are joined into one edit`() = apiTest { client ->
        val token = client.signUp("join@test.dev")
        val a = client.upload(token)
        val b = client.upload(token)
        val c = client.upload(token)
        val projectId = client.project(token)
        val done = client.waitFor(token, client.startEdit(token, projectId, a, listOf(b, c)).body<JobDto>().id)
        assertEquals(JobStatus.Done, done.status)
        assertEquals(listOf(3), fake.joined)
        assertNotNull(client.get("/api/v1/projects/$projectId/timeline") { bearerAuth(token) }.body<TimelineDto>().sourceUrl)
    }

    @Test
    fun `an edit can be cancelled while it runs`() = apiTest { client ->
        val token = client.signUp("cancel@test.dev")
        val projectId = client.project(token)
        fake.gate = CompletableDeferred()
        val job = client.startEdit(token, projectId, client.upload(token)).body<JobDto>()
        repeat(100) { if (fake.requests.isNotEmpty()) return@repeat; delay(20) }
        assertEquals(HttpStatusCode.NoContent, client.post("/api/v1/jobs/${job.id}/cancel") { bearerAuth(token) }.status)
        assertEquals(JobStatus.Cancelled, client.waitFor(token, job.id).status)
        assertEquals(HttpStatusCode.Conflict, client.post("/api/v1/jobs/${job.id}/cancel") { bearerAuth(token) }.status)
        fake.gate = null
        // The worker carries on with the next job.
        assertEquals(JobStatus.Done, client.waitFor(token, client.startEdit(token, projectId, client.upload(token)).body<JobDto>().id).status)
    }

    // ------------------------------------------------------------------ projects and publishing

    @Test
    fun `folders, publish text, duplicate and deleting several`() = apiTest { client ->
        val token = client.signUp("projects@test.dev")
        val (projectId, _) = client.edited(token)
        val changed = client.patch("/api/v1/projects/$projectId") {
            bearerAuth(token); contentType(ContentType.Application.Json)
            setBody(UpdateProjectRequest(folder = "Valorant", publishTitle = "My best clutch", publishTags = listOf("#valorant", "clutch", "clutch")))
        }.body<ProjectDto>()
        assertEquals("Valorant", changed.folder)
        assertEquals("My best clutch", changed.publishTitle)
        assertEquals(listOf("valorant", "clutch"), changed.publishTags)

        val copy = client.post("/api/v1/projects/$projectId/duplicate") { bearerAuth(token) }
        assertEquals(HttpStatusCode.Created, copy.status)
        val copyId = copy.body<ProjectDto>().id
        assertEquals("Ranked game (copy)", copy.body<ProjectDto>().title)
        assertEquals(HttpStatusCode.OK, client.get("/api/v1/projects/$copyId/timeline") { bearerAuth(token) }.status)

        val other = client.project(token, "Spare")
        val deleted = client.post("/api/v1/projects/delete") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(DeleteProjectsRequest(listOf(copyId, other, "prj_not_mine"))) }
        assertEquals(2, deleted.body<DeletedDto>().deleted)
        assertEquals(listOf(projectId), client.get("/api/v1/projects") { bearerAuth(token) }.body<ProjectListResponse>().projects.map { it.id })
    }

    @Test
    fun `a Short from the same footage, and a cover picture`() = apiTest { client ->
        val token = client.signUp("variant@test.dev")
        val (projectId, _) = client.edited(token)
        val variant = client.post("/api/v1/projects/$projectId/variants") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(VariantRequest(ProjectType.Shorts)) }
        assertEquals(HttpStatusCode.Created, variant.status)
        val v = variant.body<VariantDto>()
        assertEquals("Ranked game · Short", v.project.title)
        assertEquals(AspectRatio.Portrait, v.project.aspectRatio)
        client.waitFor(token, v.job.id)
        assertEquals(60, fake.requests.last().targetSeconds)

        val cover = client.post("/api/v1/projects/$projectId/cover") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(CoverRequest(5.0, "INSANE CLUTCH", "gaming")) }
        assertEquals(HttpStatusCode.Created, cover.status)
        val link = cover.body<DownloadDto>()
        assertEquals("Ranked game_cover.jpg", link.fileName)
        assertEquals("INSANE CLUTCH|gaming|1280x720", client.get(link.url).body<ByteArray>().decodeToString())
    }

    // ------------------------------------------------------------------ training data

    @Test
    fun `caption fixes become training data, only for listed accounts`() = apiTest { client ->
        val token = client.signUp("trainer@test.dev")
        assertTrue(client.get("/api/v1/me/profile") { bearerAuth(token) }.body<ProfileDto>().trainingEnabled)
        val (projectId, _) = client.edited(token)
        val tl = client.get("/api/v1/projects/$projectId/timeline") { bearerAuth(token) }.body<TimelineDto>()
        val line = tl.captions.single()
        // A correction in a hand-made version is kept.
        client.waitFor(token, client.post("/api/v1/projects/$projectId/manual") {
            bearerAuth(token); contentType(ContentType.Application.Json)
            setBody(tl.timeline.copy(captionEdits = listOf(line.copy(text = "kya shot hai bhai"))))
        }.body<JobDto>().id)
        var stats = client.get("/api/v1/training/captions") { bearerAuth(token) }.body<com.clipforge.server.training.TrainingStatsDto>()
        assertEquals(1, stats.corrected)

        // "These captions are correct" on another project keeps its lines too.
        val (other, _) = client.edited(token)
        val confirmed = client.post("/api/v1/projects/$other/captions/confirm") { bearerAuth(token) }
        assertEquals(HttpStatusCode.OK, confirmed.status)
        stats = confirmed.body<com.clipforge.server.training.ConfirmedDto>().stats
        assertEquals(2, stats.samples)
        assertEquals(1, stats.confirmed)

        // The export is a zip of audio clips and their text.
        val zipBytes = client.get("/api/v1/training/captions/export") { bearerAuth(token) }.body<ByteArray>()
        val entries = mutableMapOf<String, String>()
        java.util.zip.ZipInputStream(zipBytes.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entries[it.name] = zip.readBytes().decodeToString() }
        }
        assertEquals(2, entries.keys.count { it.startsWith("audio/") && it.endsWith(".wav") })
        val metadata = entries.getValue("metadata.jsonl").lines().filter { it.isNotBlank() }
        assertEquals(2, metadata.size)
        assertTrue(metadata.any { "kya shot hai bhai" in it && "corrected" in it })

        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/training/captions") { bearerAuth(token) }.status)
        assertEquals(0, client.get("/api/v1/training/captions") { bearerAuth(token) }.body<com.clipforge.server.training.TrainingStatsDto>().samples)

        // Anyone else: nothing kept, no export.
        val other2 = client.signUp("someone@test.dev")
        val (p3, _) = client.edited(other2)
        assertEquals(HttpStatusCode.BadRequest, client.post("/api/v1/projects/$p3/captions/confirm") { bearerAuth(other2) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/training/captions/export") { bearerAuth(other2) }.status)
    }
}
