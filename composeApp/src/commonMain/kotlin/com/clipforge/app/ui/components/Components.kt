package com.clipforge.app.ui.components

import androidx.compose.material.icons.rounded.MoreVert

import androidx.compose.material.icons.rounded.RadioButtonUnchecked

import androidx.compose.material.icons.rounded.CheckCircle

import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.getValue
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.theme.CfBrush
import com.clipforge.app.ui.theme.CfColors
import com.clipforge.app.ui.theme.color
import com.clipforge.app.ui.theme.thumbnailColors

val CardShape = RoundedCornerShape(20.dp)

/** Gradient call-to-action button (56 dp tall), with disabled and loading states. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    haptic: HapticFeedbackType? = null,
) {
    val clickable = enabled && !loading
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .pressable(RoundedCornerShape(16.dp), enabled = clickable, haptic = haptic, onClick = onClick)
            .background(if (enabled) CfBrush.Brand else Brush.horizontalGradient(listOf(CfColors.Elevated, CfColors.Elevated))),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val content by animatedColor(if (enabled) CfColors.OnColor else CfColors.TextTertiary)
        AnimatedVisibility(loading, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
            Row {
                CircularProgressIndicator(color = content, strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
            }
        }
        if (!loading && icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = content, style = MaterialTheme.typography.labelLarge)
    }
}

/** Dark outlined button. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .height(52.dp)
            .pressable(RoundedCornerShape(14.dp), enabled = enabled && !loading, onClick = onClick)
            .background(CfColors.Elevated)
            .border(1.dp, CfColors.BorderStrong, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(color = CfColors.TextPrimary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        } else if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = CfColors.TextPrimary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
    }
}

/** Text-only button, e.g. "Forgot password?". */
@Composable
fun LinkText(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.labelMedium) {
    Text(
        text,
        color = CfColors.PrimaryText,
        style = style.copy(fontWeight = FontWeight.Bold),
        modifier = modifier
            .pressable(RoundedCornerShape(8.dp), pressedScale = 0.95f, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
    )
}

/** Surface card with the standard border. */
@Composable
fun CfCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shaped = if (onClick != null) modifier.pressable(CardShape, onClick = onClick) else modifier.clip(CardShape)
    Column(
        modifier = shaped.background(CfColors.Surface).border(1.dp, CfColors.Border, CardShape).padding(contentPadding),
        content = content,
    )
}

/** Card holding rows separated by [RowDivider]s. */
@Composable
fun GroupedCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(CardShape).background(CfColors.Surface).border(1.dp, CfColors.Border, CardShape),
        content = content,
    )
}

/** Square icon on a soft tint of its own color. */
@Composable
fun IconTile(icon: ImageVector, color: Color, size: Dp = 40.dp, iconSize: Dp = 20.dp, corner: Dp = 12.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(iconSize))
    }
}

/** 44 dp square icon button used in headers. */
@Composable
fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    badge: Boolean = false,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .pressable(RoundedCornerShape(12.dp), enabled = enabled, pressedScale = 0.92f, onClick = onClick)
            .background(CfColors.Surface)
            .border(1.dp, CfColors.Border, RoundedCornerShape(12.dp))
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = CfColors.TextPrimary, modifier = Modifier.size(20.dp))
        AnimatedVisibility(badge, Modifier.align(Alignment.TopEnd), enter = scaleIn(), exit = scaleOut()) {
            Box(Modifier.padding(10.dp).size(8.dp).clip(CircleShape).background(CfColors.Accent))
        }
    }
}

/** Back button · centered title · optional trailing slot. */
@Composable
fun ScreenHeader(
    title: String,
    onBack: () -> Unit,
    trailing: @Composable () -> Unit = { Spacer(Modifier.size(44.dp)) },
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        HeaderIconButton(Icons.AutoMirrored.Rounded.ArrowBack, Strings.Common.BACK, onBack)
        Text(title, style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary)
        trailing()
    }
}

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = CfColors.TextPrimary)
        if (action != null) LinkText(action, onAction)
    }
}

