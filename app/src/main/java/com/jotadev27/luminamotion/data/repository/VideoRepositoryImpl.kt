package com.jotadev27.luminamotion.data.repository

import com.jotadev27.luminamotion.data.local.DeviceVideoDataSource
import com.jotadev27.luminamotion.domain.model.DeviceVideo
import com.jotadev27.luminamotion.domain.repository.VideoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [VideoRepository] backed by MediaStore. The list is kept in memory and only
 * queried again when the system reports that the device's videos changed, so
 * going back to Home costs nothing.
 */
class VideoRepositoryImpl(
    private val dataSource: DeviceVideoDataSource,
) : VideoRepository {

    @Volatile
    private var cache: List<DeviceVideo>? = null

    @Volatile
    private var stale = true
    private var watching = false

    override suspend fun getDeviceVideos(): List<DeviceVideo> {
        cache?.takeIf { !stale }?.let { return it }
        return withContext(Dispatchers.IO) {
            if (!watching) {
                watching = true
                dataSource.watchChanges { stale = true }
            }
            stale = false
            dataSource.queryVideos().also { cache = it }
        }
    }

    override fun cachedVideos(): List<DeviceVideo>? = cache
}
