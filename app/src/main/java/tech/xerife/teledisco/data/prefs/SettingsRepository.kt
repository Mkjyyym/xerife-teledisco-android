package tech.xerife.teledisco.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Theme modes offered by the Settings screen. */
enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(key: String): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

/** Automatic background sync interval; null minutes = manual only. */
enum class SyncInterval(val key: String, val minutes: Int?) {
    EVERY_15_MINUTES("15m", 15),
    EVERY_HOUR("1h", 60),
    EVERY_6_HOURS("6h", 360),
    MANUAL("manual", null);

    companion object {
        fun fromKey(key: String): SyncInterval = entries.firstOrNull { it.key == key } ?: EVERY_HOUR
    }
}

enum class ViewMode(val key: String) {
    GRID("grid"),
    LIST("list");

    companion object {
        fun fromKey(key: String): ViewMode = entries.firstOrNull { it.key == key } ?: GRID
    }
}

/** Immutable snapshot of every user-configurable setting. */
data class AppSettings(
    val cacheLimitBytes: Long,
    val syncInterval: SyncInterval,
    val wifiOnly: Boolean,
    val themeMode: ThemeMode,
    val viewMode: ViewMode,
    val lastSyncAtMillis: Long,
)

private val Context.xerifeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "xerife_settings",
)

/**
 * DataStore-backed settings store. Deliberately does NOT hold API credentials:
 * those live exclusively in [tech.xerife.teledisco.security.EncryptedCredentialsStore].
 */
@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val CACHE_LIMIT_GB = intPreferencesKey("cache_limit_gb")
        val SYNC_INTERVAL = stringPreferencesKey("sync_interval")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val LAST_SYNC = longPreferencesKey("last_sync_at")
    }

    val settings: Flow<AppSettings> = context.xerifeDataStore.data.map { prefs ->
        AppSettings(
            cacheLimitBytes = (prefs[Keys.CACHE_LIMIT_GB] ?: DEFAULT_CACHE_LIMIT_GB).toLong() * BYTES_PER_GB,
            syncInterval = SyncInterval.fromKey(prefs[Keys.SYNC_INTERVAL] ?: SyncInterval.EVERY_HOUR.key),
            wifiOnly = prefs[Keys.WIFI_ONLY] ?: true,
            themeMode = ThemeMode.fromKey(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.key),
            viewMode = ViewMode.fromKey(prefs[Keys.VIEW_MODE] ?: ViewMode.GRID.key),
            lastSyncAtMillis = prefs[Keys.LAST_SYNC] ?: 0L,
        )
    }

    suspend fun setCacheLimitGb(gb: Int) {
        val clamped = gb.coerceIn(MIN_CACHE_LIMIT_GB, MAX_CACHE_LIMIT_GB)
        context.xerifeDataStore.edit { it[Keys.CACHE_LIMIT_GB] = clamped }
    }

    suspend fun setSyncInterval(interval: SyncInterval) {
        context.xerifeDataStore.edit { it[Keys.SYNC_INTERVAL] = interval.key }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.xerifeDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.xerifeDataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setViewMode(mode: ViewMode) {
        context.xerifeDataStore.edit { it[Keys.VIEW_MODE] = mode.key }
    }

    suspend fun markSynced(atMillis: Long = System.currentTimeMillis()) {
        context.xerifeDataStore.edit { it[Keys.LAST_SYNC] = atMillis }
    }

    companion object {
        const val MIN_CACHE_LIMIT_GB = 1
        const val MAX_CACHE_LIMIT_GB = 10
        const val DEFAULT_CACHE_LIMIT_GB = 3
        const val BYTES_PER_GB = 1024L * 1024L * 1024L
    }
}
