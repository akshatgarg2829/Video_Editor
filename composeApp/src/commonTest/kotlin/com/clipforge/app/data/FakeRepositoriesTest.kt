package com.clipforge.app.data

import app.cash.turbine.test
import com.clipforge.app.data.fake.FakeAuthRepository
import com.clipforge.app.data.fake.FakeEditJobRepository
import com.clipforge.app.data.fake.FakeMediaRepository
import com.clipforge.app.data.fake.InMemoryProjectRepository
import com.clipforge.app.data.sample.SampleData
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.domain.usecase.DefaultEditSettingsUseCase
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.testutil.project
import com.clipforge.app.testutil.sampleMedia
import com.clipforge.app.testutil.sampleVideo
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlinx.coroutines.flow.first
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FakeAuthRepositoryTest {
    @Test fun loginSignsInAndLogoutSignsOut() = runTest {
        val auth = FakeAuthRepository(latencyMs = 0)
        assertNull(auth.currentUser.value)
        assertTrue(auth.login("me@example.com", "password1").isSuccess)
        assertEquals("me@example.com", auth.currentUser.value?.email)
        auth.logout()
        assertNull(auth.currentUser.value)
    }

    @Test fun registerSignsInWithTheGivenName() = runTest {
        val auth = FakeAuthRepository(latencyMs = 0)
        assertEquals("Ravi", auth.register("Ravi", "ravi@example.com", "secret-123").getOrNull()?.name)
        assertEquals("ravi@example.com", auth.currentUser.value?.email)
    }

    @Test fun wrongPasswordAccountFails() = runTest {
        val auth = FakeAuthRepository(latencyMs = 0)
        assertTrue(auth.login(SampleData.WRONG_PASSWORD_EMAIL, "password1").isFailure)
        assertNull(auth.currentUser.value)
    }
}

class InMemoryProjectRepositoryTest {
    @Test fun newProjectsGoFirstWithFreshIds() = runTest {
        val repo = InMemoryProjectRepository(listOf(project("1"), project("2")), latencyMs = 0)
        val created = repo.createProject("New", DefaultEditSettingsUseCase()(EditType.Shorts), 1200)
        assertEquals("3", created.id)
        assertEquals(60, created.durationSeconds)
        repo.observeProjects().test {
            assertEquals(listOf("3", "1", "2"), awaitItem().map { it.id })
        }
    }

    @Test fun targetLengthNeverExceedsSource() = runTest {
        val repo = InMemoryProjectRepository(emptyList(), latencyMs = 0)
        val created = repo.createProject("Short clip", DefaultEditSettingsUseCase()(EditType.Gaming), 300)
        assertEquals(300, created.durationSeconds)
    }

    @Test fun updateReplacesProject() = runTest {
        val repo = InMemoryProjectRepository(listOf(project("1", status = ProjectStatus.Draft)), latencyMs = 0)
        repo.updateProject(repo.getProject("1")!!.copy(status = ProjectStatus.Ready))
        assertEquals(ProjectStatus.Ready, repo.getProject("1")!!.status)
    }

    @Test fun suggestionsDependOnType() = runTest {
        val repo = InMemoryProjectRepository(listOf(project("1", type = EditType.Podcast)), latencyMs = 0)
        assertEquals(SampleData.suggestionsFor(EditType.Podcast).map { it.id }, repo.getEditReport("1")!!.suggestions.map { it.id })
        assertNull(repo.getEditReport("missing"))
    }

    @Test fun deletingAProjectRemovesIt() = runTest {
        val repo = InMemoryProjectRepository(listOf(project("1"), project("2")), latencyMs = 0)
        repo.deleteProject("1")
        assertNull(repo.getProject("1"))
        assertEquals(listOf("2"), repo.observeProjects().first().map { it.id })
    }
}

class FakeMediaRepositoryTest {
    @Test fun uploadReportsProgressThenDone() = runTest {
        val media = FakeMediaRepository(chunkBytes = 1_000_000_000, chunkDelayMs = 10)
        val states = media.upload(sampleVideo).toList()
        assertEquals(listOf(0L, 1_000_000_000L, 2_000_000_000L), states.dropLast(1).map { (it as UploadState.InProgress).uploadedBytes })
        val done = assertIs<UploadState.Done>(states.last())
        assertEquals(sampleVideo.sizeBytes, done.file.sizeBytes)
        assertNotNull(media.getMedia(done.file.id))
    }
}

class FakeEditJobRepositoryTest {
    @Test fun jobRunsToCompletionAndUpdatesProject() = runTest {
        val projects = InMemoryProjectRepository(listOf(project("1", status = ProjectStatus.Editing)), latencyMs = 0)
        val jobs = FakeEditJobRepository(projects, backgroundScope, tickMs = 100, step = 0.25f)
        val id = jobs.startJob(projects.getProject("1")!!, "med_1", DefaultEditSettingsUseCase()(EditType.Gaming))

        val progress = jobs.observeJob(id).toList().map { it.progress }
        assertEquals(listOf(0f, 0.25f, 0.5f, 0.75f, 1f), progress)

        advanceUntilIdle()
        val updated = projects.getProject("1")!!
        assertEquals(ProjectStatus.Ready, updated.status)
        assertEquals(100, updated.progressPercent)
    }

    @Test fun jobKeepsRunningWithoutObservers() = runTest {
        val projects = InMemoryProjectRepository(listOf(project("1", status = ProjectStatus.Editing)), latencyMs = 0)
        val jobs = FakeEditJobRepository(projects, backgroundScope, tickMs = 100, step = 0.5f)
        jobs.startJob(projects.getProject("1")!!, "med_1", DefaultEditSettingsUseCase()(EditType.Gaming))
        // Jobs run in backgroundScope, which advanceUntilIdle() doesn't wait for: move the clock instead.
        advanceTimeBy(1_000)
        assertEquals(ProjectStatus.Ready, projects.getProject("1")!!.status)
    }
}
