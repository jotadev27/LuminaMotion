package com.jotadev27.luminamotion.presentation.preview

import androidx.compose.runtime.Immutable

/** Immutable UI state for the full-screen video preview. */
@Immutable
data class PreviewUiState(
    val videoUri: String = "",
    val videoId: Long = 0L,
    val title: String = "",
    val isPlaying: Boolean = true,
    val isAudioOn: Boolean = false,
    val scaleToFit: Boolean = false,
    val doubleTapToToggle: Boolean = true,
    /** True while the private copy + poster are written (usually well under a second). */
    val isApplying: Boolean = false,
)
