package com.jotadev27.luminamotion.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jotadev27.luminamotion.domain.usecase.GetDeviceVideosUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Shows the list prefetched during the splash right away, then refreshes it
 * silently (no spinner, no lost scroll position) when the screen comes back.
 */
class HomeViewModel(
    private val getDeviceVideos: GetDeviceVideosUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        getDeviceVideos.cached()?.let { HomeUiState(isLoading = false, videos = it) }
            ?: HomeUiState(),
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    /** Safe to call repeatedly (e.g. on every resume). */
    fun refresh() {
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            val videos = runCatching { getDeviceVideos() }.getOrDefault(emptyList())
            _uiState.update { old ->
                if (!old.isLoading && old.videos == videos) old
                else HomeUiState(isLoading = false, videos = videos)
            }
        }
    }
}
