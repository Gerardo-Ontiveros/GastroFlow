package com.gastroflow.watch.data.settings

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

/** The waiter who wears this watch and the server address, stored with DataStore. */
class SettingsRepository(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.dataStore)

    val serverConfig: Flow<ServerConfig> = store.data.map { prefs ->
        ServerConfig(
            host = prefs[HOST] ?: ServerConfig.DEFAULT_HOST,
            port = prefs[PORT] ?: ServerConfig.DEFAULT_PORT,
        )
    }

    /** The waiter, or null before the start screen. */
    val waiterId: Flow<String?> = store.data.map { it[WAITER_ID] }

    suspend fun saveSession(waiterId: String, config: ServerConfig) {
        store.edit {
            it[WAITER_ID] = waiterId
            it[HOST] = config.host
            it[PORT] = config.port
        }
    }

    /** "Cambiar mesero": back to the start screen. The server address stays. */
    suspend fun clearWaiter() {
        store.edit { it.remove(WAITER_ID) }
    }

    /** Same id on every launch, so the server sees the same watch after a restart. */
    suspend fun deviceId(): String {
        store.data.first()[DEVICE_ID]?.let { return it }
        var created = ""
        store.edit { prefs ->
            created = prefs[DEVICE_ID] ?: "watch-${UUID.randomUUID().toString().take(8)}".also { prefs[DEVICE_ID] = it }
        }
        return created
    }

    private companion object {
        val HOST = stringPreferencesKey("server_host")
        val PORT = intPreferencesKey("server_port")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val WAITER_ID = stringPreferencesKey("waiter_id")
    }
}
