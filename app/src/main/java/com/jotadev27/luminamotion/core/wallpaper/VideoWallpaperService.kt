package com.jotadev27.luminamotion.core.wallpaper

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import com.jotadev27.luminamotion.LuminaApp
import com.jotadev27.luminamotion.core.media.BackgroundVideoPlayer
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import com.jotadev27.luminamotion.domain.model.WallpaperState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Renders the user's chosen video as a live wallpaper, Wallpaper-Engine style:
 * a **poster image** (the video's first frame) is on screen whenever the video
 * isn't ready yet.
 *
 * Drawing is done by a single [WallpaperRenderer] that owns the surface; the
 * decoder only ever renders into the renderer's texture. See that class for
 * why (no flashes, consistent crop/fit on every device).
 *
 * The video plays, with its sound if enabled, whenever the wallpaper is on
 * screen. Opening an app on top silences and freezes it, and going back
 * continues at once: the decoder stays ready while the phone is in use. Only
 * the user's double tap (if that option is on) really pauses it, and nothing
 * stops it for good: if a decoder fails, it keeps trying.
 *
 * Battery strategy:
 * - While hidden nothing is decoded. The idle decoder is freed when the screen
 *   turns off, after a long time under another app, or if memory runs low, and
 *   made ready again as the screen turns on, before the user unlocks.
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

    private val engines = mutableSetOf<VideoEngine>()

    override fun onCreateEngine(): Engine = VideoEngine()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // UI_HIDDEN only says the app's own screen was closed.
        val short = level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_MODERATE
        if (short) engines.forEach { it.freeIfHidden() }
    }

    private inner class VideoEngine : Engine() {

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val container = (application as LuminaApp).container
        private val powerManager = getSystemService(PowerManager::class.java)

        /** Decodes on its own thread: nothing here ever blocks the app's UI. */
        private val player = BackgroundVideoPlayer(
            applicationContext,
            threadName = "LuminaWallpaperPlayer",
            skipAudioWhenMuted = true,
        )

        private var renderer: WallpaperRenderer? = null
        private var surfaceWidth = 0
        private var surfaceHeight = 0
        private var videoWidth = 0
        private var videoHeight = 0

        private var selection: WallpaperSelection? = null
        private var poster: Bitmap? = null
        private var posterJob: Job? = null
        private var retryJob: Job? = null

        private var visibleNow = false
        /** User paused via double tap — the only real "pause". */
        private var userPaused = false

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

        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val turnedOn = intent.action == Intent.ACTION_SCREEN_ON
                if (turnedOn && !visibleNow && !userPaused && canPlay()) player.prepare()
                // After prepare(), so what it opened isn't kept forever.
                update()
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            engines += this
            ContextCompat.registerReceiver(
                this@VideoWallpaperService,
                screenReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            player.callback = object : BackgroundVideoPlayer.Callback {
                override fun onVideoSize(width: Int, height: Int) {
                    videoWidth = width
                    videoHeight = height
                    renderer?.setVideoSize(width, height)
                }

                override fun onError() {
                    renderer?.showPoster()
                    // Never give up for good: a wallpaper has to last for weeks.
                    retryJob?.cancel()
                    retryJob = scope.launch {
                        delay(ERROR_RETRY_MS)
                        update()
                    }
                }
            }
            val states = container.selectedWallpaperRepository.observeState()
            // The system's preview keeps the video it was opened with. When the
            // user backs out that choice is discarded while the preview is still
            // closing, and it would flash the current wallpaper's video.
            (if (isPreview) states.take(1) else states)
                .map(::selectionFor)
                .distinctUntilChanged()
                .onEach(::onSelectionChanged)
                .launchIn(scope)
            if (!isPreview) container.applyWallpaper.settle()
        }

        /**
         * The system's preview shows what the user is trying out; the real
         * wallpaper keeps its video until that is actually applied.
         */
        private fun selectionFor(state: WallpaperState): WallpaperSelection? {
            val staged = state.staged?.selection
            if (isPreview) return staged ?: state.home
            val current = container.applyWallpaper.upToDate(state)
            return if (isLockScreenOnly()) {
                current.lock ?: current.home ?: staged
            } else {
                current.home ?: current.lock ?: staged
            }
        }

        /** From Android 14 the lock screen can have its own wallpaper. */
        private fun isLockScreenOnly(): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                wallpaperFlags == WallpaperManager.FLAG_LOCK

        /** E.g. a video for both screens stays only on one of them. */
        override fun onWallpaperFlagsChanged(which: Int) {
            super.onWallpaperFlagsChanged(which)
            if (isPreview) return
            val newSelection = selectionFor(container.selectedWallpaperRepository.getState())
            if (newSelection != selection) onSelectionChanged(newSelection)
        }

        private fun onSelectionChanged(newSelection: WallpaperSelection?) {
            val previous = selection
            selection = newSelection
            setTouchEventsEnabled(newSelection?.doubleTapToToggle == true)
            renderer?.setFraming(newSelection?.scaleToFit == true, newSelection?.contentBounds)

            // The private copy replacing the gallery URI is the same video:
            // keep playing (the next decoder simply reads the copy).
            val sameVideo = previous != null && newSelection != null &&
                previous.contentKey == newSelection.contentKey
            if (newSelection != null) {
                if (sameVideo) {
                    player.moveSource(newSelection.videoUri)
                } else {
                    // Start the new video from its first frame. The system's
                    // preview goes on from where the app's screen was, instead of
                    // showing the beginning again every time it is opened.
                    userPaused = false
                    renderer?.showPoster()
                    player.setSource(newSelection.videoUri, joinOther = isPreview)
                }
                player.setMuted(!newSelection.audioEnabled)
            }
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
                it.setFraming(selection?.scaleToFit == true, selection?.contentBounds)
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
            if (visible && !isPreview) container.applyWallpaper.settle()
            update()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            // The decoder must stop writing into the renderer's texture before
            // it goes away. Rare (wallpaper change, rotation), so waiting is fine.
            player.setSurface(null)
            player.suspendAndWait()
            renderer?.release()
            renderer = null
            super.onSurfaceDestroyed(holder)
        }

        override fun onTouchEvent(event: MotionEvent) {
            super.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
        }

        override fun onDestroy() {
            engines -= this
            runCatching { unregisterReceiver(screenReceiver) }
            scope.cancel()
            player.release()
            renderer?.release()
            renderer = null
            poster = null
            super.onDestroy()
        }

        fun freeIfHidden() {
            if (!visibleNow) player.suspendPlayback()
        }

        // --- Playback ------------------------------------------------------

        /** Brings the player in line with what's on screen. Safe to repeat. */
        private fun update() {
            if (canPlay() && visibleNow && !userPaused) {
                renderer?.showVideo()
                player.play()
                return
            }
            player.pause(
                keepReadyMs = when {
                    visibleNow -> null
                    powerManager.isInteractive -> KEEP_READY_MS
                    else -> SCREEN_OFF_KEEP_READY_MS
                },
            )
        }

        private fun canPlay() =
            renderer?.videoSurface != null && surfaceWidth > 0 && selection != null
    }

    private companion object {
        /**
         * How long the idle decoder is kept under another app. It uses no CPU,
         * and having it ready is what makes going back home instant.
         */
        const val KEEP_READY_MS = 30 * 60_000L

        /** With the screen off nobody is about to go back home. */
        const val SCREEN_OFF_KEEP_READY_MS = 15_000L

        const val ERROR_RETRY_MS = 15_000L
    }
}
