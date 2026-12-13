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
