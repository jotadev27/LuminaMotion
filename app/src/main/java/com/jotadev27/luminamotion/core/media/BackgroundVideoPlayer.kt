package com.jotadev27.luminamotion.core.media

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A looping ExoPlayer that lives entirely on its own thread.
 *
 * ExoPlayer *blocks the calling thread* while it builds, while a surface is
 * detached and while it is released (waiting for the hardware decoder — up to
 * hundreds of ms on budget phones). If that thread is the main thread, taps,
 * scrolling and navigation freeze meanwhile. This matters doubly here because
 * the live wallpaper runs in the same process as the app: its decoder being
 * freed would stall the app's UI. Every call below just posts to the player's
 * thread and returns immediately; [Callback] events are delivered on the main
 * thread.
 *
 * Calls run in order, so `unload(remember = true)` followed by `load(…, null)`
 * continues from where it stopped.
 */
@OptIn(UnstableApi::class)
class BackgroundVideoPlayer(
    context: Context,
    threadName: String,
    /**
     * true: when muted, the audio track isn't decoded at all (saves battery for
     * the wallpaper). false: muting only changes the volume, so toggling sound
     * never makes playback stall to re-sync audio (the in-app preview).
     */
    private val skipAudioWhenMuted: Boolean,
) {

    interface Callback {
        fun onFirstFrame() {}
        fun onVideoSize(width: Int, height: Int) {}
        fun onError() {}
    }

    /**
     * Set and read on the main thread; invoked on the main thread. The last
     * known video size is replayed to a new callback, so a screen that
     * subscribes after the video was already parsed still frames it right.
     */
    var callback: Callback? = null
        set(value) {
            field = value
            if (lastWidth > 0 && lastHeight > 0) value?.onVideoSize(lastWidth, lastHeight)
        }

    // Main thread only.
    private var lastWidth = 0
    private var lastHeight = 0

    private val appContext = context.applicationContext
    private val thread = HandlerThread(threadName).apply { start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())

    // --- Confined to [thread] -------------------------------------------------
    private var player: ExoPlayer? = null
    private var surface: Surface? = null
    private var playWhenReady = true
    private var muted = true
    private var rememberedPositionMs: Long? = null
    /** Waiting for the first frame before letting the clock run. */
    private var startOnFirstFrame = false

    private val listener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            // Only now start the clock. Starting it earlier (before the decoder
            // and surface were ready) made the video race to catch up — the
            // "plays at 2x" effect when opening a video.
            if (startOnFirstFrame) {
                startOnFirstFrame = false
                player?.playWhenReady = playWhenReady
            }
            main.post { callback?.onFirstFrame() }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                val w = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt()
                val h = videoSize.height
                main.post {
                    lastWidth = w
                    lastHeight = h
                    callback?.onVideoSize(w, h)
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            main.post { callback?.onError() }
        }
    }

    /**
     * Loads [uri] and starts decoding. [startMs] = null continues from the
     * position remembered by [unload] (or the start).
     */
    fun load(uri: String, startMs: Long?) = post {
        releaseCurrent()
        val start = startMs ?: rememberedPositionMs ?: 0L
        rememberedPositionMs = null
        player = ExoPlayer.Builder(appContext)
            .setLooper(thread.looper)
            .setMediaSourceFactory(DefaultMediaSourceFactory(appContext, SeamlessLoopExtractorsFactory()))
            .setLoadControl(
                // Local files: tiny buffers are enough and save RAM.
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(1_000, 4_000, 250, 500)
                    .build(),
            )
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                applyMuted(this)
                addListener(listener)
                setVideoSurface(surface)
                setMediaItem(MediaItem.fromUri(uri), start)
                // Prepared paused: the first frame is still shown, and playback
                // starts in onRenderedFirstFrame.
                this.playWhenReady = false
                startOnFirstFrame = true
                prepare()
            }
    }

    /** Frees the decoder. With [remember], the next `load(…, null)` continues. */
    fun unload(remember: Boolean) = post {
        rememberedPositionMs = if (remember) player?.currentPosition else null
        releaseCurrent()
    }

    /** Like [unload] but waits (briefly) until done — only for surface teardown. */
    fun unloadAndWait(remember: Boolean) {
        val latch = CountDownLatch(1)
        post {
            rememberedPositionMs = if (remember) player?.currentPosition else null
            releaseCurrent()
            latch.countDown()
        }
        latch.await(1, TimeUnit.SECONDS)
    }

    /**
     * Where frames go. [onDetached] runs (on the main thread) once the previous
     * surface is no longer used, so its owner can release it safely.
     */
    fun setSurface(newSurface: Surface?, onDetached: (() -> Unit)? = null) {
        val posted = post {
            surface = newSurface
            player?.setVideoSurface(newSurface)
            if (onDetached != null) main.post(onDetached)
        }
        // Thread already gone: nothing is using the old surface any more.
        if (!posted) onDetached?.invoke()
    }

    fun setPlaying(playing: Boolean) = post {
        playWhenReady = playing
        if (!startOnFirstFrame) player?.playWhenReady = playing
    }

    fun setMuted(mute: Boolean) = post {
        if (muted == mute) return@post
        muted = mute
        player?.let(::applyMuted)
    }

    /** Releases everything and stops the thread. The object can't be reused. */
    fun release() {
        callback = null
        post {
            releaseCurrent()
            thread.quitSafely()
        }
    }

    private fun applyMuted(p: ExoPlayer) {
        p.volume = if (muted) 0f else 1f
        if (skipAudioWhenMuted) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, muted)
                .build()
        }
    }

    private fun releaseCurrent() {
        startOnFirstFrame = false
        val p = player ?: return
        player = null
        p.removeListener(listener)
        p.release()
    }

    private fun post(block: () -> Unit): Boolean = handler.post(block)
}
