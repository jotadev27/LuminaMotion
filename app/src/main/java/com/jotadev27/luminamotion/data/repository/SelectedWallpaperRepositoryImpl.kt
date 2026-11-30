package com.jotadev27.luminamotion.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.core.os.UserManagerCompat
import com.jotadev27.luminamotion.data.local.WallpaperStorage
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import com.jotadev27.luminamotion.domain.repository.SelectedWallpaperRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

/**
 * [SelectedWallpaperRepository] backed by [SharedPreferences] in
 * device-protected storage (see [WallpaperStorage]), so the wallpaper service
 * can read it during direct boot. Settings saved by older versions in normal
 * storage are moved over the first time the phone is unlocked.
 */
class SelectedWallpaperRepositoryImpl(
    context: Context,
) : SelectedWallpaperRepository {

    private val prefs: SharedPreferences by lazy {
        val storage = WallpaperStorage.context(context)
        if (UserManagerCompat.isUserUnlocked(context)) {
            // No-op when there's nothing to migrate.
            storage.moveSharedPreferencesFrom(context.applicationContext, PREFS_NAME)
        }
        storage.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun getSelection(): WallpaperSelection? {
        val uri = prefs.getString(KEY_VIDEO_URI, null) ?: return null
        return WallpaperSelection(
            videoUri = uri,
            posterPath = prefs.getString(KEY_POSTER_PATH, null),
            posterPositionMs = prefs.getLong(KEY_POSTER_POSITION, 0L),
            scaleToFit = prefs.getBoolean(KEY_SCALE_TO_FIT, false),
            audioEnabled = prefs.getBoolean(KEY_AUDIO_ENABLED, false),
            doubleTapToToggle = prefs.getBoolean(KEY_DOUBLE_TAP, true),
            pauseOnPowerSave = prefs.getBoolean(KEY_PAUSE_ON_POWER_SAVE, true),
        )
    }

    override fun observeSelection(): Flow<WallpaperSelection?> = callbackFlow {
        trySend(getSelection())
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            trySend(getSelection())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    override suspend fun setSelection(selection: WallpaperSelection) {
        withContext(Dispatchers.IO) {
            // commit = true: the file must be on disk before the chooser opens,
            // otherwise a reboot right after applying could lose the selection.
            prefs.edit(commit = true) {
                putString(KEY_VIDEO_URI, selection.videoUri)
                putString(KEY_POSTER_PATH, selection.posterPath)
                putLong(KEY_POSTER_POSITION, selection.posterPositionMs)
                putBoolean(KEY_SCALE_TO_FIT, selection.scaleToFit)
                putBoolean(KEY_AUDIO_ENABLED, selection.audioEnabled)
                putBoolean(KEY_DOUBLE_TAP, selection.doubleTapToToggle)
                putBoolean(KEY_PAUSE_ON_POWER_SAVE, selection.pauseOnPowerSave)
            }
        }
    }

    private companion object {
        const val PREFS_NAME = "lumina_wallpaper"
        const val KEY_VIDEO_URI = "selected_video_uri"
        const val KEY_POSTER_PATH = "selected_poster_path"
        const val KEY_POSTER_POSITION = "selected_poster_position"
        const val KEY_SCALE_TO_FIT = "selected_scale_to_fit"
        const val KEY_AUDIO_ENABLED = "selected_audio_enabled"
        const val KEY_DOUBLE_TAP = "selected_double_tap"
        const val KEY_PAUSE_ON_POWER_SAVE = "selected_pause_on_power_save"
    }
}
