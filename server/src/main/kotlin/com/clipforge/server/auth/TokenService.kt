package com.clipforge.server.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.clipforge.server.config.JwtConfig
import java.time.Clock
import java.util.Date

/** An access token plus how many seconds it stays valid. */
data class AccessToken(val value: String, val expiresInSeconds: Long)

/** Creates the token the app sends with every later request ("I am this user").
 * Checking incoming tokens is done by the Authentication plugin (see plugins/Security.kt). */
interface TokenService {
    fun createAccessToken(user: User): AccessToken
}

/**
 * Issues JWTs (JSON Web Tokens). A JWT is three base64 parts: header.payload.signature.
 * The payload holds "claims" like the user id and expiry time; the signature, made with
 * our secret, proves the server created it and nobody changed it.
 */
class JwtTokenService(
    private val config: JwtConfig,
    private val clock: Clock,
) : TokenService {

    private val algorithm = Algorithm.HMAC256(config.secret)

    override fun createAccessToken(user: User): AccessToken {
        val now = clock.instant()
        val expiresAt = now.plusSeconds(config.accessTokenTtlSeconds)
        val token = JWT.create()
            .withIssuer(config.issuer)            // who made the token
            .withAudience(config.audience)        // who the token is for
            .withSubject(user.id)                 // which user it represents
            .withClaim("email", user.email)
            .withIssuedAt(Date.from(now))
            .withExpiresAt(Date.from(expiresAt))
            .sign(algorithm)
        return AccessToken(token, config.accessTokenTtlSeconds)
    }
}
