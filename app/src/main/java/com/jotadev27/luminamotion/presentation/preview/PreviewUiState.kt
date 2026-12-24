package com.jotadev27.luminamotion.presentation.preview

import androidx.compose.runtime.Immutable
import com.jotadev27.luminamotion.domain.model.ContentBounds

/** Immutable UI state for the full-screen video preview. */
@Immutable
data class PreviewUiState(
    val videoUri: String = "",
    val videoId: Long = 0L,
    val title: String = "",
    val isAudioOn: Boolean = false,
    /** On by default: stretching the whole video is the lightest framing. */
    val scaleToFit: Boolean = true,
    /** Black bars inside the file: null = none (or not known yet). */
    val contentBounds: ContentBounds? = null,
    /** The video was already checked for black bars. */
    val isContentChecked: Boolean = false,
    val doubleTapToToggle: Boolean = false,
    /** The wallpaper was applied: the screen is closing, don't restart playback. */
    val isDone: Boolean = false,
)
