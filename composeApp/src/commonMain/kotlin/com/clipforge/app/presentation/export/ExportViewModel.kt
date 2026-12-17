package com.clipforge.app.presentation.export

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.Destination
import com.clipforge.app.domain.model.ExportProgress
import com.clipforge.app.domain.model.ExportSettings
import com.clipforge.app.domain.model.FrameRate
import com.clipforge.app.domain.model.PublishMetadata
import com.clipforge.app.domain.model.VideoQuality
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.usecase.EstimateExportSizeUseCase
import com.clipforge.app.domain.usecase.ExportAndPublishUseCase
import com.clipforge.app.domain.usecase.ExportOutcome
import com.clipforge.app.domain.util.formatBytes
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.domain.util.oneDecimal
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.launch

data class ExportUiState(
    val title: String = "",
    val durationSeconds: Int = 0,
    val aspectLabel: String = "",
    val quality: VideoQuality = VideoQuality.FullHD,
    val frameRate: FrameRate = FrameRate.Fps30,
    /** Apps to share to once the video is saved (saving to the phone always happens). */
    val destinations: Set<Destination> = setOf(Destination.YouTube, Destination.Device),
    val sizeGigabytes: Double = 0.0,
    val metadata: PublishMetadata? = null,
    val isExporting: Boolean = false,
    /** Where the export is, while it runs. */
    val progress: ExportProgress? = null,
    val error: String? = null,
    /** Set once the export finished; the screen switches to the success view. */
    val success: ExportSuccess? = null,
    /** What to post with: starts as the AI's, the user can change it (saved with the project). */
    val publishTitle: String = "",
    val publishDescription: String = "",
    /** Tags as typed: words or #words separated by spaces or commas. */
    val publishTags: String = "",
    val isMakingShort: Boolean = false,
) {
    val sizeLabel: String get() = Strings.Units.gigabytes(oneDecimal(sizeGigabytes))
    val summary: String get() = Strings.Export.summary(formatDuration(durationSeconds), aspectLabel, quality.label, sizeLabel)
    val canExport: Boolean get() = !isExporting
    val progressLabel: String get() = when (progress) {
        is ExportProgress.Rendering -> Strings.Export.RENDERING
        is ExportProgress.Saving -> Strings.Export.SAVING
        null -> Strings.Export.EXPORTING
    }
    /** 0–1 over the whole export: rendering is the first 80 %, saving the rest. */
    val progressFraction: Float get() = when (val p = progress) {
        is ExportProgress.Rendering -> p.fraction.coerceIn(0f, 1f) * 0.8f
        is ExportProgress.Saving -> 0.8f + p.fraction.coerceIn(0f, 1f) * 0.2f
        null -> 0f
    }
}

data class ExportSuccess(
    val message: String,
    /** The saved video's address on the phone, for sharing; null where saving isn't possible. */
    val savedUri: String?,
    /** The apps chosen on the form, shown as share buttons. */
    val shareTargets: List<Destination>,
)

sealed interface ExportEvent {
    data class QualitySelected(val value: VideoQuality) : ExportEvent
    data class FrameRateSelected(val value: FrameRate) : ExportEvent
    data class DestinationToggled(val destination: Destination) : ExportEvent
    data object ExportClicked : ExportEvent
    /** Share the saved video to [destination] (null: let the user pick an app). */
    data class ShareClicked(val destination: Destination?) : ExportEvent
    data object CopyMetadataClicked : ExportEvent
    data class PublishTitleChanged(val value: String) : ExportEvent
    data class PublishDescriptionChanged(val value: String) : ExportEvent
    data class PublishTagsChanged(val value: String) : ExportEvent
    /** Make a vertical Short from the same footage (a new project). */
    data object MakeShortClicked : ExportEvent
    data object MakeCoverClicked : ExportEvent
    data object BackToHomeClicked : ExportEvent
    data object OpenProjectsClicked : ExportEvent
}

sealed interface ExportEffect {
    data object GoHome : ExportEffect
    data object OpenProjects : ExportEffect
    /** Open the share sheet (or the app for [destination]) with the saved video. */
    data class Share(val uri: String, val destination: Destination?, val text: String) : ExportEffect
    data class CopyText(val text: String) : ExportEffect
    data class ShowMessage(val message: String) : ExportEffect
    data class OpenProcessing(val jobId: String) : ExportEffect
    data class OpenCover(val projectId: String) : ExportEffect
}

/**
 * Export: the server renders the finished edit at the chosen quality and frame rate, the app saves
 * it to the phone's gallery, and then offers to share it to YouTube or Instagram, with the AI's
 * title and tags ready to paste.
 */
