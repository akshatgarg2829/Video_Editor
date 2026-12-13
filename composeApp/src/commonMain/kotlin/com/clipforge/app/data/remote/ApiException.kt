package com.clipforge.app.data.remote

/**
 * Something went wrong talking to the API. The `message` of each case is safe to show
 * to the user; the ViewModel displays it as is.
 */
sealed class ApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** The server answered with an error status (4xx or 5xx). */
    class Http(
        val status: Int,
        val error: ApiErrorDto?,
        message: String,
    ) : ApiException(message)

    /** The server couldn't be reached at all: no internet, server not running, timeout. */
    class Network(message: String, cause: Throwable?) : ApiException(message, cause)

    /** The server answered, but not with the JSON we expected. */
    class UnexpectedResponse(message: String, cause: Throwable?) : ApiException(message, cause)
}
