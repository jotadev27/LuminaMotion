package com.jotadev27.luminamotion.core.ui

import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.os.SystemClock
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
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jotadev27.luminamotion.R
import com.jotadev27.luminamotion.core.media.BackgroundVideoPlayer
import com.jotadev27.luminamotion.core.media.BlackBars
import com.jotadev27.luminamotion.domain.model.ContentBounds

/** Enough to look at the system's screen and come back. */
private const val KEEP_READY_MS = 60_000L

/**
 * Shows [player]'s video on a plain [TextureView].
 *
 * - Nothing here blocks the main thread: the player lives on its own thread
 *   (see [BackgroundVideoPlayer]) and the surface is handed over/back
 *   asynchronously.
 * - No low-resolution placeholder: the video fades in quickly as soon as its
 *   first full-quality frame is on screen.
 * - Framing is a TextureView transform, worked out before the first frame is
 *   visible, so it never jumps. That includes leaving out black bars that are
 *   part of the file, which are looked for in that same frame.
 * - On STOP it freezes, with the decoder ready for a while: coming back from
 *   the system's "Set wallpaper" screen continues at once and at the same
 *   frame. On RESUME it continues, unless the screen is closing ([active] =
 *   false). The player itself knows whether it has a video open, so this also
 *   holds if the activity was recreated while it was behind another one.
 */
@Composable
fun VideoPlayer(
    player: BackgroundVideoPlayer,
    muted: Boolean,
    scaleToFit: Boolean,
    contentBounds: ContentBounds?,
    isContentChecked: Boolean,
    onContentChecked: (ContentBounds?) -> Unit,
    /** false once the screen is closing: don't restart playback on return. */
    active: Boolean,
    onError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentActive by rememberUpdatedState(active)
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnError by rememberUpdatedState(onError)
    val currentOnContentChecked by rememberUpdatedState(onContentChecked)
    val currentNeedsCheck by rememberUpdatedState(scaleToFit && !isContentChecked)
    var hasFrame by remember { mutableStateOf(false) }
    var videoAspect by remember { mutableFloatStateOf(0f) }
    val alpha by animateFloatAsState(
        // Hidden until it can be shown with its final framing: in fill mode
        // that needs the video's proportions, otherwise the first frames would
        // appear stretched and then jump.
        targetValue = if (hasFrame && (scaleToFit || videoAspect > 0f)) 1f else 0f,
        animationSpec = tween(150),
        label = "videoFadeIn",
    )

    DisposableEffect(player) {
        player.callback = object : BackgroundVideoPlayer.Callback {
            override fun onVideoSize(width: Int, height: Int) {
                videoAspect = width.toFloat() / height
            }

            override fun onError() = currentOnError()
        }
        onDispose { player.callback = null }
    }

    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> player.pause(KEEP_READY_MS)
                // RESUME (not START): an activity result — e.g. "wallpaper
                // applied, closing" — is delivered between the two.
                Lifecycle.Event.ON_RESUME -> if (currentActive) player.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(player, muted) { player.setMuted(muted) }

    AndroidView(
        modifier = modifier.graphicsLayer { this.alpha = alpha },
        factory = { ctx ->
            TextureView(ctx).also { view ->
                val barsProbe = BlackBarsProbe(view) { currentOnContentChecked(it) }
                view.surfaceTextureListener = SurfaceBridge(player) {
                    if (currentNeedsCheck) barsProbe.look()
                    hasFrame = true
                }
                view.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    (v as TextureView).applyFraming()
                }
            }
        },
        update = { view ->
            view.setTag(R.id.video_aspect, videoAspect)
            view.setTag(R.id.video_fit, scaleToFit)
            view.setTag(R.id.video_bounds, contentBounds)
            view.applyFraming()
        },
    )
}

/**
 * Looks for black bars in the frames on screen: one look at a tiny copy of the
 * first frame is normally enough. Videos that start in black get a few more.
 */
private class BlackBarsProbe(
    private val view: TextureView,
    private val onChecked: (ContentBounds?) -> Unit,
) {
    private var nextLookAt = 0L
    private var looks = 0

    fun look() {
        val now = SystemClock.uptimeMillis()
        if (now < nextLookAt) return
        nextLookAt = now + LOOK_EVERY_MS
        val frame = createBitmap(WIDTH, HEIGHT)
        view.getBitmap(frame)
        val pixels = IntArray(WIDTH * HEIGHT)
        frame.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        frame.recycle()
        when (val result = BlackBars.detect(pixels, WIDTH, HEIGHT)) {
            is BlackBars.Result.Found -> onChecked(result.bounds)
            BlackBars.Result.None -> onChecked(null)
            BlackBars.Result.Unknown -> if (++looks >= MAX_LOOKS) onChecked(null)
        }
    }

    private companion object {
        const val WIDTH = 96
        const val HEIGHT = 192
        const val LOOK_EVERY_MS = 300L
        const val MAX_LOOKS = 20
    }
}

/** Hands the TextureView's surface to the player and takes it back safely. */
private class SurfaceBridge(
    private val player: BackgroundVideoPlayer,
    private val onFrame: () -> Unit,
) : TextureView.SurfaceTextureListener {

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
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = onFrame()
}

/**
 * "Scale to fit": the whole picture stretched to the view, without the black
 * bars the file may have. Otherwise: crop to fill, keeping proportions.
 */
private fun TextureView.applyFraming() {
    val w = width.toFloat()
    val h = height.toFloat()
    if (w <= 0f || h <= 0f) return
    val fit = getTag(R.id.video_fit) as? Boolean ?: false
    if (fit) {
        val bounds = getTag(R.id.video_bounds) as? ContentBounds
        setTransform(
            bounds?.let {
                val picture = RectF(it.left * w, it.top * h, it.right * w, it.bottom * h)
                Matrix().apply { setRectToRect(picture, RectF(0f, 0f, w, h), Matrix.ScaleToFit.FILL) }
            },
        )
        return
    }
    val aspect = getTag(R.id.video_aspect) as? Float ?: 0f
    if (aspect <= 0f) return
    val ratio = aspect / (w / h)
    val (sx, sy) = if (ratio > 1f) ratio to 1f else 1f to 1f / ratio
    setTransform(Matrix().apply { setScale(sx, sy, w / 2f, h / 2f) })
}
