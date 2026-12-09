package com.gastroflow.phone.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.gastroflow.phone.data.protocol.NewOrderData
import com.gastroflow.phone.data.protocol.ProtocolCodec
import com.gastroflow.phone.data.repository.OutboxStore
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** The waiter's session, the server address, the theme and the order outbox, stored with DataStore. */
class SettingsRepository(private val store: DataStore<Preferences>) : OutboxStore {

    constructor(context: Context) : this(context.applicationContext.dataStore)

    val serverConfig: Flow<ServerConfig> = store.data.map { prefs ->
        ServerConfig(
            host = prefs[HOST] ?: ServerConfig.DEFAULT_HOST,
            port = prefs[PORT] ?: ServerConfig.DEFAULT_PORT,
        )
    }

    /** The waiter who uses this phone, or null before the start screen. */
    val waiterId: Flow<String?> = store.data.map { it[WAITER_ID] }

    val darkTheme: Flow<Boolean> = store.data.map { it[DARK_THEME] ?: false }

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

    suspend fun setDarkTheme(dark: Boolean) {
        store.edit { it[DARK_THEME] = dark }
    }

    /** Same id on every launch, so the server sees the same phone after a restart. */
    suspend fun deviceId(): String {
        store.data.first()[DEVICE_ID]?.let { return it }
        var created = ""
        store.edit { prefs ->
            // Re-check inside the transaction: two callers must not create two ids.
            created = prefs[DEVICE_ID] ?: "phone-${UUID.randomUUID().toString().take(8)}".also { prefs[DEVICE_ID] = it }
        }
        return created
    }

    /**
     * A new `clientOrderId` = `deviceId-time-counter` (PROTOCOL.md). The counter is saved, so two
     * orders never share an id, not even after a restart in the same millisecond.
     */
    suspend fun newClientOrderId(now: Long = System.currentTimeMillis()): String {
        val device = deviceId()
        var seq = 0L
        store.edit { prefs ->
            seq = (prefs[ORDER_SEQ] ?: 0L) + 1
            prefs[ORDER_SEQ] = seq
        }
        return "$device-$now-$seq"
    }

    // ---- OutboxStore: orders sent but not acknowledged yet ----

    private val outboxSerializer = ListSerializer(NewOrderData.serializer())

    override suspend fun load(): List<NewOrderData> {
        val text = store.data.first()[OUTBOX] ?: return emptyList()
        return try {
            ProtocolCodec.json.decodeFromString(outboxSerializer, text)
        } catch (_: kotlinx.serialization.SerializationException) {
            emptyList()
        }
    }

    override suspend fun save(orders: List<NewOrderData>) {
        store.edit { it[OUTBOX] = ProtocolCodec.json.encodeToString(outboxSerializer, orders) }
    }

    private companion object {
        val HOST = stringPreferencesKey("server_host")
        val PORT = intPreferencesKey("server_port")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val WAITER_ID = stringPreferencesKey("waiter_id")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val ORDER_SEQ = longPreferencesKey("order_seq")
        val OUTBOX = stringPreferencesKey("outbox")
    }
}
