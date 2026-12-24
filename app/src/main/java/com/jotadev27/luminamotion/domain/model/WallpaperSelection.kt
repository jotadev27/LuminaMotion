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
    /** true = stretch the whole picture to the screen; false = crop to fill. */
    val scaleToFit: Boolean,
    val audioEnabled: Boolean,
    /** Double-tapping the live wallpaper toggles play/pause. */
    val doubleTapToToggle: Boolean,
    /** Where the picture is when the file has black bars baked in; else null. */
    val contentBounds: ContentBounds?,
) {
    /** Identifies the video regardless of where it's read from (gallery or copy). */
    val contentKey: String get() = sourceUri ?: videoUri
}

/**
 * System ids of the current wallpapers. Android assigns a new id every time a
 * wallpaper is set, so comparing them tells whether the user really applied one,
 * and on which screen, or just backed out of the system's screen.
 */
data class WallpaperIds(
    val home: Int,
    /** Only when the lock screen has its own Lumina wallpaper (Android 14+). */
    val lock: Int?,
)

/** A choice shown in the system's preview but not applied (yet). */
data class StagedWallpaper(
    val selection: WallpaperSelection,
    /** The system's ids before its "Set wallpaper" screen was opened. */
    val idsBefore: WallpaperIds,
)

/** What is on the user's screens, and what they are trying out. */
data class WallpaperState(
    /** The home screen's, and the lock screen's too unless [lock] is set. */
    val home: WallpaperSelection?,
    /** Only when the user gave the lock screen a different video. */
    val lock: WallpaperSelection?,
    val staged: StagedWallpaper?,
) {
    /** Whether the staged wallpaper was applied, judging by the system's ids [now]. */
    fun isStagedApplied(now: WallpaperIds): Boolean =
        staged != null && (now.home != staged.idsBefore.home || staged.isNewOnLock(now))

    /**
     * This state once the staged wallpaper is applied: on the home screen, the
     * lock screen or both, whatever the user chose on the system's screen.
     */
    fun withStagedApplied(now: WallpaperIds): WallpaperState {
        if (staged == null) return this
        val new = staged.selection
        val homeChanged = now.home != staged.idsBefore.home
        val newOnLock = staged.isNewOnLock(now)
        return when {
            newOnLock && !homeChanged -> WallpaperState(home = home, lock = new, staged = null)
            // Home only: the lock screen keeps the video it was showing.
            homeChanged && now.lock != null && !newOnLock ->
                WallpaperState(home = new, lock = lock ?: home, staged = null)
            else -> WallpaperState(home = new, lock = null, staged = null)
        }
    }

    /** When only home changes, the lock screen inherits the id home had. */
    private fun StagedWallpaper.isNewOnLock(now: WallpaperIds): Boolean =
        now.lock != null && now.lock != idsBefore.lock && now.lock != idsBefore.home
}
