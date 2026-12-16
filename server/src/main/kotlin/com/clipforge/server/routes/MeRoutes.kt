package com.clipforge.server.routes

import com.clipforge.server.account.AccountResult
import com.clipforge.server.account.AccountService
import com.clipforge.server.account.AvatarResult
import com.clipforge.server.account.BillingResult
import com.clipforge.server.account.BillingService
import com.clipforge.server.account.GoogleSignInRequest
import com.clipforge.server.account.GoogleTokenVerifier
import com.clipforge.server.account.MeService
import com.clipforge.server.account.ProfileRepository
import com.clipforge.server.account.UserSettings
import com.clipforge.server.account.VerifyEmailRequest
import com.clipforge.server.account.VerifyPurchaseRequest
import com.clipforge.server.auth.AuthService
import com.clipforge.server.auth.LoginResult
import com.clipforge.server.plugins.JWT_AUTH
import com.clipforge.server.plugins.LoginRateLimit
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable

/** Reply to `GET /api/v1/auth/config`: which sign-in options and purchases this server supports. */
@Serializable
data class AuthConfigDto(
    /** The web OAuth client id the app passes to Google's sign-in sheet; null when Google sign-in is off. */
    val googleClientId: String? = null,
    val billingEnabled: Boolean,
    val productIds: List<String>,
)

/**
 * The signed-in user's own things, plus Google sign-in and purchases.
 *
 * | Method and path                     | Does                                                |
 * |-------------------------------------|-----------------------------------------------------|
 * | GET    /api/v1/auth/config          | Google client id, whether purchases are on          |
 * | POST   /api/v1/auth/google          | sign in with a Google ID token                      |
 * | GET    /api/v1/me/profile           | name, photo, plan, minutes, storage, settings       |
 * | GET    /api/v1/me/settings          | the Profile screen's settings                       |
 * | PUT    /api/v1/me/settings          | save them                                           |
 * | PUT    /api/v1/me/avatar            | new profile photo (the image bytes as the body)     |
 * | DELETE /api/v1/me/avatar            | back to initials                                    |
 * | POST   /api/v1/me/verify-email/send | email a code to confirm the address                 |
 * | POST   /api/v1/me/verify-email      | confirm it with the code                            |
 * | POST   /api/v1/billing/google       | turn a Google Play subscription into Pro            |
 */
fun Route.meRoutes(
    authService: AuthService,
    accountService: AccountService,
    me: MeService,
    profiles: ProfileRepository,
    billing: BillingService,
    google: GoogleTokenVerifier?,
    googleClientId: String?,
) {
    get("/auth/config") {
        val b = billing.config()
        call.respond(HttpStatusCode.OK, AuthConfigDto(googleClientId.takeIf { google != null }, b.enabled, b.productIds))
    }
    rateLimit(LoginRateLimit) {
        post("/auth/google") {
            val verifier = google ?: return@post call.respond(
                HttpStatusCode.ServiceUnavailable, ApiError(ErrorCodes.NOT_CONFIGURED, "Google sign-in isn't set up on this server."),
            )
            val identity = verifier.verify(call.receive<GoogleSignInRequest>().idToken)
                ?: return@post call.respond(HttpStatusCode.Unauthorized, ApiError(ErrorCodes.INVALID_CREDENTIALS, "Google couldn't confirm this sign-in. Try again."))
            when (val result = authService.signInWithGoogle(identity, profiles)) {
                is LoginResult.Success -> call.respond(HttpStatusCode.OK, result.response)
                else -> call.respond(HttpStatusCode.Unauthorized, ApiError(ErrorCodes.INVALID_CREDENTIALS, "This Google account's email isn't verified."))
            }
        }
    }

    authenticate(JWT_AUTH) {
        get("/me/profile") {
            when (val profile = me.profile(call.uid())) {
                null -> call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.NOT_FOUND, "This account doesn't exist."))
                else -> call.respond(HttpStatusCode.OK, profile)
            }
        }
        get("/me/settings") { call.respond(HttpStatusCode.OK, me.settings(call.uid()) ?: UserSettings()) }
        put("/me/settings") {
            when (val saved = me.updateSettings(call.uid(), call.receive<UserSettings>())) {
                null -> call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.NOT_FOUND, "This account doesn't exist."))
                else -> call.respond(HttpStatusCode.OK, saved)
            }
        }
        put("/me/avatar") {
            val type = call.request.contentType().toString()
            val length = call.request.headers["Content-Length"]?.toLongOrNull()
            if (length != null && length > MeService.MAX_AVATAR_BYTES) {
                return@put call.respond(HttpStatusCode.BadRequest, ApiError(ErrorCodes.VALIDATION_FAILED, "The picture must be smaller than 5 MB."))
            }
            val bytes = call.receive<ByteArray>()
            when (val result = me.setAvatar(call.uid(), bytes, type)) {
                is AvatarResult.Success -> call.respond(HttpStatusCode.OK, result.profile)
                is AvatarResult.Invalid -> call.respond(HttpStatusCode.BadRequest, ApiError(ErrorCodes.VALIDATION_FAILED, result.message))
            }
        }
        delete("/me/avatar") { call.respond(HttpStatusCode.OK, me.removeAvatar(call.uid())!!) }
        rateLimit(LoginRateLimit) {
            post("/me/verify-email/send") {
                accountService.sendVerification(call.uid())
                call.respond(HttpStatusCode.NoContent)
            }
            post("/me/verify-email") {
                when (val result = accountService.verifyEmail(call.uid(), call.receive<VerifyEmailRequest>().code)) {
                    is AccountResult.Success -> call.respond(HttpStatusCode.NoContent)
                    is AccountResult.Invalid -> call.respond(
                        HttpStatusCode.BadRequest, ApiError(ErrorCodes.VALIDATION_FAILED, result.fieldErrors.values.first(), result.fieldErrors),
                    )
                    else -> call.respond(HttpStatusCode.NotFound, ApiError(ErrorCodes.NOT_FOUND, "This account doesn't exist."))
                }
            }
        }
        post("/billing/google") {
            when (val result = billing.verify(call.uid(), call.receive<VerifyPurchaseRequest>())) {
                is BillingResult.Success -> call.respond(HttpStatusCode.OK, result.profile)
                BillingResult.NotConfigured -> call.respond(HttpStatusCode.ServiceUnavailable, ApiError(ErrorCodes.NOT_CONFIGURED, "Purchases aren't set up on this server yet."))
                BillingResult.Invalid -> call.respond(HttpStatusCode.BadRequest, ApiError(ErrorCodes.INVALID_PURCHASE, "Google Play couldn't confirm this purchase."))
            }
        }
    }
}
