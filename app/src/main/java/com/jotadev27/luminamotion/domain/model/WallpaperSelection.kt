package com.jotadev27.luminamotion.domain.model

/**
 * Everything the live wallpaper needs to render the user's choice.
 *
 * [videoUri] points at the app's **own private copy** of the video (not the
 * gallery item), so the wallpaper survives reboots, the original being moved or
 * deleted, and media permission being revoked. It is only removed by
 * uninstalling the app or clearing its data from system settings. For the
 * few seconds while that copy is being written, it points at the gallery item.
 */
data class WallpaperSelection(
    val videoUri: String,
    /** The gallery video this wallpaper was made from (null for old selections). */
    val sourceUri: String?,
    /**
     * Still image of the video's first frame (Wallpaper Engine style). It is drawn
     * until the first video frame is ready (e.g. right after boot) and if the
     * video can't be played, so the wallpaper never goes black.
     */
    val posterPath: String?,
    /** Where the poster frame was taken (0 = first frame); playback resumes from here. */
    val posterPositionMs: Long,
    /** true = fit the whole video (letterbox); false = fill the screen (crop). */
    val scaleToFit: Boolean,
    val audioEnabled: Boolean,
    /** Double-tapping the live wallpaper toggles play/pause. */
    val doubleTapToToggle: Boolean,
) {
    /** Identifies the video regardless of where it's read from (gallery or copy). */
    val contentKey: String get() = sourceUri ?: videoUri
}

/** What the user configured in the preview before applying. */
data class WallpaperRequest(
    val sourceUri: String,
    val scaleToFit: Boolean,
    val audioEnabled: Boolean,
    val doubleTapToToggle: Boolean,
)
