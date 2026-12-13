package com.clipforge.server.auth

import com.clipforge.server.db.DatabaseFactory
import com.clipforge.server.db.TestDatabase
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * Runs the real migrations and real SQL queries against an in-memory database.
 * Checks that the table, the Kotlin description of it and the queries all match.
 */
class DatabaseUserRepositoryTest {

    private val factory = DatabaseFactory(TestDatabase.config())
    private val repository = DatabaseUserRepository(factory.connect())

    @AfterTest
    fun tearDown() = factory.close()

    private val asha = User("usr_1", "Asha Rao", "Asha@ClipForge.ai", "hash-1")

    @Test
    fun `saved user can be found again by email`() = runBlocking<Unit> {
        repository.create(asha)

        val found = repository.findByEmail("asha@clipforge.ai")

        assertEquals(asha.copy(email = "asha@clipforge.ai"), found)
    }

    @Test
    fun `email lookup ignores upper and lower case`() = runBlocking<Unit> {
        repository.create(asha)

        assertEquals("usr_1", repository.findByEmail("ASHA@CLIPFORGE.AI")?.id)
    }

    @Test
    fun `saved user can be found by id`() = runBlocking<Unit> {
        repository.create(asha)

        assertEquals("Asha Rao", repository.findById("usr_1")?.name)
        assertNull(repository.findById("usr_unknown"))
    }

    @Test
    fun `unknown email finds nobody`() = runBlocking<Unit> {
        assertNull(repository.findByEmail("nobody@clipforge.ai"))
    }

    @Test
    fun `the database refuses a second account with the same email`() = runBlocking<Unit> {
        repository.create(asha)

        assertFailsWith<EmailAlreadyRegisteredException> {
            repository.create(asha.copy(id = "usr_2", email = "ASHA@clipforge.ai"))
        }
    }

    @Test
    fun `demo account is created once, however often the server starts`() = runBlocking<Unit> {
        val hasher = BCryptPasswordHasher(cost = 4)

        DemoUser.ensureExists(repository, hasher)
        DemoUser.ensureExists(repository, hasher) // second start: must not fail or duplicate

        val demo = repository.findByEmail(DemoUser.EMAIL)
        assertEquals(DemoUser.ID, demo?.id)
    }
}
