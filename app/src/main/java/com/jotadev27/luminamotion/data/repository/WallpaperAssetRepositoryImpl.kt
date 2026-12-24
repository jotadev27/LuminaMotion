package com.jotadev27.luminamotion.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.core.graphics.scale
import com.jotadev27.luminamotion.core.media.BlackBars
import com.jotadev27.luminamotion.data.local.WallpaperStorage
import com.jotadev27.luminamotion.domain.model.ContentBounds
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import com.jotadev27.luminamotion.domain.repository.WallpaperAssetRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Builds the wallpaper's private assets in [WallpaperStorage]:
 *
 * 1. **Video** — a straight copy owned by the app (fast: no re-encoding), so the
 *    wallpaper survives reboots and the original being deleted.
 * 2. **Poster** — a JPEG of the video's first frame, shown until the video's
 *    first frame is decoded (Wallpaper Engine style).
 *
 * It also double-checks the black bars found by the preview against frames from
 * the whole video. Runs in the background after the wallpaper is already applied.
 */
class WallpaperAssetRepositoryImpl(
    context: Context,
) : WallpaperAssetRepository {

    private val appContext = context.applicationContext

    /**
     * Copying and extracting the poster happen right after a wallpaper is
     * applied, while the phone is busy starting it. A single low-priority
     * thread keeps that work from competing with the UI and the wallpaper.
     */
    private val background = Executors.newSingleThreadExecutor { task ->
        Thread(task, "LuminaWallpaperCopy").apply { priority = Thread.MIN_PRIORITY }
    }.asCoroutineDispatcher()

    override suspend fun prepare(selection: WallpaperSelection): WallpaperSelection =
        withContext(background) {
            val dir = WallpaperStorage.directory(appContext)
            val stamp = System.currentTimeMillis()
            val video = File(dir, "video_$stamp.mp4")
            val poster = File(dir, "poster_$stamp.jpg")

            try {
                copy(Uri.parse(selection.videoUri), video)
                ensureActive()
                val posterOk = writeFirstFramePoster(video, poster)
                ensureActive()
                selection.copy(
                    videoUri = Uri.fromFile(video).toString(),
                    posterPath = poster.absolutePath.takeIf { posterOk },
                    contentBounds = verifyBounds(video, selection.contentBounds),
                )
            } catch (t: Throwable) {
                video.delete()
                poster.delete()
                throw t
            }
        }

    override suspend fun deleteUnused(keep: List<WallpaperSelection>) = withContext(Dispatchers.IO) {
        val keepPaths = keep.flatMap { listOfNotNull(Uri.parse(it.videoUri).path, it.posterPath) }.toSet()
        WallpaperStorage.directory(appContext).listFiles()
            ?.filter { it.absolutePath !in keepPaths }
            ?.forEach { it.delete() }
        Unit
    }

    private suspend fun copy(source: Uri, output: File) = withContext(background) {
        val input = appContext.contentResolver.openInputStream(source)
            ?: error("Could not open the video")
        input.use { inp ->
            FileOutputStream(output).use { out ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    ensureActive()
                    val read = inp.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
                out.fd.sync()
            }
        }
    }

    /** The first frame is a keyframe, so CLOSEST_SYNC at 0 is exact and fast. */
    private fun writeFirstFramePoster(video: File, output: File): Boolean = runCatching {
        withRetriever(video) { retriever ->
            val frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withRetriever false
            val longSide = max(frame.width, frame.height)
            val scaled = if (longSide > MAX_POSTER_SIDE) {
                val s = MAX_POSTER_SIDE.toFloat() / longSide
                frame.scale((frame.width * s).roundToInt(), (frame.height * s).roundToInt())
            } else {
                frame
            }
            FileOutputStream(output).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 92, out)
                out.fd.sync()
            }
            if (scaled !== frame) scaled.recycle()
            frame.recycle()
            true
        }
    }.getOrDefault(false)

    /**
     * The preview decides from the first frames it shows. Here there's time to
     * look at the whole video: bars must stay black in every sampled frame, and
     * a video that started in black gets a second chance.
     */
    private fun verifyBounds(video: File, fromPreview: ContentBounds?): ContentBounds? = runCatching {
        withRetriever(video) { retriever ->
            val durationMs = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frames = SAMPLE_POINTS.mapNotNull { retriever.smallFrame((durationMs * 1000 * it).toLong()) }
            val candidate = fromPreview
                ?: frames.firstNotNullOfOrNull { (it.detect() as? BlackBars.Result.Found)?.bounds }
                ?: return@withRetriever null
            candidate.takeIf { bounds ->
                frames.all { BlackBars.isDarkOutside(bounds, it.pixels, it.width, it.height) }
            }
        }
    }.getOrDefault(fromPreview)

    private class SmallFrame(val pixels: IntArray, val width: Int, val height: Int) {
        fun detect() = BlackBars.detect(pixels, width, height)
    }

    private fun MediaMetadataRetriever.smallFrame(timeUs: Long): SmallFrame? {
        val option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            getScaledFrameAtTime(timeUs, option, SAMPLE_SIDE, SAMPLE_SIDE)
        } else {
            getFrameAtTime(timeUs, option)
        } ?: return null
        val s = SAMPLE_SIDE.toFloat() / max(frame.width, frame.height)
        val small = if (s < 0.95f) {
            frame.scale(max(1, (frame.width * s).roundToInt()), max(1, (frame.height * s).roundToInt()))
        } else {
            frame
        }
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        return SmallFrame(pixels, small.width, small.height).also {
            if (small !== frame) small.recycle()
            frame.recycle()
        }
    }

    private inline fun <T> withRetriever(video: File, block: (MediaMetadataRetriever) -> T): T {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(video.absolutePath)
            return block(retriever)
        } finally {
            retriever.release()
        }
    }

    private companion object {
        const val MAX_POSTER_SIDE = 2560
        const val SAMPLE_SIDE = 256
        val SAMPLE_POINTS = floatArrayOf(0.05f, 0.25f, 0.45f, 0.65f, 0.85f).toList()
    }
}
