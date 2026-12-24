package com.clipforge.server.auth

import org.slf4j.LoggerFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.util.Base64
import java.util.UUID

/**
 * Creates, checks and rotates refresh tokens.
 *
 * - A refresh token is 32 random bytes (not a JWT): it means nothing by itself, the server
 *   looks it up in the database. That lets us cancel it at any time (logout).
 * - **Rotation:** every time a token is used it is cancelled and a new one is handed out.
 *   A stolen token therefore only works once.
 * - **Reuse detection:** all tokens from one login share a *family*. If a token that was already
 *   used shows up again, someone has a copy of it, so the whole family is cancelled and that
 *   device has to log in again.
 */
class RefreshTokenService(
    private val repository: RefreshTokenRepository,
    private val clock: Clock,
    private val ttlSeconds: Long,
    private val random: SecureRandom = SecureRandom(),
) {
    private val log = LoggerFactory.getLogger(RefreshTokenService::class.java)

    data class Issued(val token: String, val expiresInSeconds: Long)

    sealed interface RotateResult {
        data class Success(val userId: String, val next: Issued) : RotateResult

        /** Unknown, expired, already used or logged out. Maps to HTTP 401. */
        data object Invalid : RotateResult
    }

    /** Starts a new login (a new family) and returns its first token. */
    suspend fun issueNew(userId: String): Issued = issue(userId, familyId = newId("fam_"))

    /** Swaps a valid token for a new one in the same family. */
    suspend fun rotate(token: String): RotateResult {
        val now = clock.instant()
        val record = repository.findByHash(hash(token)) ?: return RotateResult.Invalid

        if (record.revokedAt != null) {
            // Used before: either a stolen copy or a confused client. Cancel the whole login.
            log.warn("Refresh token reused for user {}: ending that login", record.userId)
            repository.revokeFamily(record.familyId, now)
            return RotateResult.Invalid
        }
        if (!record.expiresAt.isAfter(now)) return RotateResult.Invalid

        // Mark it used. If another request got there first, treat it as reuse too.
        if (!repository.revokeIfActive(record.id, now)) {
            repository.revokeFamily(record.familyId, now)
            return RotateResult.Invalid
        }
        return RotateResult.Success(record.userId, issue(record.userId, record.familyId))
    }

    /** Ends every login of [userId] on every device. */
    suspend fun revokeAll(userId: String) = repository.revokeAllForUser(userId, clock.instant())

    /** Logout: ends the login this token belongs to. Unknown tokens are ignored. */
    suspend fun revoke(token: String) {
        val record = repository.findByHash(hash(token)) ?: return
        repository.revokeFamily(record.familyId, clock.instant())
    }

    private suspend fun issue(userId: String, familyId: String): Issued {
        val bytes = ByteArray(32).also(random::nextBytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        repository.create(
            RefreshTokenRecord(
                id = newId("rt_"),
                userId = userId,
                familyId = familyId,
                tokenHash = hash(token),
                expiresAt = clock.instant().plusSeconds(ttlSeconds),
            ),
        )
        return Issued(token, ttlSeconds)
    }

    private fun newId(prefix: String) = prefix + UUID.randomUUID().toString().replace("-", "")

    companion object {
        /** SHA-256 in hex. A fast hash is fine here because the token is already long and random. */
        fun hash(token: String): String =
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
