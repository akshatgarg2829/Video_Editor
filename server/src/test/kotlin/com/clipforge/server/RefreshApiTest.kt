package com.clipforge.server

import com.clipforge.server.auth.DemoUser
import com.clipforge.server.auth.LoginRequest
import com.clipforge.server.auth.LoginResponse
import com.clipforge.server.auth.RefreshRequest
import com.clipforge.server.auth.UserDto
import com.clipforge.server.config.AppConfig
import com.clipforge.server.config.JwtConfig
import com.clipforge.server.config.RateLimitConfig
import com.clipforge.server.db.TestDatabase
import com.clipforge.server.routes.ApiError
import com.clipforge.server.routes.ErrorCodes
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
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
import kotlin.test.assertNotEquals

/** API tests for `POST /api/v1/auth/refresh` and `POST /api/v1/auth/logout`. */
class RefreshApiTest {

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

    private suspend fun HttpClient.login(): LoginResponse = post("/api/v1/auth/login") {
        contentType(ContentType.Application.Json)
        setBody(LoginRequest(DemoUser.EMAIL, DemoUser.PASSWORD))
    }.body()

    private suspend fun HttpClient.refresh(token: String): HttpResponse = post("/api/v1/auth/refresh") {
        contentType(ContentType.Application.Json)
        setBody(RefreshRequest(token))
    }

    @Test
    fun `login returns a refresh token that lasts 30 days`() = apiTest { client ->
        val login = client.login()

        assertEquals(30L * 24 * 3600, login.refreshExpiresIn)
        assertEquals(3600, login.expiresIn)
    }

    @Test
    fun `a refresh token gets a working access token`() = apiTest { client ->
        val login = client.login()

        val response = client.refresh(login.refreshToken)

        assertEquals(HttpStatusCode.OK, response.status)
        val refreshed = response.body<LoginResponse>()
        assertNotEquals(login.refreshToken, refreshed.refreshToken)
        val me = client.get("/api/v1/auth/me") { bearerAuth(refreshed.accessToken) }
        assertEquals(HttpStatusCode.OK, me.status)
        assertEquals(UserDto(DemoUser.ID, DemoUser.NAME, DemoUser.EMAIL), me.body<UserDto>())
    }

    @Test
    fun `a used refresh token is refused and ends the login`() = apiTest { client ->
        val login = client.login()
        val second = client.refresh(login.refreshToken).body<LoginResponse>()

        val replay = client.refresh(login.refreshToken)

        assertEquals(HttpStatusCode.Unauthorized, replay.status)
        assertEquals(ErrorCodes.INVALID_REFRESH_TOKEN, replay.body<ApiError>().code)
        assertEquals(HttpStatusCode.Unauthorized, client.refresh(second.refreshToken).status)
    }

    @Test
    fun `a made-up refresh token is refused`() = apiTest { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.refresh("made-up").status)
    }

    @Test
    fun `a missing body is a bad request`() = apiTest { client ->
        val response = client.post("/api/v1/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("{}")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun `logout makes the refresh token stop working`() = apiTest { client ->
        val login = client.login()

        val logout = client.post("/api/v1/auth/logout") {
            contentType(ContentType.Application.Json)
            setBody(RefreshRequest(login.refreshToken))
        }

        assertEquals(HttpStatusCode.NoContent, logout.status)
        assertEquals(HttpStatusCode.Unauthorized, client.refresh(login.refreshToken).status)
    }

    @Test
    fun `two logins are separate, so logging out one keeps the other`() = apiTest { client ->
        val phone = client.login()
        val tablet = client.login()

        client.post("/api/v1/auth/logout") {
            contentType(ContentType.Application.Json)
            setBody(RefreshRequest(phone.refreshToken))
        }

        assertEquals(HttpStatusCode.OK, client.refresh(tablet.refreshToken).status)
    }
}
