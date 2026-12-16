package com.clipforge.server.routes

import com.clipforge.server.engine.EditTimeline
import com.clipforge.server.jobs.JobService
import com.clipforge.server.plugins.JWT_AUTH
import com.clipforge.server.studio.CoverRequest
import com.clipforge.server.studio.DeleteProjectsRequest
import com.clipforge.server.studio.DeletedDto
import com.clipforge.server.studio.StudioResult
import com.clipforge.server.studio.StudioService
import com.clipforge.server.studio.VariantRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

/**
 * The Editor's tools and project extras.
 *
 * | Method and path                                  | Does                                              |
 * |--------------------------------------------------|---------------------------------------------------|
 * | GET  /api/v1/projects/{id}/timeline              | clips, sound wave, filmstrip, captions, before/after |
 * | POST /api/v1/projects/{id}/manual                | render an edit made by hand (body: the timeline)  |
 * | GET  /api/v1/projects/{id}/versions              | the project's edit versions                       |
 * | POST /api/v1/projects/{id}/versions/{job}/restore | make a version the current one                    |
 * | POST /api/v1/projects/{id}/duplicate             | copy the project with its current edit            |
 * | POST /api/v1/projects/{id}/variants              | the same footage edited for another format        |
 * | POST /api/v1/projects/{id}/cover                 | a cover picture with big text                     |
 * | POST /api/v1/projects/delete                     | delete several projects (body: ids)               |
 */
fun Route.studioRoutes(studio: StudioService, jobService: JobService) {
    authenticate(JWT_AUTH) {
        get("/projects/{id}/timeline") { call.respondStudio(studio.timeline(call.uid(), call.parameters["id"]!!)) }
        post("/projects/{id}/manual") {
            call.respondCreateJob(jobService.manual(call.uid(), call.parameters["id"]!!, call.receive<EditTimeline>()))
        }
        get("/projects/{id}/versions") { call.respondStudio(studio.versions(call.uid(), call.parameters["id"]!!)) }
        post("/projects/{id}/versions/{job}/restore") {
            call.respondStudio(studio.restore(call.uid(), call.parameters["id"]!!, call.parameters["job"]!!))
        }
        post("/projects/{id}/duplicate") { call.respondStudio(studio.duplicate(call.uid(), call.parameters["id"]!!), HttpStatusCode.Created) }
        post("/projects/{id}/variants") {
            call.respondStudio(studio.variant(call.uid(), call.parameters["id"]!!, call.receive<VariantRequest>()), HttpStatusCode.Created)
        }
        post("/projects/{id}/cover") {
            call.respondStudio(studio.cover(call.uid(), call.parameters["id"]!!, call.receive<CoverRequest>()), HttpStatusCode.Created)
        }
        post("/projects/delete") {
            val body = call.receive<DeleteProjectsRequest>()
            call.respond(HttpStatusCode.OK, DeletedDto(studio.deleteMany(call.uid(), body.ids)))
        }
    }
}

internal fun ApplicationCall.uid(): String = principal<JWTPrincipal>()!!.subject!!

private suspend inline fun <reified T : Any> ApplicationCall.respondStudio(result: StudioResult<T>, ok: HttpStatusCode = HttpStatusCode.OK) {
    when (result) {
        is StudioResult.Success -> respond(ok, result.value)
        StudioResult.NotFound -> respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.PROJECT_NOT_FOUND, "This project doesn't exist."))
        is StudioResult.Invalid -> respond(HttpStatusCode.BadRequest, ApiError(ErrorCodes.VALIDATION_FAILED, result.message))
        is StudioResult.Job -> respondCreateJob(result.result)
    }
}
