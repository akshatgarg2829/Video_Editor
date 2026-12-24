package com.clipforge.server.auth

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LoginGuardTest {
    private class MovableClock(var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant() = now
    }

    @Test
    fun `an email is locked after too many failures, and unlocked when they're old`() {
        val clock = MovableClock(Instant.parse("2026-01-01T00:00:00Z"))
        val guard = LoginGuard(maxFailures = 3, window = Duration.ofMinutes(15), clock = clock)
        repeat(2) { guard.failed("a@x.com") }
        assertFalse(guard.isLocked("a@x.com"))
        guard.failed("a@x.com")
        assertTrue(guard.isLocked("a@x.com"))
        assertFalse(guard.isLocked("b@x.com"), "other accounts are not affected")
        clock.now = clock.now.plus(Duration.ofMinutes(16))
        assertFalse(guard.isLocked("a@x.com"))
    }

    @Test
    fun `a successful login clears the count`() {
        val guard = LoginGuard(maxFailures = 2)
        guard.failed("a@x.com")
        guard.succeeded("a@x.com")
        guard.failed("a@x.com")
        assertFalse(guard.isLocked("a@x.com"))
    }
}
