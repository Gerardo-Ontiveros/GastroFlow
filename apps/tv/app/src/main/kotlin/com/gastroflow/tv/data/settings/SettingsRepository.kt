package com.gastroflow.tv.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Server address and the persistent device id, stored with DataStore. */
class SettingsRepository(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.dataStore)

    val serverConfig: Flow<ServerConfig> = store.data.map { prefs ->
        ServerConfig(
            host = prefs[HOST] ?: ServerConfig.DEFAULT_HOST,
            port = prefs[PORT] ?: ServerConfig.DEFAULT_PORT,
        )
    }

    suspend fun saveServerConfig(config: ServerConfig) {
        store.edit {
            it[HOST] = config.host
            it[PORT] = config.port
        }
    }

    /** Same id on every launch, so the server sees the same TV after a restart. */
    suspend fun deviceId(): String {
        store.data.first()[DEVICE_ID]?.let { return it }
        var created = ""
        store.edit { prefs ->
            // Re-check inside the transaction: two callers must not create two ids.
            created = prefs[DEVICE_ID] ?: "tv-${UUID.randomUUID().toString().take(8)}".also { prefs[DEVICE_ID] = it }
        }
        return created
    }

    private companion object {
        val HOST = stringPreferencesKey("server_host")
        val PORT = intPreferencesKey("server_port")
        val DEVICE_ID = stringPreferencesKey("device_id")
    }
}
