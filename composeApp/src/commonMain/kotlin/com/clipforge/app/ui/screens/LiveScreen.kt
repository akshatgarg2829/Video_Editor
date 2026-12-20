package com.clipforge.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipforge.app.domain.model.LiveSpan
import com.clipforge.app.domain.model.LiveView
import com.clipforge.app.presentation.live.LiveEffect
import com.clipforge.app.presentation.live.LiveEvent
import com.clipforge.app.presentation.live.LiveUiState
import com.clipforge.app.presentation.live.LiveViewModel
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.components.CollectEffects
import com.clipforge.app.ui.components.LocalSnackbarHostState
import com.clipforge.app.ui.components.ScreenColumn
import com.clipforge.app.ui.components.ScreenHeader
import com.clipforge.app.ui.components.SecondaryButton
import com.clipforge.app.ui.theme.CfColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap

@Composable
fun LiveRoute(viewModel: LiveViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val clipboard = LocalClipboardManager.current
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is LiveEffect.CopyToClipboard -> {
                clipboard.setText(AnnotatedString(effect.text))
                launch { snackbar.showSnackbar(effect.message) }
            }
        }
    }
    LiveScreen(state, viewModel::onEvent, onBack)
}

private val labelColors = mapOf(
    "person" to Color(0xFF4DC3FF), "car" to Color(0xFFFFE04D), "motorcycle" to Color(0xFFE5484D),
    "bicycle" to Color(0xFFE5484D), "truck" to Color(0xFFFFA94D), "bus" to Color(0xFFFFA94D),
)
private val shortColors = listOf(Color(0xFF3DD68C), Color(0xFF4DC3FF), Color(0xFFFFA94D), Color(0xFFE86BFF), Color(0xFFFFE04D), CfColors.Primary)

private fun clock(seconds: Double): String = seconds.toInt().coerceAtLeast(0).let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }

/** What the server is doing with an edit right now: the picture it's looking at, steps, what's seen, the plan, its log. */
@Composable
fun LiveScreen(state: LiveUiState, onEvent: (LiveEvent) -> Unit, onBack: () -> Unit) {
    ScreenColumn(spacing = 14.dp) {
        ScreenHeader(Strings.Live.TITLE, onBack)
        val view = state.view
        when {
            state.unavailable -> Text(Strings.Live.UNAVAILABLE, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
            view == null -> Text(Strings.Live.LOADING, style = MaterialTheme.typography.bodyMedium, color = CfColors.TextSecondary)
            else -> {
                if (state.reconnecting) Text(Strings.Live.RECONNECTING, style = MaterialTheme.typography.labelSmall, color = CfColors.Amber)
                ProgressCard(view)
                PictureCard(state, view)
                if (view.seen.isNotEmpty()) SeenCard(view)
                if (view.footageSeconds > 0) TimelineCard(view)
                if (view.log.isNotEmpty()) LogCard(view.log)
                state.browserLink?.let { link -> LinkCard(link) { onEvent(LiveEvent.CopyLinkClicked) } }
            }
        }
    }
}

@Composable
private fun LiveCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
            .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = CfColors.TextTertiary)
        content()
    }
}

@Composable
private fun InfoRow(label: String, value: String, color: Color = CfColors.TextPrimary) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary)
        Text(value, style = MaterialTheme.typography.bodySmall, color = color, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun ProgressCard(view: LiveView) {
    LiveCard(Strings.Live.PROGRESS) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(view.step.replace('_', ' ').replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall, color = CfColors.TextPrimary)
            Text("${view.progress}%", style = MaterialTheme.typography.titleSmall, color = CfColors.PrimaryText)
        }
        LinearProgressIndicator(
            progress = { view.progress / 100f },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            color = CfColors.Primary, trackColor = CfColors.Elevated,
        )
        view.kind?.let { InfoRow(Strings.Live.VIDEO_TYPE, it) }
        view.understood?.let { InfoRow(Strings.Live.UNDERSTOOD, it, CfColors.Success) }
        view.rendering?.let { InfoRow(Strings.Live.NOW, it, CfColors.PrimaryText) }
        when {
            view.error != null -> Text(Strings.Live.failed(view.error), style = MaterialTheme.typography.bodySmall, color = CfColors.Error)
            view.finished -> Text(Strings.Live.DONE, style = MaterialTheme.typography.bodySmall, color = CfColors.Success)
        }
    }
}

