package com.clipforge.server.auth

/**
 * Everything that can come out of a login attempt.
 *
 * The service returns one of these instead of throwing, so the route has to handle
 * every case and the compiler tells you if one is forgotten (`when` must be exhaustive).
 */
sealed interface LoginResult {
    data class Success(val response: LoginResponse) : LoginResult

    /** The request itself is wrong (e.g. empty email). Maps to HTTP 400. */
    data class InvalidInput(val fieldErrors: Map<String, String>) : LoginResult

    /** Wrong email or password. We never say which one. Maps to HTTP 401. */
    data object InvalidCredentials : LoginResult
}
