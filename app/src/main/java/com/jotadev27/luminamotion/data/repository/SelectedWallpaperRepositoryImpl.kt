package com.jotadev27.luminamotion.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.core.os.UserManagerCompat
import com.jotadev27.luminamotion.data.local.WallpaperStorage
import com.jotadev27.luminamotion.domain.model.ContentBounds
import com.jotadev27.luminamotion.domain.model.StagedWallpaper
import com.jotadev27.luminamotion.domain.model.WallpaperIds
import com.jotadev27.luminamotion.domain.model.WallpaperSelection
import com.jotadev27.luminamotion.domain.model.WallpaperState
import com.jotadev27.luminamotion.domain.repository.SelectedWallpaperRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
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

    override fun getState() = WallpaperState(
        home = read(HOME),
        lock = read(LOCK),
        staged = read(STAGED)?.let {
            val lockId = prefs.getInt(KEY_LOCK_ID, NO_ID).takeIf { id -> id != NO_ID }
            StagedWallpaper(it, WallpaperIds(prefs.getInt(KEY_HOME_ID, NO_ID), lockId))
        },
    )

    override fun observeState(): Flow<WallpaperState> = callbackFlow {
        trySend(getState())
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            trySend(getState())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().distinctUntilChanged()

    override suspend fun stage(staged: StagedWallpaper) = save {
        write(STAGED, staged.selection)
        putInt(KEY_HOME_ID, staged.idsBefore.home)
        putInt(KEY_LOCK_ID, staged.idsBefore.lock ?: NO_ID)
    }

    override suspend fun setApplied(
        home: WallpaperSelection?,
        lock: WallpaperSelection?,
        clearStaged: Boolean,
    ) = save {
        if (home != null) write(HOME, home) else remove(HOME + VIDEO_URI)
        if (lock != null) write(LOCK, lock) else remove(LOCK + VIDEO_URI)
        if (clearStaged) remove(STAGED + VIDEO_URI)
    }

    override suspend fun discardStaged() = save { remove(STAGED + VIDEO_URI) }

    /** commit, not apply: a reboot right after must not lose the choice. */
    private suspend fun save(block: SharedPreferences.Editor.() -> Unit) =
        withContext(Dispatchers.IO) { prefs.edit(commit = true) { block() } }

    private fun read(slot: String): WallpaperSelection? {
        val uri = prefs.getString(slot + VIDEO_URI, null) ?: return null
        return WallpaperSelection(
            videoUri = uri,
            sourceUri = prefs.getString(slot + SOURCE_URI, null),
            posterPath = prefs.getString(slot + POSTER_PATH, null),
            scaleToFit = prefs.getBoolean(slot + SCALE_TO_FIT, false),
            audioEnabled = prefs.getBoolean(slot + AUDIO_ENABLED, false),
            doubleTapToToggle = prefs.getBoolean(slot + DOUBLE_TAP, false),
            contentBounds = ContentBounds.parse(prefs.getString(slot + CONTENT_BOUNDS, null)),
        )
    }

    private fun SharedPreferences.Editor.write(slot: String, selection: WallpaperSelection) {
        putString(slot + VIDEO_URI, selection.videoUri)
        putString(slot + SOURCE_URI, selection.sourceUri)
        putString(slot + POSTER_PATH, selection.posterPath)
        putBoolean(slot + SCALE_TO_FIT, selection.scaleToFit)
        putBoolean(slot + AUDIO_ENABLED, selection.audioEnabled)
        putBoolean(slot + DOUBLE_TAP, selection.doubleTapToToggle)
        putString(slot + CONTENT_BOUNDS, selection.contentBounds?.toString())
    }

    private companion object {
        const val PREFS_NAME = "lumina_wallpaper"

        /** Key prefix of the home screen's wallpaper (same keys as older versions). */
        const val HOME = "selected_"
        const val LOCK = "lock_"
        const val STAGED = "staged_"

        const val VIDEO_URI = "video_uri"
        const val SOURCE_URI = "source_uri"
        const val POSTER_PATH = "poster_path"
        const val SCALE_TO_FIT = "scale_to_fit"
        const val AUDIO_ENABLED = "audio_enabled"
        const val DOUBLE_TAP = "double_tap"
        const val CONTENT_BOUNDS = "content_bounds"
        const val KEY_HOME_ID = "staged_home_id"
        const val KEY_LOCK_ID = "staged_lock_id"
        const val NO_ID = 0
    }
}
