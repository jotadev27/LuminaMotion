package com.jotadev27.luminamotion.presentation.preview

import androidx.compose.runtime.Immutable

/** Immutable UI state for the full-screen video preview. */
@Immutable
data class PreviewUiState(
    val videoUri: String = "",
    val videoId: Long = 0L,
    val title: String = "",
    val isAudioOn: Boolean = false,
    /** On by default: stretching the whole video is the lightest framing. */
    val scaleToFit: Boolean = true,
    val doubleTapToToggle: Boolean = false,
    /** True while the choice is saved (a few milliseconds). */
    val isApplying: Boolean = false,
    /** The wallpaper was applied: the screen is closing, don't restart playback. */
    val isDone: Boolean = false,
)
