package com.jotadev27.luminamotion.core.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.core.graphics.drawable.toDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.compose.rememberAsyncImagePainter
import coil.imageLoader
import coil.memory.MemoryCache
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options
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
) : Fetcher {

    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.contentResolver.loadThumbnail(Uri.parse(data.uri), Size(THUMB_PX, THUMB_PX), null)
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
            VideoThumbnailFetcher(data, context.applicationContext)
    }

    private companion object {
        const val THUMB_PX = 384
    }
}

class VideoThumbnailKeyer : Keyer<VideoThumbnail> {
    override fun key(data: VideoThumbnail, options: Options): String = "thumb:${data.uri}"
}

/**
 * Painter for a thumbnail that's drawn on the very first frame when it's already
 * in Coil's memory cache (it always is after Home showed it), instead of
 * AsyncImage's one-frame-empty async load that read as a black blink.
 */
@Composable
fun rememberThumbnailPainter(thumbnail: VideoThumbnail): Painter {
    val context = LocalContext.current
    val cached = remember(thumbnail) {
        context.imageLoader.memoryCache
            ?.get(MemoryCache.Key("thumb:${thumbnail.uri}"))
            ?.bitmap
    }
    return if (cached != null) {
        remember(cached) { BitmapPainter(cached.asImageBitmap()) }
    } else {
        rememberAsyncImagePainter(thumbnail)
    }
}
