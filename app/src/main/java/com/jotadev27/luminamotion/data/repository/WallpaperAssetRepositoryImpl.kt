package com.jotadev27.luminamotion.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.graphics.scale
import com.jotadev27.luminamotion.data.local.WallpaperStorage
import com.jotadev27.luminamotion.domain.model.WallpaperRequest
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import com.jotadev27.luminamotion.domain.repository.WallpaperAssetRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.asCoroutineDispatcher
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
 * Runs in the background after the wallpaper is already applied.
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

    override suspend fun prepare(request: WallpaperRequest): WallpaperSelection =
        withContext(background) {
            val source = Uri.parse(request.sourceUri)
            val dir = WallpaperStorage.directory(appContext)
            val stamp = System.currentTimeMillis()
            val video = File(dir, "video_$stamp.mp4")
            val poster = File(dir, "poster_$stamp.jpg")

            try {
                copy(source, video)
                ensureActive()
                val posterOk = writeFirstFramePoster(video, poster)
                WallpaperSelection(
                    videoUri = Uri.fromFile(video).toString(),
                    sourceUri = request.sourceUri,
                    posterPath = poster.absolutePath.takeIf { posterOk },
                    posterPositionMs = 0L,
                    scaleToFit = request.scaleToFit,
                    audioEnabled = request.audioEnabled,
                    doubleTapToToggle = request.doubleTapToToggle,
                )
            } catch (t: Throwable) {
                video.delete()
                poster.delete()
                throw t
            }
        }

    override suspend fun deleteUnused(keep: WallpaperSelection) = withContext(Dispatchers.IO) {
        val keepPaths = setOfNotNull(Uri.parse(keep.videoUri).path, keep.posterPath)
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
        val retriever = MediaMetadataRetriever()
        val frame: Bitmap = try {
            retriever.setDataSource(video.absolutePath)
            retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@runCatching false
        } finally {
            retriever.release()
        }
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
    }.getOrDefault(false)

    private companion object {
        const val MAX_POSTER_SIDE = 2560
    }
}
