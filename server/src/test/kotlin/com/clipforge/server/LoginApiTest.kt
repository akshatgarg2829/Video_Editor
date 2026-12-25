package com.clipforge.server

import com.clipforge.server.auth.DemoUser.EMAIL as DEMO_EMAIL
import com.clipforge.server.auth.DemoUser.PASSWORD as DEMO_PASSWORD
import com.clipforge.server.auth.LoginRequest
import com.clipforge.server.auth.LoginResponse
import com.clipforge.server.config.AppConfig
import com.clipforge.server.config.JwtConfig
import com.clipforge.server.config.RateLimitConfig
import com.clipforge.server.db.TestDatabase
import com.clipforge.server.routes.ApiError
import com.clipforge.server.routes.ErrorCodes
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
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

/**
 * API tests: start the real server in memory (no network port) and send it real HTTP
 * requests. These check the whole path: JSON -> route -> service -> database -> JSON + status code.
 */
class LoginApiTest {

    private fun testConfig(maxAttempts: Int = 100) = AppConfig(
        host = "localhost",
        port = 0,
        jwt = JwtConfig("test-secret", "test-issuer", "test-audience", accessTokenTtlSeconds = 3600),
        loginRateLimit = RateLimitConfig(maxAttempts = maxAttempts, perSeconds = 60),
        database = TestDatabase.config(),
    )

    private fun apiTest(maxAttempts: Int = 100, block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) =
        testApplication {
            application { module(testConfig(maxAttempts)) }
            val client = createClient { install(ContentNegotiation) { json() } }
            block(client)
        }

    private suspend inline fun <reified T> HttpClient.login(body: T): HttpResponse = post("/api/v1/auth/login") {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    @Test
    fun `health check answers ok`() = apiTest { client ->
        val response = client.get("/health")

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `login with the demo account returns 200 and a token`() = apiTest { client ->
        val response = client.login(LoginRequest(DEMO_EMAIL, DEMO_PASSWORD))

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.body<LoginResponse>()
        assertEquals("Bearer", body.tokenType)
        assertEquals(3600, body.expiresIn)
        assertEquals(DEMO_EMAIL, body.user.email)
        assertEquals(3, body.accessToken.split(".").size, "a JWT has three dot-separated parts")
    }

    @Test
    fun `wrong password returns 401 with INVALID_CREDENTIALS`() = apiTest { client ->
        val response = client.login(LoginRequest(DEMO_EMAIL, "not-the-password"))

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals(ErrorCodes.INVALID_CREDENTIALS, response.body<ApiError>().code)
    }

    @Test
    fun `invalid fields return 400 with a message per field`() = apiTest { client ->
        val response = client.login(LoginRequest("not-an-email", ""))

        assertEquals(HttpStatusCode.BadRequest, response.status)
        val error = response.body<ApiError>()
        assertEquals(ErrorCodes.VALIDATION_FAILED, error.code)
        assertEquals(setOf("email", "password"), error.fieldErrors?.keys)
    }

    @Test
    fun `broken JSON returns 400 with INVALID_BODY`() = apiTest { client ->
        val response = client.login("{ this is not json")

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(ErrorCodes.INVALID_BODY, response.body<ApiError>().code)
    }

    @Test
    fun `missing field returns 400 with INVALID_BODY`() = apiTest { client ->
        val response = client.login(mapOf("email" to DEMO_EMAIL))

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(ErrorCodes.INVALID_BODY, response.body<ApiError>().code)
    }

    @Test
    fun `too many attempts return 429`() = apiTest(maxAttempts = 2) { client ->
        repeat(2) { client.login(LoginRequest(DEMO_EMAIL, "wrong")) }

        val response = client.login(LoginRequest(DEMO_EMAIL, DEMO_PASSWORD))

        assertEquals(HttpStatusCode.TooManyRequests, response.status)
        assertEquals(ErrorCodes.TOO_MANY_REQUESTS, response.body<ApiError>().code)
        assertTrue("wait a minute" in response.body<ApiError>().message)
    }

    @Test
    fun `the rate limiter's 429 says to wait a minute, a locked login says why`() = apiTest(maxAttempts = 100) { client ->
        client.post("/api/v1/auth/register") { contentType(ContentType.Application.Json); setBody(com.clipforge.server.auth.RegisterRequest("Lock", "lock@test.dev", "secret-123")) }
        repeat(10) { client.login(LoginRequest("lock@test.dev", "wrong")) }
        val locked = client.login(LoginRequest("lock@test.dev", "secret-123"))
        assertEquals(HttpStatusCode.TooManyRequests, locked.status)
        assertTrue("15 minutes" in locked.body<ApiError>().message, locked.body<ApiError>().message)
    }

    @Test
    fun `unknown address returns 404 in the standard error shape`() = apiTest { client ->
        val response = client.get("/api/v1/nothing-here")

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertTrue(response.body<ApiError>().message.isNotBlank())
    }
}
