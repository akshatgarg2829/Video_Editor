package com.clipforge.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody

/**
 * Talks to the server's `/auth` endpoints. Its only job is HTTP: send the request, and
 * either return the parsed body or throw an [ApiException] with a user-readable message
 * (see ApiCall.kt).
 */
class AuthApi(
    private val client: HttpClient,
    private val refresher: TokenRefresher,
) {

    /** `POST /api/v1/auth/login` */
    suspend fun login(email: String, password: String): LoginResponseDto = apiCall {
        client.post("${ApiConfig.API_PREFIX}/auth/login") {
            setBody(LoginRequestDto(email = email, password = password))
        }
    }

    /** `POST /api/v1/auth/register` */
    /** `POST /auth/google`: sign in with an ID token from Google's sign-in sheet. */
    suspend fun google(idToken: String): LoginResponseDto = apiCall {
        client.post("${ApiConfig.API_PREFIX}/auth/google") { setBody(GoogleSignInRequestDto(idToken)) }
    }

    suspend fun register(name: String, email: String, password: String): LoginResponseDto = apiCall {
        client.post("${ApiConfig.API_PREFIX}/auth/register") {
            setBody(RegisterRequestDto(name = name, email = email, password = password))
        }
    }

    /**
     * `GET /api/v1/auth/me`: who does the saved token belong to?
     * The token is added to the request automatically (see HttpClientFactory), and renewed
     * automatically if it has expired (see [authorizedCall]).
     */
    suspend fun me(): UserDto = authorizedCall(refresher) {
        client.get("${ApiConfig.API_PREFIX}/auth/me")
    }

    /** `POST /api/v1/auth/logout`: tells the server this refresh token must stop working. */
    suspend fun logout(refreshToken: String) {
        apiCall<Unit> {
            client.post("${ApiConfig.API_PREFIX}/auth/logout") {
                setBody(RefreshRequestDto(refreshToken))
            }
        }
    }
}