class ExportViewModel(
    private val projectId: String,
    private val projects: ProjectRepository,
    private val exportAndPublish: ExportAndPublishUseCase,
    private val estimateSize: EstimateExportSizeUseCase = EstimateExportSizeUseCase(),
    /** Saves the publish text, makes Shorts; null (tests) turns those off. */
    private val studio: com.clipforge.app.domain.repository.StudioRepository? = null,
    /** The user's default quality and frame rate. */
    defaults: com.clipforge.app.domain.model.AccountSettings? = null,
) : MviViewModel<ExportUiState, ExportEvent, ExportEffect>(
    ExportUiState(
        quality = defaults?.defaultQuality ?: VideoQuality.FullHD,
        frameRate = defaults?.defaultFrameRate ?: FrameRate.Fps30,
    ),
) {
    private var savedText: Triple<String, String, String>? = null

    init {
        viewModelScope.launch {
            val project = projects.getProject(projectId) ?: return@launch
            setState {
                copy(title = project.title, durationSeconds = project.durationSeconds, aspectLabel = project.aspectRatio.label)
                    .withSize()
            }
            val metadata = runCatching { projects.getPublishMetadata(projectId) }.getOrNull()
            val description = runCatching { projects.getEditReport(projectId)?.description }.getOrNull().orEmpty()
            val title = project.publishTitle ?: metadata?.title ?: project.title
            val desc = project.publishDescription ?: description
            val tags = (project.publishTags?.map { "#$it" } ?: metadata?.tags.orEmpty()).joinToString(" ")
            savedText = Triple(title, desc, tags)
            setState { copy(metadata = metadata, publishTitle = title, publishDescription = desc, publishTags = tags) }
        }
    }

    override fun onEvent(event: ExportEvent) {
        when (event) {
            is ExportEvent.QualitySelected -> setState { copy(quality = event.value).withSize() }
            is ExportEvent.FrameRateSelected -> setState { copy(frameRate = event.value).withSize() }
            is ExportEvent.DestinationToggled -> setState {
                val d = event.destination
                if (d == Destination.Device) this // always saved to the phone
                else copy(destinations = if (d in destinations) destinations - d else destinations + d, error = null)
            }
            ExportEvent.ExportClicked -> export()
            is ExportEvent.ShareClicked -> currentState.success?.savedUri?.let { uri ->
                sendEffect(ExportEffect.Share(uri, event.destination, metadataText()))
            } ?: sendEffect(ExportEffect.ShowMessage(Strings.Errors.EXPORT_NOT_ON_THIS_PHONE))
            ExportEvent.CopyMetadataClicked -> {
                sendEffect(ExportEffect.CopyText(metadataText()))
                sendEffect(ExportEffect.ShowMessage(Strings.Export.COPIED))
            }
            is ExportEvent.PublishTitleChanged -> setState { copy(publishTitle = event.value.take(100)) }
            is ExportEvent.PublishDescriptionChanged -> setState { copy(publishDescription = event.value.take(5000)) }
            is ExportEvent.PublishTagsChanged -> setState { copy(publishTags = event.value.take(500)) }
            ExportEvent.MakeShortClicked -> makeShort()
            ExportEvent.MakeCoverClicked -> {
                savePublishText()
                sendEffect(ExportEffect.OpenCover(projectId))
            }
            ExportEvent.BackToHomeClicked -> sendEffect(ExportEffect.GoHome)
            ExportEvent.OpenProjectsClicked -> sendEffect(ExportEffect.OpenProjects)
        }
    }

    private fun metadataText(): String {
        val s = currentState
        val tags = tagList(s.publishTags).joinToString(" ") { "#$it" }
        return listOf(s.publishTitle.ifBlank { s.title }, s.publishDescription, tags).filter { it.isNotBlank() }.joinToString("\n\n")
    }

    /** "#valorant, clutch  ace" → [valorant, clutch, ace] */
    private fun tagList(text: String) = text.split(Regex("[\\s,]+")).map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }.distinct()

    /** Saves the title, description and tags with the project if they changed (quietly: it's a nice-to-have). */
    private fun savePublishText() {
        val repo = studio ?: return
        val s = currentState
        val now = Triple(s.publishTitle, s.publishDescription, s.publishTags)
        if (now == savedText) return
        savedText = now
        viewModelScope.launch {
            runCatching { repo.updateDetails(projectId, publishTitle = s.publishTitle, publishDescription = s.publishDescription, publishTags = tagList(s.publishTags)) }
        }
    }

    private fun makeShort() {
        val repo = studio ?: return
        if (currentState.isMakingShort) return
        setState { copy(isMakingShort = true) }
        viewModelScope.launch {
            try {
                val jobId = repo.makeVariant(projectId, com.clipforge.app.domain.model.EditType.Shorts)
                setState { copy(isMakingShort = false) }
                sendEffect(ExportEffect.OpenProcessing(jobId))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                setState { copy(isMakingShort = false) }
                sendEffect(ExportEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            }
        }
    }

    private fun ExportUiState.withSize() = copy(sizeGigabytes = estimateSize(durationSeconds, quality, frameRate))

    private fun export() {
        if (currentState.isExporting) return
        savePublishText()
        val settings = ExportSettings(currentState.quality, currentState.frameRate, currentState.destinations + Destination.Device)
        setState { copy(isExporting = true, error = null, progress = ExportProgress.Rendering(0f)) }
        viewModelScope.launch {
            val outcome = exportAndPublish(projectId, settings) { progress -> setState { copy(progress = progress) } }
            when (outcome) {
                is ExportOutcome.Success -> {
                    val r = outcome.result
                    val size = formatBytes((r.sizeGigabytes * 1_000_000_000).toLong())
                    setState {
                        copy(
                            isExporting = false,
                            progress = null,
                            success = ExportSuccess(
                                message = Strings.Export.saved(r.quality.label, size, r.fileName),
                                savedUri = r.savedUri,
                                shareTargets = destinations.filter { it.isPlatform },
                            ),
                        )
                    }
                }
                ExportOutcome.NoDestination -> setState { copy(isExporting = false, progress = null) }
                is ExportOutcome.Failure -> setState { copy(isExporting = false, progress = null, error = outcome.message) }
            }
        }
    }
}