/** Small label above an input or option group. */
@Composable
fun FieldLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
}

@Composable
fun ErrorText(text: String?, modifier: Modifier = Modifier) {
    HapticOnChange(trigger = text != null, type = HapticFeedbackType.Reject)
    AnimatedPresence(text, modifier) {
        Text(it, color = CfColors.Error, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
    }
}

@Composable
fun StatusBadge(text: String, color: Color) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

/** Shared text field: dark fill, visible border, readable placeholder and error. */
@Composable
fun CfTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    error: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    /** E.g. Words for names, so the keyboard starts each word with a capital letter. */
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    supportingText: String? = null,
    imeAction: ImeAction = ImeAction.Default,
    /** What the keyboard's action key does (Next, Done, Search…). Defaults to the platform behaviour. */
    onImeAction: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        isError = error != null,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = CfColors.TextPrimary),
        placeholder = { Text(placeholder, color = CfColors.TextTertiary, style = MaterialTheme.typography.bodyLarge) },
        leadingIcon = leadingIcon?.let { { Icon(it, contentDescription = null, tint = CfColors.TextSecondary) } },
        trailingIcon = trailing,
        supportingText = when {
            error != null -> ({ Text(error, color = CfColors.Error, style = MaterialTheme.typography.bodySmall) })
            supportingText != null -> ({ Text(supportingText, color = CfColors.PrimaryText, style = MaterialTheme.typography.bodySmall) })
            else -> null
        },
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(capitalization = capitalization, keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onAny = { onImeAction?.invoke() ?: defaultKeyboardAction(imeAction) }),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = CfColors.Surface,
            unfocusedContainerColor = CfColors.Surface,
            disabledContainerColor = CfColors.Surface,
            errorContainerColor = CfColors.Surface,
            focusedBorderColor = CfColors.Primary,
            unfocusedBorderColor = CfColors.BorderStrong,
            errorBorderColor = CfColors.Error,
            focusedTextColor = CfColors.TextPrimary,
            unfocusedTextColor = CfColors.TextPrimary,
            disabledTextColor = CfColors.TextSecondary,
            cursorColor = CfColors.PrimaryText,
            errorCursorColor = CfColors.Error,
        ),
    )
}

/** A frame of the video when there is one, over a gradient placeholder; with a play glyph and duration. */
@Composable
fun VideoThumb(thumbnailIndex: Int, duration: String, modifier: Modifier = Modifier, thumbnailUrl: String? = null) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(thumbnailColors(thumbnailIndex))),
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnailUrl != null) RemoteImage(thumbnailUrl, contentDescription = null, modifier = Modifier.matchParentSize())
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(CfColors.Scrim),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Text(
            duration,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(CfColors.Scrim)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

fun Project.subtitle(): String = when (status) {
    ProjectStatus.Editing -> Strings.ProjectStatuses.editingProgress(type.shortLabel, progressPercent)
    ProjectStatus.Draft -> Strings.ProjectStatuses.notStarted(type.shortLabel)
    ProjectStatus.Ready -> Strings.ProjectStatuses.updated(type.shortLabel, updatedLabel)
}

@Composable
fun ProjectRow(
    project: Project,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** null: not selecting; true/false: selection mode, with a tick when selected. */
    selected: Boolean? = null,
    /** Shows a "more" button (rename, copy, folder, delete). */
    onMore: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressable(RoundedCornerShape(18.dp), pressedScale = 0.98f, onClick = onClick)
            .background(if (selected == true) CfColors.PrimaryStrong.copy(alpha = 0.22f) else CfColors.Surface)
            .border(1.dp, if (selected == true) CfColors.PrimaryText else CfColors.Border, RoundedCornerShape(18.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VideoThumb(project.thumbnailIndex, formatDuration(project.durationSeconds), Modifier.width(104.dp).height(72.dp), project.thumbnailUrl)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                project.title,
                style = MaterialTheme.typography.titleSmall,
                color = CfColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(project.subtitle(), style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(project.status.label, project.status.color)
                project.folder?.let {
                    Spacer(Modifier.width(6.dp))
                    StatusBadge(it, CfColors.Cyan)
                }
            }
        }
        when {
            selected != null -> Icon(
                if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (selected) Strings.Common.SELECTED else null,
                tint = if (selected) CfColors.PrimaryText else CfColors.TextTertiary,
            )
            onMore != null -> Icon(
                Icons.Rounded.MoreVert,
                contentDescription = Strings.Projects.MORE,
                tint = CfColors.TextSecondary,
                modifier = Modifier.size(40.dp).pressable(CircleShape, onClick = onMore).padding(8.dp),
            )
            else -> Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = CfColors.TextTertiary)
        }
    }
}

