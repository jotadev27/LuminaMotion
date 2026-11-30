package com.jotadev27.luminamotion.core.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.os.UserManagerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import com.jotadev27.luminamotion.LuminaApp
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
 * a **poster image** (a frame of the same video) sits under the video and is
 * what's on screen whenever the video isn't running.
 *
 * Battery strategy:
 * - The video decoder only exists while the wallpaper is visible. When it's
 *   hidden (screen off, an app in front) playback pauses at once and, after a
 *   short grace period, the player is **released** and the poster is drawn.
 *   No decoder, no buffers, no CPU wakeups while you're not looking at it.
 * - When it becomes visible again the poster is already there and the video
 *   restarts from the poster's frame, so the hand-off is seamless.
 * - The audio track is disabled entirely (not just muted) when sound is off.
 * - Tiny playback buffers: the file is local, there's nothing to prefetch.
 * - Optional: battery saver shows only the poster.
 * - Touch events are only requested from the launcher when double-tap is on.
 *
 * The service is `directBootAware` and reads everything from device-protected
 * storage, so it draws correctly right after a reboot, even before unlock.
 */
class VideoWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = VideoEngine()

    @OptIn(UnstableApi::class)
    private inner class VideoEngine : Engine() {

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val powerManager = getSystemService(PowerManager::class.java)

        private var holder: SurfaceHolder? = null
        private var surfaceWidth = 0
        private var surfaceHeight = 0

        private var selection: WallpaperSelection? = null
        private var poster: Bitmap? = null
        private var posterJob: Job? = null

        private var player: ExoPlayer? = null
        private var releaseJob: Job? = null

        private var visibleNow = false
        /** User paused via double tap; kept separate from visibility pausing. */
        private var userPaused = false
        private var powerSave = false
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

        private val powerReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                powerSave = powerManager.isPowerSaveMode
                update()
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            powerSave = powerManager.isPowerSaveMode
            ContextCompat.registerReceiver(
                this@VideoWallpaperService,
                powerReceiver,
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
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
            if (newSelection?.videoUri != previous?.videoUri) {
                userPaused = false
                failedUri = null
            }
            // Any change (video, framing, audio…) rebuilds the player.
            releasePlayer()
            loadPoster(newSelection?.posterPath)
            update()
        }

        private fun loadPoster(path: String?) {
            posterJob?.cancel()
            poster = null
            if (path == null) return
            posterJob = scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                }
                poster = bitmap
                if (player == null) drawPoster()
            }
        }

        // --- Surface & visibility ------------------------------------------

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            this.holder = holder
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            val sizeChanged = width != surfaceWidth || height != surfaceHeight
            this.holder = holder
            surfaceWidth = width
            surfaceHeight = height
            // The letterbox effect is sized to the surface (e.g. tablet rotation).
            if (sizeChanged && selection?.scaleToFit == true) releasePlayer()
            if (player == null) drawPoster()
            update()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            if (player == null) drawPoster()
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
            releasePlayer()
            this.holder = null
            super.onSurfaceDestroyed(holder)
        }

        override fun onTouchEvent(event: MotionEvent) {
            super.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
        }

        override fun onDestroy() {
            releasePlayer()
            scope.cancel()
            runCatching { unregisterReceiver(powerReceiver) }
            poster = null
            super.onDestroy()
        }

        // --- Playback state machine ----------------------------------------

        private fun update() {
            val current = selection
            val canPlay = holder != null && surfaceWidth > 0 && current != null &&
                current.videoUri != failedUri &&
                !(powerSave && current.pauseOnPowerSave)

            when {
                canPlay && visibleNow && !userPaused -> {
                    releaseJob?.cancel()
                    releaseJob = null
                    val p = player ?: startPlayer(current!!)
                    p?.play()
                }
                canPlay && visibleNow -> {
                    // Paused by the user while on screen: keep the frame they
                    // paused on; an idle decoder costs almost nothing.
                    player?.pause()
                }
                else -> {
                    player?.pause()
                    if (player != null) scheduleRelease() else drawPoster()
                }
            }
        }

        private fun scheduleRelease() {
            if (releaseJob?.isActive == true) return
            releaseJob = scope.launch {
                delay(RELEASE_DELAY_MS)
                releasePlayer()
                drawPoster()
            }
        }

        private fun startPlayer(current: WallpaperSelection): ExoPlayer? {
            val surface = holder?.surface?.takeIf { it.isValid } ?: return null
            return runCatching {
                ExoPlayer.Builder(applicationContext)
                    .setLoadControl(
                        DefaultLoadControl.Builder()
                            .setBufferDurationsMs(2_000, 5_000, 500, 1_000)
                            .build(),
                    )
                    .build()
                    .apply {
                        repeatMode = Player.REPEAT_MODE_ONE
                        if (!current.audioEnabled) {
                            trackSelectionParameters = trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                                .build()
                            volume = 0f
                        }
                        if (current.scaleToFit) {
                            setVideoEffects(
                                listOf(
                                    Presentation.createForWidthAndHeight(
                                        surfaceWidth,
                                        surfaceHeight,
                                        Presentation.LAYOUT_SCALE_TO_FIT,
                                    ),
                                ),
                            )
                        } else {
                            videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
                        }
                        addListener(object : Player.Listener {
                            override fun onPlayerError(error: PlaybackException) {
                                failedUri = current.videoUri
                                failedWhileLocked =
                                    !UserManagerCompat.isUserUnlocked(applicationContext)
                                releasePlayer()
                                drawPoster()
                            }
                        })
                        setVideoSurface(surface)
                        // Start on the poster's frame so the hand-off is seamless.
                        setMediaItem(MediaItem.fromUri(current.videoUri), current.posterPositionMs)
                        prepare()
                    }
            }.onSuccess { player = it }.getOrNull()
        }

        private fun releasePlayer() {
            releaseJob?.cancel()
            releaseJob = null
            val p = player ?: return
            player = null
            runCatching {
                // Detach first so the surface is free for the poster renderer.
                p.clearVideoSurface()
                p.release()
            }
        }

        private fun drawPoster() {
            if (player != null) return
            val surface = holder?.surface ?: return
            PosterRenderer.draw(
                surface = surface,
                bitmap = poster,
                width = surfaceWidth,
                height = surfaceHeight,
                fit = selection?.scaleToFit == true,
            )
        }
    }

    private companion object {
        /** Grace period before freeing the decoder once the wallpaper is hidden. */
        const val RELEASE_DELAY_MS = 2_500L
    }
}
