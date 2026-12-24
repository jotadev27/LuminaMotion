package com.jotadev27.luminamotion.presentation.preview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jotadev27.luminamotion.core.media.BackgroundVideoPlayer
import com.jotadev27.luminamotion.domain.model.ContentBounds
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import com.jotadev27.luminamotion.domain.usecase.ApplyWallpaperUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One-off side effects the screen must perform (not part of the rendered state). */
sealed interface PreviewEvent {
    data object LaunchWallpaperChooser : PreviewEvent
    data class ShowMessage(val text: String) : PreviewEvent
}

/**
 * Drives the video preview. "Set as wallpaper" opens the system's "Set
 * wallpaper" screen straight away with this video on trial; nothing on the
 * user's home screen changes until they apply it there (see
 * ApplyWallpaperUseCase).
 */
class PreviewViewModel(
    videoUri: String,
    videoId: Long,
    videoTitle: String,
    private val applyWallpaper: ApplyWallpaperUseCase,
    /** Outlives this screen, to finish what was started here. */
    private val appScope: CoroutineScope,
    playerFactory: () -> BackgroundVideoPlayer,
) : ViewModel() {

    /**
     * Starts loading as soon as the screen opens, on its own thread, so the
     * first frame arrives sooner and the UI never waits for it. Lives as long
     * as the screen (survives rotation on tablets) and is released with it.
     */
    val player: BackgroundVideoPlayer = playerFactory().also {
        it.setSource(videoUri)
        it.play()
    }

    private val _uiState = MutableStateFlow(
        PreviewUiState(
            videoUri = videoUri,
            videoId = videoId,
            title = videoTitle.substringBeforeLast('.').ifBlank { videoTitle },
        ),
    )
    val uiState: StateFlow<PreviewUiState> = _uiState.asStateFlow()

    private val _events = Channel<PreviewEvent>(Channel.BUFFERED)
    val events: Flow<PreviewEvent> = _events.receiveAsFlow()

    private var applyJob: Job? = null
    /** The system screen is open (or opening): ignore further taps. */
    private var chooserOpen = false

    fun onAudioToggled() = _uiState.update { it.copy(isAudioOn = !it.isAudioOn) }
    fun onScaleToFitToggled() = _uiState.update { it.copy(scaleToFit = !it.scaleToFit) }
    fun onDoubleTapOptionToggled() = _uiState.update { it.copy(doubleTapToToggle = !it.doubleTapToToggle) }

    fun onContentChecked(bounds: ContentBounds?) =
        _uiState.update { it.copy(contentBounds = bounds, isContentChecked = true) }

    fun onPlaybackError() {
        _events.trySend(PreviewEvent.ShowMessage("This video can't be played on this device."))
    }

    fun onSetWallpaper() {
        val state = _uiState.value
        if (chooserOpen || applyJob?.isActive == true) return
        chooserOpen = true
        applyJob = viewModelScope.launch {
            try {
                applyWallpaper.stage(
                    WallpaperSelection(
                        videoUri = state.videoUri,
                        sourceUri = state.videoUri,
                        posterPath = null,
                        scaleToFit = state.scaleToFit,
                        audioEnabled = state.isAudioOn,
                        doubleTapToToggle = state.doubleTapToToggle,
                        contentBounds = state.contentBounds,
                    ),
                )
                _events.send(PreviewEvent.LaunchWallpaperChooser)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                onChooserUnavailable()
            }
        }
    }

    fun onChooserUnavailable() {
        chooserOpen = false
        _events.trySend(PreviewEvent.ShowMessage("Couldn't set this video. Try another one."))
    }

    /**
     * Back from the system wallpaper screen. Returns whether the wallpaper was
     * applied, in which case this screen is finished. If the user just pressed
     * back, everything stays as it was and the preview goes on playing.
     */
    fun onChooserClosed(confirmedBySystem: Boolean): Boolean {
        chooserOpen = false
        val applied = applyWallpaper.wasApplied(confirmedBySystem)
        if (applied) _uiState.update { it.copy(isDone = true) }
        appScope.launch { if (applied) applyWallpaper.confirm() else applyWallpaper.discard() }
        return applied
    }

    override fun onCleared() {
        player.release()
        // Left while the system screen never reported back.
        if (chooserOpen) onChooserClosed(confirmedBySystem = false)
    }
}
