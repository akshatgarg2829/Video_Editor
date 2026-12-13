package com.clipforge.server.auth

import org.slf4j.LoggerFactory

/** The ready-made account for trying the app: demo@clipforge.ai / Clipforge@123. */
object DemoUser {
    const val ID = "usr_demo_001"
    const val NAME = "Demo Creator"
    const val EMAIL = "demo@clipforge.ai"
    const val PASSWORD = "Clipforge@123"

    private val log = LoggerFactory.getLogger(DemoUser::class.java)

    /** Adds the demo account if it isn't in the database yet. Safe to run on every start. */
    suspend fun ensureExists(users: UserRepository, hasher: PasswordHasher) {
        if (users.findByEmail(EMAIL) != null) return
        users.create(User(id = ID, name = NAME, email = EMAIL, passwordHash = hasher.hash(PASSWORD)))
        log.info("Created the demo account {}", EMAIL)
    }
}
