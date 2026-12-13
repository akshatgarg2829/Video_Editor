package com.clipforge.server.db

import com.clipforge.server.config.DatabaseConfig
import java.util.UUID

/**
 * A fresh, empty database for each test, held in memory by H2 (nothing to install).
 * MODE=PostgreSQL makes H2 behave like PostgreSQL, so the same migration files run on both.
 */
object TestDatabase {
    fun config() = DatabaseConfig(
        url = "jdbc:h2:mem:test-${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;" +
            "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        user = "sa",
        password = "",
        maxPoolSize = 2,
    )
}
