package com.clipforge.server.plugins

import com.clipforge.server.config.AppConfig
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import kotlin.time.Duration.Companion.seconds

/** Names used to attach the limits to the login and sign-up routes. */
val LoginRateLimit = RateLimitName("login")
val RegisterRateLimit = RateLimitName("register")
val RefreshRateLimit = RateLimitName("refresh")

/** Refreshing is normal app behaviour (once an hour per device), so it gets a looser limit. */
private const val REFRESH_MAX_PER_MINUTE = 30

/**
 * Allows only a few attempts per client address per time window: on login so nobody can
 * try thousands of passwords, on sign-up so nobody can create thousands of accounts.
 * Extra attempts get HTTP 429 "Too Many Requests". Each route has its own counter.
 */
fun Application.configureRateLimits(config: AppConfig) {
    install(RateLimit) {
        register(LoginRateLimit) {
            rateLimiter(
                limit = config.loginRateLimit.maxAttempts,
                refillPeriod = config.loginRateLimit.perSeconds.seconds,
            )
            requestKey { call -> call.request.origin.remoteHost }
        }
        register(RegisterRateLimit) {
            rateLimiter(
                limit = config.loginRateLimit.maxAttempts,
                refillPeriod = config.loginRateLimit.perSeconds.seconds,
            )
            requestKey { call -> call.request.origin.remoteHost }
        }
        register(RefreshRateLimit) {
            rateLimiter(limit = REFRESH_MAX_PER_MINUTE, refillPeriod = 60.seconds)
            requestKey { call -> call.request.origin.remoteHost }
        }
    }
}
