package com.clipforge.server.routes

import com.clipforge.server.auth.AuthService
import com.clipforge.server.auth.LoginRequest
import com.clipforge.server.auth.LoginResult
import com.clipforge.server.plugins.LoginRateLimit
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * HTTP layer for authentication. A route only translates:
 * JSON request -> service call -> HTTP status + JSON response.
 * The actual rules live in [AuthService].
 */
fun Route.authRoutes(authService: AuthService) {
    route("/auth") {
        rateLimit(LoginRateLimit) {
            // POST /api/v1/auth/login
            post("/login") {
                val request = call.receive<LoginRequest>()

                when (val result = authService.login(request)) {
                    is LoginResult.Success ->
                        call.respond(HttpStatusCode.OK, result.response)

                    is LoginResult.InvalidInput ->
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ApiError(
                                code = ErrorCodes.VALIDATION_FAILED,
                                message = "Please check the highlighted fields.",
                                fieldErrors = result.fieldErrors,
                            ),
                        )

                    LoginResult.InvalidCredentials ->
                        call.respond(
                            HttpStatusCode.Unauthorized,
                            ApiError(ErrorCodes.INVALID_CREDENTIALS, "Incorrect email or password."),
                        )
                }
            }
        }
    }
}
