package com.clipforge.server.routes

import com.clipforge.server.auth.AuthService
import com.clipforge.server.auth.LoginRequest
import com.clipforge.server.auth.LoginResult
import com.clipforge.server.auth.RefreshRequest
import com.clipforge.server.auth.RefreshResult
import com.clipforge.server.auth.RegisterRequest
import com.clipforge.server.auth.RegisterResult
import com.clipforge.server.plugins.LoginRateLimit
import com.clipforge.server.plugins.RefreshRateLimit
import com.clipforge.server.plugins.RegisterRateLimit
import io.ktor.http.HttpStatusCode
import com.clipforge.server.plugins.JWT_AUTH
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * HTTP layer for authentication. A route only translates:
 * JSON request -> service call -> HTTP status + JSON response.
 * The actual rules live in [AuthService].
 */
fun Route.authRoutes(authService: AuthService, afterSignUp: suspend (userId: String) -> Unit = {}) {
    route("/auth") {
        rateLimit(LoginRateLimit) {
            // POST /api/v1/auth/login
            post("/login") {
                val request = call.receive<LoginRequest>()

                when (val result = authService.login(request)) {
                    is LoginResult.Success ->
                        call.respond(HttpStatusCode.OK, result.response)

                    is LoginResult.InvalidInput ->
                        call.respondValidationError(result.fieldErrors)

                    LoginResult.InvalidCredentials ->
                        call.respond(
                            HttpStatusCode.Unauthorized,
                            ApiError(ErrorCodes.INVALID_CREDENTIALS, "Incorrect email or password."),
                        )

                    LoginResult.TooManyAttempts ->
                        call.respond(
                            HttpStatusCode.TooManyRequests,
                            ApiError(ErrorCodes.TOO_MANY_REQUESTS, "Too many wrong passwords. Wait 15 minutes, or reset your password."),
                        )
                }
            }
        }

        rateLimit(RefreshRateLimit) {
            // POST /api/v1/auth/refresh  →  new tokens for an old refresh token, no password needed
            post("/refresh") {
                val request = call.receive<RefreshRequest>()

                when (val result = authService.refresh(request)) {
                    is RefreshResult.Success -> call.respond(HttpStatusCode.OK, result.response)
                    RefreshResult.Invalid -> call.respond(
                        HttpStatusCode.Unauthorized,
                        ApiError(ErrorCodes.INVALID_REFRESH_TOKEN, "Your session has expired. Please log in again."),
                    )
                }
            }

            // POST /api/v1/auth/logout  →  this refresh token (and its whole login) stops working
            post("/logout") {
                authService.logout(call.receive<RefreshRequest>())
                // 204 No Content: done, nothing to send back. Also for unknown tokens,
                // so logout can't be used to test which tokens exist.
                call.respond(HttpStatusCode.NoContent)
            }
        }

        // Everything inside authenticate { } needs a valid token (see plugins/Security.kt).
        authenticate(JWT_AUTH) {
            // GET /api/v1/auth/me  →  who does this token belong to?
            get("/me") {
                val userId = call.principal<JWTPrincipal>()!!.subject!!

                when (val user = authService.currentUser(userId)) {
                    null -> call.respond(
                        // Valid token, but the account was deleted since it was issued.
                        HttpStatusCode.Unauthorized,
                        ApiError(ErrorCodes.UNAUTHORIZED, "This account no longer exists. Please log in again."),
                    )
                    else -> call.respond(HttpStatusCode.OK, user)
                }
            }
        }

        rateLimit(RegisterRateLimit) {
            // POST /api/v1/auth/register
            post("/register") {
                val request = call.receive<RegisterRequest>()

                when (val result = authService.register(request)) {
                    // 201 Created: the standard answer when something new was made.
                    is RegisterResult.Success -> {
                        call.respond(HttpStatusCode.Created, result.response)
                        afterSignUp(result.response.user.id)
                    }

                    is RegisterResult.InvalidInput ->
                        call.respondValidationError(result.fieldErrors)

                    // 409 Conflict: the request clashes with data that already exists.
                    RegisterResult.EmailTaken ->
                        call.respond(
                            HttpStatusCode.Conflict,
                            ApiError(ErrorCodes.EMAIL_TAKEN, "An account with this email already exists."),
                        )
                }
            }
        }
    }
}

/** 400 Bad Request with one message per invalid field. */
private suspend fun RoutingCall.respondValidationError(fieldErrors: Map<String, String>) =
    respond(
        HttpStatusCode.BadRequest,
        ApiError(
            code = ErrorCodes.VALIDATION_FAILED,
            message = "Please check the highlighted fields.",
            fieldErrors = fieldErrors,
        ),
    )
