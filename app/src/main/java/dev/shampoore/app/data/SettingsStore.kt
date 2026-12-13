package dev.shampoore.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "shampoore_settings")

class SettingsStore(private val context: Context) {
    private val themeModeKey = intPreferencesKey("theme_mode")
    private val dynamicColorKey = booleanPreferencesKey("dynamic_color")

    private val geositeCatalogUrlKey = stringPreferencesKey("geosite_catalog_url")
    private val geoipCatalogUrlKey = stringPreferencesKey("geoip_catalog_url")
    private val catalogUpdateIntervalKey = intPreferencesKey("catalog_update_interval_hours")

    val themeMode: Flow<Int> = context.settingsDataStore.data
        .map { prefs -> prefs[themeModeKey] ?: THEME_MODE_SYSTEM }

    val dynamicColor: Flow<Boolean> = context.settingsDataStore.data
        .map { prefs -> prefs[dynamicColorKey] ?: DEFAULT_DYNAMIC_COLOR }

    val geositeCatalogUrl: Flow<String> = context.settingsDataStore.data
        .map { prefs -> prefs[geositeCatalogUrlKey]?.takeIf { it.isNotBlank() } ?: DEFAULT_GEOSITE_URL }

    val geoipCatalogUrl: Flow<String> = context.settingsDataStore.data
        .map { prefs -> prefs[geoipCatalogUrlKey]?.takeIf { it.isNotBlank() } ?: DEFAULT_GEOIP_URL }

    val catalogUpdateIntervalHours: Flow<Int> = context.settingsDataStore.data
        .map { prefs -> prefs[catalogUpdateIntervalKey] ?: DEFAULT_CATALOG_UPDATE_INTERVAL_HOURS }

    suspend fun setThemeMode(mode: Int) {
        context.settingsDataStore.edit { prefs ->
            prefs[themeModeKey] = mode.coerceIn(THEME_MODE_SYSTEM, THEME_MODE_DARK)
        }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[dynamicColorKey] = enabled
        }
    }

    suspend fun setGeositeCatalogUrl(url: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[geositeCatalogUrlKey] = url.trim()
        }
    }

    suspend fun setGeoipCatalogUrl(url: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[geoipCatalogUrlKey] = url.trim()
        }
    }

    suspend fun setCatalogUpdateIntervalHours(hours: Int) {
        context.settingsDataStore.edit { prefs ->
            prefs[catalogUpdateIntervalKey] = hours.coerceAtLeast(0)
        }
    }

    companion object {
        const val THEME_MODE_SYSTEM = 0
        const val THEME_MODE_LIGHT = 1
        const val THEME_MODE_DARK = 2

        const val DEFAULT_DYNAMIC_COLOR = true

        
        const val DEFAULT_CATALOG_UPDATE_INTERVAL_HOURS = 0

        
        const val DEFAULT_GEOSITE_URL =
            "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geosite.dat"
        const val DEFAULT_GEOIP_URL =
            "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geoip.dat"

        
        val CATALOG_INTERVAL_CHOICES = listOf(0, 24, 168)
    }
}

