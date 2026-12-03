package com.jotadev27.luminamotion.core.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.core.graphics.drawable.toDrawable
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options
import coil.size.pxOrElse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Coil model for a gallery video's thumbnail.
 *
 * Instead of decoding a frame from every video while scrolling (slow, and what
 * made the grid stutter), this asks MediaStore for the thumbnail the system
 * already keeps cached. Results are memory-cached by URI, so scrolling back up
 * or returning from the preview doesn't reload anything.
 */
data class VideoThumbnail(val uri: String, val id: Long)

class VideoThumbnailFetcher(
    private val data: VideoThumbnail,
    private val context: Context,
    private val options: Options,
) : Fetcher {

    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Ask for the tile's real size (never more than the cap): smaller
            // bitmaps decode faster and use less memory while scrolling.
            val cap = if (lowRam) THUMB_PX_LOW_RAM else THUMB_PX
            val wanted = maxOf(
                options.size.width.pxOrElse { cap },
                options.size.height.pxOrElse { cap },
            )
            val px = wanted.coerceIn(96, cap)
            context.contentResolver.loadThumbnail(Uri.parse(data.uri), Size(px, px), null)
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Video.Thumbnails.getThumbnail(
                context.contentResolver,
                data.id,
                MediaStore.Video.Thumbnails.MINI_KIND,
                null,
            ) ?: error("No thumbnail for ${data.uri}")
        }
        DrawableResult(
            drawable = bitmap.toDrawable(context.resources),
            isSampled = true,
            dataSource = DataSource.DISK,
        )
    }

    class Factory(private val context: Context) : Fetcher.Factory<VideoThumbnail> {
        override fun create(data: VideoThumbnail, options: Options, imageLoader: ImageLoader): Fetcher =
            VideoThumbnailFetcher(data, context.applicationContext, options)
    }

    private val lowRam: Boolean = isLowRam(context)

    private companion object {
        const val THUMB_PX = 384
        /** Tiles are small; this halves thumbnail memory on low-RAM phones. */
        const val THUMB_PX_LOW_RAM = 256
    }
}

class VideoThumbnailKeyer : Keyer<VideoThumbnail> {
    override fun key(data: VideoThumbnail, options: Options): String = "thumb:${data.uri}"
}

private var lowRamCache: Boolean? = null

private fun isLowRam(context: Context): Boolean =
    lowRamCache ?: context.getSystemService(android.app.ActivityManager::class.java)
        .isLowRamDevice.also { lowRamCache = it }
