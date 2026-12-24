package com.jotadev27.luminamotion

import com.jotadev27.luminamotion.domain.model.StagedWallpaper
import com.jotadev27.luminamotion.domain.model.WallpaperIds
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import com.jotadev27.luminamotion.domain.model.WallpaperState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which screen shows which video after the system's "Set wallpaper" screen. */
class WallpaperStateTest {

    private fun video(name: String) = WallpaperSelection(
        videoUri = "content://$name",
        sourceUri = null,
        posterPath = null,
        scaleToFit = true,
        audioEnabled = false,
        doubleTapToToggle = false,
        contentBounds = null,
    )

    private fun state(
        home: String?,
        lock: String? = null,
        idsBefore: WallpaperIds,
    ) = WallpaperState(
        home = home?.let(::video),
        lock = lock?.let(::video),
        staged = StagedWallpaper(video("new"), idsBefore),
    )

    private fun assertApplied(state: WallpaperState, now: WallpaperIds, home: String?, lock: String?) {
        assertTrue(state.isStagedApplied(now))
        assertEquals(
            WallpaperState(home?.let(::video), lock?.let(::video), staged = null),
            state.withStagedApplied(now),
        )
    }

    @Test
    fun backingOutAppliesNothing() {
        val ids = WallpaperIds(home = 5, lock = null)
        assertFalse(state("old", idsBefore = ids).isStagedApplied(ids))
        val own = WallpaperIds(home = 5, lock = 6)
        assertFalse(state("old", "oldLock", own).isStagedApplied(own))
    }

    @Test
    fun bothScreens() = assertApplied(
        state("old", "oldLock", WallpaperIds(home = 5, lock = 6)),
        now = WallpaperIds(home = 7, lock = null),
        home = "new", lock = null,
    )

    @Test
    fun firstWallpaperEver() = assertApplied(
        state(null, idsBefore = WallpaperIds(home = 1, lock = null)),
        now = WallpaperIds(home = 2, lock = null),
        home = "new", lock = null,
    )

    @Test
    fun lockOnlyKeepsHome() = assertApplied(
        state("old", idsBefore = WallpaperIds(home = 5, lock = null)),
        now = WallpaperIds(home = 5, lock = 8),
        home = "old", lock = "new",
    )

    @Test
    fun homeOnlyKeepsTheLockScreensVideo() = assertApplied(
        // Both had the same one; Android moves its id to the lock screen.
        state("old", idsBefore = WallpaperIds(home = 5, lock = null)),
        now = WallpaperIds(home = 9, lock = 5),
        home = "new", lock = "old",
    )

    @Test
    fun homeOnlyKeepsADifferentLockVideo() = assertApplied(
        state("old", "oldLock", WallpaperIds(home = 5, lock = 6)),
        now = WallpaperIds(home = 9, lock = 6),
        home = "new", lock = "oldLock",
    )
}
