package com.jotadev27.luminamotion.core.media

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.scale
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.imageLoader
import coil.key.Keyer
import coil.memory.MemoryCache
import coil.request.ImageRequest
import coil.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Coil model for a gallery video's thumbnail.
 *
 * Instead of decoding a frame from every video while scrolling (slow, and what
 * made the grid stutter), this asks MediaStore for the thumbnail the system
 * already keeps cached. Results are memory-cached by URI, so scrolling back up
 * or returning from the preview doesn't reload anything.
 */
data class VideoThumbnail(val uri: String, val id: Long) {
    val cacheKey: String get() = "thumb:$uri"
}

/**
 * The thumbnail's bitmap, or null while it loads. One that is already in memory
 * is there from the first frame, so nothing blinks when scrolling back.
 */
@Composable
fun rememberThumbnail(thumbnail: VideoThumbnail): State<Bitmap?> {
    val context = LocalContext.current
    val loader = context.imageLoader
    val cached = remember(thumbnail) {
        loader.memoryCache?.get(MemoryCache.Key(thumbnail.cacheKey))?.bitmap
    }
    return produceState(cached, thumbnail) {
        if (value == null) {
            val request = ImageRequest.Builder(context).data(thumbnail).build()
            value = (loader.execute(request).drawable as? BitmapDrawable)?.bitmap
        }
    }
}

/**
 * Loads [thumbnails] into memory one by one, skipping those already there and
 * stopping when the cache is full. [waitUntilIdle] is called before each, so
 * this never competes with what the user is doing.
 */
suspend fun preloadThumbnails(
    context: Context,
    thumbnails: List<VideoThumbnail>,
    waitUntilIdle: suspend () -> Unit,
) {
    val loader = context.imageLoader
    val cache = loader.memoryCache ?: return
    for (thumbnail in thumbnails) {
        if (cache[MemoryCache.Key(thumbnail.cacheKey)] != null) continue
        // Going on would only push out the ones loaded first.
        if (cache.size > cache.maxSize * 0.95f) return
        waitUntilIdle()
        loader.execute(ImageRequest.Builder(context).data(thumbnail).build())
    }
}

class VideoThumbnailFetcher(
    private val data: VideoThumbnail,
    private val context: Context,
) : Fetcher {

    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val side = when {
            isLowRam(context) -> THUMB_PX_LOW_RAM
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> THUMB_PX
            else -> THUMB_PX_LEGACY
        }
        val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.contentResolver.loadThumbnail(Uri.parse(data.uri), Size(side, side), null)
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
            drawable = bitmap.forDrawing(side).toDrawable(context.resources),
            isSampled = true,
            dataSource = DataSource.DISK,
        )
    }

    /**
     * No bigger than needed, and already in graphics memory: otherwise every
     * new thumbnail is uploaded in the middle of a scroll, dropping frames.
     */
    private fun Bitmap.forDrawing(side: Int): Bitmap {
        val s = side.toFloat() / max(width, height)
        val small = if (s < 0.9f) scale((width * s).roundToInt(), (height * s).roundToInt()) else this
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return small
        return runCatching { small.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: small
    }

    class Factory(private val context: Context) : Fetcher.Factory<VideoThumbnail> {
        override fun create(data: VideoThumbnail, options: Options, imageLoader: ImageLoader): Fetcher =
            VideoThumbnailFetcher(data, context.applicationContext)
    }

    private companion object {
        const val THUMB_PX = 384
        /** The one size older versions of Android keep. */
        const val THUMB_PX_LEGACY = 512
        /** Tiles are small; this halves thumbnail memory on low-RAM phones. */
        const val THUMB_PX_LOW_RAM = 256
    }
}

class VideoThumbnailKeyer : Keyer<VideoThumbnail> {
    override fun key(data: VideoThumbnail, options: Options): String = data.cacheKey
}

private var lowRamCache: Boolean? = null

private fun isLowRam(context: Context): Boolean =
    lowRamCache ?: context.getSystemService(ActivityManager::class.java)
        .isLowRamDevice.also { lowRamCache = it }
