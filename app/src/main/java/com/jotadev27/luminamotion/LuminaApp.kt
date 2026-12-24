package com.jotadev27.luminamotion

import android.app.ActivityManager
import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import com.jotadev27.luminamotion.core.media.VideoThumbnailFetcher
import com.jotadev27.luminamotion.core.media.VideoThumbnailKeyer
import com.jotadev27.luminamotion.di.AppContainer
import com.jotadev27.luminamotion.di.DefaultAppContainer
import kotlinx.coroutines.Dispatchers

/**
 * Application entry point. Owns the [AppContainer] (DI root) and provides a Coil
 * [ImageLoader] tuned for modest phones:
 *
 * - thumbnails come from the system's MediaStore cache (no frame decoding),
 * - thumbnails load one or two at a time, so a fast fling doesn't flood the CPU,
 * - a memory cache with room for well over a hundred thumbnails, so scrolling
 *   fast up and down never waits for them (smaller on low-RAM devices),
 * - no disk cache and no cross-fade animations — neither is needed here.
 *
 * Note: this class also runs inside the wallpaper service during direct boot
 * (before the first unlock), so it must not touch credential-protected storage
 * here. Everything in the container is lazy.
 */
class LuminaApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
    }

    override fun newImageLoader(): ImageLoader {
        val lowRam = getSystemService(ActivityManager::class.java).isLowRamDevice
        return ImageLoader.Builder(this)
            .components {
                add(VideoThumbnailKeyer())
                add(VideoThumbnailFetcher.Factory(this@LuminaApp))
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(if (lowRam) 0.10 else 0.20)
                    .build()
            }
            .diskCache(null)
            .crossfade(false)
            // Generating a missing thumbnail is real work for the phone; on
            // modest devices do one at a time so scrolling stays smooth.
            .fetcherDispatcher(
                Dispatchers.IO.limitedParallelism(
                    if (lowRam || Runtime.getRuntime().availableProcessors() <= 4) 1 else 2,
                ),
            )
            .respectCacheHeaders(false)
            .build()
    }
}
