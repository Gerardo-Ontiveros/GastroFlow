package com.gastroflow.phone.data.repository

import com.gastroflow.phone.data.protocol.NewOrderData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where the outbox is saved. DataStore in the app, a list in memory in the tests. */
interface OutboxStore {
    suspend fun load(): List<NewOrderData>
    suspend fun save(orders: List<NewOrderData>)
}

class InMemoryOutboxStore(initial: List<NewOrderData> = emptyList()) : OutboxStore {
    var saved: List<NewOrderData> = initial
        private set

    override suspend fun load() = saved
    override suspend fun save(orders: List<NewOrderData>) {
        saved = orders
    }
}

/**
 * Orders that left the phone but have no `ack` yet.
 *
 * An order enters BEFORE it is sent and leaves only when the server answers (`ack` or a real error).
 * If the wifi drops in between, it stays here (also on disk) and is sent again on reconnect with the
 * SAME `clientOrderId`. The server sees that id and does not create the order twice.
 */
class OrderOutbox(private val store: OutboxStore) {
    private val mutex = Mutex()
    private val _pending = MutableStateFlow<List<NewOrderData>>(emptyList())
    val pending: StateFlow<List<NewOrderData>> = _pending.asStateFlow()

    private var loaded = false

    /** Reads what was left from the last run (the app may have been closed without wifi). */
    suspend fun load() = mutex.withLock {
        if (!loaded) {
            val fromDisk = store.load()
            _pending.value = (fromDisk + _pending.value).distinctBy { it.clientOrderId }
            loaded = true
        }
    }

    suspend fun add(order: NewOrderData) = mutex.withLock {
        if (_pending.value.none { it.clientOrderId == order.clientOrderId }) {
            _pending.value = _pending.value + order
            store.save(_pending.value)
        }
    }

    suspend fun remove(clientOrderId: String) = mutex.withLock {
        _pending.value = _pending.value.filterNot { it.clientOrderId == clientOrderId }
        store.save(_pending.value)
    }

    fun snapshot(): List<NewOrderData> = _pending.value
}
