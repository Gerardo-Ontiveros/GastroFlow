package com.gastroflow.tv.domain

import com.gastroflow.tv.data.protocol.Order
import com.gastroflow.tv.data.protocol.OrderStatus
import com.gastroflow.tv.data.protocol.Priority

/**
 * What the kitchen board knows. Only active orders (pending, preparing, ready) live in [orders].
 *
 * @property late minutes of delay announced by `order:late`, by order id.
 * @property closed ids of orders that already left the board (delivered or cancelled). It stops a
 *   late `order:new` or `order:status` from bringing a finished order back.
 */
data class BoardState(
    val orders: Map<String, Order> = emptyMap(),
    val late: Map<String, Int> = emptyMap(),
    val closed: Set<String> = emptySet(),
)

/** The events of PROTOCOL.md that change the board. */
sealed interface BoardEvent {
    data class Synced(val orders: List<Order>) : BoardEvent
    data class OrderCreated(val order: Order) : BoardEvent
    data class OrderStatusChanged(val order: Order) : BoardEvent
    data class OrderLate(val orderId: String, val minutesLate: Int) : BoardEvent
}

/** Transitions allowed by the server (`TRANSITIONS` in `server/src/orders/model.ts`). */
fun canTransition(from: OrderStatus, to: OrderStatus): Boolean = when (from) {
    OrderStatus.PENDING -> to == OrderStatus.PREPARING || to == OrderStatus.CANCELLED
    OrderStatus.PREPARING -> to == OrderStatus.READY
    OrderStatus.READY -> to == OrderStatus.DELIVERED
    OrderStatus.DELIVERED, OrderStatus.CANCELLED -> false
}

private fun rank(status: OrderStatus): Int = when (status) {
    OrderStatus.PENDING -> 0
    OrderStatus.PREPARING -> 1
    OrderStatus.READY -> 2
    OrderStatus.DELIVERED, OrderStatus.CANCELLED -> 3
}

private fun isFinished(status: OrderStatus) =
    status == OrderStatus.DELIVERED || status == OrderStatus.CANCELLED

/**
 * Pure board update: the same state and event always give the same result.
 *
 * - `sync` replaces every order. Late marks survive only for orders that are still in `preparing`,
 *   because the server announces `order:late` once and does not repeat it after a reconnect.
 * - `order:new` and `order:status` carry the whole order, so both are an "upsert". An order never
 *   goes back to an earlier status: if `order:status` arrives before `order:new`, the late
 *   `order:new` (still `pending`) is ignored.
 * - `delivered` and `cancelled` orders leave the board.
 */
fun reduce(state: BoardState, event: BoardEvent): BoardState = when (event) {
    is BoardEvent.Synced -> {
        val active = event.orders.filterNot { isFinished(it.status) }.associateBy { it.id }
        BoardState(
            orders = active,
            late = state.late.filterKeys { active[it]?.status == OrderStatus.PREPARING },
            closed = emptySet(),
        )
    }
    is BoardEvent.OrderCreated -> upsert(state, event.order)
    is BoardEvent.OrderStatusChanged -> upsert(state, event.order)
    is BoardEvent.OrderLate -> {
        val order = state.orders[event.orderId]
        // The warning can arrive before the order does; keep it unless the order already finished.
        if (event.orderId in state.closed || (order != null && order.status != OrderStatus.PREPARING)) {
            state
        } else {
            state.copy(late = state.late + (event.orderId to event.minutesLate))
        }
    }
}

private fun upsert(state: BoardState, incoming: Order): BoardState {
    val id = incoming.id
    if (id in state.closed) return state
    if (isFinished(incoming.status)) {
        return BoardState(
            orders = state.orders - id,
            late = state.late - id,
            closed = state.closed + id,
        )
    }
    val current = state.orders[id]
    if (current != null && rank(incoming.status) < rank(current.status)) return state
    val late = if (incoming.status == OrderStatus.PREPARING) state.late else state.late - id
    return state.copy(orders = state.orders + (id to incoming), late = late)
}

// ---- Columns ----

/** Queue order: `high` priority first, then oldest first (same rule as the server). */
val queueOrder: Comparator<Order> =
    compareBy<Order> { if (it.priority == Priority.HIGH) 0 else 1 }
        .thenBy { it.createdAt }
        .thenBy { it.id }

/** Ready column: the one that has waited longest first. */
val readyOrder: Comparator<Order> =
    compareBy<Order> { it.readyAt ?: Long.MAX_VALUE }.thenBy { it.id }

data class BoardColumns(
    val pending: List<Order>,
    val preparing: List<Order>,
    val ready: List<Order>,
)

fun BoardState.columns(): BoardColumns {
    val all = orders.values
    return BoardColumns(
        pending = all.filter { it.status == OrderStatus.PENDING }.sortedWith(queueOrder),
        preparing = all.filter { it.status == OrderStatus.PREPARING }.sortedWith(queueOrder),
        ready = all.filter { it.status == OrderStatus.READY }.sortedWith(readyOrder),
    )
}

// ---- Actions for the dialog ----

enum class OrderAction(val target: OrderStatus, val label: String) {
    START(OrderStatus.PREPARING, "Empezar a preparar"),
    MARK_READY(OrderStatus.READY, "Marcar como listo"),
    CANCEL(OrderStatus.CANCELLED, "Cancelar"),
}

/**
 * Actions the kitchen can take. `ready` has none: the waiter's watch confirms the delivery.
 * Each action is checked with [canTransition] so the UI never offers what the server rejects.
 */
fun actionsFor(status: OrderStatus): List<OrderAction> =
    OrderAction.entries.filter { it.target != OrderStatus.DELIVERED && canTransition(status, it.target) }

// ---- Time ----

/** The moment the timer counts from: creation while `pending`, start while `preparing`. */
fun timerStart(order: Order): Long? = when (order.status) {
    OrderStatus.PENDING -> order.createdAt
    OrderStatus.PREPARING -> order.startedAt ?: order.createdAt
    else -> null
}

/** Milliseconds on the timer, never negative (TV and server clocks can differ a little). */
fun elapsedMillis(order: Order, now: Long): Long? = timerStart(order)?.let { (now - it).coerceAtLeast(0) }
