package com.juntos.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "juntos_settings")

data class UserSettings(
    val serverUrl: String = "",
    val authToken: String = "",
    val bleServiceUuid: String = "",
    val locationPaused: Boolean = false,
    val darkMode: Boolean? = null,
) {
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank() && authToken.isNotBlank()
}

class SettingsStore(private val context: Context) {
    private object Keys {
        val SERVER_URL = stringPreferencesKey("server_url")
        val AUTH_TOKEN = stringPreferencesKey("auth_token")
        val BLE_SERVICE_UUID = stringPreferencesKey("ble_service_uuid")
        val LOCATION_PAUSED = booleanPreferencesKey("location_paused")
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val ACTIVITY_LAST_SEEN = stringPreferencesKey("activity_last_seen")
    }

    val activityLastSeenFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[Keys.ACTIVITY_LAST_SEEN]
    }

    suspend fun setActivityLastSeen(iso: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVITY_LAST_SEEN] = iso
        }
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            serverUrl = prefs[Keys.SERVER_URL].orEmpty(),
            authToken = prefs[Keys.AUTH_TOKEN].orEmpty(),
            bleServiceUuid = prefs[Keys.BLE_SERVICE_UUID].orEmpty(),
            locationPaused = prefs[Keys.LOCATION_PAUSED] ?: false,
            darkMode = prefs[Keys.DARK_MODE],
        )
    }

    suspend fun getCurrent(): UserSettings = settingsFlow.first()

    suspend fun saveConnection(serverUrl: String, authToken: String) {
        val raw = serverUrl.trim().trimEnd('/')
        val normalizedUrl = if (raw.isNotBlank() && !raw.startsWith("https://") && !raw.startsWith("http://")) {
            "https://$raw"
        } else {
            raw
        }
        val cleanToken = authToken.trim()
        context.dataStore.edit { prefs ->
            prefs[Keys.SERVER_URL] = normalizedUrl
            prefs[Keys.AUTH_TOKEN] = cleanToken
        }
    }

    suspend fun saveBleServiceUuid(uuid: String) {
        val clean = uuid.trim()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            prefs[Keys.BLE_SERVICE_UUID] = clean
        }
    }

    /** Elimina la sesión (token y UUID BLE) manteniendo la URL del servidor. */
    suspend fun clearSession() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.AUTH_TOKEN)
            prefs.remove(Keys.BLE_SERVICE_UUID)
        }
    }

    suspend fun setLocationPaused(paused: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LOCATION_PAUSED] = paused
        }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DARK_MODE] = enabled
        }
    }
}
