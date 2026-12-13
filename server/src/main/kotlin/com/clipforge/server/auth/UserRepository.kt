package com.clipforge.server.auth

import java.util.concurrent.ConcurrentHashMap

/**
 * Where users are stored. The rest of the code only knows this interface, so later we
 * can swap the in-memory version for a real database without touching the service.
 */
interface UserRepository {
    fun findByEmail(email: String): User?
}

/** Keeps users in memory. Fine for learning; everything is lost when the server stops. */
class InMemoryUserRepository(users: List<User> = emptyList()) : UserRepository {

    private val usersByEmail = ConcurrentHashMap<String, User>().apply {
        users.forEach { put(it.email.lowercase(), it) }
    }

    override fun findByEmail(email: String): User? = usersByEmail[email.lowercase()]

    companion object {
        const val DEMO_EMAIL = "demo@clipforge.ai"
        const val DEMO_PASSWORD = "Clipforge@123"

        /** One ready-made account so you can try the login API straight away. */
        fun withDemoUser(hasher: PasswordHasher) = InMemoryUserRepository(
            listOf(
                User(
                    id = "usr_demo_001",
                    name = "Demo Creator",
                    email = DEMO_EMAIL,
                    passwordHash = hasher.hash(DEMO_PASSWORD),
                ),
            ),
        )
    }
}
