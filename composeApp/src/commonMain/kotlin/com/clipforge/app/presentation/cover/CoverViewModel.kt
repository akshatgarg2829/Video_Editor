package com.clipforge.app.presentation.cover

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.CoverPicture
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.repository.StudioRepository
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class CoverLook(val apiValue: String, val label: String) {
    Bold("bold", Strings.Cover.LOOK_BOLD),
    Gaming("gaming", Strings.Cover.LOOK_GAMING),
    Clean("clean", Strings.Cover.LOOK_CLEAN),
}

data class CoverUiState(
    val title: String = "",
    val aspectRatio: AspectRatio = AspectRatio.Landscape,
    val durationSeconds: Int = 0,
    val atSeconds: Double = 0.0,
    val text: String = "",
    val look: CoverLook = CoverLook.Bold,
    val picture: CoverPicture? = null,
    val isMaking: Boolean = false,
    val isSaving: Boolean = false,
    val saved: Boolean = false,
)

sealed interface CoverEvent {
    data class AtChanged(val seconds: Double) : CoverEvent
    data class TextChanged(val text: String) : CoverEvent
    data class LookSelected(val look: CoverLook) : CoverEvent
    data object Make : CoverEvent
    data object Save : CoverEvent
}

sealed interface CoverEffect {
    data class ShowMessage(val message: String) : CoverEffect
}

/**
 * A cover picture (YouTube thumbnail or Short cover): pick the moment, write big text, choose a
 * look; the server draws it, and the app saves it to the gallery.
 */
class CoverViewModel(
    private val projectId: String,
    projects: ProjectRepository,
    private val studio: StudioRepository,
    /** Downloads the picture and saves it in the gallery; returns where. */
    private val saveToGallery: suspend (url: String, fileName: String) -> String,
) : MviViewModel<CoverUiState, CoverEvent, CoverEffect>(CoverUiState()) {

    init {
        viewModelScope.launch {
            val project = projects.getProject(projectId) ?: return@launch
            val metadata = runCatching { projects.getPublishMetadata(projectId) }.getOrNull()
            // A short version of the title makes good cover text.
            val words = (project.publishTitle ?: metadata?.title ?: project.title).split(' ').filter { it.isNotBlank() }
            setState {
                copy(
                    title = project.title,
                    aspectRatio = project.aspectRatio,
                    durationSeconds = project.durationSeconds,
                    atSeconds = project.durationSeconds * 0.3,
                    text = words.take(4).joinToString(" ").uppercase().take(MAX_TEXT),
                )
            }
        }
    }

    override fun onEvent(event: CoverEvent) {
        when (event) {
            is CoverEvent.AtChanged -> setState { copy(atSeconds = event.seconds.coerceIn(0.0, durationSeconds.toDouble()), saved = false) }
            is CoverEvent.TextChanged -> setState { copy(text = event.text.take(MAX_TEXT), saved = false) }
            is CoverEvent.LookSelected -> setState { copy(look = event.look, saved = false) }
            CoverEvent.Make -> make()
            CoverEvent.Save -> save()
        }
    }

    private fun make() {
        if (currentState.isMaking) return
        setState { copy(isMaking = true) }
        viewModelScope.launch {
            try {
                val s = currentState
                val picture = studio.cover(projectId, s.atSeconds, s.text.trim(), s.look.apiValue)
                setState { copy(picture = picture, isMaking = false, saved = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setState { copy(isMaking = false) }
                sendEffect(CoverEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            }
        }
    }

    private fun save() {
        val picture = currentState.picture
        if (picture == null) {
            sendEffect(CoverEffect.ShowMessage(Strings.Cover.MAKE_FIRST))
            return
        }
        if (currentState.isSaving) return
        setState { copy(isSaving = true) }
        viewModelScope.launch {
            try {
                saveToGallery(picture.url, picture.fileName)
                setState { copy(isSaving = false, saved = true) }
                sendEffect(CoverEffect.ShowMessage(Strings.Cover.SAVED))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setState { copy(isSaving = false) }
                sendEffect(CoverEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            }
        }
    }

    companion object {
        const val MAX_TEXT = 40
    }
}
