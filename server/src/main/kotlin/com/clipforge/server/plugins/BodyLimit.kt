package com.clipforge.server.plugins

import com.clipforge.server.routes.ApiError
import com.clipforge.server.routes.ErrorCodes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import com.clipforge.server.storage.LocalFileStorage

/** Biggest request body accepted outside uploads: the 5 MB profile picture plus room to spare. */
const val MAX_BODY_BYTES = 6L * 1024 * 1024

/**
 * Refuses oversized request bodies before a route reads them into memory.
 *
 * Routes read JSON (and the profile picture) whole, so without a limit one request with a huge body
 * could use up the server's memory. Videos don't come through here: they go to the upload link
 * (`/api/v1/storage/...`), which allows exactly the size that was signed.
 *
 * A body must say its size (Content-Length): the app always does. One sent in pieces with no size
 * ("chunked") is refused with 411, since its size can't be checked up front.
 */
val BodyLimit = createApplicationPlugin("BodyLimit") {
    onCall { call ->
        if (call.request.httpMethod !in BODY_METHODS || call.request.path().startsWith(LocalFileStorage.ROUTE_PREFIX)) return@onCall
        val length = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        val chunked = call.request.headers[HttpHeaders.TransferEncoding]?.contains("chunked", ignoreCase = true) == true
        when {
            length != null && length > MAX_BODY_BYTES ->
                call.respond(HttpStatusCode.PayloadTooLarge, ApiError(ErrorCodes.VALIDATION_FAILED, "The request is too big."))
            length == null && chunked ->
                call.respond(HttpStatusCode.LengthRequired, ApiError(ErrorCodes.VALIDATION_FAILED, "The request must say its size."))
        }
    }
}

private val BODY_METHODS = setOf(HttpMethod.Post, HttpMethod.Put, HttpMethod.Patch)

fun Application.configureBodyLimit() {
    install(BodyLimit)
}
