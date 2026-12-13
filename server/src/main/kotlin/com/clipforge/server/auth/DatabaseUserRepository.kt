package com.clipforge.server.auth

import com.clipforge.server.db.UsersTable
import com.clipforge.server.db.query
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.time.Clock
import java.time.OffsetDateTime

/** Stores users in the `users` table of the database. */
class DatabaseUserRepository(
    private val db: Database,
    private val clock: Clock = Clock.systemUTC(),
) : UserRepository {

    // SQL: SELECT * FROM users WHERE email = ? LIMIT 1
    override suspend fun findByEmail(email: String): User? = db.query {
        UsersTable.selectAll()
            .where { UsersTable.email eq email.lowercase() }
            .limit(1)
            .map { it.toUser() }
            .singleOrNull()
    }

    // SQL: INSERT INTO users (id, name, email, password_hash, created_at) VALUES (?, ?, ?, ?, ?)
    override suspend fun create(user: User): User = db.query {
        val stored = user.copy(email = user.email.lowercase())
        UsersTable.insert {
            it[id] = stored.id
            it[name] = stored.name
            it[email] = stored.email
            it[passwordHash] = stored.passwordHash
            it[createdAt] = OffsetDateTime.now(clock)
        }
        stored
    }

    /** One row of the table → our [User] model. */
    private fun ResultRow.toUser() = User(
        id = this[UsersTable.id],
        name = this[UsersTable.name],
        email = this[UsersTable.email],
        passwordHash = this[UsersTable.passwordHash],
    )
}
