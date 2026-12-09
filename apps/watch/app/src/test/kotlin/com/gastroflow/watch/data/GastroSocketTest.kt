package com.gastroflow.watch.data

import com.gastroflow.watch.data.protocol.DeliveryConfirmedData
import com.gastroflow.watch.data.protocol.ProtocolCodec
import com.gastroflow.watch.data.protocol.ServerMessage
import com.gastroflow.watch.data.protocol.TaskAcceptedData
import com.gastroflow.watch.data.protocol.TaskKind
import com.gastroflow.watch.data.ws.ConnectionState
import com.gastroflow.watch.data.ws.GastroSocket
import com.gastroflow.watch.data.ws.LocalError
import com.gastroflow.watch.data.ws.Reply
import com.gastroflow.watch.data.ws.backoffDelayMs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GastroSocketTest {
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private lateinit var server: FakeServer
    private lateinit var socket: GastroSocket

    @Before
    fun setUp() {
        server = FakeServer(onRequest = { type, id, data, _ ->
            when (type) {
                "task:accepted" -> """{"type":"ack","requestId":"$id","data":{"ok":true,"task":{"kind":"order","id":"${data["id"]!!.jsonPrimitive.content}","table":4,"waiterId":"waiter-2","acceptedAt":1}}}"""
                "delivery:confirmed" -> """{"type":"error","requestId":"$id","data":{"code":"FORBIDDEN","message":"another waiter"}}"""
                else -> null
            }
        })
        server.start()
        socket = GastroSocket(OkHttpClient(), scope, requestTimeoutMs = 300, backoff = { 50 })
    }

    @After
    fun tearDown() {
        socket.stop()
        scope.cancel()
        server.stop()
    }

    private fun connect() = runBlocking {
        socket.start(server.url, "watch-test", "waiter-2")
        withTimeout(3000) { socket.state.first { it == ConnectionState.CONNECTED } }
    }

    @Test
    fun `registers as watch with its waiter and becomes connected after the sync`() {
        connect()
        val data = server.awaitReceived("register")["data"]!!.jsonObject
        assertEquals("watch", data["role"]!!.jsonPrimitive.content)
        assertEquals("watch-test", data["deviceId"]!!.jsonPrimitive.content)
        assertEquals("waiter-2", data["waiterId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `the sync and pushed messages reach the message flow`() = runBlocking {
        connect()
        assertTrue(withTimeout(3000) { socket.messages.first() } is ServerMessage.Sync)
        server.push("""{"type":"order:ready","data":{"orderId":"o-1","table":2,"summary":"1× Pozole rojo"}}""")
        val ready = withTimeout(3000) { socket.messages.first() }
        assertEquals("o-1", (ready as ServerMessage.OrderReady).data.orderId)
    }

    @Test
    fun `a request gets its ack, an error, or a timeout`() = runBlocking {
        connect()
        val ok = socket.request { ProtocolCodec.encodeTaskAccepted(it, TaskAcceptedData(TaskKind.ORDER, "o-9")) }
        assertEquals("o-9", (ok as Reply.Ok).data.task?.id)

        val failed = socket.request { ProtocolCodec.encodeDeliveryConfirmed(it, DeliveryConfirmedData("o-9")) }
        assertEquals("FORBIDDEN", (failed as Reply.Failed).code)

        val silent = socket.request { ProtocolCodec.encode("ping", it, kotlinx.serialization.json.JsonObject(emptyMap())) }
        assertEquals(LocalError.TIMEOUT, (silent as Reply.Failed).code)
    }

    @Test
    fun `without connection a request fails at once`() = runBlocking {
        val reply = socket.request { "{}" }
        assertEquals(LocalError.NOT_CONNECTED, (reply as Reply.Failed).code)
    }

    @Test
    fun `reconnects by itself and registers again`() = runBlocking {
        connect()
        server.awaitReceived("register")
        server.drop()
        withTimeout(3000) { socket.state.first { it != ConnectionState.CONNECTED } }
        withTimeout(3000) { socket.state.first { it == ConnectionState.CONNECTED } }
        assertEquals("watch", server.awaitReceived("register")["data"]!!.jsonObject["role"]!!.jsonPrimitive.content)
    }

    @Test
    fun `with the server down it says disconnected and does not flicker back to connecting`() = runBlocking {
        val seen = java.util.Collections.synchronizedList(mutableListOf<ConnectionState>())
        val watcher = scope.launch { socket.state.collect { seen += it } }
        socket.start("ws://127.0.0.1:1", "watch-test", "waiter-2") // nothing listens on port 1
        kotlinx.coroutines.delay(600) // several retries with the 50 ms test backoff
        watcher.cancel()
        val states = seen.toList()
        val firstTry = states.indexOf(ConnectionState.CONNECTING)
        assertTrue("it tried: $states", firstTry >= 0)
        val afterFirstTry = states.drop(firstTry + 1)
        assertTrue("the first try failed: $states", afterFirstTry.contains(ConnectionState.DISCONNECTED))
        assertTrue("no CONNECTING after the first failure: $states", afterFirstTry.none { it == ConnectionState.CONNECTING })
        assertEquals(ConnectionState.DISCONNECTED, socket.state.value)
    }

    @Test
    fun `backoff doubles up to 15 seconds`() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 15000L, 15000L), (0..5).map(::backoffDelayMs))
    }
}
