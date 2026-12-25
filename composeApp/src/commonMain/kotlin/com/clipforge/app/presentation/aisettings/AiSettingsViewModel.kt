package com.clipforge.app.presentation.aisettings

import com.clipforge.app.domain.model.EditEstimate
import com.clipforge.app.domain.repository.StudioRepository
import com.clipforge.app.domain.usecase.EditTemplate

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.AiTool
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.EditSettings
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.MediaFile
import com.clipforge.app.domain.model.MontageOrder
import com.clipforge.app.domain.model.MontageType
import com.clipforge.app.domain.model.TargetLength
import com.clipforge.app.domain.repository.MediaRepository
import com.clipforge.app.domain.usecase.DefaultEditSettingsUseCase
import com.clipforge.app.domain.usecase.EditSettingsError
import com.clipforge.app.domain.usecase.EstimateRenderMinutesUseCase
import com.clipforge.app.domain.usecase.StartAiEditUseCase
import com.clipforge.app.domain.usecase.StartEditResult
import com.clipforge.app.domain.util.pluralize
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.launch

data class AiSettingsUiState(
    val settings: EditSettings,
    val media: MediaFile? = null,
    val estimatedMinutes: Int = 0,
    val briefError: String? = null,
    val toolsError: String? = null,
    val isStarting: Boolean = false,
    /** What the server says this edit costs (AI minutes, time); null until it answers. */
    val estimate: EditEstimate? = null,
    /** How many clips are joined (1 = a single video). */
    val clipCount: Int = 1,
    val selectedTemplate: EditTemplate? = null,
) {
    val estimateLine: String?
        get() = estimate?.let {
            if (!it.fits) Strings.AiSettings.notEnoughMinutes(it.minutes, it.minutesLeft)
            else Strings.AiSettings.estimateLine(it.minutes, it.minutesLeft, ((it.estimatedSeconds + 59) / 60).coerceAtLeast(1))
        }
    val outOfMinutes: Boolean get() = estimate?.fits == false
    val type: EditType get() = settings.type
    val summary: String
        get() = Strings.AiSettings.summary(
            pluralize(settings.tools.size, Strings.Units.AI_TOOL), settings.aspectRatio.label, settings.targetLength.label, estimatedMinutes,
        )
}

sealed interface AiSettingsEvent {
    data class BriefChanged(val value: String) : AiSettingsEvent
    data class AspectRatioSelected(val value: AspectRatio) : AiSettingsEvent
    data class TargetLengthSelected(val value: TargetLength) : AiSettingsEvent
    data class ToolToggled(val tool: AiTool, val enabled: Boolean) : AiSettingsEvent
    data class TemplateSelected(val template: EditTemplate) : AiSettingsEvent
    /** "How many clips": 1 is one edit, 2–20 make separate Shorts. */
    data class ShortsCountChanged(val count: Int) : AiSettingsEvent
    data class ShortSecondsSelected(val seconds: Int) : AiSettingsEvent
    /** "Montage": what it's made of (None turns it off). */
    data class MontageSelected(val type: MontageType) : AiSettingsEvent
    data class MontageOrderSelected(val order: MontageOrder) : AiSettingsEvent
    data object SeePlans : AiSettingsEvent
    data object Generate : AiSettingsEvent
}

sealed interface AiSettingsEffect {
    data class OpenProcessing(val jobId: String) : AiSettingsEffect
    data class ShowMessage(val message: String) : AiSettingsEffect
    data object OpenPlans : AiSettingsEffect
}

