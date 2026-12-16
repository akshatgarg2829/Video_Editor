package com.clipforge.server.auth

import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** One stored refresh token. Only its hash is kept, never the token itself. */
data class RefreshTokenRecord(
    val id: String,
    val userId: String,
    /** Every token that came from the same login shares a family id (see [RefreshTokenService]). */
    val familyId: String,
    val tokenHash: String,
    val expiresAt: Instant,
    /** When it was used up or logged out. null = still usable. */
    val revokedAt: Instant? = null,
)

/** Where refresh tokens are kept. The database version is [DatabaseRefreshTokenRepository]. */
interface RefreshTokenRepository {
    suspend fun create(record: RefreshTokenRecord)

    suspend fun findByHash(tokenHash: String): RefreshTokenRecord?

    /**
     * Marks one token as used, but only if nobody used it first.
     * Returns false if it was already revoked: then two requests raced with the same token.
     */
    suspend fun revokeIfActive(id: String, now: Instant): Boolean

    /** Ends a whole login: every token in the family stops working. */
    suspend fun revokeFamily(familyId: String, now: Instant)

    /** Signs the user out everywhere (after a password change or reset). */
    suspend fun revokeAllForUser(userId: String, now: Instant)
}

/** Keeps tokens in memory. Used by unit tests. */
class InMemoryRefreshTokenRepository : RefreshTokenRepository {
    private val byId = ConcurrentHashMap<String, RefreshTokenRecord>()

    val all: List<RefreshTokenRecord> get() = byId.values.toList()

    override suspend fun create(record: RefreshTokenRecord) {
        byId[record.id] = record
    }

    override suspend fun findByHash(tokenHash: String) = byId.values.firstOrNull { it.tokenHash == tokenHash }

    override suspend fun revokeIfActive(id: String, now: Instant): Boolean {
        var changed = false
        byId.computeIfPresent(id) { _, r -> if (r.revokedAt == null) r.copy(revokedAt = now).also { changed = true } else r }
        return changed
    }

    override suspend fun revokeFamily(familyId: String, now: Instant) {
        byId.replaceAll { _, r -> if (r.familyId == familyId && r.revokedAt == null) r.copy(revokedAt = now) else r }
    }

    override suspend fun revokeAllForUser(userId: String, now: Instant) {
        byId.values.filter { it.userId == userId && it.revokedAt == null }.forEach { byId[it.id] = it.copy(revokedAt = now) }
    }
}
