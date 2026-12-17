package com.clipforge.server.routes

import com.clipforge.server.plugins.JWT_AUTH
import com.clipforge.server.studio.StudioResult
import com.clipforge.server.training.CaptionTrainingService
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post

/**
 * Speech-to-text training data from the user's own caption fixes.
 *
 * | Method and path                                  | Does                                              |
 * |--------------------------------------------------|---------------------------------------------------|
 * | GET    /api/v1/training/captions                 | how many examples are kept, and their length      |
 * | GET    /api/v1/training/captions/export          | a zip of 16 kHz WAV clips + metadata.jsonl       |
 * | DELETE /api/v1/training/captions                 | forget them all                                   |
 * | POST   /api/v1/projects/{id}/captions/confirm    | "these captions are correct": keep every line     |
 */
fun Route.trainingRoutes(training: CaptionTrainingService) {
    authenticate(JWT_AUTH) {
        get("/training/captions") { call.respond(HttpStatusCode.OK, training.stats(call.uid())) }
        get("/training/captions/export") {
            val userId = call.uid()
            if (!training.enabled(userId)) {
                return@get call.respond(HttpStatusCode.Forbidden, ApiError(ErrorCodes.NOT_CONFIGURED, "Collecting training data isn't turned on for this account."))
            }
            call.response.header(HttpHeaders.ContentDisposition, ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, "clipforge-captions.zip").toString())
            call.respondOutputStream(ContentType.Application.Zip, HttpStatusCode.OK) { training.export(userId, this) }
        }
        delete("/training/captions") {
            training.clear(call.uid())
            call.respond(HttpStatusCode.NoContent)
        }
        post("/projects/{id}/captions/confirm") {
            when (val result = training.confirm(call.uid(), call.parameters["id"]!!)) {
                is StudioResult.Success -> call.respond(HttpStatusCode.OK, result.value)
                StudioResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.PROJECT_NOT_FOUND, "This project has no finished edit."))
                is StudioResult.Invalid -> call.respond(HttpStatusCode.BadRequest, ApiError(ErrorCodes.VALIDATION_FAILED, result.message))
                is StudioResult.Job -> call.respond(HttpStatusCode.BadRequest, ApiError(ErrorCodes.VALIDATION_FAILED, "Couldn't confirm these captions."))
            }
        }
    }
}
