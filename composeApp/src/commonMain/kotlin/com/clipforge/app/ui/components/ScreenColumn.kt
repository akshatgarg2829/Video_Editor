package com.clipforge.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.clipforge.app.ui.theme.CfColors

/**
 * Standard screen body: safe-area padding, 24 dp side margins, vertical rhythm.
 * Set [scrollable] to false for screens that pin content to the bottom.
 * Set [bottomInset] to false when a bottom bar already handles the navigation-bar inset.
 */
@Composable
fun ScreenColumn(
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    spacing: Dp = 20.dp,
    bottomInset: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val insets = if (bottomInset) {
        WindowInsets.safeDrawing
    } else {
        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    }
    // safeDrawing includes the keyboard, so content stays above it (with adjustResize + edge-to-edge).
    val base = modifier.fillMaxSize().windowInsetsPadding(insets).hideKeyboardOnTap()
    Column(
        modifier = (if (scrollable) base.verticalScroll(rememberScrollState()) else base)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

/**
 * Scrolling content with a bar pinned to the bottom (e.g. a primary action).
 */
@Composable
fun ScreenWithBottomBar(
    bottomBar: @Composable ColumnScope.() -> Unit,
    spacing: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    // The bottom bar rides above the keyboard; tapping empty space closes it.
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).hideKeyboardOnTap()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
        Box(Modifier.fillMaxWidth().height(1.dp).background(CfColors.Border))
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = bottomBar,
        )
    }
}
