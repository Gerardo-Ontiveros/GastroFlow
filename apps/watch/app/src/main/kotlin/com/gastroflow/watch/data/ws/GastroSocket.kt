package com.gastroflow.watch.data.ws

import com.gastroflow.watch.data.protocol.AckData
import com.gastroflow.watch.data.protocol.ProtocolCodec
import com.gastroflow.watch.data.protocol.ServerMessage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

enum class ConnectionState { CONNECTING, CONNECTED, DISCONNECTED }

/** Answer to a request: the server's `ack`, or an error (from the server or local). */
sealed interface Reply {
    data class Ok(val data: AckData) : Reply
    data class Failed(val code: String, val message: String) : Reply
}

/** Local error codes, for failures that do not come from the server. */
object LocalError {
    const val TIMEOUT = "TIMEOUT"
    const val NOT_CONNECTED = "NOT_CONNECTED"

    /** True when the request may not have reached the server, so it is safe (and useful) to retry. */
    fun isLocal(code: String) = code == TIMEOUT || code == NOT_CONNECTED
}

/** Wait 1 s, 2 s, 4 s, ... up to 15 s before reconnect attempt number [attempt] (0 = first). */
fun backoffDelayMs(attempt: Int): Long {
    val exponent = attempt.coerceIn(0, 4) // 2^4 = 16 s, already above the cap
    return (1000L shl exponent).coerceAtMost(MAX_BACKOFF_MS)
}

private const val MAX_BACKOFF_MS = 15_000L
const val REQUEST_TIMEOUT_MS = 5_000L

/**
 * WebSocket connection of the watch: registers as `watch` with its waiter, hands over `sync`,
 * reconnects by itself and matches each request with its `ack` or `error`.
 *
 * The state is CONNECTED only after the server's `sync`, because that proves the registration worked.
 * Same design as `GastroSocket` of the phone and TV apps.
 */
class GastroSocket(
    private val httpClient: OkHttpClient,
    private val scope: CoroutineScope,
    private val requestTimeoutMs: Long = REQUEST_TIMEOUT_MS,
    private val backoff: (Int) -> Long = ::backoffDelayMs,
) {
    private val _state = MutableStateFlow(ConnectionState.DISCONNECTED)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val inbox = Channel<ServerMessage>(Channel.UNLIMITED)

    /** Server messages for the repository. Acks and errors are delivered to their request instead. */
    val messages: Flow<ServerMessage> = inbox.receiveAsFlow()

    private val pending = ConcurrentHashMap<String, CompletableDeferred<Reply>>()
    private val counter = AtomicLong()

    @Volatile private var socket: WebSocket? = null
    private var loop: Job? = null

    /** Starts (or restarts, if the address or the waiter changed) the connection loop. */
    fun start(url: String, deviceId: String, waiterId: String) {
        loop?.cancel()
        socket?.cancel()
        loop = scope.launch { connectForever(url, deviceId, waiterId) }
    }

    fun stop() {
        loop?.cancel()
        socket?.cancel()
        socket = null
        failPending(LocalError.NOT_CONNECTED, "Disconnected")
        _state.value = ConnectionState.DISCONNECTED
    }

    /**
     * Sends one request and waits for its `ack` or `error` up to the timeout.
     * [encode] receives the `requestId` and returns the whole message.
     */
    suspend fun request(encode: (requestId: String) -> String): Reply {
        val ws = socket
        if (_state.value != ConnectionState.CONNECTED || ws == null) {
            return Reply.Failed(LocalError.NOT_CONNECTED, "Sin conexión con el servidor")
        }
        val requestId = nextRequestId()
        val reply = CompletableDeferred<Reply>()
        pending[requestId] = reply
        try {
            if (!ws.send(encode(requestId))) {
                return Reply.Failed(LocalError.NOT_CONNECTED, "Sin conexión con el servidor")
            }
            return withTimeoutOrNull(requestTimeoutMs) { reply.await() }
                ?: Reply.Failed(LocalError.TIMEOUT, "El servidor no respondió")
        } finally {
            pending.remove(requestId)
        }
    }

    private fun nextRequestId() = "wt-${counter.incrementAndGet()}"

    private suspend fun connectForever(url: String, deviceId: String, waiterId: String) {
        var attempt = 0
        while (scope.isActive) {
            // "Conectando…" only on the first try (start, or right after losing a good connection).
            // Once a try failed, the watch says "Sin conexión" while it keeps retrying: from the
            // emulator a refused connection can take the whole 10 s connect timeout, and showing
            // "Conectando…" all that time hides that the server is down.
            _state.value = if (attempt == 0) ConnectionState.CONNECTING else ConnectionState.DISCONNECTED
            val session = Session(deviceId, waiterId)
            val request = try {
                Request.Builder().url(url).build()
            } catch (_: IllegalArgumentException) {
                // A bad address will not fix itself: wait for the user to change it.
                _state.value = ConnectionState.DISCONNECTED
                return
            }
            val ws = httpClient.newWebSocket(request, session.listener)
            socket = ws
            try {
                session.closed.await()
            } finally {
                ws.cancel()
                if (socket === ws) socket = null
                failPending(LocalError.NOT_CONNECTED, "Se perdió la conexión")
            }
            _state.value = ConnectionState.DISCONNECTED
            if (session.registered) attempt = 0
            delay(backoff(attempt))
            attempt++
        }
    }

    private fun failPending(code: String, message: String) {
        for (reply in pending.values) reply.complete(Reply.Failed(code, message))
    }

    /** One WebSocket connection, from open to close. */
    private inner class Session(private val deviceId: String, private val waiterId: String) {
        val closed = CompletableDeferred<Unit>()

        @Volatile var registered = false
        private val registerId = nextRequestId()

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(ProtocolCodec.encodeRegister(registerId, deviceId, waiterId))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handle(webSocket, text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
                closed.complete(Unit)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                closed.complete(Unit)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                closed.complete(Unit)
            }
        }

        private fun handle(webSocket: WebSocket, text: String) {
            when (val message = ProtocolCodec.decode(text) ?: return) {
                is ServerMessage.Sync -> {
                    // The sync goes to the inbox BEFORE the state changes, so whoever reacts to
                    // CONNECTED already sees the rebuilt task list.
                    inbox.trySend(message)
                    if (message.requestId == registerId) {
                        registered = true
                        _state.value = ConnectionState.CONNECTED
                    }
                }
                is ServerMessage.Ack -> message.requestId?.let { pending[it]?.complete(Reply.Ok(message.data)) }
                is ServerMessage.Error -> {
                    if (message.requestId == registerId) {
                        // The server refused our registration: drop the socket and try again later.
                        webSocket.cancel()
                        closed.complete(Unit)
                    } else {
                        message.requestId?.let {
                            pending[it]?.complete(Reply.Failed(message.code, message.message))
                        }
                    }
                }
                is ServerMessage.Ignored -> Unit
                else -> inbox.trySend(message)
            }
        }
    }
}
