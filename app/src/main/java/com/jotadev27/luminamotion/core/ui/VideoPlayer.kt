package com.jotadev27.luminamotion.core.ui

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jotadev27.luminamotion.R
import com.jotadev27.luminamotion.core.media.BackgroundVideoPlayer

/**
 * Shows [player]'s video on a plain [TextureView].
 *
 * - Nothing here blocks the main thread: the player lives on its own thread
 *   (see [BackgroundVideoPlayer]) and the surface is handed over/back
 *   asynchronously.
 * - No low-resolution placeholder: the video fades in quickly as soon as its
 *   first full-quality frame is on screen.
 * - Fill (crop) framing is a TextureView transform, applied before the first
 *   frame is visible, so it never jumps.
 * - On STOP the decoder is freed (it never competes with the wallpaper's
 *   decoder or runs in the background); on RESUME it continues where it was,
 *   unless the screen is closing ([active] = false).
 */
@Composable
fun VideoPlayer(
    player: BackgroundVideoPlayer,
    videoUri: String,
    playWhenReady: Boolean,
    muted: Boolean,
    scaleToFit: Boolean,
    /** false once the screen is closing: don't restart playback on return. */
    active: Boolean,
    onError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentActive by rememberUpdatedState(active)
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnError by rememberUpdatedState(onError)
    var firstFrame by remember { mutableStateOf(false) }
    var videoAspect by remember { mutableFloatStateOf(0f) }
    val alpha by animateFloatAsState(
        // Hidden until it can be shown with its final framing: in fill mode
        // that needs the video's proportions, otherwise the first frames would
        // appear stretched and then jump.
        targetValue = if (firstFrame && (scaleToFit || videoAspect > 0f)) 1f else 0f,
        animationSpec = tween(150),
        label = "videoFadeIn",
    )

    DisposableEffect(player) {
        player.callback = object : BackgroundVideoPlayer.Callback {
            override fun onFirstFrame() {
                firstFrame = true
            }

            override fun onVideoSize(width: Int, height: Int) {
                videoAspect = width.toFloat() / height
            }

            override fun onError() = currentOnError()
        }
        onDispose { player.callback = null }
    }

    DisposableEffect(lifecycleOwner, player, videoUri) {
        var stopped = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    stopped = true
                    player.unload(remember = true)
                }
                // RESUME (not START): an activity result — e.g. "wallpaper
                // applied, closing" — is delivered between the two.
                Lifecycle.Event.ON_RESUME -> if (stopped && currentActive) {
                    stopped = false
                    player.load(videoUri, startMs = null)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(player, playWhenReady) { player.setPlaying(playWhenReady) }
    LaunchedEffect(player, muted) { player.setMuted(muted) }

    AndroidView(
        modifier = modifier.graphicsLayer { this.alpha = alpha },
        factory = { ctx ->
            TextureView(ctx).also { view ->
                view.surfaceTextureListener = SurfaceBridge(player)
                view.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    (v as TextureView).applyFraming()
                }
            }
        },
        update = { view ->
            view.setTag(R.id.video_aspect, videoAspect)
            view.setTag(R.id.video_fit, scaleToFit)
            view.applyFraming()
        },
    )
}

/** Hands the TextureView's surface to the player and takes it back safely. */
private class SurfaceBridge(private val player: BackgroundVideoPlayer) :
    TextureView.SurfaceTextureListener {

    private var surface: Surface? = null

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val s = Surface(texture)
        surface = s
        player.setSurface(s)
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        val s = surface
        surface = null
        // Release only once the decoder has really let go of it (off the main thread).
        player.setSurface(null) {
            s?.release()
            texture.release()
        }
        return false
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}

/**
 * "Scale to fit": the whole video stretched to the view (a TextureView's
 * default, so no transform). Otherwise: crop to fill, keeping proportions.
 */
private fun TextureView.applyFraming() {
    val fit = getTag(R.id.video_fit) as? Boolean ?: false
    if (fit) {
        setTransform(null)
        return
    }
    val aspect = getTag(R.id.video_aspect) as? Float ?: 0f
    val w = width.toFloat()
    val h = height.toFloat()
    if (w <= 0f || h <= 0f || aspect <= 0f) return
    val ratio = aspect / (w / h)
    val (sx, sy) = if (ratio > 1f) ratio to 1f else 1f to 1f / ratio
    setTransform(Matrix().apply { setScale(sx, sy, w / 2f, h / 2f) })
}
