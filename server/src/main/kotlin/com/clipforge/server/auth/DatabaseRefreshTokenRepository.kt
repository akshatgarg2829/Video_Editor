package com.clipforge.server.auth

import com.clipforge.server.db.RefreshTokensTable
import com.clipforge.server.db.query
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Stores refresh tokens in the `refresh_tokens` table. */
class DatabaseRefreshTokenRepository(private val db: Database) : RefreshTokenRepository {

    // SQL: INSERT INTO refresh_tokens (...) VALUES (...)
    override suspend fun create(record: RefreshTokenRecord) {
        db.query {
            RefreshTokensTable.insert {
                it[id] = record.id
                it[userId] = record.userId
                it[familyId] = record.familyId
                it[tokenHash] = record.tokenHash
                it[expiresAt] = record.expiresAt.toUtc()
                it[createdAt] = OffsetDateTime.now(ZoneOffset.UTC)
                it[revokedAt] = record.revokedAt?.toUtc()
            }
        }
    }

    // SQL: SELECT * FROM refresh_tokens WHERE token_hash = ? LIMIT 1
    override suspend fun findByHash(tokenHash: String): RefreshTokenRecord? = db.query {
        RefreshTokensTable.selectAll()
            .where { RefreshTokensTable.tokenHash eq tokenHash }
            .limit(1)
            .map {
                RefreshTokenRecord(
                    id = it[RefreshTokensTable.id],
                    userId = it[RefreshTokensTable.userId],
                    familyId = it[RefreshTokensTable.familyId],
                    tokenHash = it[RefreshTokensTable.tokenHash],
                    expiresAt = it[RefreshTokensTable.expiresAt].toInstant(),
                    revokedAt = it[RefreshTokensTable.revokedAt]?.toInstant(),
                )
            }
            .singleOrNull()
    }

    // SQL: UPDATE refresh_tokens SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL
    // The "AND revoked_at IS NULL" makes this safe when two requests arrive together:
    // the database lets only one of them change the row, and the other sees 0 rows changed.
    override suspend fun revokeIfActive(id: String, now: Instant): Boolean = db.query {
        RefreshTokensTable.update({ (RefreshTokensTable.id eq id) and RefreshTokensTable.revokedAt.isNull() }) {
            it[revokedAt] = now.toUtc()
        } == 1
    }

    // SQL: UPDATE refresh_tokens SET revoked_at = ? WHERE family_id = ? AND revoked_at IS NULL
    override suspend fun revokeFamily(familyId: String, now: Instant) {
        db.query {
            RefreshTokensTable.update({ (RefreshTokensTable.familyId eq familyId) and RefreshTokensTable.revokedAt.isNull() }) {
                it[revokedAt] = now.toUtc()
            }
        }
    }

    private fun Instant.toUtc(): OffsetDateTime = atOffset(ZoneOffset.UTC)

    override suspend fun revokeAllForUser(userId: String, now: Instant) {
        db.query {
            RefreshTokensTable.update({ (RefreshTokensTable.userId eq userId) and RefreshTokensTable.revokedAt.isNull() }) {
                it[revokedAt] = now.atOffset(ZoneOffset.UTC)
            }
        }
    }
}
