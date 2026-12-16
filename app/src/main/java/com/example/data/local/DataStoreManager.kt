package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppSettings
import com.example.domain.model.SavedDevice
import com.example.domain.model.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.adbDataStore: DataStore<Preferences> by preferencesDataStore(name = "adb_manager_prefs")

@Singleton
class DataStoreManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true }

    val settingsFlow: Flow<AppSettings> = context.adbDataStore.data.map { prefs ->
        val themeStr = prefs[KEY_THEME_MODE] ?: ThemeMode.SYSTEM.name
        val themeMode = runCatching { ThemeMode.valueOf(themeStr) }.getOrDefault(ThemeMode.SYSTEM)
        AppSettings(
            themeMode = themeMode,
            autoReconnect = prefs[KEY_AUTO_RECONNECT] ?: false,
            saveConnectionHistory = prefs[KEY_SAVE_HISTORY] ?: true,
            lastHost = prefs[KEY_LAST_HOST] ?: "",
            lastPort = prefs[KEY_LAST_PORT] ?: 5555
        )
    }

    val savedDevicesFlow: Flow<List<SavedDevice>> = context.adbDataStore.data.map { prefs ->
        val raw = prefs[KEY_SAVED_DEVICES] ?: "[]"
        runCatching {
            json.decodeFromString<List<SavedDevice>>(raw)
                .sortedByDescending { it.lastConnectedMillis }
        }.getOrDefault(emptyList())
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.adbDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setAutoReconnect(enabled: Boolean) {
        context.adbDataStore.edit { prefs ->
            prefs[KEY_AUTO_RECONNECT] = enabled
        }
    }

    suspend fun setSaveConnectionHistory(enabled: Boolean) {
        context.adbDataStore.edit { prefs ->
            prefs[KEY_SAVE_HISTORY] = enabled
        }
    }

    suspend fun recordSuccessfulConnection(host: String, port: Int, label: String) {
        val currentSettings = settingsFlow.first()
        context.adbDataStore.edit { prefs ->
            prefs[KEY_LAST_HOST] = host
            prefs[KEY_LAST_PORT] = port

            if (currentSettings.saveConnectionHistory) {
                val existing = runCatching {
                    json.decodeFromString<List<SavedDevice>>(prefs[KEY_SAVED_DEVICES] ?: "[]")
                }.getOrDefault(emptyList())

                val updated = listOf(
                    SavedDevice(
                        host = host,
                        port = port,
                        label = label,
                        lastConnectedMillis = System.currentTimeMillis()
                    )
                ) + existing.filterNot { it.host == host && it.port == port }

                prefs[KEY_SAVED_DEVICES] = json.encodeToString(updated.take(MAX_HISTORY_ITEMS))
            }
        }
    }

    suspend fun removeSavedDevice(host: String, port: Int) {
        context.adbDataStore.edit { prefs ->
            val existing = runCatching {
                json.decodeFromString<List<SavedDevice>>(prefs[KEY_SAVED_DEVICES] ?: "[]")
            }.getOrDefault(emptyList())
            val filtered = existing.filterNot { it.host == host && it.port == port }
            prefs[KEY_SAVED_DEVICES] = json.encodeToString(filtered)
        }
    }

    suspend fun clearConnectionData() {
        context.adbDataStore.edit { prefs ->
            prefs.remove(KEY_SAVED_DEVICES)
            prefs.remove(KEY_LAST_HOST)
            prefs.remove(KEY_LAST_PORT)
        }
    }

    companion object {
        private const val MAX_HISTORY_ITEMS = 12
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        private val KEY_SAVE_HISTORY = booleanPreferencesKey("save_connection_history")
        private val KEY_LAST_HOST = stringPreferencesKey("last_host")
        private val KEY_LAST_PORT = intPreferencesKey("last_port")
        private val KEY_SAVED_DEVICES = stringPreferencesKey("saved_devices_json")
    }
}
