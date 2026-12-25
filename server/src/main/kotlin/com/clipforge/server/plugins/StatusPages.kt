package com.clipforge.server.plugins

import com.clipforge.server.routes.ApiError
import com.clipforge.server.routes.ErrorCodes
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.util.cio.ChannelIOException
import io.ktor.utils.io.ClosedByteChannelException
import java.io.IOException
import java.nio.channels.ClosedChannelException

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
            if (cause.isClientGone()) {
                // The phone closed the connection while we were still sending, e.g. the video
                // player jumped to another moment or the user left the screen. Normal, not an
                // error, and there's no one left to send an answer to.
                call.application.environment.log.info(
                    "Client closed the connection during {} {}", call.request.httpMethod.value, call.request.path(),
                )
                return@exception
            }
            call.application.environment.log.error("Unhandled error", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiError(ErrorCodes.INTERNAL, "Something went wrong. Please try again."),
            )
        }
        // The rate limiter answers 429 with no body; this gives it a message. Routes that answer 429
        // with their own message (a locked password login, too many edits) mark the call, so their
        // more precise message is kept.
        status(HttpStatusCode.TooManyRequests) { call, status ->
            if (call.attributes.contains(OwnTooManyMessage)) return@status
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

/**
 * True when [this] (or anything that caused it) means the other side hung up mid-answer:
 * Ktor's "Cannot write to channel", or the operating system's "Broken pipe" / "Connection reset"
 * (on Windows: "An established connection was aborted by the software in your host machine").
 */
internal fun Throwable.isClientGone(): Boolean =
    generateSequence(this) { it.cause }.take(10).any { e ->
        e is ChannelIOException ||
            e is ClosedByteChannelException ||
            e is ClosedChannelException ||
            (e is IOException && e.message.orEmpty().let { m ->
                listOf("broken pipe", "connection reset", "connection was aborted", "connection abort")
                    .any { it in m.lowercase() }
            })
    }

private val OwnTooManyMessage = io.ktor.util.AttributeKey<Unit>("OwnTooManyMessage")

/** Answers 429 with [error], keeping it (the generic "too many attempts" text isn't put in its place). */
suspend fun io.ktor.server.application.ApplicationCall.respondTooMany(error: ApiError) {
    attributes.put(OwnTooManyMessage, Unit)
    respond(HttpStatusCode.TooManyRequests, error)
}