/** A row of single-choice pills, e.g. 16:9 / 9:16 / 1:1. */
@Composable
fun <T> ChoicePills(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val on = option == selected
            val fill by animatedColor(if (on) CfColors.PrimaryStrong else CfColors.Surface)
            val edge by animatedColor(if (on) CfColors.PrimaryStrong else CfColors.BorderStrong)
            val ink by animatedColor(if (on) CfColors.OnColor else CfColors.TextSecondary)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .pressable(RoundedCornerShape(12.dp), role = Role.RadioButton, haptic = HapticFeedbackType.SegmentTick) { onSelect(option) }
                    .background(fill)
                    .border(1.dp, edge, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    color = ink,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

/** Scrollable filter chips. */
@Composable
fun <T> FilterChips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            val on = option == selected
            val fill by animatedColor(if (on) CfColors.PrimaryStrong else CfColors.Elevated)
            val edge by animatedColor(if (on) CfColors.PrimaryStrong else CfColors.Border)
            val ink by animatedColor(if (on) CfColors.OnColor else CfColors.TextSecondary)
            Text(
                label(option),
                color = ink,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .pressable(CircleShape, role = Role.Tab, pressedScale = 0.94f, haptic = HapticFeedbackType.SegmentTick) { onSelect(option) }
                    .background(fill)
                    .border(1.dp, edge, CircleShape)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }
}

/** Icon · title/description · switch. */
@Composable
fun ToggleRow(
    icon: ImageVector,
    color: Color,
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val toggle: (Boolean) -> Unit = { on ->
        haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        onCheckedChange(on)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { toggle(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, color, size = 36.dp, iconSize = 18.dp, corner = 10.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = CfColors.TextPrimary)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
            }
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = toggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = CfColors.PrimaryStrong,
                checkedBorderColor = CfColors.PrimaryStrong,
                uncheckedThumbColor = CfColors.TextSecondary,
                uncheckedTrackColor = CfColors.Elevated,
                uncheckedBorderColor = CfColors.BorderStrong,
            ),
        )
    }
}

/** Thin divider used between rows inside a grouped card. */
@Composable
fun RowDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(CfColors.Border))
}

/** Horizontal progress bar with the brand gradient. */
@Composable
fun GradientProgress(fraction: Float, modifier: Modifier = Modifier, height: Dp = 6.dp, brush: Brush = CfBrush.Brand) {
    val shown by animatedFraction(fraction)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(CfColors.Elevated),
    ) {
        Box(
            Modifier
                .fillMaxWidth(shown)
                .height(height)
                .clip(RoundedCornerShape(height / 2))
                .background(brush),
        )
    }
}

/** Solid-color meter (storage, plan usage, edits by type). */
@Composable
fun Meter(fraction: Float, color: Color, modifier: Modifier = Modifier, track: Color = CfColors.Elevated) {
    val shown by animatedFraction(fraction)
    Box(modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(track)) {
        Box(Modifier.fillMaxWidth(shown).height(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
    }
}
