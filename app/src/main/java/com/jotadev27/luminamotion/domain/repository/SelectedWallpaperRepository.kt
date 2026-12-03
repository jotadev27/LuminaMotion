package com.jotadev27.luminamotion.domain.repository

import com.jotadev27.luminamotion.domain.model.WallpaperRequest
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import kotlinx.coroutines.flow.Flow

/**
 * Persists the user's current live-wallpaper choice. It's the single source of
 * truth shared between the app and the wallpaper service, which observes it to
 * reload when the user picks a different video.
 */
interface SelectedWallpaperRepository {
    fun getSelection(): WallpaperSelection?

    /** Emits the current selection and again whenever it changes. */
    fun observeSelection(): Flow<WallpaperSelection?>

    suspend fun setSelection(selection: WallpaperSelection)
}

/**
 * Turns a gallery video into wallpaper-ready assets owned by the app: a private
 * copy of the video plus a first-frame poster image.
 */
interface WallpaperAssetRepository {
    /** Throws if the video can't be read. */
    suspend fun prepare(request: WallpaperRequest): WallpaperSelection

    /** Deletes every prepared file that [keep] doesn't reference. */
    suspend fun deleteUnused(keep: WallpaperSelection)
}
