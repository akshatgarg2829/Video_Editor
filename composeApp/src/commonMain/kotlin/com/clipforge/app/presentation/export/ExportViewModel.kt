package com.clipforge.app.presentation.export

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.Destination
import com.clipforge.app.domain.model.ExportSettings
import com.clipforge.app.domain.model.FrameRate
import com.clipforge.app.domain.model.PublishMetadata
import com.clipforge.app.domain.model.VideoQuality
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.usecase.EstimateExportSizeUseCase
import com.clipforge.app.domain.usecase.ExportAndPublishUseCase
import com.clipforge.app.domain.usecase.ExportOutcome
import com.clipforge.app.domain.usecase.platformCount
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.domain.util.oneDecimal
import com.clipforge.app.domain.util.pluralize
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.launch

data class ExportUiState(
    val title: String = "",
    val durationSeconds: Int = 0,
    val aspectLabel: String = "",
    val quality: VideoQuality = VideoQuality.FullHD,
    val frameRate: FrameRate = FrameRate.Fps60,
    val destinations: Set<Destination> = setOf(Destination.YouTube, Destination.YouTubeShorts, Destination.Device),
    val sizeGigabytes: Double = 0.0,
    val metadata: PublishMetadata? = null,
    val isExporting: Boolean = false,
    val error: String? = null,
    /** Set once the export finished; the screen switches to the success view. */
    val success: ExportSuccess? = null,
) {
    val sizeLabel: String get() = Strings.Units.gigabytes(oneDecimal(sizeGigabytes))
    val summary: String get() = Strings.Export.summary(formatDuration(durationSeconds), aspectLabel, quality.label, sizeLabel)
    val canExport: Boolean get() = destinations.isNotEmpty() && !isExporting
}

data class ExportSuccess(val message: String)

sealed interface ExportEvent {
    data class QualitySelected(val value: VideoQuality) : ExportEvent
    data class FrameRateSelected(val value: FrameRate) : ExportEvent
    data class DestinationToggled(val destination: Destination) : ExportEvent
    data object ExportClicked : ExportEvent
    data object BackToHomeClicked : ExportEvent
    data object OpenProjectsClicked : ExportEvent
}

sealed interface ExportEffect {
    data object GoHome : ExportEffect
    data object OpenProjects : ExportEffect
}

class ExportViewModel(
    private val projectId: String,
    private val projects: ProjectRepository,
    private val exportAndPublish: ExportAndPublishUseCase,
    private val estimateSize: EstimateExportSizeUseCase = EstimateExportSizeUseCase(),
) : MviViewModel<ExportUiState, ExportEvent, ExportEffect>(ExportUiState()) {

    init {
        viewModelScope.launch {
            val project = projects.getProject(projectId) ?: return@launch
            setState {
                copy(title = project.title, durationSeconds = project.durationSeconds, aspectLabel = project.aspectRatio.label)
                    .withSize()
            }
            val metadata = projects.getPublishMetadata(projectId)
            setState { copy(metadata = metadata) }
        }
    }

    override fun onEvent(event: ExportEvent) {
        when (event) {
            is ExportEvent.QualitySelected -> setState { copy(quality = event.value).withSize() }
            is ExportEvent.FrameRateSelected -> setState { copy(frameRate = event.value).withSize() }
            is ExportEvent.DestinationToggled -> setState {
                val d = event.destination
                copy(destinations = if (d in destinations) destinations - d else destinations + d, error = null)
            }
            ExportEvent.ExportClicked -> export()
            ExportEvent.BackToHomeClicked -> sendEffect(ExportEffect.GoHome)
            ExportEvent.OpenProjectsClicked -> sendEffect(ExportEffect.OpenProjects)
        }
    }

    private fun ExportUiState.withSize() = copy(sizeGigabytes = estimateSize(durationSeconds, quality, frameRate))

    private fun export() {
        if (currentState.isExporting) return
        val settings = ExportSettings(currentState.quality, currentState.frameRate, currentState.destinations)
        setState { copy(isExporting = true, error = null) }
        viewModelScope.launch {
            when (val outcome = exportAndPublish(projectId, settings)) {
                is ExportOutcome.Success -> {
                    val count = outcome.result.publishedTo.platformCount()
                    val where = if (count == 0) Strings.Export.SAVED_TO_DEVICE else Strings.Export.publishedTo(pluralize(count, Strings.Units.PLATFORM))
                    setState {
                        copy(
                            isExporting = false,
                            success = ExportSuccess(
                                Strings.Export.success(outcome.result.quality.label, Strings.Units.gigabytes(oneDecimal(outcome.result.sizeGigabytes)), where),
                            ),
                        )
                    }
                }
                ExportOutcome.NoDestination -> setState { copy(isExporting = false, error = Strings.Export.ERROR_NO_DESTINATION) }
                is ExportOutcome.Failure -> setState { copy(isExporting = false, error = outcome.message) }
            }
        }
    }
}
