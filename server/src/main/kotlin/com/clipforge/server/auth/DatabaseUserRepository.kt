package com.clipforge.server.auth

import com.clipforge.server.db.UsersTable
import com.clipforge.server.db.query
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.update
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

    // SQL: SELECT * FROM users WHERE id = ? LIMIT 1
    override suspend fun findById(id: String): User? = db.query {
        UsersTable.selectAll()
            .where { UsersTable.id eq id }
            .limit(1)
            .map { it.toUser() }
            .singleOrNull()
    }

    // SQL: INSERT INTO users (id, name, email, password_hash, created_at) VALUES (?, ?, ?, ?, ?)
    override suspend fun create(user: User): User {
        val stored = user.copy(email = user.email.lowercase())
        try {
            db.query {
                UsersTable.insert {
                    it[id] = stored.id
                    it[name] = stored.name
                    it[email] = stored.email
                    it[passwordHash] = stored.passwordHash
                    it[createdAt] = OffsetDateTime.now(clock)
                }
            }
        } catch (e: ExposedSQLException) {
            // The UNIQUE rule on users.email refused the row: someone already has this email.
            // This also covers two sign-ups with the same email arriving at the same moment.
            if (e.sqlState == UNIQUE_VIOLATION) throw EmailAlreadyRegisteredException(stored.email)
            throw e
        }
        return stored
    }

    private companion object {
        /** Standard SQL error code for "this value must be unique but already exists". */
        const val UNIQUE_VIOLATION = "23505"
    }

    /** One row of the table → our [User] model. */
    private fun ResultRow.toUser() = User(
        id = this[UsersTable.id],
        name = this[UsersTable.name],
        email = this[UsersTable.email],
        passwordHash = this[UsersTable.passwordHash],
    )

    override suspend fun updateName(id: String, name: String): Boolean = db.query {
        UsersTable.update({ UsersTable.id eq id }) { it[UsersTable.name] = name } > 0
    }

    override suspend fun updatePasswordHash(id: String, passwordHash: String): Boolean = db.query {
        UsersTable.update({ UsersTable.id eq id }) { it[UsersTable.passwordHash] = passwordHash } > 0
    }

    override suspend fun deleteAccount(id: String): Boolean = db.query {
        UsersTable.deleteWhere { UsersTable.id eq id } > 0
    }
}
