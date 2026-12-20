package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.data.fake.FakeAccountRepository
import com.clipforge.app.data.fake.FakeAuthRepository
import com.clipforge.app.data.fake.FakeEditJobRepository
import com.clipforge.app.data.fake.FakeMediaRepository
import com.clipforge.app.data.fake.FakeNotificationRepository
import com.clipforge.app.data.fake.InMemoryProjectRepository
import com.clipforge.app.domain.model.VideoSource
import com.clipforge.app.presentation.account.AccountEffect
import com.clipforge.app.presentation.account.AccountEvent
import com.clipforge.app.presentation.account.AccountViewModel
import com.clipforge.app.presentation.account.ForgotPasswordEffect
import com.clipforge.app.presentation.account.ForgotPasswordEvent
import com.clipforge.app.presentation.account.ForgotPasswordViewModel
import com.clipforge.app.presentation.editor.EditorEffect
import com.clipforge.app.presentation.editor.EditorEvent
import com.clipforge.app.presentation.editor.EditorViewModel
import com.clipforge.app.presentation.notifications.NotificationsEffect
import com.clipforge.app.presentation.notifications.NotificationsEvent
import com.clipforge.app.presentation.notifications.NotificationsViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.testutil.MainDispatcherRule
import com.clipforge.app.testutil.project
import kotlinx.coroutines.test.TestScope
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

class EditorSuggestionsTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val repo = InMemoryProjectRepository(listOf(project("1", "Ranked game")), latencyMs = 0)
    private val media = FakeMediaRepository()

    private fun TestScope.editor(jobs: FakeEditJobRepository = FakeEditJobRepository(repo, backgroundScope)) =
        EditorViewModel("1", repo, media, jobs).also { advanceUntilIdle() }

    @Test fun theAiReportAndItsSuggestionsAreShown() = runTest {
        val vm = editor()
        val report = assertNotNull(vm.state.value.report)
        assertTrue(report.actions.isNotEmpty())
        assertEquals(report.suggestions.size, vm.state.value.suggestions.size)
        assertEquals(0, vm.state.value.appliedCount)
    }

    @Test fun applyingSuggestionsThenUpdatingStartsANewEditWithTheirChanges() = runTest {
        val jobs = FakeEditJobRepository(repo, backgroundScope)
        val vm = editor(jobs)
        val first = vm.state.value.suggestions.first().suggestion
        vm.onEvent(EditorEvent.ApplySuggestion(first.id))
        assertEquals(1, vm.state.value.appliedCount)
        vm.effects.test {
            vm.onEvent(EditorEvent.UpdateEditClicked)
            assertIs<EditorEffect.OpenProcessing>(awaitItem())
        }
        assertEquals("1" to first.changes, jobs.reEdits.single())
    }

    @Test fun tappingSomethingSeenAsksThenEditsAgainWithoutIt() = runTest {
        val jobs = FakeEditJobRepository(repo, backgroundScope)
        val vm = editor(jobs)
        assertEquals(listOf("car", "person"), vm.state.value.report!!.seen.map { it.label })
        vm.onEvent(EditorEvent.SeenTapped("car"))
        assertEquals("car", vm.state.value.confirmRemoveSeen)
        vm.onEvent(EditorEvent.RemoveSeenDismissed)
        assertEquals(null, vm.state.value.confirmRemoveSeen)
        assertTrue(jobs.reEdits.isEmpty())

        vm.onEvent(EditorEvent.SeenTapped("car"))
        vm.effects.test {
            vm.onEvent(EditorEvent.RemoveSeenConfirmed)
            assertIs<EditorEffect.OpenProcessing>(awaitItem())
        }
        assertEquals("1" to mapOf("brief" to "remove the parts with car"), jobs.reEdits.single())
        assertEquals(null, vm.state.value.confirmRemoveSeen)
    }

    @Test fun severalShortsCanBePlayedSavedAndShared() = runTest {
        repo.reportShorts = (1..3).map { com.clipforge.app.domain.model.ShortClip(it, "Short $it", it * 20.0, 10.0, "m$it") }
        val exports = com.clipforge.app.data.fake.FakeExportRepository(repo, latencyMs = 0)
        val vm = EditorViewModel("1", repo, media, FakeEditJobRepository(repo, backgroundScope), exports).also { advanceUntilIdle() }
        assertEquals(listOf(1, 2, 3), vm.state.value.report!!.shorts.map { it.index })
        assertEquals("0:40", vm.state.value.report!!.shorts[1].from)

        vm.onEvent(EditorEvent.PlayShort(2))
        advanceUntilIdle()
        assertEquals("m2", vm.state.value.video?.mediaId)
        assertEquals(2, vm.state.value.playingShort)
        assertEquals(com.clipforge.app.domain.model.AspectRatio.Portrait, vm.state.value.aspectRatio)

        vm.effects.test {
            vm.onEvent(EditorEvent.SaveAllShorts)
            assertEquals(EditorEffect.ShowMessage("Saved 3 Shorts to your gallery."), awaitItem())
            vm.onEvent(EditorEvent.ShareShort(1))
            assertEquals(EditorEffect.ShareVideo("content://fake/m1", "Short 1, made with Clipforge"), awaitItem())
        }
        assertEquals(listOf("m1", "m2", "m3", "m1"), exports.saved)
        assertTrue(vm.state.value.savingShorts.isEmpty())
    }

    @Test fun nothingToUpdateWithoutAppliedSuggestions() = runTest {
        val jobs = FakeEditJobRepository(repo, backgroundScope)
        val vm = editor(jobs)
        vm.effects.test {
            vm.onEvent(EditorEvent.UpdateEditClicked)
            expectNoEvents()
        }
        assertTrue(jobs.reEdits.isEmpty())
    }

    @Test fun burnedInCaptionsAreNotDrawnAgain() = runTest {
        media.videos["1"] = VideoSource("http://server/edit.mp4", 10, edited = true, burnedCaptions = true, mediaId = "m1")
        assertFalse(editor().state.value.showCaptions)
    }

    @Test fun deletingAsksFirstThenCloses() = runTest {
        val vm = editor()
        vm.onEvent(EditorEvent.DeleteClicked)
        assertTrue(vm.state.value.confirmDelete)
        vm.onEvent(EditorEvent.DeleteDismissed)
        assertFalse(vm.state.value.confirmDelete)
        vm.effects.test {
            vm.onEvent(EditorEvent.DeleteClicked)
            vm.onEvent(EditorEvent.DeleteConfirmed)
            assertEquals(EditorEffect.Closed, awaitItem())
        }
        assertNull(repo.getProject("1"))
    }
}

class NotificationsViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    @Test fun loadsThemAndMarksThemSeen() = runTest {
        val repo = FakeNotificationRepository()
        val vm = NotificationsViewModel(repo)
        advanceUntilIdle()
        assertEquals(2, vm.state.value.items.size)
        assertEquals(1, vm.state.value.unread) // the list still shows which were new
        assertTrue(repo.items.all { it.read }) // but the server knows they were seen
    }

    @Test fun tappingOneOpensItsProject() = runTest {
        val vm = NotificationsViewModel(FakeNotificationRepository())
        advanceUntilIdle()
        vm.effects.test {
            vm.onEvent(NotificationsEvent.Opened(vm.state.value.items.first()))
            assertEquals(NotificationsEffect.OpenProject("1"), awaitItem())
        }
        vm.onEvent(NotificationsEvent.MarkAllRead)
        advanceUntilIdle()
        assertEquals(0, vm.state.value.unread)
    }
}

class AccountViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val auth = FakeAuthRepository(latencyMs = 0)
    private val account = FakeAccountRepository(auth)

    @Test fun renaming() = runTest {
        val vm = AccountViewModel(auth, account)
        vm.onEvent(AccountEvent.NameChanged("  "))
        vm.onEvent(AccountEvent.SaveName)
        assertEquals(Strings.Account.ERROR_NAME_BLANK, vm.state.value.nameError)
        vm.onEvent(AccountEvent.NameChanged("Akshat G"))
        vm.effects.test {
            vm.onEvent(AccountEvent.SaveName)
            assertEquals(AccountEffect.ShowMessage(Strings.Account.SAVED), awaitItem())
        }
        assertEquals("Akshat G", vm.state.value.name)
    }

    @Test fun changingThePassword() = runTest {
        val vm = AccountViewModel(auth, account)
        vm.onEvent(AccountEvent.CurrentPasswordChanged("wrong-one"))
        vm.onEvent(AccountEvent.NewPasswordChanged("new-password-1"))
        vm.onEvent(AccountEvent.ChangePassword)
        advanceUntilIdle()
        assertEquals(Strings.Errors.WRONG_PASSWORD, vm.state.value.passwordError)

        vm.onEvent(AccountEvent.CurrentPasswordChanged("password1"))
        vm.onEvent(AccountEvent.NewPasswordChanged("short"))
        vm.onEvent(AccountEvent.ChangePassword)
        assertEquals(Strings.Login.errorPasswordTooShort(8), vm.state.value.passwordError)

        vm.onEvent(AccountEvent.NewPasswordChanged("new-password-1"))
        vm.effects.test {
            vm.onEvent(AccountEvent.ChangePassword)
            assertEquals(AccountEffect.ShowMessage(Strings.Account.PASSWORD_CHANGED), awaitItem())
        }
        assertEquals("new-password-1", account.password)
        assertEquals("", vm.state.value.currentPassword) // the form is cleared
    }

    @Test fun deletingTheAccountNeedsThePassword() = runTest {
        val vm = AccountViewModel(auth, account)
        vm.onEvent(AccountEvent.DeleteClicked)
        assertTrue(vm.state.value.confirmDelete)
        vm.onEvent(AccountEvent.DeletePasswordChanged("nope"))
        vm.onEvent(AccountEvent.DeleteConfirmed)
        advanceUntilIdle()
        assertEquals(Strings.Errors.WRONG_PASSWORD, vm.state.value.deleteError)
        assertFalse(account.deleted)

        vm.onEvent(AccountEvent.DeletePasswordChanged("password1"))
        vm.effects.test {
            vm.onEvent(AccountEvent.DeleteConfirmed)
            assertEquals(AccountEffect.AccountDeleted, awaitItem())
        }
        assertTrue(account.deleted)
    }
}

class ForgotPasswordViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    @Test fun emailThenCodeThenNewPassword() = runTest {
        val account = FakeAccountRepository()
        val vm = ForgotPasswordViewModel(account, email = "not-an-email")
        vm.onEvent(ForgotPasswordEvent.SendCode)
        assertEquals(Strings.Login.ERROR_EMAIL_INVALID, vm.state.value.error)

        vm.onEvent(ForgotPasswordEvent.EmailChanged("me@test.dev"))
        vm.effects.test {
            vm.onEvent(ForgotPasswordEvent.SendCode)
            assertEquals(ForgotPasswordEffect.ShowMessage(Strings.Account.CODE_SENT), awaitItem())
        }
        assertTrue(vm.state.value.codeSent)

        vm.onEvent(ForgotPasswordEvent.CodeChanged("12a34")) // only digits are kept
        assertEquals("1234", vm.state.value.code)
        vm.onEvent(ForgotPasswordEvent.Reset)
        assertEquals(Strings.Account.ERROR_CODE, vm.state.value.error)

        vm.onEvent(ForgotPasswordEvent.CodeChanged("999999"))
        vm.onEvent(ForgotPasswordEvent.NewPasswordChanged("brand-new-1"))
        vm.onEvent(ForgotPasswordEvent.Reset)
        advanceUntilIdle()
        assertEquals(Strings.Account.CODE_WRONG, vm.state.value.error)

        vm.onEvent(ForgotPasswordEvent.CodeChanged("123456"))
        vm.effects.test {
            vm.onEvent(ForgotPasswordEvent.Reset)
            assertEquals(ForgotPasswordEffect.ShowMessage(Strings.Account.RESET_DONE), awaitItem())
            assertEquals(ForgotPasswordEffect.Done, awaitItem())
        }
        assertEquals("brand-new-1", account.password)
    }
}
