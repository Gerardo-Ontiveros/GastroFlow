package com.gastroflow.phone.data

import com.gastroflow.phone.ORDER_JSON
import com.gastroflow.phone.data.protocol.ErrorCode
import com.gastroflow.phone.data.protocol.NewOrderData
import com.gastroflow.phone.data.protocol.Priority
import com.gastroflow.phone.data.repository.FloorRepository
import com.gastroflow.phone.data.repository.InMemoryOutboxStore
import com.gastroflow.phone.data.repository.OrderOutbox
import com.gastroflow.phone.data.repository.OrderResult
import com.gastroflow.phone.data.ws.ConnectionState
import com.gastroflow.phone.data.ws.GastroSocket
import com.gastroflow.phone.domain.Cart
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The idempotent retry: an `order:new` whose answer is lost goes again on reconnect with the SAME
 * `clientOrderId`, so the server (which deduplicates by that id) never creates it twice.
 */
class OutboxRetryTest {
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private lateinit var server: FakeServer
    private lateinit var socket: GastroSocket
    private val ids = AtomicInteger()
    private val newId: suspend () -> String = { "phone-test-1700000000000-${ids.incrementAndGet()}" }

    @After
    fun tearDown() {
        socket.stop()
        scope.cancel()
        server.stop()
    }

    private fun connect(store: InMemoryOutboxStore = InMemoryOutboxStore()): FloorRepository {
        server.start()
        socket = GastroSocket(OkHttpClient(), scope, requestTimeoutMs = 400, backoff = { 50 })
        val repo = FloorRepository(socket, store, scope, newId)
        repo.waiterId = "waiter-1"
        socket.start(server.url, "phone-test", "waiter-1")
        runBlocking { withTimeout(3000) { repo.connection.first { it == ConnectionState.CONNECTED } } }
        return repo
    }

    private val cart = Cart(4).add("tacos_pastor").add("tacos_pastor")

    @Test
    fun `the connection drops before the ack and the retry uses the same clientOrderId`() = runBlocking {
        val seen = CopyOnWriteArrayList<String>()
        server = FakeServer(onRequest = { type, requestId, data, ws ->
            if (type != "order:new") return@FakeServer null
            seen += data["clientOrderId"]!!.jsonPrimitive.content
            if (seen.size == 1) {
                // Wifi goes down: the server never answers and the socket dies.
                ws.close(1001, "wifi down")
                null
            } else {
                """{"type":"ack","requestId":"$requestId","data":{"ok":true,"order":$ORDER_JSON}}"""
            }
        })
        val store = InMemoryOutboxStore()
        val repo = connect(store)

        val first = repo.sendOrder(cart)
        assertTrue("without ack it waits in the outbox: $first", first is OrderResult.Queued)

        // On reconnect the outbox goes out by itself and the order arrives.
        withTimeout(5000) { repo.pendingOrders.first { it.isEmpty() } }
        assertEquals(2, seen.size)
        assertEquals("same id on the retry", seen[0], seen[1])
        assertEquals("phone-test-1700000000000-1", seen[0])
        assertTrue(store.saved.isEmpty())
        assertTrue("the order is on the floor", "o-0007" in repo.floor.value.orders)
    }

    @Test
    fun `an order left from the last run is sent on connect with its original id`() = runBlocking {
        val leftover = NewOrderData("phone-test-1699999999999-7", 4, Priority.HIGH, emptyList())
        val seen = CopyOnWriteArrayList<String>()
        server = FakeServer(onRequest = { _, requestId, data, _ ->
            seen += data["clientOrderId"]!!.jsonPrimitive.content
            """{"type":"ack","requestId":"$requestId","data":{"ok":true,"order":$ORDER_JSON}}"""
        })
        val repo = connect(InMemoryOutboxStore(listOf(leftover)))
        withTimeout(5000) { repo.pendingOrders.first { it.isEmpty() } }
        assertEquals(listOf("phone-test-1699999999999-7"), seen)
    }

    @Test
    fun `a real error leaves the outbox and is not retried`() = runBlocking {
        val count = AtomicInteger()
        server = FakeServer(onRequest = { _, requestId, _, _ ->
            count.incrementAndGet()
            """{"type":"error","requestId":"$requestId","data":{"code":"OUT_OF_STOCK","message":"Not enough: pastor"}}"""
        })
        val repo = connect()
        val result = repo.sendOrder(cart)
        assertEquals(OrderResult.Rejected(ErrorCode.OUT_OF_STOCK, "Not enough: pastor"), result)
        assertTrue(repo.pendingOrders.value.isEmpty())
        assertEquals(1, count.get())
    }

    @Test
    fun `the ack puts the new order on the floor`() = runBlocking {
        server = FakeServer()
        val repo = connect()
        val result = repo.sendOrder(cart)
        assertTrue(result is OrderResult.Sent)
        assertEquals("o-0007", (result as OrderResult.Sent).order.id)
        assertTrue("o-0007" in repo.floor.value.orders)
    }

    @Test
    fun `the outbox survives a restart through its store`() = runBlocking {
        server = FakeServer()
        val store = InMemoryOutboxStore()
        val order = NewOrderData("phone-x-1-1", 2, Priority.NORMAL, emptyList())
        OrderOutbox(store).apply { load(); add(order) }
        val reopened = OrderOutbox(store).apply { load() }
        assertEquals(listOf(order), reopened.snapshot())
        // Adding the same id twice keeps one.
        reopened.add(order)
        assertEquals(1, reopened.snapshot().size)
        socket = GastroSocket(OkHttpClient(), scope) // for tearDown
        server.start()
    }
}
