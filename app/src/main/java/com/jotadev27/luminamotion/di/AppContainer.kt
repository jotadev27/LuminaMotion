package com.jotadev27.luminamotion.di

import android.content.Context
import com.jotadev27.luminamotion.core.wallpaper.SystemWallpaperImpl
import com.jotadev27.luminamotion.data.local.DeviceVideoDataSource
import com.jotadev27.luminamotion.data.repository.SelectedWallpaperRepositoryImpl
import com.jotadev27.luminamotion.data.repository.VideoRepositoryImpl
import com.jotadev27.luminamotion.data.repository.WallpaperAssetRepositoryImpl
import com.jotadev27.luminamotion.domain.repository.SelectedWallpaperRepository
import com.jotadev27.luminamotion.domain.repository.VideoRepository
import com.jotadev27.luminamotion.domain.repository.WallpaperAssetRepository
import com.jotadev27.luminamotion.domain.usecase.ApplyWallpaperUseCase
import com.jotadev27.luminamotion.domain.usecase.GetDeviceVideosUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency container — the single composition root of the app.
 *
 * Framework-light so the wiring is obvious and testable. Can be swapped for
 * Hilt/Koin later without touching the ViewModels.
 */
interface AppContainer {
    val getDeviceVideos: GetDeviceVideosUseCase
    val applyWallpaper: ApplyWallpaperUseCase

    /** Read by the wallpaper service and the home screen. */
    val selectedWallpaperRepository: SelectedWallpaperRepository

    /** Work that must finish even after the screen that started it is gone. */
    val appScope: CoroutineScope
}

class DefaultAppContainer(
    private val context: Context,
) : AppContainer {

    private val videoDataSource: DeviceVideoDataSource by lazy { DeviceVideoDataSource(context) }
    private val videoRepository: VideoRepository by lazy { VideoRepositoryImpl(videoDataSource) }
    private val assetRepository: WallpaperAssetRepository by lazy {
        WallpaperAssetRepositoryImpl(context)
    }

    override val selectedWallpaperRepository: SelectedWallpaperRepository by lazy {
        SelectedWallpaperRepositoryImpl(context)
    }

    override val getDeviceVideos by lazy { GetDeviceVideosUseCase(videoRepository) }

    override val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val applyWallpaper by lazy {
        ApplyWallpaperUseCase(
            assets = assetRepository,
            repository = selectedWallpaperRepository,
            system = SystemWallpaperImpl(context),
            appScope = appScope,
        )
    }
}
