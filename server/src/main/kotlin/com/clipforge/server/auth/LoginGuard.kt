package com.clipforge.server.auth

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Stops password guessing against one account, whichever addresses the guesses come from.
 *
 * The per-address limit (RateLimits.kt) can't do that alone: many users share an address on mobile
 * networks, so it has to be generous, and an attacker can use many addresses. This counts **failed**
 * logins per email: after [maxFailures] within [window], that email can't log in with a password
 * until the oldest failure is older than [window]. A successful login clears the count.
 *
 * Kept in memory: a restart clears it, and with several servers each counts on its own (fine for
 * one server; move it to the database or Redis when running more).
 */
class LoginGuard(
    private val maxFailures: Int = 10,
    private val window: Duration = Duration.ofMinutes(15),
    private val clock: Clock = Clock.systemUTC(),
) {
    private val failures = ConcurrentHashMap<String, ArrayDeque<Instant>>()

    /** True when [email] has failed too often lately. */
    fun isLocked(email: String): Boolean {
        val list = failures[email] ?: return false
        synchronized(list) {
            prune(list)
            return list.size >= maxFailures
        }
    }

    fun failed(email: String) {
        val list = failures.computeIfAbsent(email) { ArrayDeque() }
        synchronized(list) {
            prune(list)
            list.addLast(clock.instant())
        }
        if (failures.size > MAX_TRACKED) failures.entries.removeIf { (_, l) -> synchronized(l) { prune(l); l.isEmpty() } }
    }

    fun succeeded(email: String) {
        failures.remove(email)
    }

    private fun prune(list: ArrayDeque<Instant>) {
        val oldest = clock.instant().minus(window)
        while (list.isNotEmpty() && list.first().isBefore(oldest)) list.removeFirst()
    }

    private companion object {
        /** Cleans up old entries now and then, so lots of made-up emails can't fill the memory. */
        const val MAX_TRACKED = 50_000
    }
}
