package com.clipforge.server.routes

import com.clipforge.server.account.AccountResult
import com.clipforge.server.account.AccountService
import com.clipforge.server.account.ChangePasswordRequest
import com.clipforge.server.account.DeleteAccountRequest
import com.clipforge.server.account.ForgotPasswordRequest
import com.clipforge.server.account.MessageResponse
import com.clipforge.server.account.ResetPasswordRequest
import com.clipforge.server.account.UpdateProfileRequest
import com.clipforge.server.engine.OutputQuality
import com.clipforge.server.jobs.CreateJobResult
import com.clipforge.server.jobs.JobService
import com.clipforge.server.media.PlaybackService
import com.clipforge.server.notifications.NotificationListDto
import com.clipforge.server.notifications.NotificationRepository
import com.clipforge.server.notifications.toDto
import com.clipforge.server.plugins.JWT_AUTH
import com.clipforge.server.plugins.LoginRateLimit
import com.clipforge.server.reports.ReportPeriod
import com.clipforge.server.reports.ReportService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import java.time.Clock

/** Body of `POST /api/v1/projects/{id}/reedit`: the changes of a suggestion, e.g. {"music": "true"}. */
@Serializable data class ReEditRequest(val changes: Map<String, String>)

/** Body of `POST /api/v1/projects/{id}/export`. */
@Serializable data class ExportRequest(val quality: OutputQuality = OutputQuality.FullHD, val fps: Int = 30)

/**
 * Everything the app needs beyond projects, uploads and jobs:
 *
 * | Method and path                         | Does                                              | Answers       |
 * |-----------------------------------------|---------------------------------------------------|---------------|
 * | GET    /api/v1/projects/{id}/edit       | what the AI did: summary, title, suggestions      | 200, 404      |
 * | POST   /api/v1/projects/{id}/reedit     | edit again with a suggestion applied              | 201, 404      |
 * | POST   /api/v1/projects/{id}/export     | render the edit at another size / frame rate      | 201, 400, 404 |
 * | GET    /api/v1/media/{id}/download      | a link to save the file                           | 200, 404      |
 * | GET    /api/v1/notifications            | the latest notifications, and how many are unread | 200           |
 * | POST   /api/v1/notifications/read       | mark them all read                                | 204           |
 * | GET    /api/v1/reports?period=week      | numbers for the Reports screen (week/month/year)  | 200           |
 * | GET    /api/v1/me/usage                 | plan, AI minutes used this month, storage         | 200           |
 * | PATCH  /api/v1/me                       | change your name                                  | 200, 400      |
 * | POST   /api/v1/me/password              | change your password (signs out other phones)     | 204, 400, 403 |
 * | DELETE /api/v1/me                       | delete your account and everything in it          | 204, 403      |
 * | POST   /api/v1/auth/forgot-password     | email a 6-digit reset code                        | 200           |
 * | POST   /api/v1/auth/reset-password      | set a new password with the code                  | 204, 400      |
 */
