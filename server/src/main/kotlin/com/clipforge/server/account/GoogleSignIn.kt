package com.clipforge.server.account

import com.auth0.jwk.JwkProviderBuilder
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import java.net.URI
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.TimeUnit

/** Body of `POST /api/v1/auth/google`: the ID token the app got from Google's sign-in sheet. */
@Serializable data class GoogleSignInRequest(val idToken: String)

/** What Google vouches for about the person signing in. */
data class GoogleIdentity(val sub: String, val email: String, val emailVerified: Boolean, val name: String?)

/** Checks a Google ID token; null when it's not genuine, expired, or meant for another app. */
fun interface GoogleTokenVerifier {
    suspend fun verify(idToken: String): GoogleIdentity?
}

/**
 * Checks Google ID tokens the standard way: the signature against Google's public keys
 * (downloaded and cached), the issuer, the audience (our OAuth client ids, GOOGLE_CLIENT_IDS) and
 * the expiry.
 */
class JwksGoogleTokenVerifier(private val clientIds: List<String>) : GoogleTokenVerifier {
    private val log = LoggerFactory.getLogger(JwksGoogleTokenVerifier::class.java)
    private val keys = JwkProviderBuilder(URI("https://www.googleapis.com/oauth2/v3/certs").toURL())
        .cached(10, 24, TimeUnit.HOURS)
        .rateLimited(10, 1, TimeUnit.MINUTES)
        .build()

    override suspend fun verify(idToken: String): GoogleIdentity? = withContext(Dispatchers.IO) {
        try {
            val decoded = JWT.decode(idToken)
            val key = keys.get(decoded.keyId).publicKey as RSAPublicKey
            val verified = JWT.require(Algorithm.RSA256(key, null))
                .withIssuer("https://accounts.google.com", "accounts.google.com")
                .withAnyOfAudience(*clientIds.toTypedArray())
                .acceptLeeway(30)
                .build()
                .verify(idToken)
            val email = verified.getClaim("email").asString() ?: return@withContext null
            GoogleIdentity(
                sub = verified.subject,
                email = email.lowercase(),
                emailVerified = verified.getClaim("email_verified").asBoolean() ?: false,
                name = verified.getClaim("name").asString(),
            )
        } catch (e: Exception) {
            log.info("Google ID token refused: {}", e.message)
            null
        }
    }
}
