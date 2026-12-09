package com.gastroflow.tv.data

import com.gastroflow.tv.ORDER_JSON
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

/** A stand-in for the GastroFlow server: answers `register` with a `sync`, and records what it gets. */
class FakeKitchenServer(
    /** Answer to each `order:status`. Return the JSON of the whole reply, or null to stay silent. */
    var onStatusRequest: (requestId: String, data: JsonObject) -> String? = { id, _ ->
        """{"type":"ack","requestId":"$id","data":{"ok":true}}"""
    },
    private val syncOrders: String = "[]",
    /** When false the server accepts the socket but never answers `register`. */
    var answerRegister: Boolean = true,
) {
    private val server = MockWebServer()
    val received = LinkedBlockingQueue<JsonObject>()
    val sockets = CopyOnWriteArrayList<WebSocket>()
    @Volatile var connections = 0

    val url: String get() = server.url("/").toString().replaceFirst("http", "ws")

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            sockets += webSocket
            connections++
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val msg = Json.parseToJsonElement(text).jsonObject
            received.add(msg)
            val requestId = msg["requestId"]?.jsonPrimitive?.content ?: return
            when (msg["type"]?.jsonPrimitive?.content) {
                "register" -> if (answerRegister) {
                    webSocket.send("""{"type":"sync","requestId":"$requestId","data":{"orders":$syncOrders,"tables":[]}}""")
                }
                "order:status" -> onStatusRequest(requestId, msg["data"]!!.jsonObject)?.let { webSocket.send(it) }
            }
        }
    }

    fun start() {
        server.start()
        enqueueUpgrade(times = 20)
    }

    fun enqueueUpgrade(times: Int = 1) = repeat(times) {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(listener).build())
    }

    /** Pushes a message to the TV, like `order:new` or `order:late`. */
    fun push(json: String) {
        sockets.last().send(json)
    }

    fun orderJson(status: String = "pending") = ORDER_JSON.replace("\"pending\"", "\"$status\"")

    fun awaitReceived(type: String, timeoutMs: Long = 3000): JsonObject {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            val msg = received.poll(left.coerceAtLeast(1), TimeUnit.MILLISECONDS) ?: error("no $type received")
            if (msg["type"]?.jsonPrimitive?.content == type) return msg
        }
    }

    /** Closes the current connection from the server side, as if the server restarted. */
    fun dropConnection() {
        sockets.last().close(1001, "going away")
    }

    fun stop() {
        // Closing the server also ends its sockets. `cancel()` on a server-side socket can throw an NPE.
        server.close()
    }
}