fun Route.appRoutes(
    jobService: JobService,
    playbackService: PlaybackService,
    notifications: NotificationRepository,
    reportService: ReportService,
    accountService: AccountService,
    clock: Clock,
) {
    rateLimit(LoginRateLimit) {
        post("/auth/forgot-password") {
            accountService.forgotPassword(call.receive<ForgotPasswordRequest>())
            call.respond(HttpStatusCode.OK, MessageResponse("If that email has an account, we've sent it a code."))
        }
        post("/auth/reset-password") {
            when (val result = accountService.resetPassword(call.receive<ResetPasswordRequest>())) {
                is AccountResult.Success -> call.respond(HttpStatusCode.NoContent)
                else -> call.respondAccountError(result)
            }
        }
    }

    authenticate(JWT_AUTH) {
        get("/projects/{id}/edit") {
            when (val summary = jobService.latestSummary(call.userId(), call.parameters["id"]!!)) {
                null -> call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.NO_EDIT, "This project has no finished AI edit yet."))
                else -> call.respond(HttpStatusCode.OK, summary)
            }
        }
        post("/projects/{id}/reedit") {
            val body = call.receive<ReEditRequest>()
            call.respondJob(jobService.reEdit(call.userId(), call.parameters["id"]!!, body.changes))
        }
        post("/projects/{id}/export") {
            val body = call.receive<ExportRequest>()
            call.respondJob(jobService.export(call.userId(), call.parameters["id"]!!, body.quality, body.fps))
        }
        get("/media/{id}/download") {
            when (val link = playbackService.download(call.userId(), call.parameters["id"]!!)) {
                null -> call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.MEDIA_NOT_FOUND, "This video doesn't exist."))
                else -> call.respond(HttpStatusCode.OK, link)
            }
        }

        get("/notifications") {
            val list = notifications.list(call.userId())
            call.respond(HttpStatusCode.OK, NotificationListDto(list.map { it.toDto() }, list.count { it.readAt == null }))
        }
        post("/notifications/read") {
            notifications.markAllRead(call.userId(), clock.instant())
            call.respond(HttpStatusCode.NoContent)
        }

        get("/reports") {
            val period = when (call.request.queryParameters["period"]) {
                "week" -> ReportPeriod.Week
                "year" -> ReportPeriod.Year
                else -> ReportPeriod.Month
            }
            call.respond(HttpStatusCode.OK, reportService.report(call.userId(), period))
        }
        get("/me/usage") { call.respond(HttpStatusCode.OK, reportService.usage(call.userId())) }

        patch("/me") {
            when (val result = accountService.updateProfile(call.userId(), call.receive<UpdateProfileRequest>())) {
                is AccountResult.Success -> call.respond(HttpStatusCode.OK, result.value)
                else -> call.respondAccountError(result)
            }
        }
        post("/me/password") {
            when (val result = accountService.changePassword(call.userId(), call.receive<ChangePasswordRequest>())) {
                is AccountResult.Success -> call.respond(HttpStatusCode.NoContent)
                else -> call.respondAccountError(result)
            }
        }
        delete("/me") {
            when (val result = accountService.deleteAccount(call.userId(), call.receive<DeleteAccountRequest>())) {
                is AccountResult.Success -> call.respond(HttpStatusCode.NoContent)
                else -> call.respondAccountError(result)
            }
        }
    }
}

private fun ApplicationCall.userId(): String = principal<JWTPrincipal>()!!.subject!!

private suspend fun ApplicationCall.respondJob(result: CreateJobResult) = when (result) {
    is CreateJobResult.Success -> respond(HttpStatusCode.Created, result.job)
    is CreateJobResult.InvalidInput -> respond(
        HttpStatusCode.BadRequest,
        ApiError(ErrorCodes.VALIDATION_FAILED, result.fieldErrors.values.first(), result.fieldErrors),
    )
    CreateJobResult.ProjectNotFound -> respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.NO_EDIT, "This project has no finished AI edit yet."))
    CreateJobResult.MediaNotFound -> respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.MEDIA_NOT_FOUND, "This video doesn't exist."))
    CreateJobResult.MediaNotReady -> respond(HttpStatusCode.Conflict, ApiError(ErrorCodes.MEDIA_NOT_READY, "The video hasn't finished uploading yet."))
}

private suspend fun ApplicationCall.respondAccountError(result: AccountResult<*>) = when (result) {
    is AccountResult.Invalid -> respond(
        HttpStatusCode.BadRequest,
        ApiError(ErrorCodes.VALIDATION_FAILED, result.fieldErrors.values.first(), result.fieldErrors),
    )
    // 403, not 401: 401 means "your login expired" to the app, which would then refresh and retry.
    AccountResult.WrongPassword -> respond(HttpStatusCode.Forbidden, ApiError(ErrorCodes.WRONG_PASSWORD, "That password isn't right."))
    AccountResult.NotFound -> respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.NOT_FOUND, "This account doesn't exist."))
    is AccountResult.Success -> respond(HttpStatusCode.OK)
}
