package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.data.fake.FakeEditJobRepository
import com.clipforge.app.data.fake.FakeMediaRepository
import com.clipforge.app.data.upload.InAppUploadQueue
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.clipforge.app.data.fake.InMemoryProjectRepository
import com.clipforge.app.domain.model.AiTool
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.JobStage
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.model.TargetLength
import com.clipforge.app.domain.usecase.DefaultEditSettingsUseCase
import com.clipforge.app.domain.usecase.StartAiEditUseCase
import com.clipforge.app.domain.usecase.StartEditResult
import com.clipforge.app.presentation.aisettings.AiSettingsEffect
import com.clipforge.app.presentation.aisettings.AiSettingsEvent
import com.clipforge.app.presentation.aisettings.AiSettingsViewModel
import com.clipforge.app.presentation.newproject.NewProjectEffect
import com.clipforge.app.presentation.newproject.NewProjectEvent
import com.clipforge.app.presentation.newproject.NewProjectViewModel
import com.clipforge.app.presentation.newproject.UploadSource
import com.clipforge.app.presentation.processing.ProcessingEffect
import com.clipforge.app.presentation.processing.ProcessingEvent
import com.clipforge.app.presentation.processing.ProcessingViewModel
import com.clipforge.app.presentation.processing.StepStatus
import com.clipforge.app.strings.Strings
import com.clipforge.app.testutil.MainDispatcherRule
import com.clipforge.app.testutil.sampleMedia
import com.clipforge.app.testutil.sampleVideo
import com.clipforge.app.domain.model.UploadState
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import com.clipforge.app.domain.model.MontageOrder
import com.clipforge.app.domain.model.MontageType
import com.clipforge.app.domain.usecase.EditTemplate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NewProjectViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val media = FakeMediaRepository(chunkBytes = 600_000_000, chunkDelayMs = 100)
    // Created on first use, after setUp() has swapped in the test Main dispatcher.
    private val uploads by lazy { InAppUploadQueue(media, CoroutineScope(SupervisorJob() + Dispatchers.Main)) }

    /** What the screen does: PickVideo → the picker opens → the user chooses → VideoPicked. */
    private fun NewProjectViewModel.pickSample() {
        onEvent(NewProjectEvent.PickVideo())
        onEvent(NewProjectEvent.VideoPicked(sampleVideo))
    }

    @Test fun presetIsPreselected() {
        assertEquals(EditType.Podcast, NewProjectViewModel(uploads, EditType.Podcast).state.value.selectedType)
        assertEquals(EditType.Gaming, NewProjectViewModel(uploads).state.value.selectedType)
    }

    @Test fun uploadProgressesToDone() = runTest {
        val vm = NewProjectViewModel(uploads)
        assertFalse(vm.state.value.canContinue)
        vm.pickSample()
        runCurrent()
        val start = assertNotNull(vm.state.value.upload)
        assertEquals("gameplay_raw_0412.mp4", start.fileName)
        assertEquals(0, start.percent)
        advanceTimeBy(201)
        assertEquals(50, vm.state.value.upload!!.percent)
        assertEquals("1.2 GB of 2.4 GB · 42:06 footage", vm.state.value.upload!!.detail)
        advanceUntilIdle()
        assertTrue(vm.state.value.upload!!.isDone)
        assertTrue(vm.state.value.canContinue)
    }

    @Test fun continueBeforeUploadShowsHint() = runTest {
        val vm = NewProjectViewModel(uploads)
        vm.effects.test {
            vm.onEvent(NewProjectEvent.Continue)
            assertEquals(NewProjectEffect.ShowMessage(Strings.NewProject.HINT_UPLOAD_FIRST), awaitItem())
        }
    }

    @Test fun continueAfterUploadOpensSettingsWithType() = runTest {
        val vm = NewProjectViewModel(uploads)
        vm.effects.test {
            vm.pickSample()
            assertEquals(NewProjectEffect.LaunchPicker(UploadSource.Gallery), awaitItem())
            advanceUntilIdle()
            vm.onEvent(NewProjectEvent.TypeSelected(EditType.Shorts))
            vm.onEvent(NewProjectEvent.Continue)
            assertEquals(NewProjectEffect.OpenAiSettings(EditType.Shorts, "med_1"), awaitItem())
        }
    }

    @Test fun cancelRemovesUpload() = runTest {
        val vm = NewProjectViewModel(uploads)
        vm.pickSample()
        advanceTimeBy(150)
        vm.onEvent(NewProjectEvent.CancelUpload)
        advanceUntilIdle()
        assertNull(vm.state.value.upload)
    }

    @Test fun driveAndRecordOpenTheirPickers() = runTest {
        val vm = NewProjectViewModel(uploads)
        vm.effects.test {
            vm.onEvent(NewProjectEvent.PickVideo(UploadSource.Drive))
            assertEquals(NewProjectEffect.LaunchPicker(UploadSource.Drive), awaitItem())
            vm.onEvent(NewProjectEvent.VideoPicked(null)) // closed without choosing
            vm.onEvent(NewProjectEvent.PickVideo(UploadSource.Record))
            assertEquals(NewProjectEffect.LaunchPicker(UploadSource.Record), awaitItem())
        }
        assertTrue(vm.state.value.isPicking)
    }

    @Test fun filesSourceOpensFilesPicker() = runTest {
        val vm = NewProjectViewModel(uploads)
        vm.effects.test {
            vm.onEvent(NewProjectEvent.PickVideo(UploadSource.Files))
            assertEquals(NewProjectEffect.LaunchPicker(UploadSource.Files), awaitItem())
        }
        assertTrue(vm.state.value.isPicking)
    }

    @Test fun theUploadKeepsGoingAfterLeavingTheScreen() = runTest {
        val first = NewProjectViewModel(uploads)
        first.pickSample()
        advanceTimeBy(150)
        first.viewModelScope.cancel() // the user left the screen: its ViewModel is gone

        advanceTimeBy(100)
        val again = NewProjectViewModel(uploads) // ...and came back
        runCurrent()
        assertEquals(50, again.state.value.upload!!.percent)
        advanceUntilIdle()
        assertTrue(again.state.value.canContinue)
    }

    @Test fun continuingForgetsTheUsedUpload() = runTest {
        val vm = NewProjectViewModel(uploads)
        vm.pickSample()
        advanceUntilIdle()
        vm.onEvent(NewProjectEvent.Continue)
        assertNull(uploads.current.value)
        assertTrue(vm.state.value.canContinue) // this screen still shows it (the user may come back)
        assertNull(NewProjectViewModel(uploads).state.value.upload)
    }

    @Test fun backingOutOfPickerChangesNothing() = runTest {
        val vm = NewProjectViewModel(uploads)
        vm.onEvent(NewProjectEvent.PickVideo())
        vm.onEvent(NewProjectEvent.VideoPicked(null))
        advanceUntilIdle()
        assertFalse(vm.state.value.isPicking)
        assertNull(vm.state.value.upload)
    }

    @Test fun failedUploadShowsErrorAndCanBeRetried() = runTest {
        media.failWith = "Can't reach the server."
        val vm = NewProjectViewModel(uploads)
        vm.effects.test {
            vm.pickSample()
            awaitItem() // LaunchPicker
            advanceUntilIdle()
            assertEquals(NewProjectEffect.ShowMessage("Can't reach the server."), awaitItem())
        }
        val failed = vm.state.value.upload!!
        assertTrue(failed.isFailed)
        assertEquals("Can't reach the server.", failed.detail)
        assertFalse(vm.state.value.canContinue)
        assertEquals(Strings.NewProject.UPLOAD_FAILED, vm.state.value.continueHint)

        media.failWith = null
        vm.onEvent(NewProjectEvent.RetryUpload)
        advanceUntilIdle()
        assertTrue(vm.state.value.upload!!.isDone)
    }

    @Test fun cannotPickAgainWhileUploading() = runTest {
        val vm = NewProjectViewModel(uploads)
        vm.pickSample()
        advanceTimeBy(150)
        vm.effects.test {
            assertEquals(NewProjectEffect.LaunchPicker(UploadSource.Gallery), awaitItem()) // from pickSample()
            vm.onEvent(NewProjectEvent.PickVideo())
            expectNoEvents()
        }
    }
}

class AiSettingsViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val media = FakeMediaRepository()

    private suspend fun TestScope.vm(type: EditType = EditType.Gaming): Pair<AiSettingsViewModel, InMemoryProjectRepository> {
        val uploaded = media.upload(sampleVideo).last() as UploadState.Done
        assertEquals("med_1", uploaded.file.id)
        val projects = InMemoryProjectRepository(emptyList(), latencyMs = 0)
        val jobs = FakeEditJobRepository(projects, backgroundScope)
        val vm = AiSettingsViewModel(type, uploaded.file.id, media, StartAiEditUseCase(projects, jobs))
        advanceUntilIdle()
        return vm to projects
    }

    @Test fun startsWithDefaultsForType() = runTest {
        val (vm, _) = vm(EditType.Shorts)
        with(vm.state.value) {
            assertEquals(AspectRatio.Portrait, settings.aspectRatio)
            assertEquals(TargetLength.OneMinute, settings.targetLength)
            assertEquals(sampleMedia.copy(id = "med_1"), media)
            assertTrue(estimatedMinutes >= 1)
            assertTrue(summary.startsWith("7 AI tools on · 9:16 · 60 s"), summary)
        }
    }

    @Test fun howManyClipsAndHowLongEachAreUserInputs() = runTest {
        val (vm, _) = vm()
        assertEquals(1, vm.state.value.settings.shortsCount)
        assertFalse(vm.state.value.settings.makesShorts)
        val before = vm.state.value.estimatedMinutes
        vm.onEvent(AiSettingsEvent.ShortsCountChanged(10))
        vm.onEvent(AiSettingsEvent.ShortSecondsSelected(10))
        with(vm.state.value.settings) {
            assertEquals(10, shortsCount)
            assertEquals(10, shortSeconds)
            assertTrue(makesShorts)
        }
        assertTrue(vm.state.value.estimatedMinutes > before, "more clips take longer to render")
        // Kept within 1–20.
        vm.onEvent(AiSettingsEvent.ShortsCountChanged(99))
        assertEquals(20, vm.state.value.settings.shortsCount)
        vm.onEvent(AiSettingsEvent.ShortsCountChanged(0))
        assertEquals(1, vm.state.value.settings.shortsCount)
    }

    @Test fun montageTypeAndOrderAreUserChoices() = runTest {
        val (vm, _) = vm(EditType.Gaming)
        assertFalse(vm.state.value.settings.makesMontage)
        vm.onEvent(AiSettingsEvent.ShortsCountChanged(5))
        vm.onEvent(AiSettingsEvent.MontageSelected(MontageType.Mix))
        vm.onEvent(AiSettingsEvent.MontageOrderSelected(MontageOrder.BestFirst))
        with(vm.state.value.settings) {
            assertEquals(MontageType.Mix, montage)
            assertEquals(MontageOrder.BestFirst, montageOrder)
            assertTrue(makesMontage)
            assertEquals(1, shortsCount, "a montage is one video")
            assertFalse(makesShorts)
        }
        vm.onEvent(AiSettingsEvent.MontageSelected(MontageType.None))
        assertFalse(vm.state.value.settings.makesMontage)
        // The Montage template is a kill-shot montage.
        vm.onEvent(AiSettingsEvent.TemplateSelected(EditTemplate.forType(EditType.Gaming).first { it.name == Strings.Templates.MONTAGE }))
        assertEquals(MontageType.Kills, vm.state.value.settings.montage)
    }

    @Test fun changingOptionsUpdatesSettingsAndEstimate() = runTest {
        val (vm, _) = vm()
        val before = vm.state.value.estimatedMinutes
        vm.onEvent(AiSettingsEvent.ToolToggled(AiTool.CleanAudio, false))
        vm.onEvent(AiSettingsEvent.ToolToggled(AiTool.CleanAudio, true))
        vm.onEvent(AiSettingsEvent.AspectRatioSelected(AspectRatio.Square))
        vm.onEvent(AiSettingsEvent.TargetLengthSelected(TargetLength.Full))
        with(vm.state.value) {
            assertTrue(AiTool.CleanAudio in settings.tools)
            assertEquals(AspectRatio.Square, settings.aspectRatio)
            assertEquals(TargetLength.Full, settings.targetLength)
            assertTrue(estimatedMinutes > before)
        }
        vm.onEvent(AiSettingsEvent.ToolToggled(AiTool.CleanAudio, false))
        assertFalse(AiTool.CleanAudio in vm.state.value.settings.tools)
    }

    @Test fun shortBriefShowsError() = runTest {
        val (vm, projects) = vm()
        vm.onEvent(AiSettingsEvent.BriefChanged("cut it"))
        vm.onEvent(AiSettingsEvent.Generate)
        advanceUntilIdle()
        assertNotNull(vm.state.value.briefError)
        vm.onEvent(AiSettingsEvent.BriefChanged("cut it short please"))
        assertNull(vm.state.value.briefError)
        assertTrue(projects.getProject("1") == null)
    }

    @Test fun noToolsShowsError() = runTest {
        val (vm, _) = vm()
        AiTool.entries.forEach { vm.onEvent(AiSettingsEvent.ToolToggled(it, false)) }
        vm.onEvent(AiSettingsEvent.Generate)
        assertEquals(Strings.AiSettings.ERROR_NO_TOOLS, vm.state.value.toolsError)
    }

    @Test fun generateCreatesProjectAndOpensProcessing() = runTest {
        val (vm, projects) = vm()
        vm.effects.test {
            vm.onEvent(AiSettingsEvent.Generate)
            val effect = assertIs<AiSettingsEffect.OpenProcessing>(awaitItem())
            assertTrue(effect.jobId.isNotBlank())
        }
        assertEquals("Gameplay raw 0412", projects.getProject("1")?.title)
    }
}

class ProcessingViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    @Test fun stepStatesFollowProgress() {
        val steps = ProcessingViewModel.stepsFor(0.4f)
        assertEquals(listOf(StepStatus.Done, StepStatus.Active, StepStatus.Pending, StepStatus.Pending, StepStatus.Pending), steps.map { it.status })
        // Listening (speech-to-text) runs 0.15 → 0.45, so 0.40 is ~83% of the way.
        assertEquals(83, steps[1].percent)
        // 0.60 is inside rendering (0.50 → 0.95).
        assertEquals(StepStatus.Active, ProcessingViewModel.stepsFor(0.60f)[3].status)
        assertTrue(ProcessingViewModel.stepsFor(1f).all { it.status == StepStatus.Done })
        assertEquals(StepStatus.Active, ProcessingViewModel.stepsFor(0f).first().status)
        assertEquals(JobStage.entries.size, steps.size)
    }

    @Test fun aFailedJobShowsWhy() = runTest {
        val failing = object : com.clipforge.app.domain.repository.EditJobRepository {
            override suspend fun startJob(project: com.clipforge.app.domain.model.Project, mediaId: String, settings: com.clipforge.app.domain.model.EditSettings) = "job_1"
            override suspend fun reEdit(project: com.clipforge.app.domain.model.Project, changes: Map<String, String>) = "job_2"
            override fun observeJob(jobId: String) = kotlinx.coroutines.flow.flowOf(
                com.clipforge.app.domain.model.EditJob("job_1", "prj_1", "Raw", DefaultEditSettingsUseCase()(EditType.Gaming), 60, 0.2f, error = "This file has no video in it."),
            )
        }
        val vm = ProcessingViewModel("job_1", failing)
        advanceUntilIdle()
        assertEquals("This file has no video in it.", vm.state.value.error)
        assertFalse(vm.state.value.isDone)
        assertEquals(0, vm.state.value.minutesLeft)
    }

    @Test fun followsJobUntilDoneThenOpensEditor() = runTest {
        val projects = InMemoryProjectRepository(emptyList(), latencyMs = 0)
        val jobs = FakeEditJobRepository(projects, backgroundScope, tickMs = 100, step = 0.25f)
        val result = StartAiEditUseCase(projects, jobs)(sampleMedia, DefaultEditSettingsUseCase()(EditType.Gaming).copy(targetLength = TargetLength.TenMinutes))
        val started = assertIs<StartEditResult.Started>(result)

        val vm = ProcessingViewModel(started.jobId, jobs)
        runCurrent()
        assertEquals(0, vm.state.value.percent)
        assertEquals("Gameplay raw 0412", vm.state.value.title)
        assertEquals("Gaming · 16:9 · 10:00 from 42:06", vm.state.value.subtitle)
        assertEquals(4, vm.state.value.minutesLeft)

        advanceTimeBy(201)
        assertEquals(50, vm.state.value.percent)
        assertFalse(vm.state.value.isDone)

        advanceTimeBy(1_000) // the job runs in backgroundScope
        runCurrent()
        assertTrue(vm.state.value.isDone)
        assertEquals(0, vm.state.value.minutesLeft)
        assertEquals(ProjectStatus.Ready, projects.getProject(started.projectId)!!.status)

        vm.effects.test {
            vm.onEvent(ProcessingEvent.PreviewClicked)
            assertEquals(ProcessingEffect.OpenEditor(started.projectId), awaitItem())
            vm.onEvent(ProcessingEvent.KeepInBackgroundClicked)
            assertEquals(ProcessingEffect.GoHome, awaitItem())
        }
    }

    @Test fun previewIsIgnoredUntilDone() = runTest {
        val projects = InMemoryProjectRepository(emptyList(), latencyMs = 0)
        val jobs = FakeEditJobRepository(projects, backgroundScope, tickMs = 100, step = 0.25f)
        val started = StartAiEditUseCase(projects, jobs)(sampleMedia, DefaultEditSettingsUseCase()(EditType.Gaming))
            as StartEditResult.Started
        val vm = ProcessingViewModel(started.jobId, jobs)
        runCurrent()
        vm.effects.test {
            vm.onEvent(ProcessingEvent.PreviewClicked)
            expectNoEvents()
        }
    }

    @Test fun unknownJobShowsError() = runTest {
        val projects = InMemoryProjectRepository(emptyList(), latencyMs = 0)
        val vm = ProcessingViewModel("missing", FakeEditJobRepository(projects, backgroundScope))
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)
    }
}
