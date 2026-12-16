package com.clipforge.server.captions

import com.clipforge.server.auth.DatabaseUserRepository
import com.clipforge.server.auth.User
import com.clipforge.server.db.DatabaseFactory
import com.clipforge.server.db.TestDatabase
import com.clipforge.server.media.DatabaseMediaRepository
import com.clipforge.server.media.Media
import com.clipforge.server.media.MediaStatus
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Runs the V7 migration and the real captions SQL against an in-memory database. */
class DatabaseCaptionRepositoryTest {

    private val factory = DatabaseFactory(TestDatabase.config())
    private val database = factory.connect()
    private val repository = DatabaseCaptionRepository(database)
    private val now = Instant.parse("2026-01-01T00:00:00Z")

    @BeforeTest
    fun addUsersAndVideo() = runBlocking<Unit> {
        // caption_tracks points at a real user and a real video (foreign keys).
        val users = DatabaseUserRepository(database)
        users.create(User("usr_1", "Asha", "asha@clipforge.ai", "hash"))
        users.create(User("usr_2", "Ravi", "ravi@clipforge.ai", "hash"))
        DatabaseMediaRepository(database).create(
            Media("med_1", "usr_1", "edit.mp4", "video/mp4", 100, 10, "media/usr_1/med_1", MediaStatus.Ready, now, now),
        )
    }

    @AfterTest
    fun tearDown() = factory.close()

    private val first = Transcript("en", listOf(CaptionSegment(0, 1000, "One"), CaptionSegment(1000, 2000, "Two"), CaptionSegment(2000, 3000, "Three")))

    @Test
    fun `saved captions come back in order`() = runBlocking<Unit> {
        repository.save("usr_1", "med_1", first, now)
        assertEquals(first, repository.find("usr_1", "med_1"))
    }

    @Test
    fun `saving again replaces the old lines`() = runBlocking<Unit> {
        repository.save("usr_1", "med_1", first, now)
        val second = Transcript("hi", listOf(CaptionSegment(0, 500, "Namaste")))
        repository.save("usr_1", "med_1", second, now)
        assertEquals(second, repository.find("usr_1", "med_1"))
    }

    @Test
    fun `another user's captions and missing ones are not found`() = runBlocking<Unit> {
        repository.save("usr_1", "med_1", first, now)
        assertNull(repository.find("usr_2", "med_1"))
        assertNull(repository.find("usr_1", "med_404"))
    }
}
