package com.clipforge.app.platform

import androidx.compose.runtime.Composable

/** Sharing from iPhone arrives with saving to Photos (not built yet), so this does nothing for now. */
@Composable
actual fun rememberVideoSharer(): VideoSharer = VideoSharer { _, _, _ -> }
