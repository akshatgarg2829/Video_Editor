package com.clipforge.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.clipforge.app.data.remote.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * The app's [ImageLoader], provided once in App() so any screen can show remote pictures
 * without passing it through every function. Null (e.g. in previews): nothing is loaded.
 */
val LocalImageLoader = staticCompositionLocalOf<ImageLoader?> { null }

/**
 * Shows the picture at [url], fading in once it has loaded. Until then (or if it fails) it
 * draws nothing, so put it on top of a placeholder.
 */
@Composable
fun RemoteImage(url: String, contentDescription: String?, modifier: Modifier = Modifier) {
    val loader = LocalImageLoader.current
    // produceState runs the loading in a coroutine tied to this spot on screen: if the row
    // scrolls away, the download is cancelled. A new url starts over.
    val image by produceState<ImageBitmap?>(initialValue = null, url, loader) {
        val bytes = loader?.load(url) ?: return@produceState
        // Decoding a JPEG takes a few milliseconds: done off the main thread so scrolling stays smooth.
        value = withContext(Dispatchers.Default) { runCatching { bytes.decodeToImageBitmap() }.getOrNull() }
    }
    val alpha by animateFloatAsState(if (image != null) 1f else 0f, tween(220), label = "imageFadeIn")
    image?.let {
        Image(it, contentDescription, modifier.alpha(alpha), contentScale = ContentScale.Crop)
    }
}
