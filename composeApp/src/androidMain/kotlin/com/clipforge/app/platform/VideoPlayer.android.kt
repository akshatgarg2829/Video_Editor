package com.clipforge.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/** How often the position is reported while playing. The playhead glides between reports. */
private const val PLAYER_PROGRESS_INTERVAL_MS = 200L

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
    val context = LocalContext.current
    // The newest callbacks, without restarting the player when the screen recomposes.
    val progress by rememberUpdatedState(onProgress)
    val ended by rememberUpdatedState(onEnded)
    val pausedBySystem by rememberUpdatedState(onPausedBySystem)
    val failed by rememberUpdatedState(onError)

    // One player per video. It's created once and released when the screen goes away (below).
    val player = remember(url) {
        ExoPlayer.Builder(context)
            // Pause when another app starts playing sound or a call comes in.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(url))
                prepare() // starts loading the first part of the video
            }
    }

    fun report() = progress(player.currentPosition, player.duration.coerceAtLeast(0)) // duration is negative until known

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> report()
                    Player.STATE_ENDED -> { report(); ended() }
                    else -> Unit
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // We set playWhenReady ourselves (USER_REQUEST); anything else is the system pausing us.
                if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) pausedBySystem()
            }

            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.w("ClipforgePlayer", "Playback failed: ${error.errorCodeName}", error)
                failed()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release() // frees the decoder and the network connection
        }
    }

    // Pause when the app goes to the background.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && player.playWhenReady) {
                player.pause()
                pausedBySystem()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // Follow the screen's play/pause, and report the position while playing.
    LaunchedEffect(player, playing) {
        if (playing && player.playbackState == Player.STATE_IDLE) player.prepare() // retry after an error
        player.playWhenReady = playing
        while (playing) {
            report()
            delay(PLAYER_PROGRESS_INTERVAL_MS)
        }
    }

    // A new seekId means "jump": also when it's the same position as last time.
    LaunchedEffect(player, seekId) {
        if (seekToMillis != null && seekId > 0) {
            player.seekTo(seekToMillis)
            report()
        }
    }

    AndroidView(
        factory = { viewContext ->
            PlayerView(viewContext).apply {
                // The Editor draws its own controls. The whole picture is shown ("fit"), with
                // black bars when its shape differs from the preview box: PlayerView's default.
                useController = false
                this.player = player
            }
        },
        update = { view -> view.player = player },
        onRelease = { view -> view.player = null },
        modifier = modifier,
    )
}
