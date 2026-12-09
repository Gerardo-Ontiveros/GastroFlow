package com.gastroflow.tv.data.repository

import com.gastroflow.tv.data.protocol.OrderStatus
import com.gastroflow.tv.data.protocol.ServerMessage
import com.gastroflow.tv.data.ws.ConnectionState
import com.gastroflow.tv.data.ws.GastroSocket
import com.gastroflow.tv.data.ws.Reply
import com.gastroflow.tv.domain.BoardEvent
import com.gastroflow.tv.domain.BoardState
import com.gastroflow.tv.domain.reduce
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Keeps the board up to date from the server's messages. The UI only reads [board]. */
class OrdersRepository(
    private val socket: GastroSocket,
    scope: CoroutineScope,
) {
    private val _board = MutableStateFlow(BoardState())
    val board: StateFlow<BoardState> = _board.asStateFlow()

    val connection: StateFlow<ConnectionState> = socket.state

    private val _newOrders = MutableSharedFlow<String>(extraBufferCapacity = 16)

    /** Ids of orders that just arrived with `order:new` (for the animation and the sound). */
    val newOrders: SharedFlow<String> = _newOrders.asSharedFlow()

    init {
        scope.launch { socket.messages.collect(::apply) }
    }

    /** Asks the server to change the status. The board changes when the `order:status` event arrives. */
    suspend fun changeStatus(orderId: String, status: OrderStatus): Reply =
        socket.requestStatus(orderId, status)

    private fun apply(message: ServerMessage) {
        val event = when (message) {
            is ServerMessage.Sync -> BoardEvent.Synced(message.data.orders)
            is ServerMessage.OrderNew -> BoardEvent.OrderCreated(message.order)
            is ServerMessage.OrderStatusChanged -> BoardEvent.OrderStatusChanged(message.order)
            is ServerMessage.OrderLate -> BoardEvent.OrderLate(message.orderId, message.minutesLate)
            else -> return
        }
        var announce: String? = null
        _board.update { before ->
            val after = reduce(before, event)
            announce = (event as? BoardEvent.OrderCreated)?.order?.id
                ?.takeIf { it !in before.orders && it in after.orders }
            after
        }
        announce?.let { _newOrders.tryEmit(it) }
    }
}
