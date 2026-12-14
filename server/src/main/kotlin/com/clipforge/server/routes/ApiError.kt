package com.clipforge.server.routes

import kotlinx.serialization.Serializable

/**
 * The one error shape every endpoint uses:
 * `{ "code": "INVALID_CREDENTIALS", "message": "...", "fieldErrors": { ... } }`
 *
 * `code` is for the app's code to check; `message` can be shown to the user.
 */
@Serializable
data class ApiError(
    val code: String,
    val message: String,
    val fieldErrors: Map<String, String>? = null,
)

object ErrorCodes {
    const val VALIDATION_FAILED = "VALIDATION_FAILED"
    const val INVALID_CREDENTIALS = "INVALID_CREDENTIALS"
    const val EMAIL_TAKEN = "EMAIL_TAKEN"
    const val UNAUTHORIZED = "UNAUTHORIZED"
    const val INVALID_REFRESH_TOKEN = "INVALID_REFRESH_TOKEN"
    const val INVALID_BODY = "INVALID_BODY"
    const val TOO_MANY_REQUESTS = "TOO_MANY_REQUESTS"
    const val NOT_FOUND = "NOT_FOUND"
    const val PROJECT_NOT_FOUND = "PROJECT_NOT_FOUND"
    const val INTERNAL = "INTERNAL_ERROR"
}
