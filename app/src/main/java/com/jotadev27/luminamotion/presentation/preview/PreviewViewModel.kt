package com.jotadev27.luminamotion.presentation.preview

import androidx.lifecycle.ViewModel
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
 * Drives the video preview. On "Set as wallpaper" it saves the private copy + first-frame
 * poster and opens the system "Set wallpaper" screen straight away.
 */
class PreviewViewModel(
    videoUri: String,
    videoId: Long,
    videoTitle: String,
    private val applyWallpaper: ApplyWallpaperUseCase,
) : ViewModel() {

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

    fun onPlayToggled() = _uiState.update { it.copy(isPlaying = !it.isPlaying) }
    fun onAudioToggled() = _uiState.update { it.copy(isAudioOn = !it.isAudioOn) }
    fun onScaleToFitToggled() = _uiState.update { it.copy(scaleToFit = !it.scaleToFit) }
    fun onDoubleTapOptionToggled() = _uiState.update { it.copy(doubleTapToToggle = !it.doubleTapToToggle) }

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
                ) { }
                _events.send(PreviewEvent.LaunchWallpaperChooser)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                _events.send(PreviewEvent.ShowMessage("Couldn't prepare this video. Try another one."))
            } finally {
                _uiState.update { it.copy(isApplying = false) }
            }
        }
    }
}
