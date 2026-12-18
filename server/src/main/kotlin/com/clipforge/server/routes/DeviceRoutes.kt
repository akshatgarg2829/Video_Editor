package com.clipforge.server.routes

import com.clipforge.server.notifications.DeviceTokenRepository
import com.clipforge.server.notifications.RegisterDeviceRequest
import com.clipforge.server.plugins.JWT_AUTH
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.post
import java.time.Clock

/**
 * The phones a user gets push notifications on.
 *
 * | Method and path                     | Does                                                  |
 * |-------------------------------------|-------------------------------------------------------|
 * | POST   /api/v1/me/devices           | `{"token":"…","platform":"android"}`: push to this phone |
 * | DELETE /api/v1/me/devices/{token}   | stop (the app calls it when logging out)              |
 */
fun Route.deviceRoutes(devices: DeviceTokenRepository, clock: Clock) {
    authenticate(JWT_AUTH) {
        post("/me/devices") {
            val request = call.receive<RegisterDeviceRequest>()
            val token = request.token.trim()
            val platform = request.platform.lowercase()
            if (token.length !in 20..512 || token.any { it.isWhitespace() } || platform !in PLATFORMS) {
                return@post call.respond(HttpStatusCode.BadRequest, ApiError(ErrorCodes.VALIDATION_FAILED, "That isn't a push token from the app."))
            }
            devices.register(call.uid(), token, platform, clock.instant())
            call.respond(HttpStatusCode.NoContent)
        }
        delete("/me/devices/{token}") {
            val token = call.parameters["token"].orEmpty()
            if (token.isNotEmpty()) devices.remove(call.uid(), token)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private val PLATFORMS = setOf("android", "ios")
