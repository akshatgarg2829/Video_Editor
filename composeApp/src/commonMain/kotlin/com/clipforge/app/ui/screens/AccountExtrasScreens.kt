package com.clipforge.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipforge.app.domain.model.CaptionMode
import com.clipforge.app.domain.model.FrameRate
import com.clipforge.app.domain.model.PlanTier
import com.clipforge.app.domain.model.VideoQuality
import com.clipforge.app.domain.util.formatBytes
import com.clipforge.app.platform.UserCancelledException
import com.clipforge.app.platform.rememberPlayBilling
import com.clipforge.app.presentation.account.CAPTION_LANGUAGES
import com.clipforge.app.presentation.account.EditingSettingsEffect
import com.clipforge.app.presentation.account.EditingSettingsEvent
import com.clipforge.app.presentation.account.EditingSettingsViewModel
import com.clipforge.app.presentation.account.PlansEffect
import com.clipforge.app.presentation.account.PlansEvent
import com.clipforge.app.presentation.account.PlansViewModel
import com.clipforge.app.presentation.account.VerifyEmailEffect
import com.clipforge.app.presentation.account.VerifyEmailEvent
import com.clipforge.app.presentation.account.VerifyEmailViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.components.CfTextField
import com.clipforge.app.ui.components.ChoicePills
import com.clipforge.app.ui.components.CollectEffects
import com.clipforge.app.ui.components.ConfirmDialog
import com.clipforge.app.ui.components.ErrorText
import com.clipforge.app.ui.components.FieldLabel
import com.clipforge.app.ui.components.FilterChips
import com.clipforge.app.ui.components.LinkText
import com.clipforge.app.ui.components.LocalSnackbarHostState
import com.clipforge.app.ui.components.Meter
import com.clipforge.app.ui.components.PrimaryButton
import com.clipforge.app.ui.components.ScreenColumn
import com.clipforge.app.ui.components.ScreenHeader
import com.clipforge.app.ui.components.SecondaryButton
import com.clipforge.app.ui.theme.CfBrush
import com.clipforge.app.ui.theme.CfColors
import kotlinx.coroutines.launch

// ================================================================ Plans

@Composable
fun PlansRoute(viewModel: PlansViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val billing = rememberPlayBilling()
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is PlansEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
            is PlansEffect.LaunchPurchase -> launch {
                if (billing == null) {
                    viewModel.onEvent(PlansEvent.PurchaseFailed(Strings.Plans.NOT_AVAILABLE))
                } else {
                    try {
                        viewModel.onEvent(PlansEvent.Purchased(effect.productId, billing.buy(effect.productId)))
                    } catch (e: UserCancelledException) {
                        viewModel.onEvent(PlansEvent.PurchaseFailed(null))
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        viewModel.onEvent(PlansEvent.PurchaseFailed(e.message))
                    }
                }
            }
        }
    }
    ScreenColumn(spacing = 16.dp) {
        ScreenHeader(Strings.Plans.TITLE, onBack)
        state.profile?.let { p ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(Strings.Plans.usage(p.minutesUsed, p.minutesTotal), style = MaterialTheme.typography.bodyMedium, color = CfColors.TextPrimary)
                Meter(if (p.minutesTotal == 0) 0f else p.minutesUsed.toFloat() / p.minutesTotal, CfColors.PrimaryText)
            }
        }
        PlanCard(Strings.Plans.FREE_TITLE, Strings.Plans.FREE_FEATURES, current = !state.isPro, highlight = false)
        PlanCard(Strings.Plans.PRO_TITLE, Strings.Plans.PRO_FEATURES, current = state.isPro, highlight = true)
        ErrorText(state.error)
        if (!state.isPro) {
            val ids = state.productIds.ifEmpty { listOf("clipforge_pro_monthly", "clipforge_pro_yearly") }
            ids.forEachIndexed { i, id ->
                val label = if (id.contains("year")) Strings.Plans.YEARLY else Strings.Plans.MONTHLY
                if (i == 0) {
                    PrimaryButton(label, { viewModel.onEvent(PlansEvent.Buy(id)) }, loading = state.buying == id, enabled = state.buying == null)
                } else {
                    SecondaryButton(label, { viewModel.onEvent(PlansEvent.Buy(id)) }, Modifier.fillMaxWidth(), loading = state.buying == id, enabled = state.buying == null)
                }
            }
        }
        Text(Strings.Plans.PRICES_NOTE, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
    }
}

@Composable
private fun PlanCard(title: String, features: String, current: Boolean, highlight: Boolean) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .then(if (highlight) Modifier.background(CfBrush.BrandDiagonal) else Modifier.background(CfColors.Surface))
            .border(1.dp, if (current) CfColors.PrimaryText else CfColors.Border, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (highlight) Icon(Icons.Rounded.WorkspacePremium, contentDescription = null, tint = CfColors.Amber, modifier = Modifier.size(20.dp))
            if (highlight) Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = Color.White, modifier = Modifier.weight(1f))
            if (current) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = CfColors.Success, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(Strings.Plans.CURRENT, style = MaterialTheme.typography.labelMedium, color = Color.White)
            }
        }
        Text(features, style = MaterialTheme.typography.bodyMedium, color = if (highlight) Color.White else CfColors.TextSecondary)
    }
}

// ================================================================ Confirm your email

