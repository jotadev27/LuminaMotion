package com.jotadev27.luminamotion.data.local

import android.content.Context
import java.io.File

/**
 * Where the wallpaper's files and settings live.
 *
 * Everything is kept in **device-protected storage**: it's readable right after
 * boot, *before* the user unlocks the phone. The wallpaper service is
 * `directBootAware`, so it can draw the wallpaper on the very first frame after
 * a reboot instead of failing (which made some launchers fall back to the
 * default wallpaper). Files here are private to the app and are only removed by
 * uninstalling it or by "Clear storage" in the system app settings.
 */
object WallpaperStorage {

    fun context(context: Context): Context =
        context.applicationContext.createDeviceProtectedStorageContext()

    fun directory(context: Context): File =
        File(context(context).filesDir, "wallpaper").apply { mkdirs() }
}
