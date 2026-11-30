package com.jotadev27.luminamotion.presentation.home

import androidx.compose.runtime.Immutable
import com.jotadev27.luminamotion.domain.model.DeviceVideo

/** Immutable UI state for the Home (device-videos) screen. */
@Immutable
data class HomeUiState(
    /** True only for the very first load; later refreshes are silent. */
    val isLoading: Boolean = true,
    val videos: List<DeviceVideo> = emptyList(),
)
