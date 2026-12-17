package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.data.fake.FakeAuthRepository
import com.clipforge.app.data.fake.FakeEditJobRepository
import com.clipforge.app.data.fake.FakeMediaRepository
import com.clipforge.app.data.fake.FakeProfileRepository
import com.clipforge.app.data.fake.FakeStudioRepository
import com.clipforge.app.data.fake.InMemoryProjectRepository
import com.clipforge.app.domain.model.CaptionLine
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.MusicMood
import com.clipforge.app.domain.model.OverlayPreset
import com.clipforge.app.domain.model.PickedImage
import com.clipforge.app.domain.model.PlanTier
import com.clipforge.app.domain.model.VideoQuality
import com.clipforge.app.domain.repository.UploadQueue
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.domain.model.PickedVideo
import com.clipforge.app.domain.usecase.EditTemplate
import com.clipforge.app.domain.usecase.StartAiEditUseCase
import com.clipforge.app.presentation.account.EditingSettingsEvent
import com.clipforge.app.presentation.account.EditingSettingsViewModel
import com.clipforge.app.presentation.account.PlansEffect
import com.clipforge.app.presentation.account.PlansEvent
import com.clipforge.app.presentation.account.PlansViewModel
import com.clipforge.app.presentation.account.VerifyEmailEffect
import com.clipforge.app.presentation.account.VerifyEmailEvent
import com.clipforge.app.presentation.account.VerifyEmailViewModel
import com.clipforge.app.presentation.aisettings.AiSettingsEvent
import com.clipforge.app.presentation.aisettings.AiSettingsViewModel
import com.clipforge.app.presentation.cover.CoverEvent
import com.clipforge.app.presentation.cover.CoverLook
import com.clipforge.app.presentation.cover.CoverViewModel
import com.clipforge.app.presentation.newproject.NewProjectEffect
import com.clipforge.app.presentation.newproject.NewProjectEvent
import com.clipforge.app.presentation.newproject.NewProjectViewModel
import com.clipforge.app.presentation.processing.ProcessingEffect
import com.clipforge.app.presentation.processing.ProcessingEvent
import com.clipforge.app.presentation.processing.ProcessingViewModel
import com.clipforge.app.presentation.profile.ProfileEvent
import com.clipforge.app.presentation.profile.ProfileViewModel
import com.clipforge.app.presentation.profile.SettingsLink
import com.clipforge.app.presentation.projects.ProjectSort
import com.clipforge.app.presentation.projects.ProjectsDialog
import com.clipforge.app.presentation.projects.ProjectsEffect
import com.clipforge.app.presentation.projects.ProjectsEvent
import com.clipforge.app.presentation.projects.ProjectsViewModel
import com.clipforge.app.presentation.studio.StudioEffect
import com.clipforge.app.presentation.studio.StudioEvent
import com.clipforge.app.presentation.studio.StudioViewModel
import com.clipforge.app.testutil.MainDispatcherRule
import com.clipforge.app.testutil.project
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

class StudioViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    @Test fun editsUndoRedoAndRender() = runTest {
        val studio = FakeStudioRepository()
        val vm = StudioViewModel("p1", studio)
        advanceUntilIdle()
        assertFalse(vm.state.value.isDirty)
        vm.onEvent(StudioEvent.SelectClip(1))
        vm.onEvent(StudioEvent.Speed(2.0))
        vm.onEvent(StudioEvent.AddOverlay(OverlayPreset.Subscribe))
        vm.onEvent(StudioEvent.MusicMoodChanged(MusicMood.Chill))
        vm.onEvent(StudioEvent.CaptionText(CaptionLine(3.0, 4.6, "what a shot."), "WHAT A SHOT"))
        val s = vm.state.value
        assertTrue(s.isDirty && s.canUndo)
        assertEquals(2.0, s.timeline!!.clips[1].speed)
        assertEquals("WHAT A SHOT", s.captionLines.single().text)
        vm.onEvent(StudioEvent.Undo) // the caption change
        assertEquals("what a shot.", vm.state.value.captionLines.single().text)
        vm.onEvent(StudioEvent.Redo)
        vm.effects.test {
            vm.onEvent(StudioEvent.Render)
            advanceUntilIdle()
            var effect = awaitItem()
            while (effect is StudioEffect.SeekTo) effect = awaitItem() // selecting a clip moved the player
            assertEquals(StudioEffect.OpenProcessing("job_manual_1"), effect)
        }
        val sent = studio.rendered.single()
        assertEquals(MusicMood.Chill, sent.music.mood)
        assertEquals(OverlayPreset.Subscribe, sent.overlays.single().preset)
    }

    @Test fun theLastClipCantBeDeletedAndNothingRendersUnchanged() = runTest {
        val studio = FakeStudioRepository()
        studio.timeline = studio.timeline.copy(timeline = studio.timeline.timeline.copy(clips = studio.timeline.timeline.clips.take(1)))
        val vm = StudioViewModel("p1", studio)
        advanceUntilIdle()
        vm.effects.test {
            vm.onEvent(StudioEvent.Delete)
            assertIs<StudioEffect.ShowMessage>(awaitItem())
            vm.onEvent(StudioEvent.Render)
            assertIs<StudioEffect.ShowMessage>(awaitItem())
        }
        assertTrue(studio.rendered.isEmpty())
    }

    @Test fun beforeShowsTheFootageAndVersionsCanBeRestored() = runTest {
        val studio = FakeStudioRepository()
        val vm = StudioViewModel("p1", studio)
        advanceUntilIdle()
        assertEquals("https://example.test/edit.mp4", vm.state.value.playerUrl)
        vm.onEvent(StudioEvent.ToggleBefore)
        assertEquals("https://example.test/source.mp4", vm.state.value.playerUrl)
        vm.onEvent(StudioEvent.OpenVersions)
        advanceUntilIdle()
        assertEquals(2, vm.state.value.versions.size)
        vm.onEvent(StudioEvent.RestoreVersion("job_1"))
        advanceUntilIdle()
        assertEquals("job_1", studio.restored)
        assertFalse(vm.state.value.showVersions)
    }

    @Test fun confirmedCaptionsAreSentForTrainingOnlyWhenUnchanged() = runTest {
        val studio = FakeStudioRepository()
        val vm = StudioViewModel("p1", studio, trainingEnabled = true)
        advanceUntilIdle()
        assertTrue(vm.state.value.trainingEnabled)
        vm.onEvent(StudioEvent.Speed(2.0)) // unsaved change: render first
        vm.effects.test {
            vm.onEvent(StudioEvent.ConfirmCaptions)
            assertIs<StudioEffect.ShowMessage>(awaitItem())
        }
        assertTrue(studio.confirmedProjects.isEmpty())
        vm.onEvent(StudioEvent.Undo)
        vm.effects.test {
            vm.onEvent(StudioEvent.ConfirmCaptions)
            advanceUntilIdle()
            assertTrue((awaitItem() as StudioEffect.ShowMessage).message.contains("12 lines"))
        }
        assertEquals(listOf("p1"), studio.confirmedProjects)
    }

    @Test fun aServerErrorShowsRetry() = runTest {
        val studio = FakeStudioRepository().apply { failWith = "offline" }
        val vm = StudioViewModel("p1", studio)
        advanceUntilIdle()
        assertEquals("offline", vm.state.value.error)
        studio.failWith = null
        vm.onEvent(StudioEvent.Retry)
        advanceUntilIdle()
        assertNotNull(vm.state.value.timeline)
    }
}

class ProjectsToolsTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val list = listOf(
        project("a", "Zebra run", duration = 30).copy(updatedAtMillis = 3, folder = "Valorant"),
        project("b", "Alpha test", duration = 300).copy(updatedAtMillis = 1),
        project("c", "Middle", duration = 100).copy(updatedAtMillis = 2, folder = "Valorant"),
    )

    @Test fun sortFoldersAndSelectionDelete() = runTest {
        val repo = InMemoryProjectRepository(list, latencyMs = 0)
        val studio = FakeStudioRepository(list.toMutableList())
        val vm = ProjectsViewModel(repo, studio = studio)
        advanceUntilIdle()
        assertEquals(listOf("a", "c", "b"), vm.state.value.visible.map { it.id }) // most recent first
        vm.onEvent(ProjectsEvent.SortSelected(ProjectSort.Name))
        assertEquals(listOf("b", "c", "a"), vm.state.value.visible.map { it.id })
        assertEquals(listOf("Valorant"), vm.state.value.folders)
        vm.onEvent(ProjectsEvent.FolderSelected("Valorant"))
        assertEquals(setOf("a", "c"), vm.state.value.visible.map { it.id }.toSet())

        vm.onEvent(ProjectsEvent.StartSelecting(list[0]))
        vm.onEvent(ProjectsEvent.ProjectClicked(list[2])) // ticks, doesn't open
        assertEquals(setOf("a", "c"), vm.state.value.selection)
        vm.onEvent(ProjectsEvent.DeleteClicked(null))
        assertIs<ProjectsDialog.ConfirmDelete>(vm.state.value.dialog)
        vm.effects.test {
            vm.onEvent(ProjectsEvent.DialogConfirmed)
            advanceUntilIdle()
            assertEquals(ProjectsEffect.ShowMessage("2 projects deleted."), awaitItem())
        }
        assertEquals(listOf("b"), studio.projects.map { it.id })
        assertNull(vm.state.value.selection)
    }

    @Test fun renameMoveDuplicateAndOfflineRefresh() = runTest {
        val repo = InMemoryProjectRepository(list, latencyMs = 0)
        val studio = FakeStudioRepository(list.toMutableList())
        val vm = ProjectsViewModel(repo, studio = studio)
        advanceUntilIdle()
        vm.onEvent(ProjectsEvent.RenameClicked(list[1]))
        vm.onEvent(ProjectsEvent.DialogTextChanged("Renamed"))
        vm.onEvent(ProjectsEvent.DialogConfirmed)
        vm.onEvent(ProjectsEvent.MoveClicked(list[1]))
        vm.onEvent(ProjectsEvent.DialogTextChanged("Shorts"))
        vm.onEvent(ProjectsEvent.DialogConfirmed)
        vm.onEvent(ProjectsEvent.DuplicateClicked(list[2]))
        advanceUntilIdle()
        assertEquals("Renamed", studio.details[0].second["title"])
        assertEquals("Shorts", studio.details[1].second["folder"])
        assertEquals("c_copy", studio.projects.first().id)

        studio.refreshFails = true
        vm.onEvent(ProjectsEvent.Refresh)
        advanceUntilIdle()
        assertTrue(vm.state.value.offline)
        studio.refreshFails = false
        vm.onEvent(ProjectsEvent.Refresh)
        advanceUntilIdle()
        assertFalse(vm.state.value.offline)
    }
}

class CreateFlowExtrasTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    /** Finishes every upload at once. */
    private class InstantQueue : UploadQueue {
        private val state = MutableStateFlow<UploadState?>(null)
        override val current: StateFlow<UploadState?> = state
        override fun start(video: PickedVideo) {
            state.value = UploadState.Done(com.clipforge.app.domain.model.MediaFile("main_" + video.fileName, video.fileName, video.sizeBytes, video.durationSeconds))
        }
        override fun cancel() { state.value = null }
        override fun clear() { state.value = null }
    }

    private fun video(name: String) = PickedVideo("content://$name", name, 1_000_000, "video/mp4", 30)

    @Test fun severalClipsUploadAndAreJoinedInOrder() = runTest {
        val vm = NewProjectViewModel(InstantQueue(), EditType.Gaming, FakeMediaRepository(chunkDelayMs = 1))
        advanceUntilIdle()
        vm.onEvent(NewProjectEvent.VideosPicked(listOf(video("a.mp4"), video("b.mp4"), video("c.mp4"))))
        advanceUntilIdle()
        assertEquals(2, vm.state.value.extraClips.size)
        assertTrue(vm.state.value.canContinue)
        vm.effects.test {
            vm.onEvent(NewProjectEvent.Continue)
            val open = assertIs<NewProjectEffect.OpenAiSettings>(awaitItem())
            assertEquals("main_a.mp4", open.mediaId)
            assertEquals(2, open.extraMediaIds.size)
        }
        vm.onEvent(NewProjectEvent.RemoveClip(0))
        assertEquals(listOf("c.mp4"), vm.state.value.extraClips.map { it.fileName })
    }

    @Test fun sharedVideosStartUploadingStraightAway() = runTest {
        val vm = NewProjectViewModel(InstantQueue(), null, FakeMediaRepository(chunkDelayMs = 1), shared = listOf(video("shared.mp4")))
        advanceUntilIdle()
        assertEquals("shared.mp4", vm.state.value.upload?.fileName)
    }

    @Test fun templatesFillTheSettingsAndTheEstimateIsShown() = runTest {
        val projects = InMemoryProjectRepository(emptyList(), latencyMs = 0)
        val media = FakeMediaRepository(chunkDelayMs = 1)
        val studio = FakeStudioRepository()
        val vm = AiSettingsViewModel(
            EditType.Gaming, "m1", media, StartAiEditUseCase(projects, FakeEditJobRepository(projects, backgroundScope)),
            extraMediaIds = listOf("m2"), studio = studio,
        )
        advanceUntilIdle()
        assertEquals(2, vm.state.value.clipCount)
        assertTrue(vm.state.value.estimateLine!!.contains("3 AI min"))
        val template = EditTemplate.forType(EditType.Gaming)[1]
        vm.onEvent(AiSettingsEvent.TemplateSelected(template))
        assertEquals(template.brief, vm.state.value.settings.brief)
        assertEquals(template.aspectRatio, vm.state.value.settings.aspectRatio)
        assertEquals(listOf("m2"), vm.state.value.settings.extraMediaIds)

        studio.estimate = studio.estimate.copy(fits = false, minutesLeft = 1)
        vm.onEvent(AiSettingsEvent.ToolToggled(com.clipforge.app.domain.model.AiTool.Captions, false))
        advanceUntilIdle()
        assertTrue(vm.state.value.outOfMinutes)
    }

    @Test fun aRunningEditCanBeCancelled() = runTest {
        val projects = InMemoryProjectRepository(listOf(project("1")), latencyMs = 0)
        val jobs = FakeEditJobRepository(projects, backgroundScope)
        val studio = FakeStudioRepository()
        val vm = ProcessingViewModel("job_x", jobs, studio)
        vm.effects.test {
            vm.onEvent(ProcessingEvent.CancelClicked)
            assertTrue(vm.state.value.confirmCancel)
            vm.onEvent(ProcessingEvent.CancelConfirmed)
            advanceUntilIdle()
            assertIs<ProcessingEffect.ShowMessage>(awaitItem())
            assertEquals(ProcessingEffect.GoHome, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf("job_x"), studio.cancelled)
    }
}

class AccountExtrasTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    @Test fun profilePhotoAndServerSettings() = runTest {
        val profiles = FakeProfileRepository()
        val vm = ProfileViewModel(FakeAuthRepository(latencyMs = 0), com.clipforge.app.data.fake.InMemorySettingsRepository(), profiles)
        advanceUntilIdle()
        assertTrue(SettingsLink.VerifyEmail in vm.state.value.links)
        assertEquals("Free plan", vm.state.value.linkValue(SettingsLink.Plans))
        vm.onEvent(ProfileEvent.PhotoPicked(PickedImage(ByteArray(10), "image/jpeg")))
        advanceUntilIdle()
        assertEquals("https://example.test/avatar.jpg", vm.state.value.profile?.avatarUrl)
        vm.onEvent(ProfileEvent.PreferenceToggled(com.clipforge.app.presentation.profile.Preference.NotifyWhenReady, false))
        advanceUntilIdle()
        assertFalse(profiles.profile.value!!.settings.emailNotifications)
    }

    @Test fun confirmingTheEmailWithTheCode() = runTest {
        val profiles = FakeProfileRepository()
        val vm = VerifyEmailViewModel(profiles)
        vm.onEvent(VerifyEmailEvent.Send)
        advanceUntilIdle()
        assertEquals(1, profiles.sentCodes)
        vm.onEvent(VerifyEmailEvent.CodeChanged("12-34-56x"))
        assertEquals("123456", vm.state.value.code)
        vm.effects.test {
            assertIs<VerifyEmailEffect.ShowMessage>(awaitItem()) // "code sent"
            vm.onEvent(VerifyEmailEvent.Verify)
            advanceUntilIdle()
            assertIs<VerifyEmailEffect.ShowMessage>(awaitItem()) // "confirmed"
            assertEquals(VerifyEmailEffect.Verified, awaitItem())
        }
        assertTrue(profiles.profile.value!!.emailVerified)
    }

    @Test fun buyingProChecksThePurchaseWithTheServer() = runTest {
        val profiles = FakeProfileRepository()
        val vm = PlansViewModel(profiles)
        advanceUntilIdle()
        vm.effects.test {
            vm.onEvent(PlansEvent.Buy("clipforge_pro_monthly"))
            assertEquals(PlansEffect.LaunchPurchase("clipforge_pro_monthly"), awaitItem())
            vm.onEvent(PlansEvent.Purchased("clipforge_pro_monthly", "ok-token"))
            advanceUntilIdle()
            assertIs<PlansEffect.ShowMessage>(awaitItem())
        }
        assertTrue(vm.state.value.isPro)
        assertEquals(PlanTier.Pro, profiles.profile.value!!.plan)
    }

    @Test fun editingDefaultsAndFourKNeedsPro() = runTest {
        val profiles = FakeProfileRepository()
        var cleared = false
        val vm = EditingSettingsViewModel(profiles, { if (cleared) 0 else 5_000 }, { cleared = true })
        advanceUntilIdle()
        vm.onEvent(EditingSettingsEvent.Language("hi"))
        vm.onEvent(EditingSettingsEvent.Quality(VideoQuality.UltraHD))
        vm.onEvent(EditingSettingsEvent.ClearCacheConfirmed)
        advanceUntilIdle()
        assertEquals("hi", profiles.profile.value!!.settings.captionLanguage)
        assertEquals(VideoQuality.FullHD, profiles.profile.value!!.settings.defaultQuality)
        assertEquals(0, vm.state.value.cacheBytes)
    }

    @Test fun coverPictureIsMadeThenSaved() = runTest {
        val projects = InMemoryProjectRepository(listOf(project("1", "My best clutch ever today")), latencyMs = 0)
        val saved = mutableListOf<String>()
        val vm = CoverViewModel("1", projects, FakeStudioRepository()) { url, name -> saved += "$name@$url"; "content://saved" }
        advanceUntilIdle()
        // A short, upper-case version of the title to post with.
        val text = vm.state.value.text
        assertTrue(text.isNotBlank() && text == text.uppercase() && text.split(' ').size <= 4, text)
        vm.onEvent(CoverEvent.LookSelected(CoverLook.Gaming))
        vm.onEvent(CoverEvent.Make)
        advanceUntilIdle()
        assertTrue(vm.state.value.picture!!.url.contains("look=gaming"))
        vm.onEvent(CoverEvent.Save)
        advanceUntilIdle()
        assertTrue(vm.state.value.saved)
        assertEquals(1, saved.size)
    }
}
