package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.AuthProvider
import com.clipforge.app.domain.model.SessionCheck
import com.clipforge.app.domain.model.User
import com.clipforge.app.strings.Strings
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tests the real networking code against fake server replies (Ktor's MockEngine),
 * so no server has to run. Each test decides what the "server" answers.
 */
class RemoteAuthRepositoryTest {

    private val sessions = InMemorySessionStore()
    private val requests = mutableListOf<HttpRequestData>()

    private fun repository(
        scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
        reply: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): RemoteAuthRepository {
        val engine = MockEngine { request ->
            requests += request
            reply(request)
        }
        val client = HttpClientFactory.create(
            baseUrl = "http://test.local:8080",
            engine = engine,
            accessToken = { sessions.load()?.accessToken },
        )
        val refresher = TokenRefresher(client, sessions)
        return RemoteAuthRepository(AuthApi(client, refresher), sessions, scope)
    }

    private fun MockRequestHandleScope.json(status: HttpStatusCode, body: String) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private val successBody = """
        {
          "accessToken": "header.payload.signature",
          "tokenType": "Bearer",
          "expiresIn": 3600,
          "refreshToken": "refresh-1",
          "refreshExpiresIn": 2592000,
          "user": { "id": "usr_1", "name": "Asha Rao", "email": "asha@clipforge.ai" },
          "someFieldAddedLater": true
        }
    """.trimIndent()

    @Test
    fun successfulLoginStoresTokenAndSignsIn() = runTest {
        val repo = repository { json(HttpStatusCode.OK, successBody) }

        val result = repo.login("asha@clipforge.ai", "Clipforge@123")

        val expected = User("usr_1", "Asha Rao", "asha@clipforge.ai")
        assertEquals(expected, result.getOrNull())
        assertEquals(expected, repo.currentUser.value)
        assertEquals("header.payload.signature", sessions.load()?.accessToken)
        assertEquals("refresh-1", sessions.load()?.refreshToken)
    }

    @Test
    fun sendsEmailAndPasswordAsJsonToTheLoginEndpoint() = runTest {
        val repo = repository { json(HttpStatusCode.OK, successBody) }

        repo.login("asha@clipforge.ai", "Clipforge@123")

        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("http://test.local:8080/api/v1/auth/login", request.url.toString())
        val sent = Json.decodeFromString<LoginRequestDto>(request.body.toByteArray().decodeToString())
        assertEquals(LoginRequestDto("asha@clipforge.ai", "Clipforge@123"), sent)
    }

    @Test
    fun wrongPasswordShowsWrongCredentialsMessage() = runTest {
        val repo = repository {
            json(HttpStatusCode.Unauthorized, """{"code":"INVALID_CREDENTIALS","message":"Incorrect email or password."}""")
        }

        val result = repo.login("asha@clipforge.ai", "nope-nope")

        val error = assertIs<ApiException.Http>(result.exceptionOrNull())
        assertEquals(401, error.status)
        assertEquals(Strings.Errors.WRONG_CREDENTIALS, error.message)
        assertNull(repo.currentUser.value)
        assertNull(sessions.load())
    }

    @Test
    fun serverValidationErrorShowsTheFieldMessage() = runTest {
        val repo = repository {
            json(
                HttpStatusCode.BadRequest,
                """{"code":"VALIDATION_FAILED","message":"Please check the highlighted fields.","fieldErrors":{"email":"Enter a valid email address."}}""",
            )
        }

        val result = repo.login("bad", "password1")

        assertEquals("Enter a valid email address.", result.exceptionOrNull()?.message)
    }

    @Test
    fun tooManyAttemptsShowsTheServersReason() = runTest {
        val reason = "Too many wrong passwords. Wait 15 minutes, or reset your password."
        val repo = repository {
            json(HttpStatusCode.TooManyRequests, """{"code":"TOO_MANY_REQUESTS","message":"$reason"}""")
        }

        val result = repo.login("asha@clipforge.ai", "password1")

        assertEquals(reason, result.exceptionOrNull()?.message)
    }

    @Test
    fun tooManyAttemptsWithoutAReasonShowsWaitMessage() = runTest {
        val repo = repository { respond("", HttpStatusCode.TooManyRequests) }

        val result = repo.login("asha@clipforge.ai", "password1")

        assertEquals(Strings.Errors.TOO_MANY_ATTEMPTS, result.exceptionOrNull()?.message)
    }

    @Test
    fun serverCrashShowsGenericServerError() = runTest {
        val repo = repository { respond("oops", HttpStatusCode.InternalServerError) }

        val result = repo.login("asha@clipforge.ai", "password1")

        assertEquals(Strings.Errors.SERVER_ERROR, result.exceptionOrNull()?.message)
    }

    @Test
    fun serverNotRunningShowsUnreachableMessage() = runTest {
        val repo = repository { throw IOException("Connection refused") }

        val result = repo.login("asha@clipforge.ai", "password1")

        val error = assertIs<ApiException.Network>(result.exceptionOrNull())
        assertEquals(Strings.Errors.SERVER_UNREACHABLE, error.message)
    }

    @Test
    fun unexpectedReplyShowsUnexpectedResponseMessage() = runTest {
        val repo = repository { json(HttpStatusCode.OK, """{"hello":"world"}""") }

        val result = repo.login("asha@clipforge.ai", "password1")

        assertIs<ApiException.UnexpectedResponse>(result.exceptionOrNull())
        assertNull(repo.currentUser.value)
    }

    @Test
    fun logoutForgetsTokenAndUser() = runTest {
        val repo = repository { json(HttpStatusCode.OK, successBody) }
        repo.login("asha@clipforge.ai", "Clipforge@123")

        repo.logout()

        assertNull(repo.currentUser.value)
        assertNull(sessions.load())
    }

    @Test
    fun socialSignInSaysItIsNotAvailableYet() = runTest {
        val repo = repository { error("no request expected") }

        val result = repo.loginWith(AuthProvider.Google)

        assertTrue(result.isFailure)
        assertEquals(Strings.Errors.providerNotAvailable(AuthProvider.Google.label), result.exceptionOrNull()?.message)
        assertTrue(requests.isEmpty())
    }

    // ---------------------------------------------------------------- Sign-up

    @Test
    fun signUpSendsNameEmailAndPasswordAndSignsIn() = runTest {
        val repo = repository { json(HttpStatusCode.Created, successBody) }

        val result = repo.register("Asha Rao", "asha@clipforge.ai", "Clipforge@123")

        assertEquals(User("usr_1", "Asha Rao", "asha@clipforge.ai"), result.getOrNull())
        assertEquals("header.payload.signature", sessions.load()?.accessToken)
        val request = requests.single()
        assertEquals("http://test.local:8080/api/v1/auth/register", request.url.toString())
        val sent = Json.decodeFromString<RegisterRequestDto>(request.body.toByteArray().decodeToString())
        assertEquals(RegisterRequestDto("Asha Rao", "asha@clipforge.ai", "Clipforge@123"), sent)
    }

    @Test
    fun signUpWithAUsedEmailShowsEmailTakenMessage() = runTest {
        val repo = repository {
            json(HttpStatusCode.Conflict, """{"code":"EMAIL_TAKEN","message":"An account with this email already exists."}""")
        }

        val result = repo.register("Asha Rao", "asha@clipforge.ai", "Clipforge@123")

        assertEquals(Strings.Errors.EMAIL_TAKEN, result.exceptionOrNull()?.message)
        assertNull(repo.currentUser.value)
        assertNull(sessions.load())
    }

    // ------------------------------------------------- Saved login and /auth/me

    private val saved = StoredSession("saved.token.value", "usr_1", "Asha Rao", "asha@clipforge.ai")
    private val meBody = """{"id":"usr_1","name":"Asha R.","email":"asha@clipforge.ai"}"""

    @Test
    fun loginIsSavedAndRestoredWhenTheAppStartsAgain() = runTest {
        repository { json(HttpStatusCode.OK, successBody) }.login("asha@clipforge.ai", "Clipforge@123")

        // A new repository is what the app creates on its next launch.
        val nextLaunch = repository { error("no request expected") }

        assertEquals(User("usr_1", "Asha Rao", "asha@clipforge.ai"), nextLaunch.currentUser.value)
    }

    @Test
    fun noSavedLoginMeansSignedOut() = runTest {
        val repo = repository { error("no request expected") }

        assertNull(repo.currentUser.value)
        assertEquals(SessionCheck.SignedOut, repo.checkSession())
        assertTrue(requests.isEmpty())
    }

    @Test
    fun sessionCheckSendsTheSavedTokenToAuthMe() = runTest {
        sessions.save(saved)
        val repo = repository { json(HttpStatusCode.OK, meBody) }

        repo.checkSession()

        val request = requests.single()
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("http://test.local:8080/api/v1/auth/me", request.url.toString())
        assertEquals("Bearer saved.token.value", request.headers[HttpHeaders.Authorization])
    }

    @Test
    fun validSessionStaysAndRefreshesTheUser() = runTest {
        sessions.save(saved)
        val repo = repository { json(HttpStatusCode.OK, meBody) }

        assertEquals(SessionCheck.Active, repo.checkSession())
        assertEquals("Asha R.", repo.currentUser.value?.name)
        assertEquals("Asha R.", sessions.load()?.name)
        assertEquals("saved.token.value", sessions.load()?.accessToken)
    }

    @Test
    fun expiredSessionLogsOut() = runTest {
        sessions.save(saved)
        val repo = repository { json(HttpStatusCode.Unauthorized, """{"code":"UNAUTHORIZED","message":"expired"}""") }

        assertEquals(SessionCheck.Expired, repo.checkSession())
        assertNull(repo.currentUser.value)
        assertNull(sessions.load())
    }

    @Test
    fun noConnectionKeepsTheSavedLogin() = runTest {
        sessions.save(saved)
        val repo = repository { throw IOException("Connection refused") }

        assertEquals(SessionCheck.Offline, repo.checkSession())
        assertEquals("Asha Rao", repo.currentUser.value?.name)
        assertEquals(saved, sessions.load())
    }

    @Test
    fun serverErrorDoesNotLogTheUserOut() = runTest {
        sessions.save(saved)
        val repo = repository { respond("oops", HttpStatusCode.InternalServerError) }

        assertEquals(SessionCheck.Offline, repo.checkSession())
        assertEquals(saved, sessions.load())
    }

    @Test
    fun requestsBeforeLoginCarryNoToken() = runTest {
        val repo = repository { json(HttpStatusCode.OK, successBody) }

        repo.login("asha@clipforge.ai", "Clipforge@123")

        assertNull(requests.single().headers[HttpHeaders.Authorization])
    }

    // ------------------------------------------------------- Refresh tokens

    private val savedWithRefresh = saved.copy(refreshToken = "refresh-old")

    private fun refreshedBody(access: String, refresh: String) = """
        {"accessToken":"$access","tokenType":"Bearer","expiresIn":3600,
         "refreshToken":"$refresh","refreshExpiresIn":2592000,
         "user":{"id":"usr_1","name":"Asha Rao","email":"asha@clipforge.ai"}}
    """.trimIndent()

    private val expiredBody = """{"code":"UNAUTHORIZED","message":"expired"}"""

    @Test
    fun expiredAccessTokenIsRenewedAndTheRequestRetried() = runTest {
        sessions.save(savedWithRefresh)
        val repo = repository { request ->
            when {
                request.url.encodedPath.endsWith("/auth/refresh") ->
                    json(HttpStatusCode.OK, refreshedBody("new.access.token", "refresh-new"))
                request.headers[HttpHeaders.Authorization] == "Bearer new.access.token" ->
                    json(HttpStatusCode.OK, meBody)
                else -> json(HttpStatusCode.Unauthorized, expiredBody)
            }
        }

        assertEquals(SessionCheck.Active, repo.checkSession())

        assertEquals(listOf("/api/v1/auth/me", "/api/v1/auth/refresh", "/api/v1/auth/me"), requests.map { it.url.encodedPath })
        val sent = Json.decodeFromString<RefreshRequestDto>(requests[1].body.toByteArray().decodeToString())
        assertEquals(RefreshRequestDto("refresh-old"), sent)
        assertEquals("new.access.token", sessions.load()?.accessToken)
        assertEquals("refresh-new", sessions.load()?.refreshToken)
        assertEquals("Asha R.", repo.currentUser.value?.name)
    }

    @Test
    fun refusedRefreshTokenEndsTheSession() = runTest {
        sessions.save(savedWithRefresh)
        val repo = repository { request ->
            if (request.url.encodedPath.endsWith("/auth/refresh")) {
                json(HttpStatusCode.Unauthorized, """{"code":"INVALID_REFRESH_TOKEN","message":"expired"}""")
            } else {
                json(HttpStatusCode.Unauthorized, expiredBody)
            }
        }

        assertEquals(SessionCheck.Expired, repo.checkSession())
        assertNull(repo.currentUser.value)
        assertNull(sessions.load())
        assertEquals(2, requests.size) // me, refresh, and no endless retrying
    }

    @Test
    fun noConnectionDuringRefreshKeepsTheLogin() = runTest {
        sessions.save(savedWithRefresh)
        val repo = repository { request ->
            if (request.url.encodedPath.endsWith("/auth/refresh")) throw IOException("Connection reset")
            json(HttpStatusCode.Unauthorized, expiredBody)
        }

        assertEquals(SessionCheck.Offline, repo.checkSession())
        assertEquals(savedWithRefresh, sessions.load())
    }

    @Test
    fun oldLoginWithoutRefreshTokenEndsWhenTheAccessTokenExpires() = runTest {
        sessions.save(saved) // saved before refresh tokens existed
        val repo = repository { json(HttpStatusCode.Unauthorized, expiredBody) }

        assertEquals(SessionCheck.Expired, repo.checkSession())
        assertEquals(listOf("/api/v1/auth/me"), requests.map { it.url.encodedPath })
    }

    @Test
    fun manyRequestsFailingTogetherRefreshOnlyOnce() = runTest {
        sessions.save(savedWithRefresh)
        val client = HttpClientFactory.create(
            baseUrl = "http://test.local:8080",
            engine = MockEngine { request -> requests += request; json(HttpStatusCode.OK, refreshedBody("new.access.token", "refresh-new")) },
            accessToken = { sessions.load()?.accessToken },
        )
        val refresher = TokenRefresher(client, sessions)

        // Three requests all failed with the same old token; they ask to refresh one after another.
        val outcomes = List(3) { refresher.refresh(failedAccessToken = "saved.token.value") }

        assertEquals(List(3) { TokenRefresher.Outcome.Refreshed }, outcomes)
        assertEquals(1, requests.size) // the refresh token is used only once
    }

    @Test
    fun logoutAlsoCancelsTheRefreshTokenOnTheServer() = runTest {
        val logoutSent = CompletableDeferred<String>()
        val repo = repository { request ->
            if (request.url.encodedPath.endsWith("/auth/logout")) {
                logoutSent.complete(request.body.toByteArray().decodeToString())
                respond("", HttpStatusCode.NoContent)
            } else {
                json(HttpStatusCode.OK, successBody)
            }
        }
        repo.login("asha@clipforge.ai", "Clipforge@123")

        repo.logout()

        assertNull(sessions.load()) // forgotten on the phone straight away
        val body = withTimeout(5_000) { logoutSent.await() }
        assertEquals(RefreshRequestDto("refresh-1"), Json.decodeFromString<RefreshRequestDto>(body))
    }

    @Test
    fun logoutWorksEvenWhenTheServerIsDown() = runTest {
        sessions.save(savedWithRefresh)
        val repo = repository { throw IOException("Connection refused") }

        repo.logout()

        assertNull(repo.currentUser.value)
        assertNull(sessions.load())
    }
}
