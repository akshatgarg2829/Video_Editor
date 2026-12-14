package com.clipforge.server.auth

import com.clipforge.server.db.DatabaseFactory
import com.clipforge.server.db.TestDatabase
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs the V2 migration and the real refresh-token SQL against an in-memory database. */
class DatabaseRefreshTokenRepositoryTest {

    private val factory = DatabaseFactory(TestDatabase.config())
    private val database = factory.connect()
    private val repository = DatabaseRefreshTokenRepository(database)
    private val now = Instant.parse("2026-01-01T00:00:00Z")

    @BeforeTest
    fun addUser() = runBlocking<Unit> {
        // refresh_tokens.user_id must point at a real user (foreign key).
        DatabaseUserRepository(database).create(User("usr_1", "Asha", "asha@clipforge.ai", "hash"))
    }

    @AfterTest
    fun tearDown() = factory.close()

    private fun record(id: String, family: String = "fam_1") =
        RefreshTokenRecord(id, "usr_1", family, "hash-$id", expiresAt = now.plusSeconds(3600))

    @Test
    fun `a saved token can be found by its hash`() = runBlocking<Unit> {
        repository.create(record("rt_1"))

        val found = repository.findByHash("hash-rt_1")

        assertEquals(record("rt_1"), found)
        assertNull(repository.findByHash("hash-unknown"))
    }

    @Test
    fun `a token can be used up only once`() = runBlocking<Unit> {
        repository.create(record("rt_1"))

        assertTrue(repository.revokeIfActive("rt_1", now))
        assertFalse(repository.revokeIfActive("rt_1", now))
        assertEquals(now, repository.findByHash("hash-rt_1")!!.revokedAt)
    }

    @Test
    fun `revoking a family cancels only that family`() = runBlocking<Unit> {
        repository.create(record("rt_1", family = "fam_1"))
        repository.create(record("rt_2", family = "fam_1"))
        repository.create(record("rt_3", family = "fam_2"))

        repository.revokeFamily("fam_1", now)

        assertEquals(now, repository.findByHash("hash-rt_1")!!.revokedAt)
        assertEquals(now, repository.findByHash("hash-rt_2")!!.revokedAt)
        assertNull(repository.findByHash("hash-rt_3")!!.revokedAt)
    }
}
