package com.jotadev27.luminamotion.domain.usecase

import com.jotadev27.luminamotion.domain.model.WallpaperRequest
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import com.jotadev27.luminamotion.domain.repository.SelectedWallpaperRepository
import com.jotadev27.luminamotion.domain.repository.WallpaperAssetRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Applies a wallpaper without making the user wait.
 *
 * 1. Right away, saves a selection that plays the gallery video directly, so
 *    the system "Set wallpaper" screen can open immediately.
 * 2. In [appScope] (outlives the screen), writes the private copy and the
 *    first-frame poster, then switches the selection to them. The running
 *    wallpaper sees it's the same video and keeps playing without a restart.
 */
class ApplyWallpaperUseCase(
    private val assets: WallpaperAssetRepository,
    private val selection: SelectedWallpaperRepository,
    private val appScope: CoroutineScope,
) {
    private var finishing: Job? = null

    suspend operator fun invoke(request: WallpaperRequest): WallpaperSelection {
        // Only one copy in flight; a cancelled one deletes its partial files.
        finishing?.cancel()

        val immediate = WallpaperSelection(
            videoUri = request.sourceUri,
            sourceUri = request.sourceUri,
            posterPath = null,
            posterPositionMs = 0L,
            scaleToFit = request.scaleToFit,
            audioEnabled = request.audioEnabled,
            doubleTapToToggle = request.doubleTapToToggle,
        )
        selection.setSelection(immediate)

        finishing = appScope.launch {
            try {
                // Let the system screen and the new wallpaper start first; on a
                // budget phone copying at the same moment makes everything crawl.
                delay(COPY_DELAY_MS)
                val prepared = assets.prepare(request)
                // The user may have changed options meanwhile: keep theirs.
                val current = selection.getSelection()
                if (current?.contentKey == prepared.contentKey) {
                    selection.setSelection(
                        prepared.copy(
                            scaleToFit = current.scaleToFit,
                            audioEnabled = current.audioEnabled,
                            doubleTapToToggle = current.doubleTapToToggle,
                        ),
                    )
                }
                selection.getSelection()?.let { assets.deleteUnused(keep = it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The gallery video keeps playing; the copy is retried on the next apply.
            }
        }
        return immediate
    }

    private companion object {
        const val COPY_DELAY_MS = 4_000L
    }
}