@Composable
private fun PictureCard(state: LiveUiState, view: LiveView) {
    LiveCard(Strings.Live.LOOKING_AT) {
        val bytes = state.frame
        val image by produceState<ImageBitmap?>(initialValue = null, state.frameVersion) {
            value = bytes?.let { b -> withContext(Dispatchers.Default) { runCatching { b.decodeToImageBitmap() }.getOrNull() } }
        }
        val picture = image
        if (picture == null || view.frameWidth == 0) {
            Text(Strings.Live.NO_PICTURE, style = MaterialTheme.typography.bodySmall, color = CfColors.TextSecondary)
        } else {
            val ratio = view.frameWidth.toFloat() / view.frameHeight.coerceAtLeast(1)
            Box(
                Modifier.fillMaxWidth(if (ratio < 1f) 0.7f else 1f).align(Alignment.CenterHorizontally)
                    .aspectRatio(ratio).clip(RoundedCornerShape(10.dp)).background(Color.Black),
            ) {
                Image(picture, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                // What the detector found in this picture.
                Canvas(Modifier.fillMaxSize()) {
                    view.boxes.forEach { b ->
                        val c = labelColors[b.label] ?: Color(0xFFB9B9FF)
                        drawRect(
                            c, topLeft = Offset(b.x1 * size.width, b.y1 * size.height),
                            size = Size((b.x2 - b.x1) * size.width, (b.y2 - b.y1) * size.height), style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                }
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                view.boxes.groupBy { it.label }.forEach { (label, boxes) ->
                    Chip("$label ×${boxes.size}", labelColors[label] ?: Color(0xFFB9B9FF))
                }
            }
            view.frameAt?.let { InfoRow(Strings.Live.TIMELINE, Strings.Live.moment(clock(it), clock(view.footageSeconds))) }
            view.brightness?.let { InfoRow("", Strings.Live.brightness(it)) }
            InfoRow("", if (view.sideways) Strings.Live.SIDEWAYS else Strings.Live.UPRIGHT, if (view.sideways) CfColors.Amber else CfColors.TextPrimary)
        }
    }
}

@Composable
private fun Chip(text: String, dot: Color) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(CfColors.Elevated).border(1.dp, CfColors.Border, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(end = 6.dp).height(8.dp).aspectRatio(1f).clip(RoundedCornerShape(50)).background(dot))
        Text(text, style = MaterialTheme.typography.labelSmall, color = CfColors.TextPrimary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeenCard(view: LiveView) {
    LiveCard("${Strings.Live.SEEN} · ${Strings.Live.pictures(view.piecesLooked)}") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            view.seen.forEach { Chip("${it.label} · ${it.time}", labelColors[it.label] ?: Color(0xFFB9B9FF)) }
        }
    }
}

@Composable
private fun TimelineCard(view: LiveView) {
    LiveCard(Strings.Live.TIMELINE) {
        Lane(Strings.Live.BAD_SHOTS, view.footageSeconds, view.frameAt) { view.badShots.map { it to CfColors.Amber } }
        if (view.kept.isNotEmpty() || view.cut.isNotEmpty()) {
            Lane(Strings.Live.PLAN, view.footageSeconds, view.frameAt) { view.kept.map { it to CfColors.Success } + view.cut.map { it to CfColors.Error.copy(alpha = 0.6f) } }
        }
        if (view.shorts.isNotEmpty()) {
            Lane(Strings.Live.SHORTS, view.footageSeconds, view.frameAt) { view.shorts.mapIndexed { i, s -> s to shortColors[i % shortColors.size] } }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0:00", style = MaterialTheme.typography.labelSmall, color = CfColors.TextTertiary)
            Text(clock(view.footageSeconds), style = MaterialTheme.typography.labelSmall, color = CfColors.TextTertiary)
        }
    }
}

@Composable
private fun Lane(name: String, duration: Double, playhead: Double?, spans: () -> List<Pair<LiveSpan, Color>>) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(name, style = MaterialTheme.typography.labelSmall, color = CfColors.TextTertiary)
        Canvas(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(4.dp)).background(CfColors.Elevated)) {
            val d = duration.coerceAtLeast(0.1)
            spans().forEach { (s, c) ->
                val x = (s.start / d * size.width).toFloat()
                val w = ((s.end - s.start) / d * size.width).toFloat().coerceAtLeast(2f)
                drawRect(c, topLeft = Offset(x, 0f), size = Size(w, size.height))
            }
            playhead?.let {
                val x = (it / d * size.width).toFloat()
                drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
            }
        }
    }
}

@Composable
private fun LogCard(log: List<String>) {
    LiveCard(Strings.Live.LOG) {
        log.forEachIndexed { i, line ->
            Text(
                line, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = if (i == log.lastIndex) CfColors.TextPrimary else CfColors.TextTertiary,
            )
        }
    }
}

@Composable
private fun LinkCard(link: String, onCopy: () -> Unit) {
    LiveCard(Strings.Live.ON_COMPUTER) {
        Text(link, style = MaterialTheme.typography.bodySmall, color = CfColors.PrimaryText)
        SecondaryButton(Strings.Live.COPY_LINK, onCopy, Modifier.fillMaxWidth())
    }
}
