package com.clipforge.app.presentation

import app.cash.turbine.test
import com.clipforge.app.testutil.MainDispatcherRule
import com.clipforge.app.data.fake.FakeLiveRepository
import com.clipforge.app.domain.model.LiveBox
import com.clipforge.app.domain.model.LiveView
import com.clipforge.app.domain.repository.LiveRepository
import com.clipforge.app.presentation.live.LiveEffect
import com.clipforge.app.presentation.live.LiveEvent
import com.clipforge.app.presentation.live.LiveViewModel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveViewModelTest {
    private val main = MainDispatcherRule()
    @BeforeTest fun setUp() = main.setUp()
    @AfterTest fun tearDown() = main.tearDown()

    private fun view(progress: Int, frameVersion: Int, finished: Boolean = false) = LiveView(
        step = if (finished) "done" else "analysing", progress = progress, footageSeconds = 60.0,
        frameAt = frameVersion * 0.5, frameVersion = frameVersion, frameWidth = 270, frameHeight = 480,
        boxes = listOf(LiveBox("car", 0.9, 0.1f, 0.1f, 0.5f, 0.5f)), sideways = false, brightness = 0.4,
        piecesLooked = frameVersion, seen = emptyList(), badShots = emptyList(), kind = null, understood = null,
        kept = emptyList(), cut = emptyList(), shorts = emptyList(), rendering = null, log = listOf("step $progress"),
        finished = finished, error = null,
    )

    @Test fun followsTheEditAndFetchesPicturesOnlyWhenNew() = runTest {
        val repo = FakeLiveRepository(listOf(view(10, 1), view(20, 1), view(40, 2), view(100, 2, finished = true)))
        val vm = LiveViewModel("job_1", repo, pollMillis = 1_000)
        runCurrent()
        assertEquals(10, vm.state.value.view?.progress)
        assertEquals(1, vm.state.value.frameVersion)
        assertTrue(vm.state.value.frame != null)
        assertEquals("http://localhost:8080/live/job_1?t=abc", vm.state.value.browserLink)
        advanceTimeBy(1_001) // same picture: not fetched again
        advanceTimeBy(1_000) // new picture
        advanceUntilIdle()
        assertEquals(100, vm.state.value.view?.progress)
        assertTrue(vm.state.value.view!!.finished)
        assertEquals(2, repo.frameRequests.size, "one fetch per new picture")

        vm.effects.test {
            vm.onEvent(LiveEvent.CopyLinkClicked)
            val copy = assertIs<LiveEffect.CopyToClipboard>(awaitItem())
            assertEquals("http://localhost:8080/live/job_1?t=abc", copy.text)
        }
    }

    @Test fun noLiveViewIsSaid() = runTest {
        val gone = object : LiveRepository {
            override suspend fun live(jobId: String): LiveView? = null
            override suspend fun frame(jobId: String): ByteArray? = null
            override suspend fun browserLink(jobId: String): String? = null
        }
        val vm = LiveViewModel("job_1", gone)
        advanceUntilIdle()
        assertTrue(vm.state.value.unavailable)
        assertNull(vm.state.value.view)
    }
}
