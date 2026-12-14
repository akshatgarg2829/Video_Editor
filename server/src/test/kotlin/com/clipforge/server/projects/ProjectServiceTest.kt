package com.clipforge.server.projects

import com.clipforge.server.auth.DatabaseUserRepository
import com.clipforge.server.auth.User
import com.clipforge.server.db.DatabaseFactory
import com.clipforge.server.db.TestDatabase
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The project rules, with the real SQL running against an in-memory database. */
class ProjectServiceTest {

    private class TestClock(var now: Instant) : Clock() {
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
    }

    private val factory = DatabaseFactory(TestDatabase.config())
    private val database = factory.connect()
    private val clock = TestClock(Instant.parse("2026-12-01T10:00:00Z"))
    private var nextId = 1
    private val service = ProjectService(DatabaseProjectRepository(database), clock, newProjectId = { "prj_${nextId++}" })

    @BeforeTest
    fun addUsers() = runBlocking<Unit> {
        val users = DatabaseUserRepository(database)
        users.create(User("usr_asha", "Asha", "asha@clipforge.ai", "hash"))
        users.create(User("usr_ravi", "Ravi", "ravi@clipforge.ai", "hash"))
    }

    @AfterTest
    fun tearDown() = factory.close()

    private fun request(title: String = "My vlog", source: Int = 600) =
        CreateProjectRequest(title = title, type = ProjectType.YouTube, sourceDurationSeconds = source)

    private suspend fun create(userId: String = "usr_asha", request: CreateProjectRequest = request()) =
        assertIs<ProjectResult.Success>(service.create(userId, request)).project

    @Test
    fun `creating a project fills in sensible defaults`() = runBlocking<Unit> {
        val project = create(request = request(title = "  My vlog  "))

        assertEquals("prj_1", project.id)
        assertEquals("My vlog", project.title)
        assertEquals(ProjectStatus.Draft, project.status)
        assertEquals(AspectRatio.Landscape, project.aspectRatio)
        assertEquals(600, project.durationSeconds)
        assertEquals("2026-12-01T10:00:00Z", project.createdAt)
        assertEquals(project.createdAt, project.updatedAt)
    }

    @Test
    fun `the list shows only my projects, most recently changed first`() = runBlocking<Unit> {
        create(request = request("First"))
        clock.now = clock.now.plusSeconds(60)
        create(request = request("Second"))
        create(userId = "usr_ravi", request = request("Ravi's"))
        clock.now = clock.now.plusSeconds(60)
        service.update("usr_asha", "prj_1", UpdateProjectRequest(status = ProjectStatus.Editing))

        assertEquals(listOf("First", "Second"), service.list("usr_asha").map { it.title })
        assertEquals(listOf("Ravi's"), service.list("usr_ravi").map { it.title })
    }

    @Test
    fun `nobody can read another user's project`() = runBlocking<Unit> {
        val mine = create()

        assertNull(service.get("usr_ravi", mine.id))
        assertEquals(mine, service.get("usr_asha", mine.id))
    }

    @Test
    fun `patch changes only the fields that are sent`() = runBlocking<Unit> {
        val project = create()
        clock.now = clock.now.plusSeconds(300)

        val updated = assertIs<ProjectResult.Success>(
            service.update("usr_asha", project.id, UpdateProjectRequest(status = ProjectStatus.Ready, durationSeconds = 58)),
        ).project

        assertEquals(ProjectStatus.Ready, updated.status)
        assertEquals(58, updated.durationSeconds)
        assertEquals("My vlog", updated.title)
        assertEquals("2026-12-01T10:05:00Z", updated.updatedAt)
        assertEquals(updated, service.get("usr_asha", project.id))
    }

    @Test
    fun `nobody can change or delete another user's project`() = runBlocking<Unit> {
        val mine = create()

        assertEquals(ProjectResult.NotFound, service.update("usr_ravi", mine.id, UpdateProjectRequest(title = "Hacked")))
        assertFalse(service.delete("usr_ravi", mine.id))
        assertEquals("My vlog", service.get("usr_asha", mine.id)?.title)
    }

    @Test
    fun `invalid fields are reported per field`() = runBlocking<Unit> {
        val result = service.create("usr_asha", CreateProjectRequest(" ", ProjectType.Gaming, sourceDurationSeconds = -5))

        val invalid = assertIs<ProjectResult.InvalidInput>(result)
        assertEquals(setOf("title", "sourceDurationSeconds", "durationSeconds"), invalid.fieldErrors.keys)
        assertTrue(service.list("usr_asha").isEmpty())
    }

    @Test
    fun `a title longer than the column is refused`() = runBlocking<Unit> {
        val result = service.create("usr_asha", request(title = "x".repeat(121)))

        assertIs<ProjectResult.InvalidInput>(result)
    }

    @Test
    fun `deleting removes it`() = runBlocking<Unit> {
        val project = create()

        assertTrue(service.delete("usr_asha", project.id))
        assertNull(service.get("usr_asha", project.id))
        assertFalse(service.delete("usr_asha", project.id))
    }

    @Test
    fun `the demo account gets sample projects once`() = runBlocking<Unit> {
        DatabaseUserRepository(database).create(User(com.clipforge.server.auth.DemoUser.ID, "Demo", "demo@clipforge.ai", "hash"))
        val repository = DatabaseProjectRepository(database)

        DemoProjects.ensureExist(repository, clock)
        DemoProjects.ensureExist(repository, clock)

        val titles = repository.listForUser(com.clipforge.server.auth.DemoUser.ID).map { it.title }
        assertEquals(6, titles.size)
        assertEquals("Morning Routine Vlog", titles.first()) // changed 10 minutes ago: newest
    }
}
