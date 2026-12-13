package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.data.fake.FakeReportRepository
import com.clipforge.app.data.fake.InMemoryProjectRepository
import com.clipforge.app.data.fake.InMemorySettingsRepository
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.Plan
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.usecase.DefaultEditSettingsUseCase
import com.clipforge.app.presentation.dashboard.DashboardEffect
import com.clipforge.app.presentation.dashboard.DashboardEvent
import com.clipforge.app.presentation.dashboard.DashboardViewModel
import com.clipforge.app.presentation.dashboard.DrawerItem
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
    private val auth = RecordingAuthRepository(User("u", "Alex Rivera", "a@b.co"))

    private fun vm(hour: Int = 9) = DashboardViewModel(
        auth,
        projects,
        FakeReportRepository(latencyMs = 0),
        InMemorySettingsRepository(plan = Plan("Free plan", minutesUsed = 30, minutesTotal = 120, renewsLabel = "")),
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

    // ---------------------------------------------------------------- Drawer

    @Test fun drawerShowsUserPlanAndProjectCount() = runTest {
        val vm = vm()
        advanceUntilIdle()
        with(vm.state.value) {
            assertEquals("Alex Rivera", user?.name)
            assertEquals(5, projectCount)
            assertEquals(Strings.Drawer.planUsage(30, 120), planUsage)
            assertEquals(0.25f, planFraction)
        }
    }

    @Test fun avatarOpensDrawerAndDismissClosesIt() {
        val vm = vm()
        assertFalse(vm.state.value.isDrawerOpen)
        vm.onEvent(DashboardEvent.AvatarClicked)
        assertTrue(vm.state.value.isDrawerOpen)
        vm.onEvent(DashboardEvent.DrawerDismissed)
        assertFalse(vm.state.value.isDrawerOpen)
    }

    @Test fun drawerItemsCloseTheDrawerAndNavigate() = runTest {
        val vm = vm()
        vm.effects.test {
            vm.onEvent(DashboardEvent.AvatarClicked)
            vm.onEvent(DashboardEvent.DrawerItemClicked(DrawerItem.Projects))
            assertFalse(vm.state.value.isDrawerOpen)
            assertEquals(DashboardEffect.OpenProjects, awaitItem())

            vm.onEvent(DashboardEvent.DrawerItemClicked(DrawerItem.Reports))
            assertEquals(DashboardEffect.OpenReports, awaitItem())
            vm.onEvent(DashboardEvent.DrawerItemClicked(DrawerItem.Profile))
            assertEquals(DashboardEffect.OpenProfile, awaitItem())
            vm.onEvent(DashboardEvent.DrawerItemClicked(DrawerItem.NewEdit))
            assertEquals(DashboardEffect.OpenNewProject(null), awaitItem())
            vm.onEvent(DashboardEvent.DrawerItemClicked(DrawerItem.Help))
            assertEquals(DashboardEffect.ShowMessage(Strings.Profile.linkSoon(Strings.Drawer.HELP)), awaitItem())
            vm.onEvent(DashboardEvent.DrawerItemClicked(DrawerItem.Upgrade))
            assertEquals(DashboardEffect.ShowMessage(Strings.Profile.UPGRADE_SOON), awaitItem())
        }
    }

    @Test fun homeItemOnlyClosesTheDrawer() = runTest {
        val vm = vm()
        vm.effects.test {
            vm.onEvent(DashboardEvent.AvatarClicked)
            vm.onEvent(DashboardEvent.DrawerItemClicked(DrawerItem.Home))
            assertFalse(vm.state.value.isDrawerOpen)
            expectNoEvents()
        }
    }

    @Test fun notificationsFromDrawerClearTheBadge() = runTest {
        val vm = vm()
        vm.effects.test {
            vm.onEvent(DashboardEvent.DrawerItemClicked(DrawerItem.Notifications))
            assertFalse(vm.state.value.hasUnreadNotifications)
            assertEquals(DashboardEffect.ShowMessage(Strings.Dashboard.ALL_CAUGHT_UP), awaitItem())
        }
    }

    @Test fun logoutAsksFirstThenLogsOut() = runTest {
        val vm = vm()
        vm.effects.test {
            vm.onEvent(DashboardEvent.AvatarClicked)
            vm.onEvent(DashboardEvent.LogoutClicked)
            assertFalse(vm.state.value.isDrawerOpen)
            assertTrue(vm.state.value.confirmLogout)
            assertEquals(0, auth.logoutCalls)

            vm.onEvent(DashboardEvent.LogoutConfirmed)
            assertEquals(DashboardEffect.LoggedOut, awaitItem())
            assertEquals(1, auth.logoutCalls)
            assertFalse(vm.state.value.confirmLogout)
        }
    }

    @Test fun cancellingLogoutKeepsTheUserSignedIn() {
        val vm = vm()
        vm.onEvent(DashboardEvent.LogoutClicked)
        vm.onEvent(DashboardEvent.LogoutDismissed)
        assertFalse(vm.state.value.confirmLogout)
        assertEquals(0, auth.logoutCalls)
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
