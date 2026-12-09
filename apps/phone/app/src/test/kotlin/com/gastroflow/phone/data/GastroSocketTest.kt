package com.gastroflow.phone.data

import com.gastroflow.phone.data.protocol.ProtocolCodec
import com.gastroflow.phone.data.protocol.ServerMessage
import com.gastroflow.phone.data.protocol.TableRequestData
import com.gastroflow.phone.data.protocol.TableRequestKind
import com.gastroflow.phone.data.ws.ConnectionState
import com.gastroflow.phone.data.ws.GastroSocket
import com.gastroflow.phone.data.ws.LocalError
import com.gastroflow.phone.data.ws.Reply
import com.gastroflow.phone.data.ws.backoffDelayMs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    private lateinit var server: FakeServer
    private lateinit var socket: GastroSocket

    @Before
    fun setUp() {
        server = FakeServer(onRequest = { type, id, _, _ ->
            when (type) {
                "table:request" -> """{"type":"ack","requestId":"$id","data":{"ok":true,"tableRequest":{"tableRequestId":"tr-0001","table":4,"kind":"waiter","note":""}}}"""
                "bill:create" -> """{"type":"error","requestId":"$id","data":{"code":"NOT_FOUND","message":"no orders"}}"""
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
        socket.start(server.url, "phone-test", "waiter-2")
        withTimeout(3000) { socket.state.first { it == ConnectionState.CONNECTED } }
    }

    @Test
    fun `registers as phone with its waiter and becomes connected after the sync`() {
        connect()
        val data = server.awaitReceived("register")["data"]!!.jsonObject
        assertEquals("phone", data["role"]!!.jsonPrimitive.content)
        assertEquals("phone-test", data["deviceId"]!!.jsonPrimitive.content)
        assertEquals("waiter-2", data["waiterId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `the sync reaches the message flow`() = runBlocking {
        connect()
        assertTrue(withTimeout(3000) { socket.messages.first() } is ServerMessage.Sync)
    }

    @Test
    fun `a request gets its ack, an error, or a timeout`() = runBlocking {
        connect()
        val ok = socket.request { ProtocolCodec.encodeTableRequest(it, TableRequestData(4, TableRequestKind.WAITER)) }
        assertEquals("tr-0001", (ok as Reply.Ok).data.tableRequest?.tableRequestId)

        val failed = socket.request { ProtocolCodec.encodeBillCreate(it, com.gastroflow.phone.data.protocol.BillCreateData(4, 0, 1)) }
        assertEquals("NOT_FOUND", (failed as Reply.Failed).code)

        val silent = socket.request { ProtocolCodec.encodeBillPaid(it, com.gastroflow.phone.data.protocol.BillPaidData("b-1", com.gastroflow.phone.data.protocol.PaymentMethod.CASH)) }
        assertEquals(LocalError.TIMEOUT, (silent as Reply.Failed).code)
    }

    @Test
    fun `without connection a request fails at once`() = runBlocking {
        val reply = socket.request { "{}" }
        assertEquals(LocalError.NOT_CONNECTED, (reply as Reply.Failed).code)
    }

    @Test
    fun `backoff doubles up to 15 seconds`() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 15000L, 15000L), (0..5).map(::backoffDelayMs))
    }
}
