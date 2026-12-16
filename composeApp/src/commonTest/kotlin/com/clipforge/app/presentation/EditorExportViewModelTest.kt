package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.data.fake.FakeExportRepository
import com.clipforge.app.data.fake.FakeMediaRepository
import com.clipforge.app.domain.model.Caption
import com.clipforge.app.domain.model.MediaFile
import com.clipforge.app.presentation.editor.CaptionsStatus
import com.clipforge.app.domain.model.PickedVideo
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.domain.model.VideoSource
import com.clipforge.app.domain.repository.MediaRepository
import com.clipforge.app.presentation.editor.SeekRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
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

    private val media = FakeMediaRepository()

    private fun TestScope.loaded(): EditorViewModel = EditorViewModel("1", repo, media).also { advanceUntilIdle() }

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
        val vm = EditorViewModel("nope", repo, media)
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

    @Test fun withoutAVideoThePlaceholderIsShown() = runTest {
        val vm = loaded()
        assertNull(vm.state.value.video)
        assertFalse(vm.state.value.isVideoLoading)
    }

    @Test fun aRealVideoIsPlayedByThePlayer() = runTest {
        media.videos["1"] = VideoSource("http://server/video.mp4", durationSeconds = 19, edited = true)
        val vm = loaded()
        assertEquals("http://server/video.mp4", vm.state.value.video?.url)
        assertEquals(19, vm.state.value.durationSeconds) // the video's own length wins

        vm.onEvent(EditorEvent.TogglePlay)
        assertTrue(vm.state.value.isPlaying)
        advanceTimeBy(5000)
        assertEquals(0L, vm.state.value.positionMillis) // nothing simulated: the player reports the time

        vm.onEvent(EditorEvent.PlayerProgress(positionMillis = 4_200, durationMillis = 19_400))
        assertEquals(4, vm.state.value.positionSeconds)
        assertEquals("0:04 / 0:19", vm.state.value.timeLabel)

        vm.onEvent(EditorEvent.PlayerPaused) // e.g. the app went to the background
        assertFalse(vm.state.value.isPlaying)
    }

    @Test fun tappingTheTimelineSeeks() = runTest {
        media.videos["1"] = VideoSource("http://server/video.mp4", durationSeconds = 20, edited = true)
        val vm = loaded()
        vm.onEvent(EditorEvent.SeekTo(0.5f))
        assertEquals(SeekRequest(10_000, 1), vm.state.value.seek)
        assertEquals(0.5f, vm.state.value.playheadFraction)
        vm.onEvent(EditorEvent.SeekTo(0.5f)) // same place again: still a new request
        assertEquals(SeekRequest(10_000, 2), vm.state.value.seek)
    }

    @Test fun playingAgainAfterTheEndStartsOver() = runTest {
        media.videos["1"] = VideoSource("http://server/video.mp4", durationSeconds = 20, edited = false)
        val vm = loaded()
        vm.onEvent(EditorEvent.TogglePlay)
        vm.onEvent(EditorEvent.PlayerEnded)
        assertFalse(vm.state.value.isPlaying)
        assertEquals(1f, vm.state.value.playheadFraction)

        vm.onEvent(EditorEvent.TogglePlay)
        assertTrue(vm.state.value.isPlaying)
        assertEquals(0L, vm.state.value.seek?.positionMillis)
    }

    private val lines = listOf(
        Caption(0, 2_000, "Welcome back to the channel."),
        Caption(2_000, 4_500, "Today we are testing captions."),
        Caption(6_000, 8_000, "See you next time."),
    )

    @Test fun captionsLoadForTheVideoAndFollowThePlayhead() = runTest {
        media.videos["1"] = VideoSource("http://server/edit.mp4", durationSeconds = 10, edited = true, mediaId = "med_out")
        media.captions["med_out"] = lines
        val vm = loaded()
        assertEquals(CaptionsStatus.Ready, vm.state.value.captionsStatus)
        assertEquals(3, vm.state.value.captions.size)
        assertEquals("Welcome back to the channel.", vm.state.value.captionOnVideo)

        vm.onEvent(EditorEvent.PlayerProgress(positionMillis = 3_000, durationMillis = 10_000))
        assertEquals("Today we are testing captions.", vm.state.value.captionOnVideo)
        vm.onEvent(EditorEvent.PlayerProgress(positionMillis = 5_000, durationMillis = 10_000))
        assertNull(vm.state.value.captionOnVideo) // a pause between lines

        vm.onEvent(EditorEvent.ShowCaptionsChanged(false))
        vm.onEvent(EditorEvent.PlayerProgress(positionMillis = 7_000, durationMillis = 10_000))
        assertNull(vm.state.value.captionOnVideo) // hidden on the video...
        assertEquals(lines[2], vm.state.value.activeCaption) // ...but the panel still highlights the line
    }

    @Test fun tappingACaptionJumpsToIt() = runTest {
        media.videos["1"] = VideoSource("http://server/edit.mp4", durationSeconds = 10, edited = true, mediaId = "med_out")
        media.captions["med_out"] = lines
        val vm = loaded()
        vm.effects.test {
            vm.onEvent(EditorEvent.ToolSelected(EditorTool.Captions))
            expectNoEvents() // the Captions tool has a panel, so no "coming soon" message
        }
        assertEquals(EditorTool.Captions, vm.state.value.selectedTool)
        vm.onEvent(EditorEvent.CaptionTapped(lines[2]))
        assertEquals(6_000L, vm.state.value.seek?.positionMillis)
        assertEquals(lines[2], vm.state.value.activeCaption)
    }

    @Test fun captionStatusExplainsWhyThereAreNone() = runTest {
        assertEquals(CaptionsStatus.NoVideo, loaded().state.value.captionsStatus) // sample project, no video

        media.videos["1"] = VideoSource("http://server/raw.mp4", durationSeconds = 10, edited = false, mediaId = "med_raw")
        assertEquals(CaptionsStatus.None, loaded().state.value.captionsStatus) // the original footage has none

        val offline = object : MediaRepository by media {
            override suspend fun captionsFor(mediaId: String): List<Caption>? = error("offline")
        }
        val vm = EditorViewModel("1", repo, offline).also { advanceUntilIdle() }
        assertEquals(CaptionsStatus.Failed, vm.state.value.captionsStatus)
        assertEquals("http://server/raw.mp4", vm.state.value.video?.url) // the video still plays
    }

    @Test fun videoProblemsAreExplained() = runTest {
        val broken = object : MediaRepository {
            override fun upload(video: PickedVideo): Flow<UploadState> = emptyFlow()
            override suspend fun getMedia(id: String): MediaFile? = null
            override suspend fun playbackFor(projectId: String): VideoSource? = error("offline")
            override suspend fun captionsFor(mediaId: String): List<Caption>? = error("offline")
        }
        val vm = EditorViewModel("1", repo, broken)
        vm.effects.test {
            advanceUntilIdle()
            assertEquals(EditorEffect.ShowMessage(Strings.Editor.VIDEO_LOAD_FAILED), awaitItem())
        }
        assertNull(vm.state.value.video) // the placeholder stays usable
        assertFalse(vm.state.value.isLoading)

        media.videos["1"] = VideoSource("http://server/video.mp4", durationSeconds = 20, edited = true)
        val playing = loaded()
        playing.onEvent(EditorEvent.TogglePlay)
        playing.effects.test {
            playing.onEvent(EditorEvent.PlayerFailed)
            assertEquals(EditorEffect.ShowMessage(Strings.Editor.VIDEO_PLAY_FAILED), awaitItem())
        }
        assertFalse(playing.state.value.isPlaying)
    }

    @Test fun flagsProjectsStillRendering() = runTest {
        val editing = InMemoryProjectRepository(listOf(project("9", status = ProjectStatus.Editing)), latencyMs = 0)
        val vm = EditorViewModel("9", editing, media)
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
            assertEquals("0.9 GB", sizeLabel) // 1080p at 30 fps
            assertEquals("10:24 · 16:9 · 1080p · 0.9 GB", summary)
            assertNotNull(metadata)
        }
    }

    @Test fun qualityAndFrameRateChangeTheSize() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.onEvent(ExportEvent.QualitySelected(VideoQuality.UltraHD))
        assertEquals("2.8 GB", vm.state.value.sizeLabel)
        vm.onEvent(ExportEvent.FrameRateSelected(FrameRate.Fps60))
        assertEquals("4.1 GB", vm.state.value.sizeLabel)
    }

    @Test fun savingToThePhoneAlwaysHappens() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.onEvent(ExportEvent.DestinationToggled(Destination.Device)) // can't be turned off
        assertTrue(Destination.Device in vm.state.value.destinations)
        vm.onEvent(ExportEvent.DestinationToggled(Destination.YouTube)) // the only app picked by default
        assertTrue(vm.state.value.canExport) // no app to share to is fine: it's still saved
    }

    @Test fun exportShowsProgressThenSuccessWithShareButtons() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.onEvent(ExportEvent.DestinationToggled(Destination.InstagramReels))
        vm.onEvent(ExportEvent.ExportClicked)
        runCurrent()
        assertTrue(vm.state.value.isExporting)
        assertEquals(Strings.Export.RENDERING, vm.state.value.progressLabel)
        assertEquals(0.4f, vm.state.value.progressFraction) // half of rendering = 40 %
        advanceUntilIdle()
        val success = assertNotNull(vm.state.value.success)
        assertEquals(listOf(Destination.YouTube, Destination.InstagramReels), success.shareTargets)
        assertFalse(vm.state.value.isExporting)
        assertNull(vm.state.value.progress)
    }

    @Test fun sharingSendsTheVideoWithTitleAndTags() = runTest {
        val saved = object : ExportRepository {
            override suspend fun export(projectId: String, settings: com.clipforge.app.domain.model.ExportSettings, onProgress: (com.clipforge.app.domain.model.ExportProgress) -> Unit) =
                Result.success(com.clipforge.app.domain.model.ExportResult("1", settings.quality, 0.2, settings.destinations, savedUri = "content://video/1", fileName = "Minecraft_1080p.mp4"))
        }
        val vm = vm(saved)
        advanceUntilIdle()
        vm.onEvent(ExportEvent.ExportClicked)
        advanceUntilIdle()
        assertTrue(vm.state.value.success!!.message.contains("Minecraft_1080p.mp4"))
        vm.effects.test {
            vm.onEvent(ExportEvent.ShareClicked(Destination.YouTube))
            val share = assertIs<ExportEffect.Share>(awaitItem())
            assertEquals("content://video/1", share.uri)
            assertEquals(Destination.YouTube, share.destination)
            assertTrue(share.text.startsWith(vm.state.value.metadata!!.title))
            vm.onEvent(ExportEvent.CopyMetadataClicked)
            assertIs<ExportEffect.CopyText>(awaitItem())
            assertEquals(ExportEffect.ShowMessage(Strings.Export.COPIED), awaitItem())
        }
    }

    @Test fun failureShowsError() = runTest {
        val vm = vm(FailingExportRepository("The edit failed. Please try again."))
        advanceUntilIdle()
        vm.onEvent(ExportEvent.ExportClicked)
        advanceUntilIdle()
        assertEquals("The edit failed. Please try again.", vm.state.value.error)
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
