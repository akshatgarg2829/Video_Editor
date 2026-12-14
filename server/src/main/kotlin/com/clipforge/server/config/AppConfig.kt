package com.clipforge.server.config

import org.slf4j.LoggerFactory

/**
 * All server settings in one place. Values come from environment variables so the
 * same build can run on your laptop and on a real server with different secrets.
 */
data class AppConfig(
    val host: String,
    val port: Int,
    val jwt: JwtConfig,
    val loginRateLimit: RateLimitConfig,
    val database: DatabaseConfig,
) {
    companion object {
        /** A secret that is only safe on your own machine. Never use it in production. */
        const val DEV_JWT_SECRET = "dev-only-secret-change-me-in-production-please"

        private val log = LoggerFactory.getLogger(AppConfig::class.java)

        fun fromEnvironment(env: Map<String, String> = System.getenv()): AppConfig {
            val secret = env["JWT_SECRET"] ?: DEV_JWT_SECRET.also {
                log.warn("JWT_SECRET is not set: using the development secret. Set it before deploying.")
            }
            return AppConfig(
                host = env["HOST"] ?: "0.0.0.0",
                port = env["PORT"]?.toIntOrNull() ?: 8080,
                jwt = JwtConfig(
                    secret = secret,
                    issuer = env["JWT_ISSUER"] ?: "clipforge-api",
                    audience = env["JWT_AUDIENCE"] ?: "clipforge-app",
                    accessTokenTtlSeconds = env["JWT_TTL_SECONDS"]?.toLongOrNull() ?: 3600,
                    refreshTokenTtlSeconds = env["REFRESH_TTL_SECONDS"]?.toLongOrNull() ?: JwtConfig.THIRTY_DAYS,
                ),
                loginRateLimit = RateLimitConfig(
                    maxAttempts = env["LOGIN_MAX_ATTEMPTS"]?.toIntOrNull() ?: 5,
                    perSeconds = env["LOGIN_WINDOW_SECONDS"]?.toLongOrNull() ?: 60,
                ),
                // Defaults match the local setup in server/README.md (database and user "clipforge").
                database = DatabaseConfig(
                    url = env["DATABASE_URL"] ?: "jdbc:postgresql://localhost:5432/clipforge",
                    user = env["DATABASE_USER"] ?: "clipforge",
                    password = env["DATABASE_PASSWORD"] ?: "clipforge",
                    maxPoolSize = env["DATABASE_POOL_SIZE"]?.toIntOrNull() ?: 10,
                ),
            )
        }
    }
}

/** Settings for the tokens the login API hands out. */
data class JwtConfig(
    val secret: String,
    val issuer: String,
    val audience: String,
    /** How long an access token (JWT) works. Short, because it can't be cancelled. */
    val accessTokenTtlSeconds: Long,
    /** How long a refresh token works. Each refresh starts this countdown again. */
    val refreshTokenTtlSeconds: Long = THIRTY_DAYS,
) {
    companion object {
        const val THIRTY_DAYS = 30L * 24 * 60 * 60
    }
}

/** How many login attempts one client may make in a time window. */
data class RateLimitConfig(
    val maxAttempts: Int,
    val perSeconds: Long,
)

/** Where the database is and how to log in to it. */
data class DatabaseConfig(
    /** JDBC address: "jdbc:<database type>://<host>:<port>/<database name>". */
    val url: String,
    val user: String,
    val password: String,
    /** How many connections the server keeps open and reuses. */
    val maxPoolSize: Int,
)
