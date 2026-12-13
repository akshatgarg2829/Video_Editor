package com.clipforge.server.plugins

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.clipforge.server.config.JwtConfig
import com.clipforge.server.routes.ApiError
import com.clipforge.server.routes.ErrorCodes
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.response.respond

/** Name of our token check. Routes inside `authenticate(JWT_AUTH) { ... }` require a valid token. */
const val JWT_AUTH = "auth-jwt"

/**
 * Checks the access token on protected routes. For every request to such a route it:
 *
 * 1. Reads the `Authorization: Bearer <token>` header.
 * 2. Verifies the signature with our secret (so the token was made by us and not changed),
 *    the issuer and audience, and that it hasn't expired.
 * 3. If all is well, the route runs and can read the user id with `call.principal<JWTPrincipal>()`.
 *    Otherwise the route never runs and the app gets 401 Unauthorized.
 */
fun Application.configureSecurity(jwt: JwtConfig) {
    install(Authentication) {
        jwt(JWT_AUTH) {
            realm = "clipforge"
            verifier(
                JWT.require(Algorithm.HMAC256(jwt.secret))
                    .withIssuer(jwt.issuer)
                    .withAudience(jwt.audience)
                    .build(),
            )
            // Extra check after the signature: the token must say which user it is for.
            validate { credential ->
                if (credential.payload.subject.isNullOrBlank()) null else JWTPrincipal(credential.payload)
            }
            // What to answer when the token is missing, broken or expired.
            challenge { _, _ ->
                call.respond(
                    HttpStatusCode.Unauthorized,
                    ApiError(ErrorCodes.UNAUTHORIZED, "Your session has expired. Please log in again."),
                )
            }
        }
    }
}
