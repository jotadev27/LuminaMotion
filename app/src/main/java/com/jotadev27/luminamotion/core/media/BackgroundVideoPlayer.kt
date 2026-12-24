package com.jotadev27.luminamotion.core.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArraySet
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
 * It has three states, and every call can be repeated safely:
 * - [play]: running (opens the decoder if there is none),
 * - [pause]: stopped on a frame with the decoder ready, so [play] is instant,
 * - [suspendPlayback]: decoder freed, position remembered for the next [play].
 *
 * Decoders fail for reasons that pass — another app is using the only HEVC
 * decoder, or the system took it back to save memory — so errors are retried
 * before [Callback.onError] is called. Phones have few decoders, and paused
 * players of this app may be holding some: those are given up first.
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
        fun onVideoSize(width: Int, height: Int) {}

        /** Gave up after several attempts. [play] starts over. */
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
    /** Only written there; other players look for the one with their video. */
    @Volatile
    private var source: String? = null
    private var player: ExoPlayer? = null
    private var surface: Surface? = null
    private var wantsToPlay = false
    private var muted = true
    private var positionMs = 0L
    private var attempts = 0
    /** Waiting for the first frame before letting the clock run. */
    private var startOnFirstFrame = false
    private var firstFrameAt = 0L

    /** This player is paused with a decoder another one may need. */
    @Volatile
    private var holdsIdleDecoder = false

    private val retry = Runnable { open() }
    private val freeIdleDecoder = Runnable { suspendNow() }

    /** A decoder that opened but never shows anything is as good as failed. */
    private val firstFrameTimeout = Runnable {
        if (startOnFirstFrame && surface != null && attempts < RETRY_DELAYS_MS.size) recover()
    }

    private val listener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            handler.removeCallbacks(firstFrameTimeout)
            firstFrameAt = SystemClock.elapsedRealtime()
            // Only now start the clock. Starting it earlier (before the decoder
            // and surface were ready) made the video race to catch up — the
            // "plays at 2x" effect when opening a video.
            if (startOnFirstFrame) {
                startOnFirstFrame = false
                player?.playWhenReady = wantsToPlay
            }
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

        override fun onPlayerError(error: PlaybackException) = recover()
    }

    private val decoderListener = object : AnalyticsListener {
        override fun onVideoCodecError(eventTime: AnalyticsListener.EventTime, videoCodecError: Exception) {
            // ExoPlayer would go on with a slower decoder. If the good one is
            // only taken by a paused player of ours, get it back instead.
            if (wantsToPlay && freeOtherIdleDecoders()) handler.post { if (wantsToPlay) recover() }
        }
    }

    init {
        players += this
    }

    /**
     * Selects [uri]. Nothing is decoded until [play]. It begins at the start or,
     * if [joinOther], where another player of the app is in that same video.
     */
    fun setSource(uri: String, joinOther: Boolean = false) = post {
        releaseCurrent()
        source = uri
        positionMs = if (joinOther) positionInOtherPlayer(uri) else 0L
        attempts = 0
    }

    /** Same video, read from somewhere else from the next time it is opened. */
    fun moveSource(uri: String) = post { source = uri }

    fun play() = post {
        wantsToPlay = true
        holdsIdleDecoder = false
        handler.removeCallbacks(freeIdleDecoder)
        val current = player
        if (current != null) {
            if (!startOnFirstFrame) current.playWhenReady = true
        } else {
            attempts = 0
            open()
        }
    }

    /**
     * Stops on the current frame. The decoder stays ready but idle, and is
     * freed if nothing plays within [keepReadyMs] (null: kept until told).
     */
    fun pause(keepReadyMs: Long? = null) = post {
        wantsToPlay = false
        handler.removeCallbacks(retry)
        handler.removeCallbacks(freeIdleDecoder)
        if (!startOnFirstFrame) player?.playWhenReady = false
        holdsIdleDecoder = player != null
        if (keepReadyMs != null) handler.postDelayed(freeIdleDecoder, keepReadyMs)
    }

    /** While paused: opens the decoder ahead of time, so [play] is instant. */
    fun prepare() = post {
        if (player == null && !wantsToPlay) {
            attempts = 0
            open()
            holdsIdleDecoder = player != null
        }
    }

    /** Frees the decoder; [play] continues from about the same spot. */
    fun suspendPlayback() = post { suspendNow() }

    /** Like [suspendPlayback] but waits (briefly) — only for surface teardown. */
    fun suspendAndWait() {
        val latch = CountDownLatch(1)
        post { suspendNow(onFreed = latch::countDown) }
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
            if (newSurface != null) watchFirstFrame()
            if (onDetached != null) main.post(onDetached)
        }
        // Thread already gone: nothing is using the old surface any more.
        if (!posted) onDetached?.invoke()
    }

    fun setMuted(mute: Boolean) = post {
        if (muted != mute) {
            muted = mute
            player?.let(::applyMuted)
        }
    }

    /** Releases everything and stops the thread. The object can't be reused. */
    fun release() {
        callback = null
        players -= this
        post {
            releaseCurrent()
            thread.quitSafely()
        }
    }

    // --- Player thread --------------------------------------------------------

    private fun open() {
        val uri = source ?: return
        releaseCurrent()
        val renderers = DefaultRenderersFactory(appContext)
            // If the best decoder can't be opened (busy, or it refuses this
            // HEVC profile), use the next one instead of failing.
            .setEnableDecoderFallback(true)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            // Feeds the decoder from its own thread. It's the default from
            // Android 12; on older phones it's what keeps heavy HEVC smooth.
            renderers.forceEnableMediaCodecAsynchronousQueueing()
        }
        player = ExoPlayer.Builder(appContext, renderers)
            .setLooper(thread.looper)
            .setMediaSourceFactory(DefaultMediaSourceFactory(appContext, SeamlessLoopExtractorsFactory()))
            .setLoadControl(
                // Local files: tiny buffers are enough and save RAM.
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(1_500, 4_000, 250, 500)
                    .build(),
            )
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                applyMuted(this)
                addListener(listener)
                addAnalyticsListener(decoderListener)
                setVideoSurface(surface)
                setMediaItem(MediaItem.fromUri(uri), positionMs)
                // Prepared paused: the first frame is still shown, and playback
                // starts in onRenderedFirstFrame.
                playWhenReady = false
                startOnFirstFrame = true
                prepare()
            }
        watchFirstFrame()
    }

    private fun watchFirstFrame() {
        handler.removeCallbacks(firstFrameTimeout)
        if (startOnFirstFrame && surface != null) {
            handler.postDelayed(firstFrameTimeout, FIRST_FRAME_TIMEOUT_MS)
        }
    }

    private fun recover() {
        val wasHealthy = !startOnFirstFrame &&
            SystemClock.elapsedRealtime() - firstFrameAt > HEALTHY_AFTER_MS
        if (wasHealthy) attempts = 0
        // Continue where it was; if that spot is what fails, start over.
        positionMs = if (attempts == 0) player?.currentPosition ?: positionMs else 0L
        releaseCurrent()
        when {
            // The system took an idle decoder back. play() opens a new one.
            !wantsToPlay -> Unit
            attempts < RETRY_DELAYS_MS.size -> {
                freeOtherIdleDecoders()
                handler.postDelayed(retry, RETRY_DELAYS_MS[attempts++])
            }
            else -> main.post { callback?.onError() }
        }
    }

    /** Returns whether any paused player of this app had a decoder to give up. */
    private fun freeOtherIdleDecoders(): Boolean {
        val idle = players.filter { it !== this && it.holdsIdleDecoder }
        idle.forEach { other -> other.post { if (!other.wantsToPlay) other.suspendNow() } }
        return idle.isNotEmpty()
    }

    /** Waits (briefly) for the other player's thread, never the main one. */
    private fun positionInOtherPlayer(uri: String): Long {
        // The newest one: that's the screen the user comes from.
        val other = players.lastOrNull { it !== this && it.source == uri } ?: return 0L
        val answer = ArrayBlockingQueue<Long>(1)
        other.post { answer.offer(other.player?.currentPosition ?: other.positionMs) }
        val position = answer.poll(JOIN_TIMEOUT_MS, TimeUnit.MILLISECONDS) ?: return 0L
        return resumePointMs(uri, position)
    }

    private fun suspendNow(onFreed: () -> Unit = {}) {
        wantsToPlay = false
        handler.removeCallbacks(retry)
        val stoppedAt = player?.currentPosition
        releaseCurrent()
        onFreed()
        if (stoppedAt != null) positionMs = source?.let { resumePointMs(it, stoppedAt) } ?: stoppedAt
    }

    /**
     * Where to continue a video that stopped at [stoppedMs]. Decoding can only
     * start at a keyframe, so continuing at that very spot means silently
     * decoding everything since the previous one. Many clips have a single
     * keyframe, at the start, so that can take a while.
     *
     * If a keyframe comes right after, use it. Otherwise continue at the exact
     * spot, unless that's too much work. Worked out now, while nobody waits.
     */
    private fun resumePointMs(uri: String, stoppedMs: Long): Long {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(appContext, Uri.parse(uri), null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: return stoppedMs
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val fps = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0)
                .takeIf { it > 0 } ?: USUAL_FPS
            fun keyFrameMs(mode: Int): Long? {
                extractor.seekTo(stoppedMs * 1000, mode)
                return extractor.sampleTime.takeIf { it >= 0 }?.let { it / 1000 }
            }
            val next = keyFrameMs(MediaExtractor.SEEK_TO_NEXT_SYNC)?.takeIf { it >= stoppedMs }
            val previous = keyFrameMs(MediaExtractor.SEEK_TO_PREVIOUS_SYNC) ?: 0L
            when {
                // Slightly past it: the two clocks may differ by a frame or two,
                // and landing just before means decoding from the previous one.
                next != null && next - stoppedMs <= MAX_SKIP_MS -> next + KEY_FRAME_MARGIN_MS
                (stoppedMs - previous) * fps / 1000 <= MAX_CATCH_UP_FRAMES -> stoppedMs
                next != null -> next + KEY_FRAME_MARGIN_MS
                else -> 0L
            }
        } catch (_: Exception) {
            stoppedMs
        } finally {
            extractor.release()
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
        handler.removeCallbacks(retry)
        handler.removeCallbacks(firstFrameTimeout)
        handler.removeCallbacks(freeIdleDecoder)
        startOnFirstFrame = false
        holdsIdleDecoder = false
        val p = player ?: return
        player = null
        p.removeListener(listener)
        p.removeAnalyticsListener(decoderListener)
        p.release()
    }

    private fun post(block: () -> Unit): Boolean = handler.post(block)

    private companion object {
        /** Every player in use, so that one can ask the others for a decoder. */
        val players = CopyOnWriteArraySet<BackgroundVideoPlayer>()

        val RETRY_DELAYS_MS = longArrayOf(300, 1_000, 2_500)
        const val FIRST_FRAME_TIMEOUT_MS = 6_000L
        const val HEALTHY_AFTER_MS = 10_000L
        const val JOIN_TIMEOUT_MS = 300L

        const val MAX_SKIP_MS = 1_000L
        /**
         * What can be decoded without the wait being annoying. In frames, not
         * time: photo slideshows have one per second and cost next to nothing.
         */
        const val MAX_CATCH_UP_FRAMES = 300L
        const val USUAL_FPS = 30
        const val KEY_FRAME_MARGIN_MS = 100L
    }
}
