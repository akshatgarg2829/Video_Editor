package com.clipforge.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.presentation.cover.CoverEffect
import com.clipforge.app.presentation.cover.CoverEvent
import com.clipforge.app.presentation.cover.CoverLook
import com.clipforge.app.presentation.cover.CoverUiState
import com.clipforge.app.presentation.cover.CoverViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.components.CfTextField
import com.clipforge.app.ui.components.ChoicePills
import com.clipforge.app.ui.components.CollectEffects
import com.clipforge.app.ui.components.FieldLabel
import com.clipforge.app.ui.components.LocalSnackbarHostState
import com.clipforge.app.ui.components.PrimaryButton
import com.clipforge.app.ui.components.RemoteImage
import com.clipforge.app.ui.components.ScreenHeader
import com.clipforge.app.ui.components.ScreenWithBottomBar
import com.clipforge.app.ui.components.SecondaryButton
import com.clipforge.app.ui.theme.CfColors
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun CoverRoute(viewModel: CoverViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is CoverEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
        }
    }
    CoverScreen(state, viewModel::onEvent, onBack)
}

@Composable
fun CoverScreen(state: CoverUiState, onEvent: (CoverEvent) -> Unit, onBack: () -> Unit) {
    ScreenWithBottomBar(
        spacing = 16.dp,
        bottomBar = {
            SecondaryButton(Strings.Cover.MAKE, { onEvent(CoverEvent.Make) }, Modifier.fillMaxWidth(), loading = state.isMaking)
            PrimaryButton(if (state.saved) Strings.Cover.SAVED_SHORT else Strings.Cover.SAVE, { onEvent(CoverEvent.Save) }, enabled = state.picture != null, loading = state.isSaving)
        },
    ) {
        ScreenHeader(Strings.Cover.TITLE, onBack)
        val ratio = when (state.aspectRatio) {
            AspectRatio.Landscape -> 16f / 9f
            AspectRatio.Portrait -> 9f / 16f
            AspectRatio.Square -> 1f
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.height(if (state.aspectRatio == AspectRatio.Landscape) 200.dp else 320.dp).aspectRatio(ratio, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(16.dp)).background(CfColors.Elevated),
                contentAlignment = Alignment.Center,
            ) {
                val picture = state.picture
                when {
                    state.isMaking -> CircularProgressIndicator(color = CfColors.PrimaryText)
                    picture != null -> RemoteImage(picture.url, contentDescription = Strings.Cover.PREVIEW, modifier = Modifier.fillMaxSize())
                    else -> Text(Strings.Cover.EMPTY, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary, textAlign = TextAlign.Center)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(Strings.Cover.moment(formatDuration(state.atSeconds.roundToInt())))
            CfSlider(state.atSeconds.toFloat(), 0f..state.durationSeconds.toFloat().coerceAtLeast(1f)) { onEvent(CoverEvent.AtChanged(it.toDouble())) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.Cover.TEXT)
            CfTextField(state.text, { onEvent(CoverEvent.TextChanged(it)) }, placeholder = Strings.Cover.TEXT_HINT, supportingText = Strings.Cover.TEXT_TIP)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(Strings.Cover.LOOK)
            ChoicePills(CoverLook.entries, state.look, { it.label }) { onEvent(CoverEvent.LookSelected(it)) }
        }
    }
}

