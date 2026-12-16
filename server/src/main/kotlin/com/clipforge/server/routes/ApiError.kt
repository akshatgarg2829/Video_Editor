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
    const val MEDIA_NOT_FOUND = "MEDIA_NOT_FOUND"
    const val UPLOAD_INCOMPLETE = "UPLOAD_INCOMPLETE"
    const val INVALID_UPLOAD_LINK = "INVALID_UPLOAD_LINK"
    const val FILE_TOO_LARGE = "FILE_TOO_LARGE"
    const val JOB_NOT_FOUND = "JOB_NOT_FOUND"
    const val MEDIA_NOT_READY = "MEDIA_NOT_READY"
    const val NO_VIDEO = "NO_VIDEO"
    const val NO_CAPTIONS = "NO_CAPTIONS"
    const val NO_EDIT = "NO_EDIT"
    const val WRONG_PASSWORD = "WRONG_PASSWORD"
    const val QUOTA_EXCEEDED = "QUOTA_EXCEEDED"
    const val PLAN_REQUIRED = "PLAN_REQUIRED"
    const val NOT_CONFIGURED = "NOT_CONFIGURED"
    const val INVALID_PURCHASE = "INVALID_PURCHASE"
    const val INTERNAL = "INTERNAL_ERROR"
}
