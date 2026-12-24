package com.jotadev27.luminamotion.domain.repository

import com.jotadev27.luminamotion.domain.model.StagedWallpaper
import com.jotadev27.luminamotion.domain.model.WallpaperIds
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import com.jotadev27.luminamotion.domain.model.WallpaperState
import kotlinx.coroutines.flow.Flow

/**
 * Persists the applied wallpaper and the one being tried out. It's the single
 * source of truth shared between the app and the wallpaper service, which
 * observes it to reload when the user picks a different video.
 */
interface SelectedWallpaperRepository {
    fun getState(): WallpaperState

    /** Emits the current state and again whenever it changes. */
    fun observeState(): Flow<WallpaperState>

    /** Shown only by the system's preview until it is applied or discarded. */
    suspend fun stage(staged: StagedWallpaper)

    /** Saves what each screen shows; [clearStaged] ends the try-out. */
    suspend fun setApplied(home: WallpaperSelection?, lock: WallpaperSelection?, clearStaged: Boolean)

    suspend fun discardStaged()
}

/**
 * Turns a gallery video into wallpaper-ready assets owned by the app: a private
 * copy of the video plus a first-frame poster image.
 */
interface WallpaperAssetRepository {
    /** Returns [selection] pointing at the new files. Throws if the video can't be read. */
    suspend fun prepare(selection: WallpaperSelection): WallpaperSelection

    /** Deletes every prepared file that [keep] doesn't reference. */
    suspend fun deleteUnused(keep: List<WallpaperSelection>)
}

/** The bit of Android's wallpaper manager the domain needs. */
interface SystemWallpaper {
    fun ids(): WallpaperIds
}
