package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.usecase.SignUpUseCase
import com.clipforge.app.presentation.auth.SignUpEffect
import com.clipforge.app.presentation.auth.SignUpEvent
import com.clipforge.app.presentation.auth.SignUpViewModel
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignUpViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val auth = RecordingAuthRepository()
    private fun vm() = SignUpViewModel(SignUpUseCase(auth))

    private fun SignUpViewModel.fillIn(name: String = "Ravi Kumar", email: String = "ravi@example.com", password: String = "secret-123") {
        onEvent(SignUpEvent.NameChanged(name))
        onEvent(SignUpEvent.EmailChanged(email))
        onEvent(SignUpEvent.PasswordChanged(password))
    }

    @Test fun typingUpdatesState() {
        val vm = vm()
        vm.fillIn()
        with(vm.state.value) {
            assertEquals("Ravi Kumar", name)
            assertEquals("ravi@example.com", email)
            assertEquals("secret-123", password)
        }
    }

    @Test fun togglesPasswordVisibility() {
        val vm = vm()
        vm.onEvent(SignUpEvent.TogglePasswordVisibility)
        assertTrue(vm.state.value.passwordVisible)
    }

    @Test fun emptyFormShowsAnErrorOnEveryFieldWithoutCallingTheServer() = runTest {
        val vm = vm()
        vm.onEvent(SignUpEvent.Submit)
        advanceUntilIdle()
        with(vm.state.value) {
            assertEquals(Strings.SignUp.ERROR_NAME_BLANK, nameError)
            assertEquals(Strings.Login.ERROR_EMAIL_BLANK, emailError)
            assertEquals(Strings.Login.ERROR_PASSWORD_BLANK, passwordError)
            assertFalse(isLoading)
        }
        assertTrue(auth.registerCalls.isEmpty())
    }

    @Test fun shortPasswordIsRejected() = runTest {
        val vm = vm()
        vm.fillIn(password = "short")
        vm.onEvent(SignUpEvent.Submit)
        advanceUntilIdle()
        assertEquals(Strings.Login.errorPasswordTooShort(8), vm.state.value.passwordError)
        assertNull(vm.state.value.nameError)
    }

    @Test fun editingAFieldClearsItsError() = runTest {
        val vm = vm()
        vm.onEvent(SignUpEvent.Submit)
        advanceUntilIdle()
        vm.onEvent(SignUpEvent.NameChanged("R"))
        assertNull(vm.state.value.nameError)
    }

    @Test fun validFormCreatesTheAccountAndNavigates() = runTest {
        val vm = vm()
        vm.fillIn(name = "  Ravi Kumar ", email = " ravi@example.com ")
        vm.effects.test {
            vm.onEvent(SignUpEvent.Submit)
            assertTrue(vm.state.value.isLoading)
            assertEquals(SignUpEffect.NavigateToDashboard, awaitItem())
        }
        assertFalse(vm.state.value.isLoading)
        // Name and email are trimmed before they're sent.
        assertEquals(Triple("Ravi Kumar", "ravi@example.com", "secret-123"), auth.registerCalls.single())
    }

    @Test fun serverErrorIsShownAboveTheButton() = runTest {
        auth.loginResult = Result.failure(IllegalStateException(Strings.Errors.EMAIL_TAKEN))
        val vm = vm()
        vm.fillIn()
        vm.onEvent(SignUpEvent.Submit)
        advanceUntilIdle()
        assertEquals(Strings.Errors.EMAIL_TAKEN, vm.state.value.formError)
        assertFalse(vm.state.value.isLoading)
    }

    @Test fun typingAfterAServerErrorClearsIt() = runTest {
        auth.loginResult = Result.failure(IllegalStateException(Strings.Errors.EMAIL_TAKEN))
        val vm = vm()
        vm.fillIn()
        vm.onEvent(SignUpEvent.Submit)
        advanceUntilIdle()
        vm.onEvent(SignUpEvent.EmailChanged("other@example.com"))
        assertNull(vm.state.value.formError)
    }

    @Test fun submittingTwiceSendsOneRequest() = runTest {
        auth.loginResult = Result.success(User("u", "Ravi", "ravi@example.com"))
        val vm = vm()
        vm.fillIn()
        vm.onEvent(SignUpEvent.Submit)
        vm.onEvent(SignUpEvent.Submit)
        advanceUntilIdle()
        assertEquals(1, auth.registerCalls.size)
    }

    @Test fun logInLinkOpensLogin() = runTest {
        val vm = vm()
        vm.effects.test {
            vm.onEvent(SignUpEvent.LogIn)
            assertEquals(SignUpEffect.NavigateToLogin, awaitItem())
        }
    }
}
