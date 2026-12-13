package com.clipforge.server.plugins

import com.clipforge.server.config.AppConfig
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import kotlin.time.Duration.Companion.seconds

/** Name used to attach the login limit to the login route. */
val LoginRateLimit = RateLimitName("login")

/**
 * Allows only a few login attempts per client address per time window, so nobody can
 * try thousands of passwords. Extra attempts get HTTP 429 "Too Many Requests".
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
    }
}
