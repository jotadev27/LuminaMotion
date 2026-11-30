package com.jotadev27.luminamotion.data.repository

import com.jotadev27.luminamotion.data.local.DeviceVideoDataSource
import com.jotadev27.luminamotion.domain.model.DeviceVideo
import com.jotadev27.luminamotion.domain.repository.VideoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [VideoRepository] backed by MediaStore, keeping the last result in memory. */
class VideoRepositoryImpl(
    private val dataSource: DeviceVideoDataSource,
) : VideoRepository {

    @Volatile
    private var cache: List<DeviceVideo>? = null

    override suspend fun getDeviceVideos(): List<DeviceVideo> =
        withContext(Dispatchers.IO) { dataSource.queryVideos() }.also { cache = it }

    override fun cachedVideos(): List<DeviceVideo>? = cache
}
