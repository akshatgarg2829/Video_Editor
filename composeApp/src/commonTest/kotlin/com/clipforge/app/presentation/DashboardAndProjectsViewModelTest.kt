package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.data.fake.FakeReportRepository
import com.clipforge.app.data.fake.InMemoryProjectRepository
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.usecase.DefaultEditSettingsUseCase
import com.clipforge.app.presentation.dashboard.DashboardEffect
import com.clipforge.app.presentation.dashboard.DashboardEvent
import com.clipforge.app.presentation.dashboard.DashboardViewModel
import com.clipforge.app.presentation.projects.ProjectsEffect
import com.clipforge.app.presentation.projects.ProjectsEvent
import com.clipforge.app.presentation.projects.ProjectsViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.testutil.MainDispatcherRule
import com.clipforge.app.testutil.RecordingAuthRepository
import com.clipforge.app.testutil.project
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DashboardViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val projects = InMemoryProjectRepository((1..5).map { project("$it") }, latencyMs = 0)
    private fun vm(hour: Int = 9) = DashboardViewModel(
        RecordingAuthRepository(User("u", "Alex Rivera", "a@b.co")),
        projects,
        FakeReportRepository(latencyMs = 0),
        hourOfDay = { hour },
    )

    @Test fun greetsByTimeAndShowsInitials() {
        val vm = vm(hour = 20)
        assertEquals(Strings.Greeting.EVENING, vm.state.value.greeting)
        assertEquals("AR", vm.state.value.userInitials)
    }

    @Test fun loadsThreeRecentProjectsAndMonthStats() = runTest {
        val vm = vm()
        assertTrue(vm.state.value.isLoadingProjects)
        advanceUntilIdle()
        with(vm.state.value) {
            assertEquals(listOf("1", "2", "3"), recentProjects.map { it.id })
            assertEquals(listOf("Videos edited", "Time saved", "Shorts made"), stats.map { it.label })
            assertFalse(isLoadingProjects)
            assertFalse(isLoadingStats)
        }
    }

    @Test fun newProjectsAppearLive() = runTest {
        val vm = vm()
        advanceUntilIdle()
        projects.createProject("Fresh", DefaultEditSettingsUseCase()(EditType.Gaming), 600)
        advanceUntilIdle()
        assertEquals("Fresh", vm.state.value.recentProjects.first().title)
    }

    @Test fun eventsBecomeNavigationEffects() = runTest {
        val vm = vm()
        vm.effects.test {
            vm.onEvent(DashboardEvent.CreateClicked)
            assertEquals(DashboardEffect.OpenNewProject(null), awaitItem())
            vm.onEvent(DashboardEvent.PresetClicked(EditType.Podcast))
            assertEquals(DashboardEffect.OpenNewProject(EditType.Podcast), awaitItem())
            vm.onEvent(DashboardEvent.ProjectClicked(project("7")))
            assertEquals(DashboardEffect.OpenEditor("7"), awaitItem())
            vm.onEvent(DashboardEvent.SeeAllProjectsClicked)
            assertEquals(DashboardEffect.OpenProjects, awaitItem())
            vm.onEvent(DashboardEvent.ViewReportClicked)
            assertEquals(DashboardEffect.OpenReports, awaitItem())
        }
    }

    @Test fun openingNotificationsClearsTheBadge() {
        val vm = vm()
        vm.onEvent(DashboardEvent.NotificationsClicked)
        assertFalse(vm.state.value.hasUnreadNotifications)
    }
}

class ProjectsViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val repo = InMemoryProjectRepository(
        listOf(
            project("1", "Minecraft Hardcore", EditType.Gaming),
            project("2", "Morning Vlog", EditType.YouTube),
            project("3", "Valorant Ace", EditType.Gaming),
        ),
        latencyMs = 0,
    )

    @Test fun filtersAndSearches() = runTest {
        val vm = ProjectsViewModel(repo)
        advanceUntilIdle()
        assertEquals("3 videos", vm.state.value.countLabel)
        vm.onEvent(ProjectsEvent.FilterSelected(EditType.Gaming))
        assertEquals(listOf("1", "3"), vm.state.value.visible.map { it.id })
        vm.onEvent(ProjectsEvent.QueryChanged("valo"))
        assertEquals(listOf("3"), vm.state.value.visible.map { it.id })
        assertEquals("1 video", vm.state.value.countLabel)
        vm.onEvent(ProjectsEvent.FilterSelected(null))
        vm.onEvent(ProjectsEvent.QueryChanged(""))
        assertEquals(3, vm.state.value.visible.size)
    }

    @Test fun emptyResultHasMessage() = runTest {
        val vm = ProjectsViewModel(repo)
        advanceUntilIdle()
        vm.onEvent(ProjectsEvent.QueryChanged("zzz"))
        assertTrue(vm.state.value.isEmpty)
        assertEquals(Strings.Projects.NO_MATCH, vm.state.value.emptyMessage)
    }

    @Test fun clickOpensEditor() = runTest {
        val vm = ProjectsViewModel(repo)
        vm.effects.test {
            vm.onEvent(ProjectsEvent.ProjectClicked(project("2")))
            assertEquals(ProjectsEffect.OpenEditor("2"), awaitItem())
        }
    }
}
