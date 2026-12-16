package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.domain.model.AuthProvider
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.usecase.LoginUseCase
import com.clipforge.app.presentation.auth.LoginEffect
import com.clipforge.app.presentation.auth.LoginEvent
import com.clipforge.app.presentation.auth.LoginViewModel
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoginViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val auth = RecordingAuthRepository()
    private fun vm() = LoginViewModel(LoginUseCase(auth), auth)

    @Test fun typingUpdatesState() {
        val vm = vm()
        vm.onEvent(LoginEvent.EmailChanged("a@b.co"))
        vm.onEvent(LoginEvent.PasswordChanged("secret123"))
        assertEquals("a@b.co", vm.state.value.email)
        assertEquals("secret123", vm.state.value.password)
    }

    @Test fun togglesPasswordVisibility() {
        val vm = vm()
        vm.onEvent(LoginEvent.TogglePasswordVisibility)
        assertTrue(vm.state.value.passwordVisible)
        vm.onEvent(LoginEvent.TogglePasswordVisibility)
        assertFalse(vm.state.value.passwordVisible)
    }

    @Test fun invalidSubmitShowsFieldErrors() = runTest {
        val vm = vm()
        vm.onEvent(LoginEvent.EmailChanged("nope"))
        vm.onEvent(LoginEvent.Submit)
        advanceUntilIdle()
        with(vm.state.value) {
            assertNotNull(emailError)
            assertEquals(Strings.Login.ERROR_PASSWORD_BLANK, passwordError)
            assertFalse(isLoading)
        }
        assertTrue(auth.loginCalls.isEmpty())
    }

    @Test fun editingAFieldClearsItsError() = runTest {
        val vm = vm()
        vm.onEvent(LoginEvent.Submit)
        advanceUntilIdle()
        vm.onEvent(LoginEvent.EmailChanged("a"))
        assertNull(vm.state.value.emailError)
        assertNotNull(vm.state.value.passwordError)
    }

    @Test fun validSubmitNavigates() = runTest {
        val vm = vm()
        vm.onEvent(LoginEvent.EmailChanged("you@example.com"))
        vm.onEvent(LoginEvent.PasswordChanged("password1"))
        vm.effects.test {
            vm.onEvent(LoginEvent.Submit)
            assertTrue(vm.state.value.isLoading)
            assertEquals(LoginEffect.NavigateToDashboard, awaitItem())
        }
        assertFalse(vm.state.value.isLoading)
    }

    @Test fun serverErrorShowsFormError() = runTest {
        auth.loginResult = Result.failure<User>(IllegalArgumentException(Strings.Errors.WRONG_CREDENTIALS))
        val vm = vm()
        vm.onEvent(LoginEvent.EmailChanged("you@example.com"))
        vm.onEvent(LoginEvent.PasswordChanged("password1"))
        vm.onEvent(LoginEvent.Submit)
        advanceUntilIdle()
        assertEquals(Strings.Errors.WRONG_CREDENTIALS, vm.state.value.formError)
    }

    @Test fun socialLoginNavigates() = runTest {
        val vm = vm()
        vm.effects.test {
            vm.onEvent(LoginEvent.ContinueWith(AuthProvider.Google))
            assertEquals(AuthProvider.Google, vm.state.value.loadingProvider)
            assertEquals(LoginEffect.NavigateToDashboard, awaitItem())
        }
        assertNull(vm.state.value.loadingProvider)
    }

    @Test fun forgotPasswordOpensTheResetScreenWithTheEmail() = runTest {
        val vm = vm()
        vm.onEvent(LoginEvent.EmailChanged(" me@test.dev "))
        vm.effects.test {
            vm.onEvent(LoginEvent.ForgotPassword)
            assertEquals(LoginEffect.NavigateToForgotPassword("me@test.dev"), awaitItem())
        }
    }

    @Test fun signUpLinkOpensSignUp() = runTest {
        val vm = vm()
        vm.effects.test {
            vm.onEvent(LoginEvent.SignUp)
            assertEquals(LoginEffect.NavigateToSignUp, awaitItem())
        }
    }
}
