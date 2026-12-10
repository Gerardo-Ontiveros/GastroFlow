package com.gastroflow.phone.domain

import com.gastroflow.phone.data.protocol.Bill
import com.gastroflow.phone.data.protocol.Dish
import com.gastroflow.phone.data.protocol.Order
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.SyncData
import com.gastroflow.phone.data.protocol.Table
import com.gastroflow.phone.data.protocol.TableStatus

/**
 * What the waiter's phone knows about the dining room.
 *
 * @property orders every order the phone has seen, by id. Finished ones (delivered, cancelled) stay
 *   while their table is occupied, so the table detail can show the whole visit.
 * @property depleted ids of the dishes that are NOT available right now.
 * @property bills the last bill of each table, by table number.
 * @property synced true after the first `sync`: before it the screens show "Conectando…" instead of
 *   an empty state.
 */
data class FloorState(
    val orders: Map<String, Order> = emptyMap(),
    val tables: Map<Int, Table> = emptyMap(),
    val menu: List<Dish> = emptyList(),
    val depleted: Set<String> = emptySet(),
    val bills: Map<Int, Bill> = emptyMap(),
    val synced: Boolean = false,
)

/** The events of PROTOCOL.md that change the floor. */
sealed interface FloorEvent {
    data class Synced(val data: SyncData) : FloorEvent

    /** `order:status`, or the `ack` of our own `order:new` (the server does not echo it to phones). */
    data class OrderUpdated(val order: Order) : FloorEvent
    data class TableChanged(val table: Table) : FloorEvent

    /** The FULL list of unavailable dishes: it replaces the previous one. */
    data class InventoryDepleted(val dishIds: List<String>) : FloorEvent

    /** The `ack` of `bill:create` or `bill:paid`. */
    data class BillUpdated(val bill: Bill) : FloorEvent
}

private fun rank(status: OrderStatus): Int = when (status) {
    OrderStatus.PENDING -> 0
    OrderStatus.PREPARING -> 1
    OrderStatus.READY -> 2
    OrderStatus.DELIVERED, OrderStatus.CANCELLED -> 3
}

fun isFinished(status: OrderStatus) = status == OrderStatus.DELIVERED || status == OrderStatus.CANCELLED

/**
 * Pure floor update: the same state and event always give the same result.
 *
 * - `sync` replaces tables and menu. It only brings MY active orders, so the orders the phone already
 *   knew (delivered ones, or other waiters') are kept while their table is still occupied.
 *   Availability starts from `available` of the menu.
 * - `order:status` is an upsert. An order never goes back to an earlier status, and a finished order
 *   does not change any more.
 * - `table:status` with `free` means the customers left: that table's orders and open bill are dropped.
 * - `inventory:depleted` replaces the list (an empty list means everything is available again).
 */
fun reduce(state: FloorState, event: FloorEvent): FloorState = when (event) {
    is FloorEvent.Synced -> {
        val tables = event.data.tables.associateBy { it.number }
        val occupied = { table: Int -> tables[table]?.let { it.status != TableStatus.FREE } ?: false }
        val fresh = event.data.orders.associateBy { it.id }
        val kept = state.orders.filter { (id, order) -> id !in fresh && occupied(order.table) }
        FloorState(
            orders = kept + fresh,
            tables = tables,
            menu = event.data.menu,
            depleted = event.data.menu.filterNot { it.available }.map { it.id }.toSet(),
            bills = state.bills.filterKeys(occupied),
            synced = true,
        )
    }
    is FloorEvent.OrderUpdated -> upsert(state, event.order)
    is FloorEvent.TableChanged -> {
        val table = event.table
        if (table.status == TableStatus.FREE) {
            state.copy(
                tables = state.tables + (table.number to table),
                orders = state.orders.filterValues { it.table != table.number },
                bills = state.bills.filter { (number, bill) -> number != table.number || bill.paid },
            )
        } else {
            state.copy(tables = state.tables + (table.number to table))
        }
    }
    is FloorEvent.InventoryDepleted -> state.copy(depleted = event.dishIds.toSet())
    is FloorEvent.BillUpdated -> state.copy(bills = state.bills + (event.bill.table to event.bill))
}

private fun upsert(state: FloorState, incoming: Order): FloorState {
    val current = state.orders[incoming.id]
    if (current != null) {
        if (isFinished(current.status)) return state
        if (rank(incoming.status) < rank(current.status)) return state
    } else if (isFinished(incoming.status) && state.tables[incoming.table]?.status == TableStatus.FREE) {
        // A late event about a visit that already paid and left: nothing to show.
        return state
    }
    return state.copy(orders = state.orders + (incoming.id to incoming))
}

// ---- Reading the state ----

fun FloorState.isAvailable(dish: Dish): Boolean = dish.id !in depleted

fun FloorState.dish(id: String): Dish? = menu.firstOrNull { it.id == id }

/** Tables 1..8 in order. */
fun FloorState.sortedTables(): List<Table> = tables.values.sortedBy { it.number }

/** The orders of one visit: newest first, cancelled ones last. */
fun FloorState.ordersFor(table: Int): List<Order> = orders.values
    .filter { it.table == table }
    .sortedWith(compareBy<Order> { it.status == OrderStatus.CANCELLED }.thenByDescending { it.createdAt }.thenBy { it.id })

/** The open (unpaid) bill of a table, if there is one. */
fun FloorState.openBill(table: Int): Bill? = bills[table]?.takeIf { !it.paid }

/** The menu grouped by category, keeping the server's order. */
fun FloorState.menuByCategory(): List<Pair<String, List<Dish>>> =
    menu.groupBy { it.category }.toList()

/**
 * What this waiter may do at a table. Mirrors the server's rules (PROTOCOL.md, "Reglas del ciclo de la mesa")
 * so the screen does not offer what the server would refuse.
 *
 * @property reason why something is off, in words for the waiter; null when everything is allowed.
 */
data class TableAccess(
    val canOrder: Boolean,
    val canRequest: Boolean,
    val canBill: Boolean,
    val reason: String? = null,
)

/**
 * - A table served by ANOTHER waiter: nothing (only its waiter takes orders, sends requests and bills).
 * - A free table: anyone may take the first order; no requests, no bill yet.
 * - My table: the bill only once every order was delivered (or cancelled), counting the orders still
 *   waiting in the outbox (`queued`).
 */
fun FloorState.accessTo(number: Int, me: String, queued: Int = 0): TableAccess {
    val table = tables[number]
    val owner = table?.waiterId
    if (owner != null && owner != me) {
        return TableAccess(canOrder = false, canRequest = false, canBill = false, reason = "La atiende ${waiterName(owner)}")
    }
    if (table == null || table.status == TableStatus.FREE) {
        return TableAccess(canOrder = true, canRequest = false, canBill = false)
    }
    val orders = ordersFor(number)
    val toDeliver = orders.count { !isFinished(it.status) } + queued
    val delivered = orders.any { it.status == OrderStatus.DELIVERED }
    val reason = when {
        toDeliver == 1 -> "Falta 1 pedido por entregar antes de cobrar"
        toDeliver > 1 -> "Faltan $toDeliver pedidos por entregar antes de cobrar"
        else -> null
    }
    return TableAccess(canOrder = true, canRequest = true, canBill = toDeliver == 0 && delivered, reason = reason)
}
