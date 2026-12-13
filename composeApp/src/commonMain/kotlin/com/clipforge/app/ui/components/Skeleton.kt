package com.clipforge.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.theme.CfColors

private val ShimmerHighlight = Color.White.copy(alpha = 0.07f)

/**
 * Grey placeholder with a soft light sweeping across it. The sweep is read in the draw phase only,
 * so a screen full of skeletons redraws each frame without recomposing.
 */
fun Modifier.skeleton(shape: Shape = RoundedCornerShape(8.dp)): Modifier = composed {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_200, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerProgress",
    )
    clip(shape).drawBehind {
        drawRect(CfColors.Elevated)
        val band = size.width * 0.6f
        val x = -band + (size.width + band * 2) * progress
        drawRect(
            Brush.linearGradient(
                colors = listOf(Color.Transparent, ShimmerHighlight, Color.Transparent),
                start = Offset(x - band, 0f),
                end = Offset(x + band, size.height),
            ),
        )
    }
}

/** Marks a group of skeletons as one "Loading" element for screen readers. */
fun Modifier.loadingSemantics(): Modifier = semantics { contentDescription = Strings.Common.LOADING }

@Composable
fun SkeletonLine(width: Dp, height: Dp = 12.dp, modifier: Modifier = Modifier) {
    Box(modifier.width(width).height(height).skeleton(RoundedCornerShape(height / 2)))
}

/** Same footprint as [ProjectRow]. */
@Composable
fun SkeletonProjectRow(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CfColors.Surface)
            .border(1.dp, CfColors.Border, RoundedCornerShape(18.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(104.dp).height(72.dp).skeleton(RoundedCornerShape(12.dp)))
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            SkeletonLine(150.dp, 14.dp)
            SkeletonLine(110.dp)
            SkeletonLine(56.dp, 16.dp)
        }
    }
}

@Composable
fun SkeletonProjectList(count: Int = 3, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().loadingSemantics(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(count) { SkeletonProjectRow() }
    }
}

/** Card-shaped placeholder with a few text lines (stats, KPIs). */
@Composable
fun SkeletonCard(modifier: Modifier = Modifier, lines: Int = 3, height: Dp? = null) {
    Column(
        modifier.clip(CardShape).background(CfColors.Surface).border(1.dp, CfColors.Border, CardShape)
            .then(if (height != null) Modifier.height(height) else Modifier)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SkeletonLine(48.dp, 10.dp)
        if (lines > 1) SkeletonLine(64.dp, 20.dp)
        if (lines > 2) SkeletonLine(40.dp, 10.dp)
    }
}

/** A row of [count] stat cards, like the dashboard's "This month". */
@Composable
fun SkeletonStatRow(count: Int = 3) {
    Row(Modifier.fillMaxWidth().loadingSemantics(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(count) { SkeletonCard(Modifier.weight(1f)) }
    }
}

/** List rows with an icon and two lines (AI suggestions, settings). */
@Composable
fun SkeletonListRows(count: Int = 3) {
    Column(Modifier.fillMaxWidth().loadingSemantics(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(count) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CfColors.Surface)
                    .border(1.dp, CfColors.Border, RoundedCornerShape(16.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(34.dp).skeleton(RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    SkeletonLine(140.dp)
                    SkeletonLine(200.dp, 10.dp)
                }
                Box(Modifier.width(56.dp).height(30.dp).skeleton(RoundedCornerShape(10.dp)))
            }
        }
    }
}

/** Avatar circle placeholder. */
@Composable
fun SkeletonCircle(size: Dp) {
    Box(Modifier.size(size).skeleton(CircleShape))
}
