package com.clipforge.app.testutil

import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.MediaFile
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.ProjectStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

/**
 * ViewModels launch on Dispatchers.Main (viewModelScope). Tests swap it for a
 * test dispatcher so coroutines run on virtual time; call [setUp]/[tearDown]
 * from @BeforeTest/@AfterTest.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = StandardTestDispatcher()) {
    fun setUp() = Dispatchers.setMain(dispatcher)
    fun tearDown() = Dispatchers.resetMain()
}

fun project(
    id: String,
    title: String = "Project $id",
    type: EditType = EditType.Gaming,
    status: ProjectStatus = ProjectStatus.Ready,
    duration: Int = 600,
    source: Int = 2400,
) = Project(id, title, type, status, duration, source, "Just now", aspectRatio = AspectRatio.Landscape)

val sampleMedia = MediaFile("m1", "gameplay_raw_0412.mp4", 2_400_000_000, 2526)

/** The video "picked" in tests (2.4 GB, 42:06). */
val sampleVideo = com.clipforge.app.data.sample.SampleData.pickedVideo
