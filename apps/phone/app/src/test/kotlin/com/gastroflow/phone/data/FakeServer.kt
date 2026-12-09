package com.gastroflow.phone.data

import com.gastroflow.phone.ORDER_JSON
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * A stand-in for the GastroFlow server: answers `register` with a `sync`, records what it gets, and
 * answers each request with [onRequest] (return null to stay silent, like a server that never got it).
 */
class FakeServer(
    var onRequest: (type: String, requestId: String, data: JsonObject, socket: WebSocket) -> String? = { _, id, _, _ ->
        """{"type":"ack","requestId":"$id","data":{"ok":true,"order":$ORDER_JSON}}"""
    },
    private val syncData: String = """{"orders":[],"tables":[],"menu":[]}""",
) {
    private val server = MockWebServer()
    val received = LinkedBlockingQueue<JsonObject>()
    val sockets = CopyOnWriteArrayList<WebSocket>()

    val url: String get() = server.url("/").toString().replaceFirst("http", "ws")

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            sockets += webSocket
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val msg = Json.parseToJsonElement(text).jsonObject
            received.add(msg)
            val requestId = msg["requestId"]?.jsonPrimitive?.content ?: return
            when (val type = msg["type"]!!.jsonPrimitive.content) {
                "register" -> webSocket.send("""{"type":"sync","requestId":"$requestId","data":$syncData}""")
                else -> onRequest(type, requestId, msg["data"]!!.jsonObject, webSocket)?.let { webSocket.send(it) }
            }
        }
    }

    fun start() {
        server.start()
        repeat(20) { server.enqueue(MockResponse.Builder().webSocketUpgrade(listener).build()) }
    }

    fun push(json: String) {
        sockets.last().send(json)
    }

    fun awaitReceived(type: String, timeoutMs: Long = 3000): JsonObject {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            val msg = received.poll(left.coerceAtLeast(1), TimeUnit.MILLISECONDS) ?: error("no $type received")
            if (msg["type"]?.jsonPrimitive?.content == type) return msg
        }
    }

    fun stop() {
        server.close()
    }
}
