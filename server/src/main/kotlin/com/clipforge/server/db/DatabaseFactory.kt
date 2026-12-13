package com.clipforge.server.db

import com.clipforge.server.config.DatabaseConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.slf4j.LoggerFactory

/**
 * Connects the server to the database. Called once at startup:
 *
 * 1. Opens a **connection pool** (HikariCP): a few database connections kept open and
 *    reused, because opening a new one for every request is slow.
 * 2. Runs **migrations** (Flyway): creates or updates the tables from the SQL files in
 *    `resources/db/migration`, so the database always matches what the code expects.
 * 3. Hands the pool to **Exposed**, the library we use to write queries in Kotlin.
 */
class DatabaseFactory(private val config: DatabaseConfig) {

    private val log = LoggerFactory.getLogger(DatabaseFactory::class.java)

    lateinit var dataSource: HikariDataSource
        private set

    fun connect(): Database {
        log.info("Connecting to database at {}", config.url)
        dataSource = HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = config.url
                username = config.user
                password = config.password
                maximumPoolSize = config.maxPoolSize
                poolName = "clipforge-db"
            },
        )

        val migrations = Flyway.configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration")
            .load()
            .migrate()
        log.info("Database ready: {} new migration(s) applied", migrations.migrationsExecuted)

        return Database.connect(dataSource)
    }

    /** Closes all connections. Called when the server stops. */
    fun close() {
        if (::dataSource.isInitialized) dataSource.close()
    }
}

/**
 * Runs database code inside a transaction, on a thread meant for slow I/O work.
 *
 * JDBC calls block the thread until the database answers, so we move them to
 * [Dispatchers.IO] and keep the server's own threads free for other requests.
 * A **transaction** means: either everything inside succeeds, or nothing is saved.
 */
suspend fun <T> Database.query(block: JdbcTransaction.() -> T): T =
    withContext(Dispatchers.IO) { transaction(this@query) { block() } }
