package com.clipforge.server.db

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

/**
 * Kotlin description of the `users` table, so we can write queries like
 * `UsersTable.selectAll().where { UsersTable.email eq "a@b.co" }` instead of SQL strings.
 *
 * It must match `V1__create_users.sql`. The SQL file *creates* the table; this object
 * only *describes* it for Exposed.
 */
object UsersTable : Table("users") {
    val id = varchar("id", 40)
    val name = varchar("name", 100)
    val email = varchar("email", 254)
    val passwordHash = varchar("password_hash", 100)
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(id)
}

/** Kotlin description of the `refresh_tokens` table (created by `V2__create_refresh_tokens.sql`). */
object RefreshTokensTable : Table("refresh_tokens") {
    val id = varchar("id", 40)
    val userId = varchar("user_id", 40)
    val familyId = varchar("family_id", 40)
    val tokenHash = varchar("token_hash", 64)
    val expiresAt = timestampWithTimeZone("expires_at")
    val createdAt = timestampWithTimeZone("created_at")
    val revokedAt = timestampWithTimeZone("revoked_at").nullable()

    override val primaryKey = PrimaryKey(id)
}

/** Kotlin description of the `projects` table (created by `V3__create_projects.sql`). */
object ProjectsTable : Table("projects") {
    val id = varchar("id", 40)
    val userId = varchar("user_id", 40)
    val title = varchar("title", 120)
    val type = varchar("type", 20)
    val status = varchar("status", 20)
    val aspectRatio = varchar("aspect_ratio", 20)
    val durationSeconds = integer("duration_seconds")
    val sourceDurationSeconds = integer("source_duration_seconds")
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")

    override val primaryKey = PrimaryKey(id)
}
