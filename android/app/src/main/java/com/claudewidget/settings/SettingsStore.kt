package com.claudewidget.settings

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** The app's only setting: follow wallpaper (dynamic) colors on Android 12+. */
object SettingsStore {
    private val KEY_WALLPAPER_COLORS = booleanPreferencesKey("wallpaper_colors")

    val dynamicColorSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun wallpaperColorsFlow(context: Context): Flow<Boolean> =
        context.settingsDataStore.data.map { it[KEY_WALLPAPER_COLORS] ?: true }

    suspend fun wallpaperColors(context: Context): Boolean = wallpaperColorsFlow(context).first()

    suspend fun setWallpaperColors(context: Context, enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_WALLPAPER_COLORS] = enabled }
    }
}
