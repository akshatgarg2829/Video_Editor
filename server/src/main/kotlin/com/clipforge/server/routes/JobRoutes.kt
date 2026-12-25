package com.clipforge.server.routes

import com.clipforge.server.jobs.CreateJobRequest
import com.clipforge.server.jobs.CreateJobResult
import com.clipforge.server.jobs.JobService
import com.clipforge.server.jobs.MAX_ACTIVE_JOBS_PER_USER
import com.clipforge.server.plugins.JWT_AUTH
import com.clipforge.server.plugins.respondTooMany
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.application.ApplicationCall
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
                call.respondCreateJob(jobService.create(userId, call.receive<CreateJobRequest>()))
            }

            // What an edit of these clips costs in AI minutes, and about how long it takes.
            get("/estimate") {
                val userId = call.principal<JWTPrincipal>()!!.subject!!
                val ids = call.request.queryParameters["mediaIds"].orEmpty().split(',').filter { it.isNotBlank() }
                val captions = call.request.queryParameters["captions"]?.toBooleanStrictOrNull() ?: false
                when (val estimate = jobService.estimate(userId, ids, captions)) {
                    null -> call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.MEDIA_NOT_FOUND, "This video doesn't exist."))
                    else -> call.respond(HttpStatusCode.OK, estimate)
                }
            }

            post("/{id}/cancel") {
                val userId = call.principal<JWTPrincipal>()!!.subject!!
                if (jobService.cancel(userId, call.parameters["id"]!!)) {
                    call.respond(HttpStatusCode.NoContent)
                } else {
                    call.respond(HttpStatusCode.Conflict, ApiError(ErrorCodes.JOB_NOT_FOUND, "This edit has already finished or doesn't exist."))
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

/** The answer to "start an edit" (new edit, re-edit, hand-made edit, export, other format). */
suspend fun ApplicationCall.respondCreateJob(result: CreateJobResult) = when (result) {
    is CreateJobResult.Success -> respond(HttpStatusCode.Created, result.job)
    is CreateJobResult.InvalidInput -> respond(
        HttpStatusCode.BadRequest,
        ApiError(ErrorCodes.VALIDATION_FAILED, result.fieldErrors.values.first(), result.fieldErrors),
    )
    CreateJobResult.ProjectNotFound -> respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.PROJECT_NOT_FOUND, "This project doesn't exist or has no finished edit yet."))
    CreateJobResult.MediaNotFound -> respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.MEDIA_NOT_FOUND, "This video doesn't exist."))
    CreateJobResult.MediaNotReady -> respond(HttpStatusCode.Conflict, ApiError(ErrorCodes.MEDIA_NOT_READY, "The video hasn't finished uploading yet."))
    // 402 Payment Required: the plan's limit, not a mistake in the request.
    is CreateJobResult.QuotaExceeded -> respond(
        HttpStatusCode.PaymentRequired,
        ApiError(ErrorCodes.QUOTA_EXCEEDED, "You've used this month's AI minutes (${result.minutesLeft} left). Upgrade to Pro for more."),
    )
    CreateJobResult.PlanRequired -> respond(HttpStatusCode.PaymentRequired, ApiError(ErrorCodes.PLAN_REQUIRED, "4K export is part of Pro."))
    CreateJobResult.TooManyJobs -> respondTooMany(
        ApiError(ErrorCodes.TOO_MANY_REQUESTS, "You already have $MAX_ACTIVE_JOBS_PER_USER edits in progress. Wait for one to finish."),
    )
}
