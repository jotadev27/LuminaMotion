package com.jotadev27.luminamotion.core.wallpaper

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.service.wallpaper.WallpaperService
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.core.os.UserManagerCompat
import com.jotadev27.luminamotion.LuminaApp
import com.jotadev27.luminamotion.core.media.BackgroundVideoPlayer
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Renders the user's chosen video as a live wallpaper, Wallpaper-Engine style:
 * a **poster image** (the video's first frame) is on screen whenever the video
 * isn't running.
 *
 * Drawing is done by a single [WallpaperRenderer] that owns the surface; the
 * decoder only ever renders into the renderer's texture. See that class for
 * why (no flashes, consistent crop/fit on every device).
 *
 * Playback only pauses when the user double-taps (if that option is on).
 * Hiding the wallpaper — opening an app, pressing the power button — doesn't
 * count as a pause: the video simply continues from the same spot when it's
 * visible again.
 *
 * Battery strategy:
 * - While hidden nothing is decoded: playback pauses at once and, after a
 *   grace period, the decoder is **released**. The last frame stays on screen
 *   and the position is remembered, so it continues seamlessly.
 * - The audio track is disabled entirely (not just muted) when sound is off.
 * - Tiny playback buffers: the file is local, there's nothing to prefetch.
 * - Touch events are only requested from the launcher when double-tap is on.
 *
 * The decoder runs on its own thread ([BackgroundVideoPlayer]): the wallpaper
 * shares its process with the app, so nothing it does may block the main
 * thread the app's UI runs on.
 *
 * The service is `directBootAware` and reads everything from device-protected
 * storage, so it draws correctly right after a reboot, even before unlock.
 */
class VideoWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = VideoEngine()

    private inner class VideoEngine : Engine() {

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        /** Decodes on its own thread: nothing here ever blocks the app's UI. */
        private val player = BackgroundVideoPlayer(
            applicationContext,
            threadName = "LuminaWallpaperPlayer",
            skipAudioWhenMuted = true,
        )
        /** Whether [player] currently holds a decoder (main-thread view). */
        private var loaded = false

        private var renderer: WallpaperRenderer? = null
        private var surfaceWidth = 0
        private var surfaceHeight = 0
        private var videoWidth = 0
        private var videoHeight = 0

        private var selection: WallpaperSelection? = null
        private var poster: Bitmap? = null
        private var posterJob: Job? = null
        private var releaseJob: Job? = null

        private var visibleNow = false
        /** User paused via double tap — the only real "pause". */
        private var userPaused = false
        /** The video that failed to play; we stop retrying it until it changes. */
        private var failedUri: String? = null
        private var failedWhileLocked = false

        private val gestureDetector = GestureDetector(
            applicationContext,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (selection?.doubleTapToToggle == true) {
                        userPaused = !userPaused
                        update()
                    }
                    return true
                }
            },
        )

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            player.callback = object : BackgroundVideoPlayer.Callback {
                override fun onVideoSize(width: Int, height: Int) {
                    videoWidth = width
                    videoHeight = height
                    renderer?.setVideoSize(width, height)
                }

                override fun onError() {
                    failedUri = selection?.videoUri
                    failedWhileLocked = !UserManagerCompat.isUserUnlocked(applicationContext)
                    releasePlayer(keepPosition = false)
                    renderer?.showPoster()
                }
            }
            (application as LuminaApp).container.selectedWallpaperRepository
                .observeSelection()
                .distinctUntilChanged()
                .onEach(::onSelectionChanged)
                .launchIn(scope)
        }

        private fun onSelectionChanged(newSelection: WallpaperSelection?) {
            val previous = selection
            selection = newSelection
            setTouchEventsEnabled(newSelection?.doubleTapToToggle == true)
            renderer?.setFit(newSelection?.scaleToFit == true)

            // The private copy replacing the gallery URI is the same video:
            // keep playing (the next decoder simply reads the copy).
            val sameVideo = previous != null && newSelection != null &&
                previous.contentKey == newSelection.contentKey
            if (!sameVideo) {
                userPaused = false
                failedUri = null
                // Start the new video from its first frame.
                releasePlayer(keepPosition = false)
                renderer?.showPoster()
            }
            player.setMuted(newSelection?.audioEnabled != true)
            if (newSelection?.posterPath != previous?.posterPath) loadPoster(newSelection?.posterPath)
            update()
        }

        private fun loadPoster(path: String?) {
            posterJob?.cancel()
            poster = null
            renderer?.setPoster(null)
            if (path == null) return
            posterJob = scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                }
                poster = bitmap
                renderer?.setPoster(bitmap)
            }
        }

        // --- Surface & visibility ------------------------------------------

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            renderer?.release()
            renderer = WallpaperRenderer(holder.surface).also {
                it.setFit(selection?.scaleToFit == true)
                it.setPoster(poster)
                if (videoWidth > 0) it.setVideoSize(videoWidth, videoHeight)
                player.setSurface(it.videoSurface)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width
            surfaceHeight = height
            renderer?.setSize(width, height)
            update()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            renderer?.redraw()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            visibleNow = visible
            if (visible && failedWhileLocked && UserManagerCompat.isUserUnlocked(applicationContext)) {
                // e.g. an old gallery URI that wasn't readable before unlock.
                failedUri = null
                failedWhileLocked = false
            }
            update()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            // The decoder must stop writing into the renderer's texture before
            // it goes away. Rare (wallpaper change, rotation), so waiting is fine.
            releaseJob?.cancel()
            player.setSurface(null)
            player.unloadAndWait(remember = true)
            loaded = false
            renderer?.release()
            renderer = null
            super.onSurfaceDestroyed(holder)
        }

        override fun onTouchEvent(event: MotionEvent) {
            super.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
        }

        override fun onDestroy() {
            releaseJob?.cancel()
            player.release()
            renderer?.release()
            renderer = null
            scope.cancel()
            poster = null
            super.onDestroy()
        }

        // --- Playback state machine ----------------------------------------

        private fun update() {
            val current = selection
            val canPlay = renderer?.videoSurface != null && surfaceWidth > 0 && current != null &&
                current.videoUri != failedUri

            when {
                canPlay && visibleNow && !userPaused -> {
                    releaseJob?.cancel()
                    releaseJob = null
                    if (!loaded) startPlayer(current!!)
                    player.setPlaying(true)
                }
                canPlay && visibleNow -> {
                    // Paused by the user while on screen: keep the frame they
                    // paused on; an idle decoder costs almost nothing.
                    player.setPlaying(false)
                }
                else -> {
                    player.setPlaying(false)
                    if (loaded) scheduleRelease()
                }
            }
        }

        private fun scheduleRelease() {
            if (releaseJob?.isActive == true) return
            releaseJob = scope.launch {
                delay(RELEASE_DELAY_MS)
                releasePlayer(keepPosition = true)
            }
        }

        private fun startPlayer(current: WallpaperSelection) {
            val target = renderer ?: return
            target.showVideo()
            player.setMuted(!current.audioEnabled)
            // Continues from where it was hidden, or starts on the poster frame.
            player.load(current.videoUri, startMs = null)
            loaded = true
        }

        /**
         * Frees the decoder (on the player's thread). With [keepPosition] the
         * next start continues from the same spot, and the last frame stays on
         * screen meanwhile.
         */
        private fun releasePlayer(keepPosition: Boolean) {
            releaseJob?.cancel()
            releaseJob = null
            player.unload(remember = keepPosition)
            loaded = false
        }
    }

    private companion object {
        /**
         * Grace period before freeing the decoder once the wallpaper is hidden.
         * A paused decoder uses no CPU; keeping it a little longer makes quick
         * app switches resume instantly.
         */
        const val RELEASE_DELAY_MS = 10_000L
    }
}
