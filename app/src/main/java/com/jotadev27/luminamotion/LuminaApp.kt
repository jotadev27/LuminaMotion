package com.jotadev27.luminamotion

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.jotadev27.luminamotion.core.media.VideoThumbnailFetcher
import com.jotadev27.luminamotion.core.media.VideoThumbnailKeyer
import com.jotadev27.luminamotion.di.AppContainer
import com.jotadev27.luminamotion.di.DefaultAppContainer

/**
 * Application entry point. Owns the [AppContainer] (DI root) and provides a Coil
 * [ImageLoader] that reads video thumbnails from the system's MediaStore cache.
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

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components {
                add(VideoThumbnailKeyer())
                add(VideoThumbnailFetcher.Factory(this@LuminaApp))
            }
            .crossfade(120)
            .respectCacheHeaders(false)
            .build()
}