@Composable
fun VerifyEmailRoute(viewModel: VerifyEmailViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is VerifyEmailEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
            VerifyEmailEffect.Verified -> onBack()
        }
    }
    ScreenColumn(spacing = 16.dp) {
        ScreenHeader(Strings.VerifyEmail.TITLE, onBack)
        Text("${Strings.VerifyEmail.BODY} ${state.email}", style = MaterialTheme.typography.bodyLarge, color = CfColors.TextSecondary)
        if (!state.sent) {
            SecondaryButton(Strings.VerifyEmail.SEND, { viewModel.onEvent(VerifyEmailEvent.Send) }, Modifier.fillMaxWidth(), loading = state.isSending)
        }
        FieldLabel(Strings.Account.CODE)
        CfTextField(state.code, { viewModel.onEvent(VerifyEmailEvent.CodeChanged(it)) }, keyboardType = KeyboardType.Number, error = state.error)
        PrimaryButton(Strings.VerifyEmail.VERIFY, { viewModel.onEvent(VerifyEmailEvent.Verify) }, loading = state.isVerifying)
        LinkText(Strings.VerifyEmail.RESEND, { viewModel.onEvent(VerifyEmailEvent.Send) }, Modifier.align(Alignment.CenterHorizontally))
    }
}

// ================================================================ Export, captions & storage

@Composable
fun EditingSettingsRoute(viewModel: EditingSettingsViewModel, onBack: () -> Unit, onOpenPlans: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is EditingSettingsEffect.ShowMessage -> launch { snackbar.showSnackbar(effect.message) }
        }
    }
    if (state.confirmClear) {
        ConfirmDialog(
            title = Strings.EditingSettings.CLEAR_TITLE,
            body = Strings.EditingSettings.CLEAR_BODY,
            confirmLabel = Strings.EditingSettings.CLEAR_CONFIRM,
            onConfirm = { viewModel.onEvent(EditingSettingsEvent.ClearCacheConfirmed) },
            onDismiss = { viewModel.onEvent(EditingSettingsEvent.ClearCacheDismissed) },
            destructive = false,
        )
    }
    val onEvent = viewModel::onEvent
    ScreenColumn(spacing = 14.dp) {
        ScreenHeader(Strings.EditingSettings.TITLE, onBack)
        val s = state.settings
        if (s == null) {
            Text(Strings.Errors.REQUEST_FAILED, color = CfColors.TextSecondary)
            return@ScreenColumn
        }
        Text(Strings.EditingSettings.EXPORT, style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary)
        ChoicePills(VideoQuality.entries, s.defaultQuality, { it.label }) { onEvent(EditingSettingsEvent.Quality(it)) }
        ChoicePills(FrameRate.entries, s.defaultFrameRate, { it.label }) { onEvent(EditingSettingsEvent.Fps(it)) }
        if (state.profile?.plan != PlanTier.Pro) LinkText(Strings.EditingSettings.FOUR_K_PRO, onOpenPlans)

        Text(Strings.EditingSettings.CAPTIONS, style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary)
        FieldLabel(Strings.EditingSettings.CAPTION_STYLE)
        ChoicePills(CaptionMode.entries, s.captionMode, {
            when (it) {
                CaptionMode.Auto -> Strings.Studio.CAPTIONS_AUTO
                CaptionMode.Bold -> Strings.Studio.CAPTIONS_BOLD
                CaptionMode.Classic -> Strings.Studio.CAPTIONS_CLASSIC
                CaptionMode.None -> Strings.Studio.CAPTIONS_OFF
            }
        }) { onEvent(EditingSettingsEvent.Captions(it)) }
        FieldLabel(Strings.EditingSettings.LANGUAGE)
        FilterChips(CAPTION_LANGUAGES.map { it.first }, s.captionLanguage, { code -> CAPTION_LANGUAGES.first { it.first == code }.second }) {
            onEvent(EditingSettingsEvent.Language(it))
        }

        state.training?.let { t ->
            Text(Strings.EditingSettings.trainingData(t.samples, t.corrected, (t.seconds / 60).toInt()), style = MaterialTheme.typography.bodySmall, color = CfColors.PrimaryText)
        }

        Text(Strings.EditingSettings.STORAGE, style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary)
        state.profile?.let { p ->
            Text(Strings.EditingSettings.storageUsed(formatBytes(p.storageBytes), p.storageFiles, p.storageLimitGb), style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
            Meter((p.storageBytes / (p.storageLimitGb * 1_000_000_000.0)).toFloat().coerceIn(0f, 1f), CfColors.Cyan)
        }
        Text(Strings.EditingSettings.cacheOnPhone(formatBytes(state.cacheBytes)), style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
        SecondaryButton(Strings.EditingSettings.CLEAR_CACHE, { onEvent(EditingSettingsEvent.ClearCacheClicked) }, Modifier.fillMaxWidth())

        Text(Strings.EditingSettings.CONNECTED, style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary)
        Text(
            if (state.profile?.googleLinked == true) Strings.EditingSettings.GOOGLE_LINKED else Strings.EditingSettings.GOOGLE_NOT_LINKED,
            style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary,
        )
        Text(Strings.EditingSettings.SHARING_NOTE, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
        LinkText(Strings.EditingSettings.TIPS, { onEvent(EditingSettingsEvent.ShowTipsAgain) })
    }
}
