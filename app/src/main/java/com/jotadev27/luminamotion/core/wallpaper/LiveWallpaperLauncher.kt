package com.jotadev27.luminamotion.core.wallpaper

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher

/**
 * Opens the system "set live wallpaper" screen with [VideoWallpaperService]
 * pre-selected, falling back to the generic live-wallpaper picker on devices
 * that don't honor the direct intent.
 *
 * It is started *for a result* (not as a separate task) so the app knows when
 * the user comes back and whether the wallpaper was applied.
 *
 * The video to render is read by the service from the repository, so callers
 * must persist the selection *before* opening it.
 */
object LiveWallpaperLauncher {

    fun open(context: Context, launcher: ActivityResultLauncher<Intent>) {
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(context, VideoWallpaperService::class.java),
        )
        val candidates = listOf(
            direct,
            Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER),
            Intent(Settings.ACTION_DISPLAY_SETTINGS),
        )
        for (intent in candidates) {
            try {
                launcher.launch(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // Try the next one.
            }
        }
    }

    /** True when Lumina is the current live wallpaper. */
    fun isActive(context: Context): Boolean = runCatching {
        WallpaperManager.getInstance(context).wallpaperInfo?.component ==
            ComponentName(context, VideoWallpaperService::class.java)
    }.getOrDefault(false)
}
