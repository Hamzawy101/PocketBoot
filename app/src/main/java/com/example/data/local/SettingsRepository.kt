package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "usbforge_settings")

data class AppSettings(
    val verifyAfterFlash: Boolean = true,
    val autoSyncCache: Boolean = true,
    val writeBufferKb: Int = 64,
    val safeConfirmationRequired: Boolean = true,
    val useDynamicColor: Boolean = false,
    val themeMode: String = "DARK",
    val glassThemeEnabled: Boolean = false,
    val selectedIsoFolderUri: String? = null,
    val downloadFolderUri: String? = null,
    val uiElementScale: Float = 1.0f,
    val fontScaleMultiplier: Float = 1.0f,
    val marqueeSpeedDpPerSec: Int = 30,
    val detailedPopupsEnabled: Boolean = false
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val VERIFY_AFTER_FLASH = booleanPreferencesKey("verify_after_flash")
        val AUTO_SYNC_CACHE = booleanPreferencesKey("auto_sync_cache")
        val WRITE_BUFFER_KB = intPreferencesKey("write_buffer_kb")
        val SAFE_CONFIRMATION = booleanPreferencesKey("safe_confirmation")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val GLASS_THEME_ENABLED = booleanPreferencesKey("glass_theme_enabled")
        val SELECTED_ISO_FOLDER_URI = stringPreferencesKey("selected_iso_folder_uri")
        val DOWNLOAD_FOLDER_URI = stringPreferencesKey("download_folder_uri")
        val UI_ELEMENT_SCALE = floatPreferencesKey("ui_element_scale")
        val FONT_SCALE_MULTIPLIER = floatPreferencesKey("font_scale_multiplier")
        val MARQUEE_SPEED_DP_PER_SEC = intPreferencesKey("marquee_speed_dp_per_sec")
        val DETAILED_POPUPS_ENABLED = booleanPreferencesKey("detailed_popups_enabled")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            verifyAfterFlash = prefs[Keys.VERIFY_AFTER_FLASH] ?: true,
            autoSyncCache = prefs[Keys.AUTO_SYNC_CACHE] ?: true,
            writeBufferKb = prefs[Keys.WRITE_BUFFER_KB] ?: 64,
            safeConfirmationRequired = prefs[Keys.SAFE_CONFIRMATION] ?: true,
            useDynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            themeMode = prefs[Keys.THEME_MODE] ?: "DARK",
            glassThemeEnabled = prefs[Keys.GLASS_THEME_ENABLED] ?: false,
            selectedIsoFolderUri = prefs[Keys.SELECTED_ISO_FOLDER_URI],
            downloadFolderUri = prefs[Keys.DOWNLOAD_FOLDER_URI],
            uiElementScale = (prefs[Keys.UI_ELEMENT_SCALE] ?: 1.0f).coerceIn(0.82f, 1.32f),
            fontScaleMultiplier = (prefs[Keys.FONT_SCALE_MULTIPLIER] ?: 1.0f).coerceIn(0.50f, 1.75f),
            marqueeSpeedDpPerSec = (prefs[Keys.MARQUEE_SPEED_DP_PER_SEC] ?: 30).coerceIn(0, 90),
            detailedPopupsEnabled = prefs[Keys.DETAILED_POPUPS_ENABLED] ?: false
        )
    }

    suspend fun setVerifyAfterFlash(enabled: Boolean) {
        context.dataStore.edit { it[Keys.VERIFY_AFTER_FLASH] = enabled }
    }

    suspend fun setAutoSyncCache(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SYNC_CACHE] = enabled }
    }

    suspend fun setWriteBufferKb(kb: Int) {
        context.dataStore.edit { it[Keys.WRITE_BUFFER_KB] = kb.coerceIn(16, 128) }
    }

    suspend fun setSafeConfirmationRequired(required: Boolean) {
        context.dataStore.edit { it[Keys.SAFE_CONFIRMATION] = required }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setThemeMode(mode: String) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    suspend fun setGlassThemeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.GLASS_THEME_ENABLED] = enabled }
    }

    suspend fun setSelectedIsoFolderUri(uri: String?) {
        context.dataStore.edit {
            if (uri == null) {
                it.remove(Keys.SELECTED_ISO_FOLDER_URI)
            } else {
                it[Keys.SELECTED_ISO_FOLDER_URI] = uri
            }
        }
    }

    suspend fun setDownloadFolderUri(uri: String?) {
        context.dataStore.edit {
            if (uri == null) {
                it.remove(Keys.DOWNLOAD_FOLDER_URI)
            } else {
                it[Keys.DOWNLOAD_FOLDER_URI] = uri
            }
        }
    }

    suspend fun setUiElementScale(scale: Float) {
        context.dataStore.edit { it[Keys.UI_ELEMENT_SCALE] = scale.coerceIn(0.82f, 1.32f) }
    }

    suspend fun setFontScaleMultiplier(scale: Float) {
        context.dataStore.edit { it[Keys.FONT_SCALE_MULTIPLIER] = scale.coerceIn(0.50f, 1.75f) }
    }

    suspend fun setMarqueeSpeedDpPerSec(dpPerSec: Int) {
        context.dataStore.edit { it[Keys.MARQUEE_SPEED_DP_PER_SEC] = dpPerSec.coerceIn(0, 90) }
    }

    suspend fun setDetailedPopupsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DETAILED_POPUPS_ENABLED] = enabled }
    }
}
