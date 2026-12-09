package com.gastroflow.phone.data.repository

import com.gastroflow.phone.data.protocol.Bill
import com.gastroflow.phone.data.protocol.BillCreateData
import com.gastroflow.phone.data.protocol.BillPaidData
import com.gastroflow.phone.data.protocol.NewOrderData
import com.gastroflow.phone.data.protocol.Order
import com.gastroflow.phone.data.protocol.PaymentMethod
import com.gastroflow.phone.data.protocol.ProtocolCodec
import com.gastroflow.phone.data.protocol.ServerMessage
import com.gastroflow.phone.data.protocol.TableRequest
import com.gastroflow.phone.data.protocol.TableRequestData
import com.gastroflow.phone.data.protocol.TableRequestKind
import com.gastroflow.phone.data.ws.ConnectionState
import com.gastroflow.phone.data.ws.GastroSocket
import com.gastroflow.phone.data.ws.LocalError
import com.gastroflow.phone.data.ws.Reply
import com.gastroflow.phone.domain.Cart
import com.gastroflow.phone.domain.FloorEvent
import com.gastroflow.phone.domain.FloorState
import com.gastroflow.phone.domain.Notice
import com.gastroflow.phone.domain.orderNotice
import com.gastroflow.phone.domain.reduce
import com.gastroflow.phone.domain.taskNotice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How sending an order ended. */
sealed interface OrderResult {
    /** The server created it (or had it already: a retry with the same `clientOrderId`). */
    data class Sent(val order: Order) : OrderResult

    /** No connection or no answer: it waits in the outbox and goes again on reconnect. */
    data class Queued(val clientOrderId: String) : OrderResult

    /** The server said no (e.g. OUT_OF_STOCK). It leaves the outbox: retrying would fail the same way. */
    data class Rejected(val code: String, val message: String) : OrderResult
}

/** Something that happened to an order of the outbox while it was being re-sent on its own. */
data class OutboxEvent(val order: NewOrderData, val result: OrderResult)

/** Typed result of the requests that return a bill or a table request. */
sealed interface Result<out T> {
    data class Ok<T>(val value: T) : Result<T>
    data class Failed(val code: String, val message: String) : Result<Nothing>
}

/**
 * Keeps the dining room up to date from the server's messages, and sends the waiter's requests.
 * The UI only reads [floor], [connection] and [notices].
 */
