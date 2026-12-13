package com.clipforge.app.data.remote

import com.clipforge.app.strings.Strings
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException

/**
 * Talks to the server's `/auth` endpoints. Its only job is HTTP: send the request, and
 * either return the parsed body or throw an [ApiException] with a user-readable message.
 */
class AuthApi(private val client: HttpClient) {

    /** `POST /api/v1/auth/login` */
    suspend fun login(email: String, password: String): LoginResponseDto = call {
        client.post("${ApiConfig.API_PREFIX}/auth/login") {
            setBody(LoginRequestDto(email = email, password = password))
        }
    }

    /** `POST /api/v1/auth/register` */
    suspend fun register(name: String, email: String, password: String): LoginResponseDto = call {
        client.post("${ApiConfig.API_PREFIX}/auth/register") {
            setBody(RegisterRequestDto(name = name, email = email, password = password))
        }
    }

    /**
     * `GET /api/v1/auth/me`: who does the saved token belong to?
     * The token is added to the request automatically (see HttpClientFactory).
     */
    suspend fun me(): UserDto = call {
        client.get("${ApiConfig.API_PREFIX}/auth/me")
    }

    /** Runs a request and turns every kind of failure into an [ApiException]. */
    private suspend inline fun <reified T> call(request: () -> HttpResponse): T {
        val response = try {
            request()
        } catch (e: CancellationException) {
            throw e // the screen was closed: never swallow cancellation
        } catch (e: Exception) {
            // Connection refused, no internet, DNS failure, timeout...
            // Printed to Logcat (search "ClipforgeApi") so you can see the real cause.
            println("ClipforgeApi: request failed: ${e::class.simpleName}: ${e.message}")
            throw ApiException.Network(Strings.Errors.SERVER_UNREACHABLE, e)
        }

        if (!response.status.isSuccess()) {
            val error = runCatching { response.body<ApiErrorDto>() }.getOrNull()
            throw ApiException.Http(response.status.value, error, messageFor(response.status.value, error))
        }

        return try {
            response.body<T>()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not JSON, or JSON with missing fields (e.g. an HTML error page from a proxy).
            throw ApiException.UnexpectedResponse(Strings.Errors.UNEXPECTED_RESPONSE, e)
        }
    }

    private fun messageFor(status: Int, error: ApiErrorDto?): String = when {
        error?.code == ApiErrorCodes.INVALID_CREDENTIALS || status == 401 -> Strings.Errors.WRONG_CREDENTIALS
        error?.code == ApiErrorCodes.EMAIL_TAKEN || status == 409 -> Strings.Errors.EMAIL_TAKEN
        error?.code == ApiErrorCodes.TOO_MANY_REQUESTS || status == 429 -> Strings.Errors.TOO_MANY_ATTEMPTS
        error?.code == ApiErrorCodes.VALIDATION_FAILED ->
            error.fieldErrors?.values?.firstOrNull() ?: error.message
        status >= 500 -> Strings.Errors.SERVER_ERROR
        else -> error?.message ?: Strings.Errors.REQUEST_FAILED
    }
}
