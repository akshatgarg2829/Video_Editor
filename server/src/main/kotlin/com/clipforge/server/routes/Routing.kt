package com.clipforge.server.routes

import com.clipforge.server.captions.CaptionService
import com.clipforge.server.auth.AuthService
import com.clipforge.server.jobs.JobService
import com.clipforge.server.media.MediaService
import com.clipforge.server.media.PlaybackService
import com.clipforge.server.storage.LocalFileStorage
import com.clipforge.server.projects.ProjectService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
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
    playbackService: PlaybackService,
    captionService: CaptionService,
    localStorage: LocalFileStorage?,
    jobService: JobService,
    /** After a sign-up (e.g. email a code to confirm the address). */
    afterSignUp: suspend (userId: String) -> Unit = {},
    extras: Route.() -> Unit = {},
) {
    // Lets the server answer "Range: bytes=..." requests with part of a file, so players can seek.
    install(PartialContent)

    routing {
        // Quick "is the server up?" check: GET http://localhost:8080/health
        get("/health") {
            call.respond(HealthResponse(status = "ok"))
        }

        route("/api/v1") {
            authRoutes(authService, afterSignUp)
            projectRoutes(projectService)
            mediaRoutes(mediaService, playbackService, captionService, localStorage)
            jobRoutes(jobService)
            extras()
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
