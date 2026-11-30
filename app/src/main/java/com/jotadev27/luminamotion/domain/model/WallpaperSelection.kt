package com.jotadev27.luminamotion.domain.model

/**
 * Everything the live wallpaper needs to render the user's choice.
 *
 * [videoUri] points at the app's **own private copy** of the video (not the
 * gallery item), so the wallpaper survives reboots, the original being moved or
 * deleted, and media permission being revoked. It is only removed by
 * uninstalling the app or clearing its data from system settings.
 */
data class WallpaperSelection(
    val videoUri: String,
    /**
     * Still image of the video's first frame (Wallpaper Engine style). It is drawn
     * whenever the video is not playing (boot, screen off → on, battery saver,
     * playback errors), so the wallpaper never goes black.
     */
    val posterPath: String?,
    /** Where the poster frame was taken (0 = first frame); playback resumes from here. */
    val posterPositionMs: Long,
    /** true = fit the whole video (letterbox); false = fill the screen (crop). */
    val scaleToFit: Boolean,
    val audioEnabled: Boolean,
    /** Double-tapping the live wallpaper toggles play/pause. */
    val doubleTapToToggle: Boolean,
    /** Show the still poster instead of the video while battery saver is on. */
    val pauseOnPowerSave: Boolean,
)

/** What the user configured in the preview before applying. */
data class WallpaperRequest(
    val sourceUri: String,
    val scaleToFit: Boolean,
    val audioEnabled: Boolean,
    val doubleTapToToggle: Boolean,
)
