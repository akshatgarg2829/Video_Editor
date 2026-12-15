package com.clipforge.server.routes

import com.clipforge.server.jobs.CreateJobRequest
import com.clipforge.server.jobs.CreateJobResult
import com.clipforge.server.jobs.JobService
import com.clipforge.server.plugins.JWT_AUTH
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * The AI edit API.
 *
 * | Method and path        | Does                                    | Answers                 |
 * |------------------------|-----------------------------------------|-------------------------|
 * | POST /api/v1/jobs      | start an edit of an uploaded video      | 201, 400, 404, 409      |
 * | GET  /api/v1/jobs/{id} | the edit's status, stage and progress   | 200, 404                |
 *
 * Starting answers at once with a "queued" job; the app then asks GET about once a second.
 */
fun Route.jobRoutes(jobService: JobService) {
    authenticate(JWT_AUTH) {
        route("/jobs") {
            post {
                val userId = call.principal<JWTPrincipal>()!!.subject!!
                when (val result = jobService.create(userId, call.receive<CreateJobRequest>())) {
                    is CreateJobResult.Success -> call.respond(HttpStatusCode.Created, result.job)
                    is CreateJobResult.InvalidInput -> call.respond(
                        HttpStatusCode.BadRequest,
                        ApiError(ErrorCodes.VALIDATION_FAILED, result.fieldErrors.values.first(), result.fieldErrors),
                    )
                    CreateJobResult.ProjectNotFound -> call.respond(
                        HttpStatusCode.NotFound, ApiError(ErrorCodes.PROJECT_NOT_FOUND, "This project doesn't exist."),
                    )
                    CreateJobResult.MediaNotFound -> call.respond(
                        HttpStatusCode.NotFound, ApiError(ErrorCodes.MEDIA_NOT_FOUND, "This video doesn't exist."),
                    )
                    CreateJobResult.MediaNotReady -> call.respond(
                        HttpStatusCode.Conflict, ApiError(ErrorCodes.MEDIA_NOT_READY, "The video hasn't finished uploading yet."),
                    )
                }
            }

            get("/{id}") {
                val userId = call.principal<JWTPrincipal>()!!.subject!!
                when (val job = jobService.get(userId, call.parameters["id"]!!)) {
                    null -> call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.JOB_NOT_FOUND, "This edit doesn't exist."))
                    else -> call.respond(HttpStatusCode.OK, job)
                }
            }
        }
    }
}