class FloorRepository(
    private val socket: GastroSocket,
    outboxStore: OutboxStore,
    private val scope: CoroutineScope,
    private val newClientOrderId: suspend () -> String,
) {
    private val _floor = MutableStateFlow(FloorState())
    val floor: StateFlow<FloorState> = _floor.asStateFlow()

    val connection: StateFlow<ConnectionState> = socket.state

    private val outbox = OrderOutbox(outboxStore)

    /** Orders waiting for their `ack` (shown as "Por enviar" in the table detail). */
    val pendingOrders: StateFlow<List<NewOrderData>> = outbox.pending

    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 16)
    val notices: SharedFlow<Notice> = _notices.asSharedFlow()

    private val _outboxEvents = MutableSharedFlow<OutboxEvent>(extraBufferCapacity = 16)

    /** Results of the automatic re-sends after a reconnect. */
    val outboxEvents: SharedFlow<OutboxEvent> = _outboxEvents.asSharedFlow()

    /** The waiter of this phone: notices are only for their orders. */
    @Volatile var waiterId: String = ""

    private val sendLock = Mutex()

    init {
        scope.launch { outbox.load() }
        scope.launch { socket.messages.collect(::apply) }
    }

    /** Forgets everything (the waiter changed). The next `sync` fills it again. */
    fun reset() {
        _floor.value = FloorState()
    }

    // ---- Orders ----

    /**
     * Sends the cart as a new order. The order enters the outbox BEFORE it is sent, with a new
     * `clientOrderId`; if the answer does not arrive it stays there and [flushOutbox] retries it.
     */
    suspend fun sendOrder(cart: Cart): OrderResult {
        val order = cart.toNewOrder(newClientOrderId())
        outbox.add(order)
        return deliver(order)
    }

    /** Sends again every order that has no `ack`, each with its ORIGINAL `clientOrderId`. */
    suspend fun flushOutbox() {
        outbox.load()
        for (order in outbox.snapshot()) {
            val result = deliver(order)
            if (result is OrderResult.Queued) return // the connection dropped again: wait for the next one
            _outboxEvents.tryEmit(OutboxEvent(order, result))
        }
    }

    private suspend fun deliver(order: NewOrderData): OrderResult = sendLock.withLock {
        if (outbox.snapshot().none { it.clientOrderId == order.clientOrderId }) {
            // Another call (the reconnect flush) already delivered it while we waited for the lock.
            val known = _floor.value.orders.values.firstOrNull { it.clientOrderId == order.clientOrderId }
            return if (known != null) OrderResult.Sent(known) else OrderResult.Queued(order.clientOrderId)
        }
        when (val reply = socket.request { ProtocolCodec.encodeNewOrder(it, order) }) {
            is Reply.Ok -> {
                val created = reply.data.order
                // First on the floor, then out of the outbox: the order is never invisible.
                if (created != null) applyEvent(FloorEvent.OrderUpdated(created))
                outbox.remove(order.clientOrderId)
                if (created != null) OrderResult.Sent(created) else OrderResult.Queued(order.clientOrderId)
            }
            is Reply.Failed -> {
                if (LocalError.isLocal(reply.code)) {
                    OrderResult.Queued(order.clientOrderId)
                } else {
                    outbox.remove(order.clientOrderId)
                    OrderResult.Rejected(reply.code, reply.message)
                }
            }
        }
    }

    // ---- Tables and bills ----

    suspend fun requestForTable(table: Int, kind: TableRequestKind, note: String = ""): Result<TableRequest> {
        val reply = socket.request { ProtocolCodec.encodeTableRequest(it, TableRequestData(table, kind, note)) }
        return reply.toResult { it.tableRequest }
    }

    /** Creates the bill, or recalculates it with the same id if the table already has an open one. */
    suspend fun createBill(table: Int, tipPercent: Int, splitBetween: Int): Result<Bill> {
        val reply = socket.request { ProtocolCodec.encodeBillCreate(it, BillCreateData(table, tipPercent, splitBetween)) }
        return reply.toResult { it.bill }.also { if (it is Result.Ok) applyEvent(FloorEvent.BillUpdated(it.value)) }
    }

    suspend fun payBill(billId: String, method: PaymentMethod): Result<Bill> {
        val reply = socket.request { ProtocolCodec.encodeBillPaid(it, BillPaidData(billId, method)) }
        return reply.toResult { it.bill }.also { if (it is Result.Ok) applyEvent(FloorEvent.BillUpdated(it.value)) }
    }

    private fun <T> Reply.toResult(pick: (com.gastroflow.phone.data.protocol.AckData) -> T?): Result<T> = when (this) {
        is Reply.Ok -> pick(data)?.let { Result.Ok(it) } ?: Result.Failed("INVALID_MESSAGE", "Respuesta incompleta")
        is Reply.Failed -> Result.Failed(code, message)
    }

    // ---- Incoming messages ----

    private fun apply(message: ServerMessage) {
        when (message) {
            is ServerMessage.Sync -> {
                applyEvent(FloorEvent.Synced(message.data))
                // Only now, with the fresh floor applied, re-send what has no ack. If the retry went
                // first, this sync (older than the order) could erase the order it just created.
                scope.launch { flushOutbox() }
            }
            is ServerMessage.OrderStatusChanged -> applyEvent(FloorEvent.OrderUpdated(message.order))
            is ServerMessage.TableStatusChanged -> applyEvent(FloorEvent.TableChanged(message.table))
            is ServerMessage.InventoryDepleted -> applyEvent(FloorEvent.InventoryDepleted(message.dishIds))
            is ServerMessage.TaskAccepted -> taskNotice(message.task, waiterId)?.let { _notices.tryEmit(it) }
            else -> Unit
        }
    }

    private fun applyEvent(event: FloorEvent) {
        var notice: Notice? = null
        _floor.update { before ->
            val after = reduce(before, event)
            notice = (event as? FloorEvent.OrderUpdated)?.let { orderNotice(before, after, it.order, waiterId) }
            after
        }
        notice?.let { _notices.tryEmit(it) }
    }
}
