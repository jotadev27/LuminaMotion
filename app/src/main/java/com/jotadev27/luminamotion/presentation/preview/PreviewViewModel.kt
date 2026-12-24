package com.jotadev27.luminamotion.presentation.preview

import androidx.lifecycle.ViewModel
import com.jotadev27.luminamotion.core.media.BackgroundVideoPlayer
import androidx.lifecycle.viewModelScope
import com.jotadev27.luminamotion.domain.model.WallpaperRequest
import com.jotadev27.luminamotion.domain.usecase.ApplyWallpaperUseCase
import kotlinx.coroutines.CancellationException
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
 * Drives the video preview. "Set as wallpaper" saves the choice and opens the
 * system "Set wallpaper" screen straight away; the private copy and poster are
 * written in the background (see ApplyWallpaperUseCase).
 */
class PreviewViewModel(
    videoUri: String,
    videoId: Long,
    videoTitle: String,
    private val applyWallpaper: ApplyWallpaperUseCase,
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

    fun onAudioToggled() = _uiState.update { it.copy(isAudioOn = !it.isAudioOn) }
    fun onScaleToFitToggled() = _uiState.update { it.copy(scaleToFit = !it.scaleToFit) }
    fun onDoubleTapOptionToggled() = _uiState.update { it.copy(doubleTapToToggle = !it.doubleTapToToggle) }

    /**
     * Back from the system wallpaper screen. When it was applied, the preview
     * is finished: mark it so it doesn't reload its video (the new wallpaper
     * is starting at that moment) and let the screen close.
     */
    fun onChooserClosed(applied: Boolean) {
        if (applied) _uiState.update { it.copy(isDone = true) }
    }

    fun onPlaybackError() {
        _events.trySend(PreviewEvent.ShowMessage("This video can't be played on this device."))
    }

    fun onSetWallpaper() {
        val state = _uiState.value
        if (state.videoUri.isEmpty() || applyJob?.isActive == true) return
        _uiState.update { it.copy(isApplying = true) }
        applyJob = viewModelScope.launch {
            try {
                applyWallpaper(
                    WallpaperRequest(
                        sourceUri = state.videoUri,
                        scaleToFit = state.scaleToFit,
                        audioEnabled = state.isAudioOn,
                        doubleTapToToggle = state.doubleTapToToggle,
                    ),
                )
                _events.send(PreviewEvent.LaunchWallpaperChooser)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                _events.send(PreviewEvent.ShowMessage("Couldn't set this video. Try another one."))
            } finally {
                _uiState.update { it.copy(isApplying = false) }
            }
        }
    }

    override fun onCleared() {
        player.release()
    }
}
