package com.clipforge.app.platform

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.clipforge.app.strings.Strings

/** Not built yet on iOS (it needs AVPlayer): says so in place of the picture. */
@Composable
actual fun VideoPlayer(
    url: String,
    playing: Boolean,
    seekToMillis: Long?,
    seekId: Int,
    onProgress: (positionMillis: Long, durationMillis: Long) -> Unit,
    onEnded: () -> Unit,
    onPausedBySystem: () -> Unit,
    onError: () -> Unit,
    modifier: Modifier,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(Strings.Editor.VIDEO_NOT_ON_IPHONE, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
    }
}
