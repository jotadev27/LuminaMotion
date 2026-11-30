package com.jotadev27.luminamotion.domain.usecase

import com.jotadev27.luminamotion.domain.model.WallpaperRequest
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import com.jotadev27.luminamotion.domain.repository.SelectedWallpaperRepository
import com.jotadev27.luminamotion.domain.repository.WallpaperAssetRepository

/**
 * Prepares the private video copy + poster, saves it as the current wallpaper
 * (the running service picks it up live) and removes the previous files.
 */
class ApplyWallpaperUseCase(
    private val assets: WallpaperAssetRepository,
    private val selection: SelectedWallpaperRepository,
) {
    suspend operator fun invoke(
        request: WallpaperRequest,
        onProgress: (Float) -> Unit,
    ): WallpaperSelection {
        val prepared = assets.prepare(request, onProgress)
        selection.setSelection(prepared)
        assets.deleteUnused(keep = prepared)
        return prepared
    }
}
