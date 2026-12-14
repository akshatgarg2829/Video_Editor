package com.clipforge.app.presentation.aisettings

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.AiTool
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.EditSettings
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.MediaFile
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
) {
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
    data object Generate : AiSettingsEvent
}

sealed interface AiSettingsEffect {
    data class OpenProcessing(val jobId: String) : AiSettingsEffect
    data class ShowMessage(val message: String) : AiSettingsEffect
}

class AiSettingsViewModel(
    type: EditType,
    private val mediaId: String,
    private val media: MediaRepository,
    private val startAiEdit: StartAiEditUseCase,
    private val estimate: EstimateRenderMinutesUseCase = EstimateRenderMinutesUseCase(),
    defaults: DefaultEditSettingsUseCase = DefaultEditSettingsUseCase(),
) : MviViewModel<AiSettingsUiState, AiSettingsEvent, AiSettingsEffect>(AiSettingsUiState(defaults(type))) {

    init {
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
            }
            AiSettingsEvent.Generate -> generate()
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
