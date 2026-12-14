package com.clipforge.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Swaps the saved refresh token for new tokens (`POST /api/v1/auth/refresh`).
 *
 * The access token lasts 1 hour; the refresh token lasts 30 days and works only once
 * (the server hands out a new one each time). This class makes sure that, even when several
 * requests get a 401 at the same moment, only **one** refresh is sent: the server would treat
 * a second use of the same refresh token as theft and end the login.
 */
class TokenRefresher(
    private val client: HttpClient,
    private val sessions: SessionStore,
) {
    enum class Outcome {
        /** New tokens are saved; the failed request can be sent again. */
        Refreshed,

        /** The login is over (no refresh token, or the server refused it). The user must log in again. */
        SessionEnded,
    }

    private val mutex = Mutex()

    fun currentAccessToken(): String? = sessions.load()?.accessToken

    /**
     * @param failedAccessToken the token the failed request was sent with. If the saved token is
     *   already different, another request refreshed while this one waited: no need to refresh again.
     * @throws ApiException on network or server trouble. The login is kept, so it can be retried later.
     */
    suspend fun refresh(failedAccessToken: String?): Outcome = mutex.withLock {
        val saved = sessions.load() ?: return Outcome.SessionEnded
        if (saved.accessToken != failedAccessToken) return Outcome.Refreshed
        val refreshToken = saved.refreshToken ?: return Outcome.SessionEnded

        val response = try {
            apiCall<LoginResponseDto> {
                client.post("${ApiConfig.API_PREFIX}/auth/refresh") {
                    setBody(RefreshRequestDto(refreshToken))
                }
            }
        } catch (e: ApiException.Http) {
            if (e.status == 401) {
                sessions.clear()
                return Outcome.SessionEnded
            }
            throw e
        }

        sessions.save(response.toStoredSession(previous = saved))
        Outcome.Refreshed
    }
}

/** Turns a login, sign-up or refresh answer into what the app saves on the device. */
fun LoginResponseDto.toStoredSession(previous: StoredSession? = null) = StoredSession(
    accessToken = accessToken,
    // An older server may not send a refresh token; then keep whatever we had.
    refreshToken = refreshToken ?: previous?.refreshToken,
    userId = user.id,
    name = user.name,
    email = user.email,
)
