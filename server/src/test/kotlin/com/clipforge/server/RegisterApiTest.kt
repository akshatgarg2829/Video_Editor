package com.clipforge.server

import com.clipforge.server.auth.DemoUser
import com.clipforge.server.auth.LoginRequest
import com.clipforge.server.auth.LoginResponse
import com.clipforge.server.auth.RegisterRequest
import com.clipforge.server.config.AppConfig
import com.clipforge.server.config.JwtConfig
import com.clipforge.server.config.RateLimitConfig
import com.clipforge.server.db.TestDatabase
import com.clipforge.server.routes.ApiError
import com.clipforge.server.routes.ErrorCodes
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** API tests for `POST /api/v1/auth/register`, on the real server with an in-memory database. */
class RegisterApiTest {

    private fun apiTest(maxAttempts: Int = 100, block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) =
        testApplication {
            application {
                module(
                    AppConfig(
                        host = "localhost",
                        port = 0,
                        jwt = JwtConfig("test-secret", "test-issuer", "test-audience", accessTokenTtlSeconds = 3600),
                        loginRateLimit = RateLimitConfig(maxAttempts = maxAttempts, perSeconds = 60),
                        database = TestDatabase.config(),
                    ),
                )
            }
            block(createClient { install(ContentNegotiation) { json() } })
        }

    private suspend inline fun <reified T> HttpClient.postJson(path: String, body: T): HttpResponse = post(path) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private val ravi = RegisterRequest("Ravi Kumar", "ravi@clipforge.ai", "secret-123")

    @Test
    fun `sign-up returns 201 with a token and the new user`() = apiTest { client ->
        val response = client.postJson("/api/v1/auth/register", ravi)

        assertEquals(HttpStatusCode.Created, response.status)
        val body = response.body<LoginResponse>()
        assertEquals("Ravi Kumar", body.user.name)
        assertEquals("ravi@clipforge.ai", body.user.email)
        assertTrue(body.user.id.startsWith("usr_"))
        assertEquals(3, body.accessToken.split(".").size)
    }

    @Test
    fun `the new account can log in afterwards`() = apiTest { client ->
        client.postJson("/api/v1/auth/register", ravi)

        val login = client.postJson("/api/v1/auth/login", LoginRequest("ravi@clipforge.ai", "secret-123"))

        assertEquals(HttpStatusCode.OK, login.status)
        assertEquals("Ravi Kumar", login.body<LoginResponse>().user.name)
    }

    @Test
    fun `signing up twice with the same email returns 409 EMAIL_TAKEN`() = apiTest { client ->
        client.postJson("/api/v1/auth/register", ravi)

        val again = client.postJson("/api/v1/auth/register", ravi.copy(name = "Someone Else", email = "RAVI@clipforge.ai"))

        assertEquals(HttpStatusCode.Conflict, again.status)
        assertEquals(ErrorCodes.EMAIL_TAKEN, again.body<ApiError>().code)
    }

    @Test
    fun `the demo account's email is already taken`() = apiTest { client ->
        val response = client.postJson("/api/v1/auth/register", ravi.copy(email = DemoUser.EMAIL))

        assertEquals(HttpStatusCode.Conflict, response.status)
    }

    @Test
    fun `invalid fields return 400 with a message per field`() = apiTest { client ->
        val response = client.postJson("/api/v1/auth/register", RegisterRequest("", "not-an-email", "short"))

        assertEquals(HttpStatusCode.BadRequest, response.status)
        val error = response.body<ApiError>()
        assertEquals(ErrorCodes.VALIDATION_FAILED, error.code)
        assertEquals(setOf("name", "email", "password"), error.fieldErrors?.keys)
    }

    @Test
    fun `a missing field returns 400 INVALID_BODY`() = apiTest { client ->
        val response = client.postJson("/api/v1/auth/register", mapOf("email" to "ravi@clipforge.ai"))

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(ErrorCodes.INVALID_BODY, response.body<ApiError>().code)
    }

    @Test
    fun `too many sign-ups return 429`() = apiTest(maxAttempts = 2) { client ->
        client.postJson("/api/v1/auth/register", ravi.copy(email = "a@clipforge.ai"))
        client.postJson("/api/v1/auth/register", ravi.copy(email = "b@clipforge.ai"))

        val third = client.postJson("/api/v1/auth/register", ravi.copy(email = "c@clipforge.ai"))

        assertEquals(HttpStatusCode.TooManyRequests, third.status)
    }
}
