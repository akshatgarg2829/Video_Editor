package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.data.fake.FakeExportRepository
import com.clipforge.app.data.fake.InMemoryProjectRepository
import com.clipforge.app.data.sample.SampleData
import com.clipforge.app.domain.model.Destination
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.FrameRate
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.model.VideoQuality
import com.clipforge.app.domain.repository.ExportRepository
import com.clipforge.app.domain.usecase.ExportAndPublishUseCase
import com.clipforge.app.presentation.editor.EditorEffect
import com.clipforge.app.presentation.editor.EditorEvent
import com.clipforge.app.presentation.editor.EditorTool
import com.clipforge.app.presentation.editor.EditorViewModel
import com.clipforge.app.presentation.export.ExportEffect
import com.clipforge.app.presentation.export.ExportEvent
import com.clipforge.app.presentation.export.ExportViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.testutil.FailingExportRepository
import com.clipforge.app.testutil.MainDispatcherRule
import com.clipforge.app.testutil.project
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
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

class EditorViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val repo = InMemoryProjectRepository(listOf(project("1", "Minecraft", EditType.Gaming, duration = 5, source = 2526)), latencyMs = 0)

    private fun TestScope.loaded(): EditorViewModel = EditorViewModel("1", repo).also { advanceUntilIdle() }

    @Test fun loadsProjectAndSuggestions() = runTest {
        val vm = loaded()
        with(vm.state.value) {
            assertFalse(isLoading)
            assertEquals("Minecraft", title)
            assertEquals("Saved · 0:05 edit from 42:06", subtitle)
            assertEquals(SampleData.suggestionsFor(EditType.Gaming).size, suggestions.size)
            assertEquals(3, remainingSuggestions)
            assertFalse(canUndo)
        }
    }

    @Test fun missingProjectIsNotFound() = runTest {
        val vm = EditorViewModel("nope", repo)
        advanceUntilIdle()
        assertTrue(vm.state.value.notFound)
    }

    @Test fun applyThenUndoInReverseOrder() = runTest {
        val vm = loaded()
        val (a, b) = vm.state.value.suggestions.map { it.suggestion.id }
        vm.onEvent(EditorEvent.ApplySuggestion(a))
        vm.onEvent(EditorEvent.ApplySuggestion(b))
        vm.onEvent(EditorEvent.ApplySuggestion(b)) // applying twice is ignored
        assertEquals(listOf(a, b), vm.state.value.history)
        assertEquals(1, vm.state.value.remainingSuggestions)

        vm.onEvent(EditorEvent.Undo)
        assertEquals(listOf(a), vm.state.value.history)
        assertFalse(vm.state.value.suggestions.first { it.suggestion.id == b }.applied)
        vm.onEvent(EditorEvent.Undo)
        vm.onEvent(EditorEvent.Undo) // nothing left: no-op
        assertFalse(vm.state.value.canUndo)
        assertEquals(3, vm.state.value.remainingSuggestions)
    }

    @Test fun playbackAdvancesAndStopsAtTheEnd() = runTest {
        val vm = loaded()
        vm.onEvent(EditorEvent.TogglePlay)
        assertTrue(vm.state.value.isPlaying)
        advanceTimeBy(2001)
        assertEquals(2, vm.state.value.positionSeconds)
        assertEquals("0:02 / 0:05", vm.state.value.timeLabel)
        vm.onEvent(EditorEvent.TogglePlay)
        advanceTimeBy(5000)
        assertEquals(2, vm.state.value.positionSeconds)
        assertFalse(vm.state.value.isPlaying)

        vm.onEvent(EditorEvent.TogglePlay)
        advanceUntilIdle()
        assertEquals(5, vm.state.value.positionSeconds)
        assertFalse(vm.state.value.isPlaying)
        assertEquals(1f, vm.state.value.playheadFraction)
    }

    @Test fun exportPausesAndNavigates() = runTest {
        val vm = loaded()
        vm.onEvent(EditorEvent.TogglePlay)
        vm.effects.test {
            vm.onEvent(EditorEvent.ExportClicked)
            assertEquals(EditorEffect.OpenExport("1"), awaitItem())
        }
        assertFalse(vm.state.value.isPlaying)
    }

    @Test fun otherToolsAreSelectableAndExplained() = runTest {
        val vm = loaded()
        vm.effects.test {
            vm.onEvent(EditorEvent.ToolSelected(EditorTool.Trim))
            assertIs<EditorEffect.ShowMessage>(awaitItem())
        }
        assertEquals(EditorTool.Trim, vm.state.value.selectedTool)
    }

    @Test fun flagsProjectsStillRendering() = runTest {
        val editing = InMemoryProjectRepository(listOf(project("9", status = ProjectStatus.Editing)), latencyMs = 0)
        val vm = EditorViewModel("9", editing)
        advanceUntilIdle()
        assertTrue(vm.state.value.stillRendering)
    }
}

class ExportViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private val repo = InMemoryProjectRepository(listOf(project("1", "Minecraft", duration = 624)), latencyMs = 0)

    private fun vm(exports: ExportRepository = FakeExportRepository(repo, latencyMs = 500)) =
        ExportViewModel("1", repo, ExportAndPublishUseCase(exports))

    @Test fun loadsProjectSizeAndMetadata() = runTest {
        val vm = vm()
        advanceUntilIdle()
        with(vm.state.value) {
            assertEquals("Minecraft", title)
            assertEquals("1.2 GB", sizeLabel)
            assertEquals("10:24 · 16:9 · 1080p · 1.2 GB", summary)
            assertNotNull(metadata)
        }
    }

    @Test fun qualityAndFrameRateChangeTheSize() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.onEvent(ExportEvent.QualitySelected(VideoQuality.UltraHD))
        assertEquals("4.1 GB", vm.state.value.sizeLabel)
        vm.onEvent(ExportEvent.FrameRateSelected(FrameRate.Fps30))
        assertEquals("2.8 GB", vm.state.value.sizeLabel)
    }

    @Test fun cannotExportWithoutDestinations() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.state.value.destinations.forEach { vm.onEvent(ExportEvent.DestinationToggled(it)) }
        assertFalse(vm.state.value.canExport)
        vm.onEvent(ExportEvent.ExportClicked)
        advanceUntilIdle()
        assertEquals(Strings.Export.ERROR_NO_DESTINATION, vm.state.value.error)
        vm.onEvent(ExportEvent.DestinationToggled(Destination.Device))
        assertNull(vm.state.value.error)
    }

    @Test fun exportShowsSuccess() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.onEvent(ExportEvent.ExportClicked)
        runCurrent()
        assertTrue(vm.state.value.isExporting)
        advanceUntilIdle()
        val success = assertNotNull(vm.state.value.success)
        // Default destinations: YouTube + Shorts (platforms) + device.
        assertEquals("Exported in 1080p · 1.2 GB and published to 2 platforms. We saved a copy in Projects.", success.message)
        assertFalse(vm.state.value.isExporting)
    }

    @Test fun deviceOnlyExportSaysSaved() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.onEvent(ExportEvent.DestinationToggled(Destination.YouTube))
        vm.onEvent(ExportEvent.DestinationToggled(Destination.YouTubeShorts))
        vm.onEvent(ExportEvent.ExportClicked)
        advanceUntilIdle()
        assertTrue(vm.state.value.success!!.message.contains("saved to your device"))
    }

    @Test fun failureShowsError() = runTest {
        val vm = vm(FailingExportRepository("YouTube is not connected"))
        advanceUntilIdle()
        vm.onEvent(ExportEvent.ExportClicked)
        advanceUntilIdle()
        assertEquals("YouTube is not connected", vm.state.value.error)
        assertNull(vm.state.value.success)
    }

    @Test fun successButtonsNavigate() = runTest {
        val vm = vm()
        vm.effects.test {
            vm.onEvent(ExportEvent.BackToHomeClicked)
            assertEquals(ExportEffect.GoHome, awaitItem())
            vm.onEvent(ExportEvent.OpenProjectsClicked)
            assertEquals(ExportEffect.OpenProjects, awaitItem())
        }
    }
}
