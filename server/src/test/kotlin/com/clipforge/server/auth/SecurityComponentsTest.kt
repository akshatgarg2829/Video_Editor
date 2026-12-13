package com.clipforge.server.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.clipforge.server.config.JwtConfig
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Tests for the two real security pieces: bcrypt hashing and JWT creation. */
class SecurityComponentsTest {

    private val hasher = BCryptPasswordHasher(cost = 4) // lowest cost keeps the test fast

    @Test
    fun `bcrypt hash is not the password and verifies correctly`() {
        val hash = hasher.hash("Clipforge@123")

        assertNotEquals("Clipforge@123", hash)
        assertTrue(hasher.verify("Clipforge@123", hash))
        assertFalse(hasher.verify("clipforge@123", hash))
    }

    @Test
    fun `same password gives a different hash each time because of the salt`() {
        assertNotEquals(hasher.hash("same"), hasher.hash("same"))
    }

    @Test
    fun `jwt carries the user and expires after the configured time`() {
        val config = JwtConfig("test-secret", "test-issuer", "test-audience", accessTokenTtlSeconds = 900)
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS) // JWT times are whole seconds
        val service = JwtTokenService(config, Clock.fixed(now, ZoneOffset.UTC))
        val user = User("usr_1", "Asha", "asha@clipforge.ai", "hash")

        val token = service.createAccessToken(user)

        // Verifying with the same secret proves the signature is valid.
        val decoded = JWT.require(Algorithm.HMAC256("test-secret"))
            .withIssuer("test-issuer")
            .withAudience("test-audience")
            .build()
            .verify(token.value)
        assertEquals("usr_1", decoded.subject)
        assertEquals("asha@clipforge.ai", decoded.getClaim("email").asString())
        assertEquals(now.plusSeconds(900), decoded.expiresAtAsInstant)
        assertEquals(900, token.expiresInSeconds)
    }
}
