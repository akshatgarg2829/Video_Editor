package com.clipforge.server.plugins

import com.clipforge.server.routes.ApiError
import com.clipforge.server.routes.ErrorCodes
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond

/**
 * Turns errors into the same JSON shape everywhere, so the app only has to parse one
 * error format. Unexpected crashes become a plain 500 without internal details.
 */
fun Application.configureStatusPages() {
    install(StatusPages) {
        exception<BadRequestException> { call, _ ->
            // Thrown by call.receive() when the body is not valid JSON for the request type.
            call.respond(
                HttpStatusCode.BadRequest,
                ApiError(ErrorCodes.INVALID_BODY, "The request body is missing or is not valid JSON."),
            )
        }
        exception<Throwable> { call, cause ->
            call.application.environment.log.error("Unhandled error", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiError(ErrorCodes.INTERNAL, "Something went wrong. Please try again."),
            )
        }
        status(HttpStatusCode.TooManyRequests) { call, status ->
            call.respond(
                status,
                ApiError(ErrorCodes.TOO_MANY_REQUESTS, "Too many attempts. Please wait a minute and try again."),
            )
        }
        // Unknown addresses get their 404 from the catch-all route in routes/Routing.kt, not from
        // here: a status() handler would also replace the 404s our own routes send on purpose
        // (like "this project doesn't exist").
    }
}
