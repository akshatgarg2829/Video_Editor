package com.clipforge.server.auth

import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The refresh-token rules: rotation, expiry, reuse detection and logout. */
class RefreshTokenServiceTest {

    /** A clock the test can move forward. */
    private class TestClock(var now: Instant) : Clock() {
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
    }

    private val clock = TestClock(Instant.parse("2026-01-01T00:00:00Z"))
    private val repo = InMemoryRefreshTokenRepository()
    private val service = RefreshTokenService(repo, clock, ttlSeconds = 30L * 24 * 3600)

    @Test
    fun `stores only a hash of the token`() = runBlocking<Unit> {
        val issued = service.issueNew("u1")

        val stored = repo.all.single()
        assertNotEquals(issued.token, stored.tokenHash)
        assertEquals(RefreshTokenService.hash(issued.token), stored.tokenHash)
        assertEquals(64, stored.tokenHash.length)
    }

    @Test
    fun `every token is different`() = runBlocking<Unit> {
        val tokens = (1..20).map { service.issueNew("u1").token }.toSet()

        assertEquals(20, tokens.size)
    }

    @Test
    fun `rotating gives a new token for the same user and uses up the old one`() = runBlocking<Unit> {
        val first = service.issueNew("u1")

        val result = assertIs<RefreshTokenService.RotateResult.Success>(service.rotate(first.token))

        assertEquals("u1", result.userId)
        assertNotEquals(first.token, result.next.token)
        assertTrue(repo.all.first { it.tokenHash == RefreshTokenService.hash(first.token) }.revokedAt != null)
    }

    @Test
    fun `the new token keeps working, one rotation after another`() = runBlocking<Unit> {
        var token = service.issueNew("u1").token
        repeat(5) {
            clock.now = clock.now.plusSeconds(3600)
            token = assertIs<RefreshTokenService.RotateResult.Success>(service.rotate(token)).next.token
        }
    }

    @Test
    fun `an unknown token is refused`() = runBlocking<Unit> {
        assertEquals(RefreshTokenService.RotateResult.Invalid, service.rotate("made-up"))
    }

    @Test
    fun `an expired token is refused`() = runBlocking<Unit> {
        val first = service.issueNew("u1")
        clock.now = clock.now.plusSeconds(30L * 24 * 3600)

        assertEquals(RefreshTokenService.RotateResult.Invalid, service.rotate(first.token))
    }

    @Test
    fun `using it keeps the login alive past the first 30 days`() = runBlocking<Unit> {
        var token = service.issueNew("u1").token
        repeat(3) {
            clock.now = clock.now.plusSeconds(20L * 24 * 3600) // every 20 days, 60 days in total
            token = assertIs<RefreshTokenService.RotateResult.Success>(service.rotate(token)).next.token
        }
    }

    @Test
    fun `reusing an old token ends the whole login, including the newest token`() = runBlocking<Unit> {
        val first = service.issueNew("u1")
        val second = assertIs<RefreshTokenService.RotateResult.Success>(service.rotate(first.token)).next

        // Someone replays the first token (e.g. a stolen copy).
        assertEquals(RefreshTokenService.RotateResult.Invalid, service.rotate(first.token))

        // The real owner's newest token is cancelled too, so the thief gets nothing.
        assertEquals(RefreshTokenService.RotateResult.Invalid, service.rotate(second.token))
    }

    @Test
    fun `reuse only ends that login, not the user's other devices`() = runBlocking<Unit> {
        val phone = service.issueNew("u1")
        val tablet = service.issueNew("u1")
        service.rotate(phone.token)
        service.rotate(phone.token) // reuse on the phone's login

        assertIs<RefreshTokenService.RotateResult.Success>(service.rotate(tablet.token))
    }

    @Test
    fun `logout ends the login and ignores unknown tokens`() = runBlocking<Unit> {
        val first = service.issueNew("u1")

        service.revoke("made-up")
        service.revoke(first.token)

        assertEquals(RefreshTokenService.RotateResult.Invalid, service.rotate(first.token))
    }
}
