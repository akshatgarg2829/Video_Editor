package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.domain.model.SessionCheck
import com.clipforge.app.domain.model.User
import com.clipforge.app.navigation.Screen
import com.clipforge.app.presentation.app.AppViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.testutil.MainDispatcherRule
import com.clipforge.app.testutil.RecordingAuthRepository
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class AppViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val asha = User("usr_1", "Asha Rao", "asha@clipforge.ai")
    private fun topScreen(vm: AppViewModel) = vm.navigator.backStack.value.last().screen

    @Test fun withoutASavedLoginTheAppStartsAtWelcome() = runTest {
        val vm = AppViewModel(RecordingAuthRepository(signedIn = null))
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, topScreen(vm))
    }

    @Test fun withASavedLoginTheAppStartsAtTheDashboard() = runTest {
        val vm = AppViewModel(RecordingAuthRepository(signedIn = asha))
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, topScreen(vm))
    }

    @Test fun offlineAtStartKeepsTheUserOnTheDashboard() = runTest {
        val auth = RecordingAuthRepository(signedIn = asha).apply { sessionCheck = SessionCheck.Offline }
        val vm = AppViewModel(auth)
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, topScreen(vm))
    }

    @Test fun expiredLoginGoesToLoginWithAMessage() = runTest {
        val auth = RecordingAuthRepository(signedIn = asha).apply { sessionCheck = SessionCheck.Expired }
        val vm = AppViewModel(auth)
        vm.messages.test {
            assertEquals(Strings.Errors.SESSION_EXPIRED, awaitItem())
        }
        assertEquals(Screen.Login, topScreen(vm))
        assertEquals(1, vm.navigator.backStack.value.size)
    }
}
