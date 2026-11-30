package com.jotadev27.luminamotion.core.ui

import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout

/**
 * Plays [videoUri] looped with ExoPlayer on a plain [TextureView].
 *
 * Deliberately not `PlayerView`: that inflates a full controller layout we never
 * show and renders through a SurfaceView, which punches a hole in the window
 * and flashes black while it's created. A TextureView composes like any other
 * view, so the caller can keep the thumbnail on top until [onFirstFrame].
 *
 * The player is released on STOP and rebuilt on START, so its decoder never
 * competes with the wallpaper service's and nothing runs in the background.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(
    videoUri: String,
    playWhenReady: Boolean,
    muted: Boolean,
    scaleToFit: Boolean,
    onFirstFrame: () -> Unit,
    onError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnFirstFrame by rememberUpdatedState(onFirstFrame)
    val currentOnError by rememberUpdatedState(onError)

    fun build(): ExoPlayer = ExoPlayer.Builder(context)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(2_000, 8_000, 250, 1_000)
                .build(),
        )
        .build()
        .apply { repeatMode = Player.REPEAT_MODE_ONE }

    var player by remember { mutableStateOf<ExoPlayer?>(build()) }
    var aspect by remember { mutableStateOf(0f) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (player == null) player = build()
                Lifecycle.Event.ON_STOP -> {
                    player?.release()
                    player = null
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player?.release()
            player = null
        }
    }

    val current = player

    DisposableEffect(current) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() = currentOnFirstFrame()
            override fun onPlayerError(error: PlaybackException) = currentOnError()
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }
        }
        current?.addListener(listener)
        onDispose { current?.removeListener(listener) }
    }

    LaunchedEffect(current, videoUri) {
        current?.apply {
            setMediaItem(MediaItem.fromUri(videoUri))
            prepare()
        }
    }
    LaunchedEffect(current, playWhenReady) {
        current?.playWhenReady = playWhenReady
    }
    LaunchedEffect(current, muted) {
        current?.apply {
            volume = if (muted) 0f else 1f
            // Muted → don't even decode the audio track.
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, muted)
                .build()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            AspectRatioFrameLayout(ctx).apply {
                addView(
                    TextureView(ctx),
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        },
        update = { frame ->
            val texture = frame.getChildAt(0) as TextureView
            if (frame.tag !== current) {
                (frame.tag as? ExoPlayer)?.clearVideoTextureView(texture)
                current?.setVideoTextureView(texture)
                frame.tag = current
            }
            frame.resizeMode = if (scaleToFit) {
                AspectRatioFrameLayout.RESIZE_MODE_FIT
            } else {
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
            if (aspect > 0f) frame.setAspectRatio(aspect)
        },
        onRelease = { frame -> frame.tag = null },
    )
}
