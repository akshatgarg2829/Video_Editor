package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.data.fake.FakeReportRepository
import com.clipforge.app.data.fake.InMemorySettingsRepository
import com.clipforge.app.domain.model.ReportPeriod
import com.clipforge.app.domain.model.User
import com.clipforge.app.presentation.profile.Preference
import com.clipforge.app.presentation.profile.ProfileEffect
import com.clipforge.app.presentation.profile.ProfileEvent
import com.clipforge.app.presentation.profile.ProfileViewModel
import com.clipforge.app.presentation.profile.SettingsLink
import com.clipforge.app.presentation.reports.ReportsEvent
import com.clipforge.app.presentation.reports.ReportsViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.testutil.MainDispatcherRule
import com.clipforge.app.testutil.RecordingAuthRepository
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReportsViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    @Test fun loadsMonthFirst() = runTest {
        val vm = ReportsViewModel(FakeReportRepository(latencyMs = 100))
        assertTrue(vm.state.value.isLoading)
        advanceUntilIdle()
        assertEquals(ReportPeriod.Month, vm.state.value.report?.period)
        assertFalse(vm.state.value.isLoading)
    }

    @Test fun switchingPeriodLoadsNewReport() = runTest {
        val vm = ReportsViewModel(FakeReportRepository(latencyMs = 100))
        advanceUntilIdle()
        vm.onEvent(ReportsEvent.PeriodSelected(ReportPeriod.Year))
        assertEquals(ReportPeriod.Year, vm.state.value.period)
        assertEquals(ReportPeriod.Month, vm.state.value.report?.period) // old one stays while loading
        advanceUntilIdle()
        assertEquals(12, vm.state.value.report?.chart?.size)
    }

    @Test fun rapidSwitchingKeepsTheLastChoice() = runTest {
        val vm = ReportsViewModel(FakeReportRepository(latencyMs = 100))
        vm.onEvent(ReportsEvent.PeriodSelected(ReportPeriod.Week))
        vm.onEvent(ReportsEvent.PeriodSelected(ReportPeriod.Year))
        advanceUntilIdle()
        assertEquals(ReportPeriod.Year, vm.state.value.report?.period)
    }

    @Test fun tappingABarShowsItsValueAndTappingAgainClears() = runTest {
        val vm = ReportsViewModel(FakeReportRepository(latencyMs = 0))
        advanceUntilIdle()
        assertEquals(Strings.Reports.TAP_A_BAR, vm.state.value.selectedLabel)
        vm.onEvent(ReportsEvent.BarSelected(3))
        assertEquals("W4 · 16 videos", vm.state.value.selectedLabel)
        vm.onEvent(ReportsEvent.BarSelected(3))
        assertNull(vm.state.value.selectedBar)
    }

    @Test fun periodChangeClearsSelectionAndTableToggles() = runTest {
        val vm = ReportsViewModel(FakeReportRepository(latencyMs = 0))
        advanceUntilIdle()
        vm.onEvent(ReportsEvent.BarSelected(1))
        vm.onEvent(ReportsEvent.PeriodSelected(ReportPeriod.Week))
        assertNull(vm.state.value.selectedBar)
        vm.onEvent(ReportsEvent.ToggleTable)
        assertTrue(vm.state.value.showTable)
    }
}

class ProfileViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val auth = RecordingAuthRepository(signedIn = User("u", "Alex Rivera", "alex@creator.studio"))
    private val settings = InMemorySettingsRepository()

    @Test fun showsUserPlanAndPreferences() = runTest {
        val vm = ProfileViewModel(auth, settings)
        advanceUntilIdle()
        with(vm.state.value) {
            assertEquals("Alex Rivera", user?.name)
            assertEquals("84 of 120 used", planUsage)
            assertEquals(0.7f, planFraction)
            assertTrue(preferences.notifyWhenReady)
            assertEquals(user?.email, linkValue(SettingsLink.Account))
        }
    }

    @Test fun togglingAPreferenceSavesIt() = runTest {
        val vm = ProfileViewModel(auth, settings)
        vm.onEvent(ProfileEvent.PreferenceToggled(Preference.AutoPublish, true))
        vm.onEvent(ProfileEvent.PreferenceToggled(Preference.NotifyWhenReady, false))
        advanceUntilIdle()
        assertTrue(settings.preferences.value.autoPublish)
        assertFalse(settings.preferences.value.notifyWhenReady)
        assertTrue(vm.state.value.preferences.autoPublish)
    }

    @Test fun logoutAsksFirstThenSignsOut() = runTest {
        val vm = ProfileViewModel(auth, settings)
        vm.onEvent(ProfileEvent.LogoutClicked)
        assertTrue(vm.state.value.confirmLogout)
        vm.onEvent(ProfileEvent.LogoutDismissed)
        assertFalse(vm.state.value.confirmLogout)
        assertEquals(0, auth.logoutCalls)

        vm.effects.test {
            vm.onEvent(ProfileEvent.LogoutClicked)
            vm.onEvent(ProfileEvent.LogoutConfirmed)
            assertEquals(ProfileEffect.LoggedOut, awaitItem())
        }
        assertEquals(1, auth.logoutCalls)
        assertNull(auth.currentUser.value)
    }

    @Test fun linksOpenTheirScreens() = runTest {
        val vm = ProfileViewModel(auth, settings)
        vm.effects.test {
            vm.onEvent(ProfileEvent.LinkClicked(SettingsLink.Help))
            assertEquals(ProfileEffect.Open(SettingsLink.Help), awaitItem())
            vm.onEvent(ProfileEvent.EditProfileClicked)
            assertEquals(ProfileEffect.Open(SettingsLink.Account), awaitItem())
            vm.onEvent(ProfileEvent.UpgradeClicked)
            assertIs<ProfileEffect.ShowMessage>(awaitItem())
        }
    }
}
