package com.clipforge.app.data.remote

import com.clipforge.app.strings.Strings
import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException

/**
 * Runs one request and turns every kind of failure into an [ApiException], so the rest of
 * the app only ever has to catch that one type. Every API class (AuthApi now, ProjectsApi
 * later) sends its requests through here.
 */
internal suspend inline fun <reified T> apiCall(request: () -> HttpResponse): T {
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
        throw ApiException.Http(response.status.value, error, apiErrorMessage(response.status.value, error))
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

/**
 * Like [apiCall], for endpoints that need the user to be logged in.
 *
 * If the server says 401 (the 1-hour access token has expired), it asks [refresher] for new
 * tokens and sends the request **once** more. The user never notices. Only when the refresh
 * token itself is no longer valid does the 401 reach the caller, with "session expired".
 */
internal suspend inline fun <reified T> authorizedCall(
    refresher: TokenRefresher,
    request: () -> HttpResponse,
): T {
    val tokenUsed = refresher.currentAccessToken()
    try {
        return apiCall(request)
    } catch (e: ApiException.Http) {
        if (e.status != 401) throw e
        when (refresher.refresh(failedAccessToken = tokenUsed)) {
            TokenRefresher.Outcome.Refreshed -> return apiCall(request) // retry with the new token
            TokenRefresher.Outcome.SessionEnded ->
                throw ApiException.Http(401, e.error, Strings.Errors.SESSION_EXPIRED)
        }
    }
}

/** The message to show the user for an error answer. */
internal fun apiErrorMessage(status: Int, error: ApiErrorDto?): String = when {
    error?.code == ApiErrorCodes.INVALID_CREDENTIALS -> Strings.Errors.WRONG_CREDENTIALS
    error?.code == ApiErrorCodes.WRONG_PASSWORD -> Strings.Errors.WRONG_PASSWORD
    error?.code == ApiErrorCodes.INVALID_REFRESH_TOKEN || error?.code == ApiErrorCodes.UNAUTHORIZED ->
        Strings.Errors.SESSION_EXPIRED
    status == 401 -> Strings.Errors.WRONG_CREDENTIALS
    error?.code == ApiErrorCodes.PROJECT_NOT_FOUND -> Strings.Errors.PROJECT_GONE
    error?.code == ApiErrorCodes.MEDIA_NOT_FOUND -> Strings.Errors.MEDIA_GONE
    error?.code == ApiErrorCodes.JOB_NOT_FOUND -> Strings.Errors.JOB_LOST
    error?.code == ApiErrorCodes.MEDIA_NOT_READY -> Strings.Errors.UPLOAD_INCOMPLETE
    error?.code == ApiErrorCodes.UPLOAD_INCOMPLETE -> Strings.Errors.UPLOAD_INCOMPLETE
    error?.code == ApiErrorCodes.INVALID_UPLOAD_LINK -> Strings.Errors.UPLOAD_LINK_EXPIRED
    error?.code == ApiErrorCodes.FILE_TOO_LARGE || status == 413 -> Strings.Errors.FILE_TOO_LARGE
    error?.code == ApiErrorCodes.EMAIL_TAKEN || status == 409 -> Strings.Errors.EMAIL_TAKEN
    // The server says why (a locked login, too many edits at once); the general text is the fallback.
    error?.code == ApiErrorCodes.TOO_MANY_REQUESTS || status == 429 -> error?.message?.takeIf { it.isNotBlank() } ?: Strings.Errors.TOO_MANY_ATTEMPTS
    error?.code == ApiErrorCodes.VALIDATION_FAILED ->
        error.fieldErrors?.values?.firstOrNull() ?: error.message
    status >= 500 -> Strings.Errors.SERVER_ERROR
    else -> error?.message ?: Strings.Errors.REQUEST_FAILED
}
