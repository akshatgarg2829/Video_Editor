package com.clipforge.server

import com.clipforge.server.auth.DemoUser
import com.clipforge.server.auth.JwtTokenService
import com.clipforge.server.auth.LoginRequest
import com.clipforge.server.auth.LoginResponse
import com.clipforge.server.auth.RegisterRequest
import com.clipforge.server.auth.User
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
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

/** API tests for `GET /api/v1/auth/me`: only a valid token gets an answer. */
class MeApiTest {

    private val jwt = JwtConfig("test-secret", "test-issuer", "test-audience", accessTokenTtlSeconds = 3600)

    private fun apiTest(block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) = testApplication {
        application {
            module(
                AppConfig(
                    host = "localhost",
                    port = 0,
                    jwt = jwt,
                    loginRateLimit = RateLimitConfig(maxAttempts = 100, perSeconds = 60),
                    database = TestDatabase.config(),
                ),
            )
        }
        block(createClient { install(ContentNegotiation) { json() } })
    }

    private suspend fun HttpClient.loginAsDemo(): String = post("/api/v1/auth/login") {
        contentType(ContentType.Application.Json)
        setBody(LoginRequest(DemoUser.EMAIL, DemoUser.PASSWORD))
    }.body<LoginResponse>().accessToken

    @Test
    fun `a valid token returns the user it belongs to`() = apiTest { client ->
        val token = client.loginAsDemo()

        val response = client.get("/api/v1/auth/me") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(UserDto(DemoUser.ID, DemoUser.NAME, DemoUser.EMAIL), response.body<UserDto>())
    }

    @Test
    fun `the token from sign-up works too`() = apiTest { client ->
        val token = client.post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest("Ravi Kumar", "ravi@clipforge.ai", "secret-123"))
        }.body<LoginResponse>().accessToken

        val me = client.get("/api/v1/auth/me") { bearerAuth(token) }.body<UserDto>()

        assertEquals("Ravi Kumar", me.name)
    }

    @Test
    fun `no token returns 401`() = apiTest { client ->
        val response = client.get("/api/v1/auth/me")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals(ErrorCodes.UNAUTHORIZED, response.body<ApiError>().code)
    }

    @Test
    fun `a made-up token returns 401`() = apiTest { client ->
        val response = client.get("/api/v1/auth/me") { bearerAuth("not.a.token") }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `a token signed with another secret returns 401`() = apiTest { client ->
        val forged = JwtTokenService(jwt.copy(secret = "someone-elses-secret"), Clock.systemUTC())
            .createAccessToken(User(DemoUser.ID, DemoUser.NAME, DemoUser.EMAIL, "hash")).value

        val response = client.get("/api/v1/auth/me") { bearerAuth(forged) }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `an expired token returns 401`() = apiTest { client ->
        val twoHoursAgo = Clock.fixed(Instant.now().minusSeconds(7200), ZoneOffset.UTC)
        val expired = JwtTokenService(jwt, twoHoursAgo) // valid for 1 hour → expired an hour ago
            .createAccessToken(User(DemoUser.ID, DemoUser.NAME, DemoUser.EMAIL, "hash")).value

        val response = client.get("/api/v1/auth/me") { bearerAuth(expired) }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `a valid token for an account that doesn't exist returns 401`() = apiTest { client ->
        val token = JwtTokenService(jwt, Clock.systemUTC())
            .createAccessToken(User("usr_gone", "Gone", "gone@clipforge.ai", "hash")).value

        val response = client.get("/api/v1/auth/me") { bearerAuth(token) }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }
}
