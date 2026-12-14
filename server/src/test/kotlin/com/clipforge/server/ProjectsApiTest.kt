package com.clipforge.server

import com.clipforge.server.auth.DemoUser
import com.clipforge.server.auth.LoginRequest
import com.clipforge.server.auth.LoginResponse
import com.clipforge.server.auth.RegisterRequest
import com.clipforge.server.config.AppConfig
import com.clipforge.server.config.JwtConfig
import com.clipforge.server.config.RateLimitConfig
import com.clipforge.server.db.TestDatabase
import com.clipforge.server.projects.CreateProjectRequest
import com.clipforge.server.projects.ProjectDto
import com.clipforge.server.projects.ProjectListResponse
import com.clipforge.server.projects.ProjectStatus
import com.clipforge.server.projects.ProjectType
import com.clipforge.server.projects.UpdateProjectRequest
import com.clipforge.server.routes.ApiError
import com.clipforge.server.routes.ErrorCodes
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** API tests for `/api/v1/projects`: real server, real HTTP, in-memory database. */
class ProjectsApiTest {

    private fun apiTest(block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) = testApplication {
        application {
            module(
                AppConfig(
                    host = "localhost",
                    port = 0,
                    jwt = JwtConfig("test-secret", "test-issuer", "test-audience", accessTokenTtlSeconds = 3600),
                    loginRateLimit = RateLimitConfig(maxAttempts = 100, perSeconds = 60),
                    database = TestDatabase.config(),
                ),
            )
        }
        block(createClient { install(ContentNegotiation) { json() } })
    }

    private suspend fun HttpClient.signUp(email: String): String = post("/api/v1/auth/register") {
        contentType(ContentType.Application.Json)
        setBody(RegisterRequest("Test User", email, "secret-123"))
    }.body<LoginResponse>().accessToken

    private suspend fun HttpClient.createProject(token: String, title: String = "Gameplay raw 0412") =
        post("/api/v1/projects") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(CreateProjectRequest(title, ProjectType.Gaming, sourceDurationSeconds = 2526, durationSeconds = 624))
        }

    @Test
    fun `projects need a login`() = apiTest { client ->
        val response = client.get("/api/v1/projects")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `a new account starts with no projects`() = apiTest { client ->
        val token = client.signUp("new@clipforge.ai")

        val list = client.get("/api/v1/projects") { bearerAuth(token) }.body<ProjectListResponse>()

        assertTrue(list.projects.isEmpty())
    }

    @Test
    fun `the demo account has sample projects`() = apiTest { client ->
        val token = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(DemoUser.EMAIL, DemoUser.PASSWORD))
        }.body<LoginResponse>().accessToken

        val list = client.get("/api/v1/projects") { bearerAuth(token) }.body<ProjectListResponse>()

        assertEquals(6, list.projects.size)
    }

    @Test
    fun `create, read, change and delete a project`() = apiTest { client ->
        val token = client.signUp("asha@clipforge.ai")

        // Create: 201 with the new project, including its id.
        val created = client.createProject(token)
        assertEquals(HttpStatusCode.Created, created.status)
        val project = created.body<ProjectDto>()
        assertTrue(project.id.startsWith("prj_"))
        assertEquals(624, project.durationSeconds)

        // Read it back, alone and in the list.
        assertEquals(project, client.get("/api/v1/projects/${project.id}") { bearerAuth(token) }.body<ProjectDto>())
        assertEquals(listOf(project), client.get("/api/v1/projects") { bearerAuth(token) }.body<ProjectListResponse>().projects)

        // Change one field.
        val patched = client.patch("/api/v1/projects/${project.id}") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(UpdateProjectRequest(status = ProjectStatus.Ready))
        }
        assertEquals(HttpStatusCode.OK, patched.status)
        assertEquals(ProjectStatus.Ready, patched.body<ProjectDto>().status)
        assertEquals(project.title, patched.body<ProjectDto>().title)

        // Delete: 204, then it's gone.
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/projects/${project.id}") { bearerAuth(token) }.status)
        val gone = client.get("/api/v1/projects/${project.id}") { bearerAuth(token) }
        assertEquals(HttpStatusCode.NotFound, gone.status)
        assertEquals(ErrorCodes.PROJECT_NOT_FOUND, gone.body<ApiError>().code)
    }

    @Test
    fun `another user's project looks like it doesn't exist`() = apiTest { client ->
        val asha = client.signUp("asha@clipforge.ai")
        val ravi = client.signUp("ravi@clipforge.ai")
        val ashas = client.createProject(asha).body<ProjectDto>()

        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/projects/${ashas.id}") { bearerAuth(ravi) }.status)
        assertEquals(HttpStatusCode.NotFound, client.delete("/api/v1/projects/${ashas.id}") { bearerAuth(ravi) }.status)
        assertTrue(client.get("/api/v1/projects") { bearerAuth(ravi) }.body<ProjectListResponse>().projects.isEmpty())
    }

    @Test
    fun `invalid fields get 400 with a message per field`() = apiTest { client ->
        val token = client.signUp("asha@clipforge.ai")

        val response = client.createProject(token, title = "")

        assertEquals(HttpStatusCode.BadRequest, response.status)
        val error = response.body<ApiError>()
        assertEquals(ErrorCodes.VALIDATION_FAILED, error.code)
        assertEquals("Title is required.", error.fieldErrors?.get("title"))
    }

    @Test
    fun `an unknown type is refused`() = apiTest { client ->
        val token = client.signUp("asha@clipforge.ai")

        val response = client.post("/api/v1/projects") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"title":"Cooking","type":"cooking","sourceDurationSeconds":60}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(ErrorCodes.INVALID_BODY, response.body<ApiError>().code)
    }

    @Test
    fun `the JSON uses lowercase words for types and statuses`() = apiTest { client ->
        val token = client.signUp("asha@clipforge.ai")

        val json = client.createProject(token).body<String>()

        assertTrue(""""type":"gaming"""" in json, json)
        assertTrue(""""status":"draft"""" in json, json)
        assertTrue(""""aspectRatio":"landscape"""" in json, json)
    }

    @Test
    fun `an unknown address gets the standard 404 error`() = apiTest { client ->
        val response = client.get("/api/v1/nothing-here")

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(ErrorCodes.NOT_FOUND, response.body<ApiError>().code)
    }
}
