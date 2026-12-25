package com.clipforge.app.data.remote

import com.clipforge.app.data.fake.InMemoryProjectRepository
import com.clipforge.app.domain.model.MontageOrder
import com.clipforge.app.domain.model.MontageType
import com.clipforge.app.domain.model.AiTool
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.EditSettings
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.model.TargetLength
import com.clipforge.app.strings.Strings
import com.clipforge.app.testutil.project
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
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Following a server-side AI edit, against fake server replies. */
class RemoteEditJobRepositoryTest {

    private val sessions = InMemorySessionStore(StoredSession("access-1", "usr_1", "Asha", "asha@clipforge.ai", "refresh-1"))
    private val requests = mutableListOf<HttpRequestData>()
    private val projects = InMemoryProjectRepository(listOf(project("prj_1", status = ProjectStatus.Editing)), latencyMs = 0)
    private val settings = EditSettings(EditType.Shorts, "Make it punchy", AspectRatio.Portrait, TargetLength.OneMinute, setOf(AiTool.RemoveSilences, AiTool.Captions))

    private fun TestScope.repository(reply: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): RemoteEditJobRepository {
        val client = HttpClientFactory.create(
            baseUrl = "http://test.local:8080",
            engine = MockEngine { request -> requests += request; reply(request) },
            accessToken = { sessions.load()?.accessToken },
        )
        return RemoteEditJobRepository(JobsApi(client, TokenRefresher(client, sessions)), projects, backgroundScope, pollMillis = 1_000)
    }

    private fun MockRequestHandleScope.json(status: HttpStatusCode, body: String) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun jobJson(status: String, progress: Int, extra: String = "") =
        """{"id":"job_1","projectId":"prj_1","mediaId":"med_1","status":"$status","stage":"rendering","progress":$progress$extra,"createdAt":"x","updatedAt":"x"}"""

    /** Answers POST with a queued job, then each GET with the next of [answers]. */
    private fun server(vararg answers: String): suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData {
        var next = 0
        return { request ->
            if (request.method == HttpMethod.Post) json(HttpStatusCode.Created, jobJson("queued", 0))
            else json(HttpStatusCode.OK, answers[minOf(next++, answers.lastIndex)])
        }
    }

    @Test
    fun startSendsTheSettingsAndFollowsTheJobToTheEnd() = runTest {
        val repo = repository(server(jobJson("running", 10), jobJson("running", 60), jobJson("done", 100, ""","outputDurationSeconds":42""")))

        val id = repo.startJob(projects.getProject("prj_1")!!, "med_1", settings)
        val updates = repo.observeJob(id).toList()

        assertEquals("job_1", id)
        assertEquals(listOf(0f, 0.1f, 0.6f, 1f), updates.map { it.progress })
        assertTrue(updates.last().isComplete)
        val sent = Json.decodeFromString<CreateJobRequestDto>(requests.first().body.toByteArray().decodeToString())
        // The edit type and every tool's switch go to the server (here only silences and captions are on).
        assertEquals(
            CreateJobRequestDto(
                "prj_1", "med_1", "portrait", 60, removeSilences = true, captions = true, brief = "Make it punchy",
                type = "shorts", removeFillers = false, hypeFx = false, music = false, colorGrade = false, cleanAudio = false,
            ),
            sent,
        )
        assertEquals("Bearer access-1", requests.last().headers[HttpHeaders.Authorization])

        val project = projects.getProject("prj_1")!!
        assertEquals(ProjectStatus.Ready, project.status)
        assertEquals(42, project.durationSeconds)
    }

    @Test
    fun aMontageSendsItsTypeAndOrder() = runTest {
        val repo = repository(server(jobJson("done", 100)))
        repo.startJob(projects.getProject("prj_1")!!, "med_1", settings.copy(montage = MontageType.Kills, montageOrder = MontageOrder.Story, shortsCount = 5))
        val sent = Json.decodeFromString<CreateJobRequestDto>(requests.first().body.toByteArray().decodeToString())
        assertEquals("kills", sent.montageStyle)
        assertEquals("story", sent.montageOrder)
        assertEquals(null, sent.shortsCount, "a montage is one video")
    }

    @Test
    fun aFailedJobEndsWithTheServersReason() = runTest {
        val repo = repository(server(jobJson("running", 20), jobJson("failed", 20, ""","error":"This file has no video in it."""")))

        val updates = repo.observeJob(repo.startJob(projects.getProject("prj_1")!!, "med_1", settings)).toList()

        assertEquals("This file has no video in it.", updates.last().error)
        assertEquals(ProjectStatus.Draft, projects.getProject("prj_1")!!.status)
    }

    @Test
    fun aMomentWithoutConnectionDoesntStopFollowing() = runTest {
        var calls = 0
        val repo = repository { request ->
            when {
                request.method == HttpMethod.Post -> json(HttpStatusCode.Created, jobJson("queued", 0))
                calls++ == 0 -> throw kotlinx.io.IOException("offline")
                else -> json(HttpStatusCode.OK, jobJson("done", 100))
            }
        }
        val updates = repo.observeJob(repo.startJob(projects.getProject("prj_1")!!, "med_1", settings)).toList()
        assertTrue(updates.last().isComplete)
    }

    @Test
    fun anUnknownJobFailsClearly() = runTest {
        val repo = repository { json(HttpStatusCode.NotFound, "{}") }
        val error = runCatching { repo.observeJob("job_missing").toList() }.exceptionOrNull()
        assertEquals(Strings.Errors.JOB_LOST, error?.message)
    }
}