class AiSettingsViewModel(
    type: EditType,
    private val mediaId: String,
    private val media: MediaRepository,
    private val startAiEdit: StartAiEditUseCase,
    private val estimate: EstimateRenderMinutesUseCase = EstimateRenderMinutesUseCase(),
    defaults: DefaultEditSettingsUseCase = DefaultEditSettingsUseCase(),
    /** More clips joined after [mediaId]. */
    private val extraMediaIds: List<String> = emptyList(),
    /** Asks the server for the AI-minutes estimate; null (tests) skips it. */
    private val studio: StudioRepository? = null,
) : MviViewModel<AiSettingsUiState, AiSettingsEvent, AiSettingsEffect>(
    AiSettingsUiState(defaults(type).copy(extraMediaIds = extraMediaIds), clipCount = 1 + extraMediaIds.size),
) {

    init {
        refreshEstimate()
        viewModelScope.launch {
            val file = media.getMedia(mediaId)
            setState { copy(media = file).withEstimate() }
        }
        setState { withEstimate() }
    }

    override fun onEvent(event: AiSettingsEvent) {
        when (event) {
            is AiSettingsEvent.BriefChanged -> {
                update { copy(brief = event.value) }
                setState { copy(briefError = null) }
            }
            is AiSettingsEvent.AspectRatioSelected -> update { copy(aspectRatio = event.value) }
            is AiSettingsEvent.TargetLengthSelected -> update { copy(targetLength = event.value) }
            is AiSettingsEvent.ToolToggled -> {
                update { copy(tools = if (event.enabled) tools + event.tool else tools - event.tool) }
                setState { copy(toolsError = null) }
                if (event.tool == AiTool.Captions) refreshEstimate()
            }
            is AiSettingsEvent.TemplateSelected -> {
                val t = event.template
                update { copy(brief = t.brief, aspectRatio = t.aspectRatio, targetLength = t.targetLength, tools = t.tools, montage = t.montage) }
                setState { copy(selectedTemplate = t, briefError = null, toolsError = null) }
                refreshEstimate()
            }
            is AiSettingsEvent.ShortsCountChanged -> update { copy(shortsCount = event.count.coerceIn(1, EditSettings.MAX_SHORTS)) }
            is AiSettingsEvent.ShortSecondsSelected -> update { copy(shortSeconds = event.seconds.coerceIn(3, 180)) }
            is AiSettingsEvent.MontageSelected -> {
                // A montage is one video: separate Shorts go back to 1.
                update { copy(montage = event.type, shortsCount = if (event.type != MontageType.None) 1 else shortsCount) }
            }
            is AiSettingsEvent.MontageOrderSelected -> update { copy(montageOrder = event.order) }
            AiSettingsEvent.SeePlans -> sendEffect(AiSettingsEffect.OpenPlans)
            AiSettingsEvent.Generate -> generate()
        }
    }

    private var estimateJob: kotlinx.coroutines.Job? = null

    private fun refreshEstimate() {
        val repo = studio ?: return
        estimateJob?.cancel()
        estimateJob = viewModelScope.launch {
            val result = runCatching { repo.estimate(listOf(mediaId) + extraMediaIds, AiTool.Captions in currentState.settings.tools) }
            result.getOrNull()?.let { e -> setState { copy(estimate = e) } }
        }
    }

    private fun update(change: EditSettings.() -> EditSettings) {
        setState { copy(settings = settings.change()).withEstimate() }
    }

    private fun AiSettingsUiState.withEstimate(): AiSettingsUiState =
        copy(estimatedMinutes = estimate(settings, media?.durationSeconds ?: 0))

    private fun generate() {
        if (currentState.isStarting) return
        val file = currentState.media
        if (file == null) {
            sendEffect(AiSettingsEffect.ShowMessage(Strings.AiSettings.VIDEO_LOADING))
            return
        }
        when (startAiEdit.validate(currentState.settings)) {
            EditSettingsError.BriefTooShort -> {
                setState { copy(briefError = Strings.AiSettings.errorBriefTooShort(StartAiEditUseCase.MIN_BRIEF_LENGTH)) }
                return
            }
            EditSettingsError.NoTools -> {
                setState { copy(toolsError = Strings.AiSettings.ERROR_NO_TOOLS) }
                return
            }
            null -> Unit
        }
        setState { copy(isStarting = true) }
        viewModelScope.launch {
            val result = startAiEdit(file, currentState.settings)
            setState { copy(isStarting = false) }
            when (result) {
                is StartEditResult.Started -> sendEffect(AiSettingsEffect.OpenProcessing(result.jobId))
                is StartEditResult.Invalid -> sendEffect(AiSettingsEffect.ShowMessage(Strings.AiSettings.CHECK_SETTINGS))
                is StartEditResult.Failed -> sendEffect(AiSettingsEffect.ShowMessage(result.message))
            }
        }
    }
}
