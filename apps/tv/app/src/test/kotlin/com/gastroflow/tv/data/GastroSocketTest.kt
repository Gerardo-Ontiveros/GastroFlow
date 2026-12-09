package com.gastroflow.tv.data

import com.gastroflow.tv.data.protocol.OrderStatus
import com.gastroflow.tv.data.protocol.ServerMessage
import com.gastroflow.tv.data.ws.ConnectionState
import com.gastroflow.tv.data.ws.GastroSocket
import com.gastroflow.tv.data.ws.LocalError
import com.gastroflow.tv.data.ws.Reply
import com.gastroflow.tv.data.ws.backoffDelayMs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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
    private lateinit var server: FakeKitchenServer
    private lateinit var socket: GastroSocket

    @Before
    fun setUp() {
        server = FakeKitchenServer(syncOrders = "[]")
        server.start()
        socket = GastroSocket(OkHttpClient(), scope, requestTimeoutMs = 400, backoff = { 50 })
    }

    @After
    fun tearDown() {
        socket.stop()
        scope.cancel()
        server.stop()
    }

    private fun awaitState(expected: ConnectionState) = runBlocking {
        withTimeout(3000) { socket.state.first { it == expected } }
    }

    @Test
    fun `registers as tv with its device id and becomes connected after the sync`() {
        socket.start(server.url, "tv-test")
        awaitState(ConnectionState.CONNECTED)

        val register = server.awaitReceived("register")
        val data = register["data"]!!.jsonObject
        assertEquals("tv", data["role"]!!.jsonPrimitive.content)
        assertEquals("tv-test", data["deviceId"]!!.jsonPrimitive.content)
        assertTrue(register["requestId"]!!.jsonPrimitive.content.isNotEmpty())
    }

    @Test
    fun `the sync reaches the message flow`() = runBlocking {
        socket.start(server.url, "tv-test")
        val first = withTimeout(3000) { socket.messages.first() }
        assertTrue(first is ServerMessage.Sync)
    }

    @Test
    fun `state is connecting until the server answers the register`() {
        server.answerRegister = false
        socket.start(server.url, "tv-test")
        server.awaitReceived("register")
        assertEquals(ConnectionState.CONNECTING, socket.state.value)
    }

    @Test
    fun `request is answered by its ack`() = runBlocking {
        socket.start(server.url, "tv-test")
        awaitState(ConnectionState.CONNECTED)

        val reply = socket.requestStatus("o-0007", OrderStatus.PREPARING)
        assertTrue(reply is Reply.Ok)
        val sent = server.awaitReceived("order:status")
        assertEquals("o-0007", sent["data"]!!.jsonObject["orderId"]!!.jsonPrimitive.content)
        assertEquals("preparing", sent["data"]!!.jsonObject["status"]!!.jsonPrimitive.content)
    }

    @Test
    fun `request is answered by its error`() = runBlocking {
        server.onStatusRequest = { id, _ ->
            """{"type":"error","requestId":"$id","data":{"code":"INVALID_TRANSITION","message":"pending -> ready is not allowed"}}"""
        }
        socket.start(server.url, "tv-test")
        awaitState(ConnectionState.CONNECTED)

        val reply = socket.requestStatus("o-0007", OrderStatus.READY)
        assertEquals(Reply.Failed("INVALID_TRANSITION", "pending -> ready is not allowed"), reply)
    }

    @Test
    fun `two requests at once get their own answers`() = runBlocking<Unit> {
        server.onStatusRequest = { id, data ->
            val orderId = data["orderId"]!!.jsonPrimitive.content
            if (orderId == "o-bad") {
                """{"type":"error","requestId":"$id","data":{"code":"NOT_FOUND","message":"no order"}}"""
            } else {
                """{"type":"ack","requestId":"$id","data":{"ok":true}}"""
            }
        }
        socket.start(server.url, "tv-test")
        awaitState(ConnectionState.CONNECTED)

        val bad = async { socket.requestStatus("o-bad", OrderStatus.PREPARING) }
        val good = async { socket.requestStatus("o-1", OrderStatus.PREPARING) }
        assertTrue(good.await() is Reply.Ok)
        assertEquals("NOT_FOUND", (bad.await() as Reply.Failed).code)
    }

    @Test
    fun `request times out when the server does not answer`() = runBlocking {
        server.onStatusRequest = { _, _ -> null }
        socket.start(server.url, "tv-test")
        awaitState(ConnectionState.CONNECTED)

        val reply = socket.requestStatus("o-1", OrderStatus.PREPARING)
        assertEquals(LocalError.TIMEOUT, (reply as Reply.Failed).code)
    }

    @Test
    fun `request without connection fails at once`() = runBlocking {
        val reply = socket.requestStatus("o-1", OrderStatus.PREPARING)
        assertEquals(LocalError.NOT_CONNECTED, (reply as Reply.Failed).code)
    }

    @Test
    fun `reconnects and registers again after the server drops the connection`() {
        socket.start(server.url, "tv-test")
        awaitState(ConnectionState.CONNECTED)
        server.awaitReceived("register")

        server.dropConnection()
        awaitState(ConnectionState.DISCONNECTED)
        awaitState(ConnectionState.CONNECTED)

        server.awaitReceived("register") // second registration
        assertEquals(2, server.connections)
    }

    @Test
    fun `a pending request fails when the connection drops`() = runBlocking {
        server.onStatusRequest = { _, _ ->
            server.dropConnection()
            null
        }
        val noTimeout = GastroSocket(OkHttpClient(), scope, requestTimeoutMs = 10_000, backoff = { 50 })
        noTimeout.start(server.url, "tv-test")
        withTimeout(3000) { noTimeout.state.first { it == ConnectionState.CONNECTED } }

        val reply = noTimeout.requestStatus("o-1", OrderStatus.PREPARING)
        assertEquals(LocalError.NOT_CONNECTED, (reply as Reply.Failed).code)
        noTimeout.stop()
    }

    @Test
    fun `keeps trying while the server is down and connects when it is back`() {
        val deadSocket = GastroSocket(OkHttpClient(), scope, backoff = { 50 })
        deadSocket.start("ws://127.0.0.1:1", "tv-test") // nothing listens on port 1
        runBlocking { withTimeout(3000) { deadSocket.state.first { it == ConnectionState.DISCONNECTED } } }

        deadSocket.start(server.url, "tv-test") // the user fixes the address in the settings
        runBlocking { withTimeout(3000) { deadSocket.state.first { it == ConnectionState.CONNECTED } } }
        deadSocket.stop()
    }

    @Test
    fun `backoff doubles from 1 s up to 15 s`() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 15000L, 15000L, 15000L), (0..6).map(::backoffDelayMs))
        assertEquals(15000L, backoffDelayMs(1000)) // no overflow with many attempts
        assertEquals(1000L, backoffDelayMs(-3))
    }
}
