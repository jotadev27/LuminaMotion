package com.jotadev27.luminamotion.core.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import com.jotadev27.luminamotion.domain.model.WallpaperIds
import com.jotadev27.luminamotion.domain.repository.SystemWallpaper

/** [SystemWallpaper] backed by Android's [WallpaperManager]. */
class SystemWallpaperImpl(private val context: Context) : SystemWallpaper {

    override fun ids(): WallpaperIds {
        val manager = WallpaperManager.getInstance(context)
        fun id(which: Int) = runCatching { manager.getWallpaperId(which) }.getOrDefault(0)
        return WallpaperIds(
            home = id(WallpaperManager.FLAG_SYSTEM),
            lock = if (manager.hasOwnLockVideo()) id(WallpaperManager.FLAG_LOCK) else null,
        )
    }

    /** Before Android 14 the lock screen can't have a live wallpaper of its own. */
    private fun WallpaperManager.hasOwnLockVideo(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            runCatching { getWallpaperInfo(WallpaperManager.FLAG_LOCK) }
                .getOrNull()?.packageName == context.packageName
}
