package com.clipforge.server.routes

import com.clipforge.server.plugins.JWT_AUTH
import com.clipforge.server.projects.CreateProjectRequest
import com.clipforge.server.projects.ProjectListResponse
import com.clipforge.server.projects.ProjectResult
import com.clipforge.server.projects.ProjectService
import com.clipforge.server.projects.UpdateProjectRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.application.ApplicationCall
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * The projects API. Everything here needs a valid access token, and works only on the
 * projects of the user that token belongs to.
 *
 * | Method and path              | Does                     | Answers           |
 * |------------------------------|--------------------------|-------------------|
 * | GET    /api/v1/projects      | list mine, newest first  | 200               |
 * | POST   /api/v1/projects      | create one               | 201, 400          |
 * | GET    /api/v1/projects/{id} | read one                 | 200, 404          |
 * | PATCH  /api/v1/projects/{id} | change some fields       | 200, 400, 404     |
 * | DELETE /api/v1/projects/{id} | delete one               | 204, 404          |
 */
fun Route.projectRoutes(projects: ProjectService) {
    authenticate(JWT_AUTH) {
        route("/projects") {
            get {
                call.respond(HttpStatusCode.OK, ProjectListResponse(projects.list(call.userId())))
            }

            post {
                val request = call.receive<CreateProjectRequest>()
                call.respondResult(projects.create(call.userId(), request), successStatus = HttpStatusCode.Created)
            }

            // {id} is a path parameter: for /projects/prj_123, call.parameters["id"] is "prj_123".
            route("/{id}") {
                get {
                    when (val project = projects.get(call.userId(), call.projectId())) {
                        null -> call.respondNotFound()
                        else -> call.respond(HttpStatusCode.OK, project)
                    }
                }

                patch {
                    val request = call.receive<UpdateProjectRequest>()
                    call.respondResult(projects.update(call.userId(), call.projectId(), request), HttpStatusCode.OK)
                }

                delete {
                    if (projects.delete(call.userId(), call.projectId())) {
                        call.respond(HttpStatusCode.NoContent)
                    } else {
                        call.respondNotFound()
                    }
                }
            }
        }
    }
}

/** The logged-in user's id, taken from the checked access token (its "sub" claim). */
private fun ApplicationCall.userId(): String = principal<JWTPrincipal>()!!.subject!!

private fun ApplicationCall.projectId(): String = parameters["id"]!!

private suspend fun RoutingCall.respondResult(result: ProjectResult, successStatus: HttpStatusCode) {
    when (result) {
        is ProjectResult.Success -> respond(successStatus, result.project)
        is ProjectResult.InvalidInput -> respond(
            HttpStatusCode.BadRequest,
            ApiError(ErrorCodes.VALIDATION_FAILED, "Please check the highlighted fields.", result.fieldErrors),
        )
        ProjectResult.NotFound -> respondNotFound()
    }
}

/**
 * 404 both when the project doesn't exist and when it belongs to someone else: answering
 * 403 "not yours" would tell an attacker that the id exists.
 */
private suspend fun RoutingCall.respondNotFound() =
    respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.PROJECT_NOT_FOUND, "This project doesn't exist."))
