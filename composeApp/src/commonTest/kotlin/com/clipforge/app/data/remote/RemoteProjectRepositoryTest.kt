package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.AiTool
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.EditSettings
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.model.TargetLength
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** The projects API code against fake server replies (Ktor's MockEngine). */
@OptIn(ExperimentalTime::class)
class RemoteProjectRepositoryTest {

    private val sessions = InMemorySessionStore(StoredSession("access-1", "usr_1", "Asha", "asha@clipforge.ai", "refresh-1"))
    private val requests = mutableListOf<HttpRequestData>()
    private var userId: String? = "usr_1"
    private val now = Instant.parse("2026-12-15T12:00:00Z").toEpochMilliseconds()

    private fun repository(
        reply: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): RemoteProjectRepository {
        val client = HttpClientFactory.create(
            baseUrl = "http://test.local:8080",
            engine = MockEngine { request -> requests += request; reply(request) },
            accessToken = { sessions.load()?.accessToken },
        )
        return RemoteProjectRepository(ProjectsApi(client, TokenRefresher(client, sessions)), { userId }, now = { now })
    }

    private fun MockRequestHandleScope.json(status: HttpStatusCode, body: String) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun projectJson(id: String, title: String, status: String = "ready", updatedAt: String = "2026-12-15T11:50:00Z") = """
        {"id":"$id","title":"$title","type":"gaming","status":"$status","aspectRatio":"portrait",
         "durationSeconds":624,"sourceDurationSeconds":2526,
         "createdAt":"2026-12-01T10:00:00Z","updatedAt":"$updatedAt"}
    """.trimIndent()

    private val listBody = """{"projects":[${projectJson("prj_1", "Valorant Ace")}, ${projectJson("prj_2", "Vlog", "draft", "2026-12-14T09:00:00Z")}]}"""

    private val settings = EditSettings(
        type = EditType.Shorts,
        brief = "Make it punchy",
        tools = AiTool.defaults,
        targetLength = TargetLength.OneMinute,
        aspectRatio = AspectRatio.Portrait,
    )

    @Test
    fun listComesFromTheServerWithTheLogin() = runTest {
        val repo = repository { json(HttpStatusCode.OK, listBody) }

        val projects = repo.observeProjects().first()

        assertEquals(listOf("Valorant Ace", "Vlog"), projects.map { it.title })
        val first = projects.first()
        assertEquals(EditType.Gaming, first.type)
        assertEquals(ProjectStatus.Ready, first.status)
        assertEquals(AspectRatio.Portrait, first.aspectRatio)
        assertEquals("10 min ago", first.updatedLabel)
        assertEquals("Yesterday", projects[1].updatedLabel)
        val request = requests.single()
        assertEquals("http://test.local:8080/api/v1/projects", request.url.toString())
        assertEquals("Bearer access-1", request.headers[HttpHeaders.Authorization])
    }

    @Test
    fun unknownValuesFromANewerServerDontCrash() = runTest {
        val body = """{"projects":[${projectJson("prj_1", "Cooking").replace("gaming", "cooking").replace("\"ready\"", "\"archived\"")}]}"""
        val repo = repository { json(HttpStatusCode.OK, body) }

        val project = repo.observeProjects().first().single()

        assertEquals(EditType.YouTube, project.type)
        assertEquals(ProjectStatus.Draft, project.status)
    }

    @Test
    fun noConnectionShowsAnEmptyListInsteadOfLoadingForever() = runTest {
        val repo = repository { throw IOException("Connection refused") }

        assertTrue(repo.observeProjects().first().isEmpty())
    }

    @Test
    fun anotherUsersListIsNeverShown() = runTest {
        var reply = listBody
        val repo = repository { json(HttpStatusCode.OK, reply) }
        repo.observeProjects().first()

        userId = "usr_2"
        reply = """{"projects":[]}"""

        assertTrue(repo.observeProjects().first().isEmpty())
    }

    @Test
    fun createSendsTheSettingsAndAddsTheProjectToTheList() = runTest {
        // Like a real server: once created, the project is in the list too (a refresh may run at any time).
        val newProject = projectJson("prj_new", "Gameplay raw", "editing", "2026-12-15T12:00:00Z")
        var isCreated = false
        val repo = repository { request ->
            if (request.method == HttpMethod.Post) {
                isCreated = true
                json(HttpStatusCode.Created, newProject)
            } else if (isCreated) {
                json(HttpStatusCode.OK, """{"projects":[$newProject, ${projectJson("prj_1", "Valorant Ace")}]}""")
            } else {
                json(HttpStatusCode.OK, listBody)
            }
        }
        repo.observeProjects().first()

        val created = repo.createProject("Gameplay raw", settings, sourceDurationSeconds = 2526)

        assertEquals("prj_new", created.id)
        assertEquals("Just now", created.updatedLabel)
        assertEquals("prj_new", repo.observeProjects().first().first().id)
        val sent = Json.decodeFromString<CreateProjectRequestDto>(requests.first { it.method == HttpMethod.Post }.body.toByteArray().decodeToString())
        assertEquals(CreateProjectRequestDto("Gameplay raw", "shorts", 2526, 60, "portrait", "editing"), sent)
    }

    @Test
    fun createFailureIsThrownWithAReadableMessage() = runTest {
        val repo = repository { throw IOException("Connection refused") }

        val error = assertFailsWith<ApiException.Network> { repo.createProject("Gameplay raw", settings, 2526) }
        assertTrue(error.message!!.isNotBlank())
    }

    @Test
    fun progressStaysOnThePhoneAndOnlyRealChangesAreSent() = runTest {
        // Like a real server: after the PATCH, the list shows the new status too.
        var patched = false
        val repo = repository { request ->
            when {
                request.method == HttpMethod.Patch -> {
                    patched = true
                    json(HttpStatusCode.OK, projectJson("prj_1", "Valorant Ace", "editing", "2026-12-15T12:00:00Z"))
                }
                patched -> json(HttpStatusCode.OK, """{"projects":[${projectJson("prj_1", "Valorant Ace", "editing", "2026-12-15T12:00:00Z")}]}""")
                else -> json(HttpStatusCode.OK, listBody)
            }
        }
        val project = repo.observeProjects().first().first()

        repo.updateProject(project.copy(progressPercent = 40)) // progress only: nothing sent
        repo.updateProject(project.copy(progressPercent = 41, status = ProjectStatus.Editing))

        val patches = requests.filter { it.method == HttpMethod.Patch }
        assertEquals(1, patches.size)
        assertEquals("http://test.local:8080/api/v1/projects/prj_1", patches.single().url.toString())
        val body = Json.parseToJsonElement(patches.single().body.toByteArray().decodeToString()).jsonObject
        assertEquals(setOf("status"), body.keys) // unchanged fields are left out
        val shown = repo.observeProjects().first().first()
        assertEquals(41, shown.progressPercent)
        assertEquals(ProjectStatus.Editing, shown.status)
    }

    @Test
    fun aProjectNotInTheListIsFetchedOnItsOwn() = runTest {
        val repo = repository { request ->
            if (request.url.encodedPath.endsWith("/prj_9")) json(HttpStatusCode.OK, projectJson("prj_9", "Old one"))
            else json(HttpStatusCode.NotFound, """{"code":"PROJECT_NOT_FOUND","message":"This project doesn't exist."}""")
        }

        assertEquals("Old one", repo.getProject("prj_9")?.title)
        assertNull(repo.getProject("prj_missing"))
    }

    @Test
    fun anExpiredLoginIsRenewedBeforeLoadingProjects() = runTest {
        val repo = repository { request ->
            when {
                request.url.encodedPath.endsWith("/auth/refresh") -> json(
                    HttpStatusCode.OK,
                    """{"accessToken":"access-2","tokenType":"Bearer","expiresIn":3600,"refreshToken":"refresh-2",
                       "user":{"id":"usr_1","name":"Asha","email":"asha@clipforge.ai"}}""",
                )
                request.headers[HttpHeaders.Authorization] == "Bearer access-2" -> json(HttpStatusCode.OK, listBody)
                else -> json(HttpStatusCode.Unauthorized, """{"code":"UNAUTHORIZED","message":"expired"}""")
            }
        }

        assertEquals(2, repo.observeProjects().first().size)
        assertEquals("access-2", sessions.load()?.accessToken)
    }
}
