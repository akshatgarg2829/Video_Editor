package com.clipforge.app.presentation.processing

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.EditJob
import com.clipforge.app.domain.model.JobStage
import com.clipforge.app.domain.repository.EditJobRepository
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlin.math.ceil

enum class StepStatus { Pending, Active, Done }

data class StepUi(val label: String, val status: StepStatus, val percent: Int)

data class ProcessingUiState(
    val progress: Float = 0f,
    val projectId: String? = null,
    val title: String = "",
    val subtitle: String = "",
    val minutesLeft: Int = 0,
    val steps: List<StepUi> = JobStage.entries.map { StepUi(it.label, StepStatus.Pending, 0) },
    val error: String? = null,
    val isCancelling: Boolean = false,
    val confirmCancel: Boolean = false,
) {
    val percent: Int get() = (progress * 100).toInt()
    val isDone: Boolean get() = progress >= 1f
}

sealed interface ProcessingEvent {
    data object PreviewClicked : ProcessingEvent
    data object KeepInBackgroundClicked : ProcessingEvent
    data object CancelClicked : ProcessingEvent
    data object CancelConfirmed : ProcessingEvent
    data object CancelDismissed : ProcessingEvent
    data object WatchLiveClicked : ProcessingEvent
}

sealed interface ProcessingEffect {
    data class OpenEditor(val projectId: String) : ProcessingEffect
    data object GoHome : ProcessingEffect
    data class ShowMessage(val message: String) : ProcessingEffect
    data class OpenLive(val jobId: String) : ProcessingEffect
}

class ProcessingViewModel(
    private val jobId: String,
    jobs: EditJobRepository,
    /** Cancels the edit on the server; null (tests) hides nothing but does nothing. */
    private val studio: com.clipforge.app.domain.repository.StudioRepository? = null,
) : MviViewModel<ProcessingUiState, ProcessingEvent, ProcessingEffect>(ProcessingUiState()) {

    init {
        viewModelScope.launch {
            jobs.observeJob(jobId)
                .catch { setState { copy(error = it.message ?: Strings.Errors.JOB_LOST) } }
                .collect { job -> setState { job.toUi() } }
        }
    }

    override fun onEvent(event: ProcessingEvent) {
        when (event) {
            ProcessingEvent.PreviewClicked -> currentState.projectId
                ?.takeIf { currentState.isDone }
                ?.let { sendEffect(ProcessingEffect.OpenEditor(it)) }
            ProcessingEvent.KeepInBackgroundClicked -> sendEffect(ProcessingEffect.GoHome)
            ProcessingEvent.CancelClicked -> if (!currentState.isDone) setState { copy(confirmCancel = true) }
            ProcessingEvent.CancelDismissed -> setState { copy(confirmCancel = false) }
            ProcessingEvent.CancelConfirmed -> cancel()
            ProcessingEvent.WatchLiveClicked -> sendEffect(ProcessingEffect.OpenLive(jobId))
        }
    }

    private fun cancel() {
        val repo = studio ?: return
        setState { copy(confirmCancel = false, isCancelling = true) }
        viewModelScope.launch {
            try {
                repo.cancelJob(jobId)
                sendEffect(ProcessingEffect.ShowMessage(Strings.Processing.CANCELLED))
                sendEffect(ProcessingEffect.GoHome)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                setState { copy(isCancelling = false) }
                sendEffect(ProcessingEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            }
        }
    }

    companion object {
        /** Expected total render time used for the countdown, in minutes. */
        private const val TOTAL_MINUTES = 4f

        fun stepsFor(progress: Float): List<StepUi> = JobStage.entries.map { stage ->
            when {
                progress >= stage.endsAt -> StepUi(stage.label, StepStatus.Done, 100)
                progress >= stage.startsAt -> StepUi(
                    stage.label,
                    StepStatus.Active,
                    (((progress - stage.startsAt) / (stage.endsAt - stage.startsAt)) * 100).toInt(),
                )
                else -> StepUi(stage.label, StepStatus.Pending, 0)
            }
        }

        fun EditJob.toUi(): ProcessingUiState {
            val target = settings.targetLength.seconds
            val output = if (settings.makesShorts) Strings.Processing.clips(settings.shortsCount, formatDuration(settings.shortSeconds), formatDuration(sourceDurationSeconds))
            else if (target != null) Strings.Processing.outputWithTarget(formatDuration(target), formatDuration(sourceDurationSeconds))
            else Strings.Processing.outputFromSource(formatDuration(sourceDurationSeconds))
            return ProcessingUiState(
                progress = progress,
                projectId = projectId,
                title = projectTitle,
                subtitle = Strings.Processing.subtitle(settings.type.shortLabel, settings.aspectRatio.label, output),
                minutesLeft = if (isFinished) 0 else ceil((1f - progress) * TOTAL_MINUTES).toInt().coerceAtLeast(1),
                steps = stepsFor(progress),
                error = error,
            )
        }
    }
}
