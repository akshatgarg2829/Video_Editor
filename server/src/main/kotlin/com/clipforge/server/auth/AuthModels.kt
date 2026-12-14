package com.clipforge.server.auth

import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------
// Internal model: how the server stores a user. Never sent to the app as-is,
// because it contains the password hash.
// ---------------------------------------------------------------------------

data class User(
    val id: String,
    val name: String,
    val email: String,
    val passwordHash: String,
)

// ---------------------------------------------------------------------------
// DTOs ("data transfer objects"): the exact JSON shapes that go over the wire.
// @Serializable lets kotlinx.serialization turn them into JSON and back.
// ---------------------------------------------------------------------------

/** Body of `POST /api/v1/auth/login`. */
@Serializable
data class LoginRequest(
    val email: String,
    val password: String,
)

/** Body of `POST /api/v1/auth/register`. */
@Serializable
data class RegisterRequest(
    val name: String,
    val email: String,
    val password: String,
)

/** Body of `POST /api/v1/auth/refresh` and `POST /api/v1/auth/logout`. */
@Serializable
data class RefreshRequest(
    val refreshToken: String,
)

/**
 * Body of a successful login (HTTP 200), sign-up (HTTP 201) or refresh (HTTP 200).
 *
 * - `accessToken` (a JWT) goes with every request and expires after `expiresIn` seconds (1 hour).
 * - `refreshToken` is used only on `/auth/refresh` to get a new pair, and lasts
 *   `refreshExpiresIn` seconds (30 days). Each refresh token works once.
 */
@Serializable
data class LoginResponse(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val expiresIn: Long,
    val refreshToken: String,
    val refreshExpiresIn: Long,
    val user: UserDto,
)

/** The public view of a user: safe to send to the app. */
@Serializable
data class UserDto(
    val id: String,
    val name: String,
    val email: String,
)

fun User.toDto() = UserDto(id = id, name = name, email = email)
