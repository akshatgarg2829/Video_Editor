package com.clipforge.server.routes

import com.clipforge.server.media.CompleteUploadResult
import com.clipforge.server.media.CreateUploadRequest
import com.clipforge.server.media.CreateUploadResult
import com.clipforge.server.media.MediaService
import com.clipforge.server.plugins.JWT_AUTH
import com.clipforge.server.storage.LocalFileStorage
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

/**
 * The upload API.
 *
 * | Method and path                         | Does                                  | Answers            |
 * |-----------------------------------------|---------------------------------------|--------------------|
 * | POST /api/v1/uploads                    | start an upload, get an upload link   | 201, 400           |
 * | POST /api/v1/uploads/{id}/complete      | confirm the file arrived              | 200, 404, 409      |
 * | GET  /api/v1/media/{id}                 | read one media file's details         | 200, 404           |
 * | PUT  /api/v1/storage/{key...}           | receive the file (local storage only) | 204, 400, 403, 413 |
 *
 * The first three need a login. The PUT doesn't: its signed link is the permission.
 */
fun Route.mediaRoutes(mediaService: MediaService, localStorage: LocalFileStorage?) {
    authenticate(JWT_AUTH) {
        route("/uploads") {
            post {
                val request = call.receive<CreateUploadRequest>()
                when (val result = mediaService.createUpload(call.userId(), request)) {
                    is CreateUploadResult.Success -> call.respond(HttpStatusCode.Created, result.response)
                    is CreateUploadResult.InvalidInput -> call.respond(
                        HttpStatusCode.BadRequest,
                        ApiError(ErrorCodes.VALIDATION_FAILED, result.fieldErrors.values.first(), result.fieldErrors),
                    )
                }
            }

            post("/{id}/complete") {
                when (val result = mediaService.complete(call.userId(), call.parameters["id"]!!)) {
                    is CompleteUploadResult.Success -> call.respond(HttpStatusCode.OK, result.media)
                    CompleteUploadResult.NotFound -> call.respondMediaNotFound()
                    CompleteUploadResult.FileMissing -> call.respond(
                        HttpStatusCode.Conflict,
                        ApiError(ErrorCodes.UPLOAD_INCOMPLETE, "The file hasn't finished uploading. Please try again."),
                    )
                }
            }
        }

        get("/media/{id}") {
            when (val media = mediaService.get(call.userId(), call.parameters["id"]!!)) {
                null -> call.respondMediaNotFound()
                else -> call.respond(HttpStatusCode.OK, media)
            }
        }
    }

    // Only when files are kept on this computer. With S3, the app uploads to S3 directly.
    if (localStorage != null) {
        // {key...} matches the rest of the path, slashes included: "media/usr_1/med_2".
        put("/storage/{key...}") {
            val key = call.parameters.getAll("key")!!.joinToString("/")
            val query = call.request.queryParameters
            val size = query["size"]?.toLongOrNull()
            val problem = localStorage.verify(key, query["expires"]?.toLongOrNull(), size, query["type"], query["signature"])
            if (problem != null) {
                val message = when (problem) {
                    LocalFileStorage.LinkProblem.Expired -> "This upload link has expired. Start the upload again."
                    LocalFileStorage.LinkProblem.Invalid -> "This upload link isn't valid."
                }
                return@put call.respond(HttpStatusCode.Forbidden, ApiError(ErrorCodes.INVALID_UPLOAD_LINK, message))
            }
            // The link allows exactly `size` bytes: more is refused, fewer (a cut-off upload) isn't kept.
            val written = localStorage.write(key, call.receiveChannel(), maxBytes = size!!)
            when (written) {
                null -> call.respond(HttpStatusCode.PayloadTooLarge, ApiError(ErrorCodes.FILE_TOO_LARGE, "The file is bigger than announced."))
                size -> call.respond(HttpStatusCode.NoContent)
                else -> {
                    localStorage.delete(key)
                    call.respond(HttpStatusCode.BadRequest, ApiError(ErrorCodes.UPLOAD_INCOMPLETE, "The file didn't arrive completely. Please try again."))
                }
            }
        }
    }
}

private fun ApplicationCall.userId(): String = principal<JWTPrincipal>()!!.subject!!

private suspend fun RoutingCall.respondMediaNotFound() =
    respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.MEDIA_NOT_FOUND, "This video doesn't exist."))
