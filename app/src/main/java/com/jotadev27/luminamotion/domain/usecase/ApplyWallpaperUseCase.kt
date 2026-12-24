package com.jotadev27.luminamotion.domain.usecase

import com.jotadev27.luminamotion.domain.model.StagedWallpaper
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import com.jotadev27.luminamotion.domain.model.WallpaperState
import com.jotadev27.luminamotion.domain.repository.SelectedWallpaperRepository
import com.jotadev27.luminamotion.domain.repository.SystemWallpaper
import com.jotadev27.luminamotion.domain.repository.WallpaperAssetRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Applies a wallpaper without making the user wait, and without touching the
 * current one until they really confirm it.
 *
 * 1. [stage] saves the choice for the system's preview only, so its "Set
 *    wallpaper" screen opens immediately.
 * 2. [confirm] makes it the wallpaper once the system says it was applied;
 *    [discard] forgets it if the user backed out.
 * 3. After confirming, the private copy and first-frame poster are written in
 *    [appScope] (outlives the screen) and the wallpaper switches to them. The
 *    running wallpaper sees it's the same video and keeps playing.
 */
class ApplyWallpaperUseCase(
    private val assets: WallpaperAssetRepository,
    private val repository: SelectedWallpaperRepository,
    private val system: SystemWallpaper,
    private val appScope: CoroutineScope,
) {
    private val mutex = Mutex()
    private var copying: Job? = null
    private var copyingTargets: List<WallpaperSelection> = emptyList()

    suspend fun stage(selection: WallpaperSelection) =
        repository.stage(StagedWallpaper(selection, idsBefore = system.ids()))

    /** Did the user apply the staged wallpaper? [confirmedBySystem] = its screen said so. */
    fun wasApplied(confirmedBySystem: Boolean): Boolean {
        return confirmedBySystem || repository.getState().isStagedApplied(system.ids())
    }

    /**
     * [state] counting a staged wallpaper that the system already applied,
     * even if [confirm] hasn't saved it yet. The new wallpaper starts before
     * the app hears about it, and must not show the old video meanwhile.
     */
    fun upToDate(state: WallpaperState): WallpaperState {
        if (state.staged == null) return state
        val now = system.ids()
        return if (state.isStagedApplied(now)) state.withStagedApplied(now) else state
    }

    suspend fun confirm() = mutex.withLock {
        val state = repository.getState()
        if (state.staged == null) return@withLock
        val applied = state.withStagedApplied(system.ids())
        repository.setApplied(applied.home, applied.lock, clearStaged = true)
        startCopy()
    }

    suspend fun discard() = mutex.withLock {
        if (repository.getState().staged != null) repository.discardStaged()
    }

    /**
     * Catches what the app itself may miss: some system screens never report
     * back, and the phone may have been turned off before the copy finished.
     */
    fun settle() {
        val state = repository.getState()
        when {
            state.staged != null && wasApplied(confirmedBySystem = false) -> appScope.launch { confirm() }
            state.applied.any { it.needsCopy } -> appScope.launch { mutex.withLock { startCopy() } }
        }
    }

    private fun startCopy() {
        val targets = repository.getState().applied.filter { it.needsCopy }
        if (targets.isEmpty() || copying?.isActive == true && copyingTargets == targets) return
        // Only one copy in flight; a cancelled one deletes its partial files.
        copying?.cancel()
        copyingTargets = targets
        copying = appScope.launch {
            try {
                // Let the new wallpaper start first; on a budget phone copying
                // at the same moment makes everything crawl.
                delay(COPY_DELAY_MS)
                for (target in targets) {
                    val prepared = assets.prepare(target)
                    mutex.withLock {
                        val state = repository.getState()
                        repository.setApplied(
                            home = if (state.home == target) prepared else state.home,
                            lock = if (state.lock == target) prepared else state.lock,
                            clearStaged = false,
                        )
                    }
                }
                mutex.withLock { assets.deleteUnused(keep = repository.getState().applied) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The gallery video keeps playing; retried by the next settle().
            }
        }
    }

    private val WallpaperState.applied get() = listOfNotNull(home, lock).distinct()

    private val WallpaperSelection.needsCopy get() = !videoUri.startsWith("file:")

    private companion object {
        const val COPY_DELAY_MS = 4_000L
    }
}
