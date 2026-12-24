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

    /** Too many wrong passwords for this email lately ([LoginGuard]). Maps to HTTP 429. */
    data object TooManyAttempts : LoginResult
}

/** Everything that can come out of `POST /auth/refresh`. */
sealed interface RefreshResult {
    /** A fresh access token and a new refresh token. Maps to HTTP 200. */
    data class Success(val response: LoginResponse) : RefreshResult

    /** The refresh token is unknown, expired, already used or logged out. Maps to HTTP 401. */
    data object Invalid : RefreshResult
}

/** Everything that can come out of a sign-up attempt. */
sealed interface RegisterResult {
    /** Account created; the user is logged in straight away. Maps to HTTP 201. */
    data class Success(val response: LoginResponse) : RegisterResult

    /** Missing or invalid fields. Maps to HTTP 400. */
    data class InvalidInput(val fieldErrors: Map<String, String>) : RegisterResult

    /** Someone already signed up with this email. Maps to HTTP 409. */
    data object EmailTaken : RegisterResult
}
