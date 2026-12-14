package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.User
import kotlinx.serialization.Serializable

// JSON shapes of the Clipforge API. They mirror the server's DTOs
// (server/src/main/kotlin/com/clipforge/server/auth/AuthModels.kt), field for field.

@Serializable
data class LoginRequestDto(
    val email: String,
    val password: String,
)

@Serializable
data class RegisterRequestDto(
    val name: String,
    val email: String,
    val password: String,
)

/** Body of `POST /auth/refresh` and `POST /auth/logout`. */
@Serializable
data class RefreshRequestDto(
    val refreshToken: String,
)

/**
 * Reply to login (200), sign-up (201) and refresh (200).
 * `accessToken` lasts `expiresIn` seconds (1 hour); `refreshToken` lasts `refreshExpiresIn` (30 days).
 */
@Serializable
data class LoginResponseDto(
    val accessToken: String,
    val tokenType: String,
    val expiresIn: Long,
    val refreshToken: String? = null,
    val refreshExpiresIn: Long? = null,
    val user: UserDto,
)

@Serializable
data class UserDto(
    val id: String,
    val name: String,
    val email: String,
)

/** The server's single error shape, e.g. `{"code":"INVALID_CREDENTIALS","message":"..."}`. */
@Serializable
data class ApiErrorDto(
    val code: String,
    val message: String,
    val fieldErrors: Map<String, String>? = null,
)

/** Error codes the server can send (see server/.../routes/ApiError.kt). */
object ApiErrorCodes {
    const val VALIDATION_FAILED = "VALIDATION_FAILED"
    const val INVALID_CREDENTIALS = "INVALID_CREDENTIALS"
    const val EMAIL_TAKEN = "EMAIL_TAKEN"
    const val TOO_MANY_REQUESTS = "TOO_MANY_REQUESTS"
    const val UNAUTHORIZED = "UNAUTHORIZED"
    const val INVALID_REFRESH_TOKEN = "INVALID_REFRESH_TOKEN"
}

/** Converts the API's user into the app's own domain model. */
fun UserDto.toDomain() = User(id = id, name = name, email = email)
