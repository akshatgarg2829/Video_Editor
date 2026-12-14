package com.clipforge.server.auth

import java.util.concurrent.ConcurrentHashMap

/**
 * Where users are stored. The rest of the code only knows this interface, so the storage
 * can change (memory, PostgreSQL, ...) without touching [AuthService].
 *
 * The functions are `suspend` because a real database answers after a short wait.
 */
interface UserRepository {
    suspend fun findByEmail(email: String): User?

    suspend fun findById(id: String): User?

    /**
     * Saves a new user. Emails are stored in lowercase.
     * @throws EmailAlreadyRegisteredException if the email is already used.
     */
    suspend fun create(user: User): User
}

/** Thrown by [UserRepository.create] when an account with that email exists. */
class EmailAlreadyRegisteredException(email: String) : Exception("Email already registered: $email")

/** Keeps users in memory. Used by fast unit tests; everything is lost when it's gone. */
class InMemoryUserRepository(users: List<User> = emptyList()) : UserRepository {

    private val usersByEmail = ConcurrentHashMap<String, User>().apply {
        users.forEach { put(it.email.lowercase(), it) }
    }

    override suspend fun findByEmail(email: String): User? = usersByEmail[email.lowercase()]

    override suspend fun findById(id: String): User? = usersByEmail.values.firstOrNull { it.id == id }

    /** Test helper: simulates an account being deleted. */
    fun delete(id: String) {
        usersByEmail.values.removeIf { it.id == id }
    }

    override suspend fun create(user: User): User {
        val stored = user.copy(email = user.email.lowercase())
        if (usersByEmail.putIfAbsent(stored.email, stored) != null) {
            throw EmailAlreadyRegisteredException(stored.email)
        }
        return stored
    }
}
