package com.clipforge.server.routes

import com.clipforge.server.auth.AuthService
import com.clipforge.server.jobs.JobService
import com.clipforge.server.media.MediaService
import com.clipforge.server.storage.LocalFileStorage
import com.clipforge.server.projects.ProjectService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(val status: String)

/** The map of URLs. Every API lives under /api/v1 so a future v2 can live alongside it. */
fun Application.configureRouting(
    authService: AuthService,
    projectService: ProjectService,
    mediaService: MediaService,
    localStorage: LocalFileStorage?,
    jobService: JobService,
) {
    routing {
        // Quick "is the server up?" check: GET http://localhost:8080/health
        get("/health") {
            call.respond(HealthResponse(status = "ok"))
        }

        route("/api/v1") {
            authRoutes(authService)
            projectRoutes(projectService)
            mediaRoutes(mediaService, localStorage)
            jobRoutes(jobService)
        }

        // Catch-all: any address not matched above. "{...}" matches every path, but only
        // when no more specific route does.
        route("{...}") {
            handle {
                call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.NOT_FOUND, "There is no API at this address."))
            }
        }
    }
}
