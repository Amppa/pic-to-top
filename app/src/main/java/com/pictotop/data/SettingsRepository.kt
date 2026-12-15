package com.pictotop.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pictotop.domain.model.AlbumSettings
import com.pictotop.util.AlbumPathUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "pictotop_settings")

class SettingsRepository(private val context: Context) {

    private object PreferencesKeys {
        val OVERRIDE_DATE_ADDED = booleanPreferencesKey("override_date_added")
        val OVERRIDE_DATE_MODIFIED = booleanPreferencesKey("override_date_modified")
        val OVERRIDE_DATE_TAKEN = booleanPreferencesKey("override_date_taken")
        val OVERRIDE_EXIF = booleanPreferencesKey("override_exif")
        val ALBUM_NAME = stringPreferencesKey("album_name")
        val ALBUM_PATH = stringPreferencesKey("album_path")
        val SILENT_RENAME = booleanPreferencesKey("silent_rename")
        val HAS_SEEN_ONBOARDING = booleanPreferencesKey("has_seen_onboarding")
    }

    val settingsFlow: Flow<AlbumSettings> = context.dataStore.data.map { preferences ->
        val overrideDateAdded = preferences[PreferencesKeys.OVERRIDE_DATE_ADDED] ?: false
        val overrideDateModified = preferences[PreferencesKeys.OVERRIDE_DATE_MODIFIED] ?: true
        val overrideDateTaken = preferences[PreferencesKeys.OVERRIDE_DATE_TAKEN] ?: false
        val overrideExif = preferences[PreferencesKeys.OVERRIDE_EXIF] ?: false
        val storedPath = preferences[PreferencesKeys.ALBUM_PATH]
        val albumPath = AlbumPathUtils.normalizeSupportedPath(storedPath)
            ?: AlbumPathUtils.migrateLegacyAlbumName(preferences[PreferencesKeys.ALBUM_NAME])
        val silentRename = preferences[PreferencesKeys.SILENT_RENAME] ?: true
        val hasSeenOnboarding = preferences[PreferencesKeys.HAS_SEEN_ONBOARDING] ?: false

        AlbumSettings(
            overrideDateAdded = overrideDateAdded,
            overrideDateModified = overrideDateModified,
            overrideDateTaken = overrideDateTaken,
            overrideExif = overrideExif,
            albumPath = albumPath,
            silentRename = silentRename,
            hasSeenOnboarding = hasSeenOnboarding
        )
    }

    suspend fun updateOverrideDateAdded(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.OVERRIDE_DATE_ADDED] = enabled
        }
    }

    suspend fun updateOverrideDateModified(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.OVERRIDE_DATE_MODIFIED] = enabled
        }
    }

    suspend fun updateOverrideDateTaken(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.OVERRIDE_DATE_TAKEN] = enabled
        }
    }

    suspend fun updateOverrideExif(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.OVERRIDE_EXIF] = enabled
        }
    }

    suspend fun updateAlbumPath(path: String): Boolean {
        val normalized = AlbumPathUtils.normalizeSupportedPath(path) ?: return false
        val currentPath = settingsFlow.first().albumPath
        if (normalized.equals(currentPath, ignoreCase = true)) {
            return false
        }
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ALBUM_PATH] = normalized
        }
        return true
    }

    suspend fun updateSilentRename(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SILENT_RENAME] = enabled
        }
    }

    suspend fun markOnboardingSeen() {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.HAS_SEEN_ONBOARDING] = true
        }
    }
}

