package com.gastroflow.watch.domain

import com.gastroflow.watch.data.protocol.Order
import com.gastroflow.watch.data.protocol.OrderReadyData
import com.gastroflow.watch.data.protocol.OrderStatus
import com.gastroflow.watch.data.protocol.TableRequest
import com.gastroflow.watch.data.protocol.TableRequestKind
import com.gastroflow.watch.data.protocol.TaskKind

/**
 * One thing the waiter has to do: pick up a ready order, or attend a table that asked for something.
 * The watch shows them one per screen.
 */
data class WatchTask(
    val kind: TaskKind,
    /** The `orderId` (`o-0007`) or the `tableRequestId` (`tr-0002`): what `task:accepted` sends. */
    val id: String,
    val table: Int,
    /** Orders: "2× Tacos al pastor, 1× Agua de horchata". Requests: the note ("" when there is none). */
    val summary: String = "",
    /** Only for requests: what the table asked for. */
    val request: TableRequestKind? = null,
    /** Orders only: the waiter said "voy" and now has to confirm the delivery. */
    val accepted: Boolean = false,
    /**
     * Since when the task waits, on the WATCH's clock (ms): live events use the moment they arrived,
     * so the order of the list never mixes two clocks. Only a `sync` (after a reconnection) uses the
     * server's `readyAt`, capped at "now" so a server clock ahead of the watch never sorts it last.
     */
    val since: Long,
) {
    val key: String get() = taskKey(kind, id)
}

fun taskKey(kind: TaskKind, id: String) = "${kind.name.lowercase()}:$id"

/** Everything the watch knows. The list is ordered oldest first: whoever waits longest goes first. */
data class TaskState(
    val waiterId: String? = null,
    val tasks: List<WatchTask> = emptyList(),
) {
    fun find(key: String): WatchTask? = tasks.firstOrNull { it.key == key }
}

/** Everything that can change the task list: server messages and the answers to our requests. */
sealed interface TaskEvent {
    /** A new session (another waiter, or the first start): nothing of the previous one applies. */
    data class SessionStarted(val waiterId: String) : TaskEvent

    /** The `sync` after registering: the waiter's active orders. Rebuilds the order tasks. */
    data class Synced(val orders: List<Order>, val now: Long) : TaskEvent

    data class OrderReady(val data: OrderReadyData, val now: Long) : TaskEvent

    /** `order:status`, which reaches EVERY client: only this waiter's orders matter. */
    data class OrderChanged(val order: Order, val now: Long) : TaskEvent

    data class TableRequested(val request: TableRequest, val now: Long) : TaskEvent

    /** The `ack` of `task:accepted`. */
    data class Accepted(val kind: TaskKind, val id: String) : TaskEvent

    /** The `ack` of `delivery:confirmed`. */
    data class Delivered(val orderId: String) : TaskEvent
}

/** Pure: the same state and event always give the same list. All the watch's logic lives here. */
fun reduce(state: TaskState, event: TaskEvent): TaskState = when (event) {
    is TaskEvent.SessionStarted ->
        if (event.waiterId == state.waiterId) state else TaskState(waiterId = event.waiterId)

    is TaskEvent.Synced -> {
        // The sync carries orders only: order tasks are rebuilt from it, requests are kept
        // (the server does not send them again). "Accepted" survives if the order is still ready.
        val previous = state.tasks.associateBy { it.key }
        val orders = event.orders
            .filter { it.status == OrderStatus.READY && it.waiterId == state.waiterId }
            .map { order ->
                val old = previous[taskKey(TaskKind.ORDER, order.id)]
                old?.copy(table = order.table, summary = summaryOf(order))
                    ?: orderTask(order, since = minOf(order.readyAt ?: event.now, event.now))
            }
        val requests = state.tasks.filter { it.kind == TaskKind.REQUEST }
        state.copy(tasks = (orders + requests).sortedBy { it.since })
    }

    is TaskEvent.OrderReady -> {
        val key = taskKey(TaskKind.ORDER, event.data.orderId)
        if (state.find(key) != null) {
            state
        } else {
            val task = WatchTask(TaskKind.ORDER, event.data.orderId, event.data.table, event.data.summary, since = event.now)
            state.add(task)
        }
    }

    is TaskEvent.OrderChanged -> {
        val order = event.order
        val key = taskKey(TaskKind.ORDER, order.id)
        when {
            order.waiterId != state.waiterId -> state
            order.status == OrderStatus.READY ->
                if (state.find(key) != null) state else state.add(orderTask(order, since = event.now))
            // Delivered (by this watch or another one of the same waiter), cancelled, or back in the kitchen.
            else -> state.remove(key)
        }
    }

    is TaskEvent.TableRequested -> {
        val request = event.request
        val key = taskKey(TaskKind.REQUEST, request.tableRequestId)
        if (state.find(key) != null) {
            state
        } else {
            state.add(
                WatchTask(
                    TaskKind.REQUEST, request.tableRequestId, request.table,
                    summary = request.note.trim(), request = request.kind, since = event.now,
                ),
            )
        }
    }

    is TaskEvent.Accepted -> {
        val key = taskKey(event.kind, event.id)
        when (event.kind) {
            // An order still has to be carried to the table: it stays, now "en camino".
            TaskKind.ORDER -> state.copy(tasks = state.tasks.map { if (it.key == key) it.copy(accepted = true) else it })
            // A request has no second step in PROTOCOL.md: accepting it is completing it.
            TaskKind.REQUEST -> state.remove(key)
        }
    }

    is TaskEvent.Delivered -> state.remove(taskKey(TaskKind.ORDER, event.orderId))
}

/** Same text the server puts in `order:ready`, so a task looks the same however it arrived. */
fun summaryOf(order: Order): String = order.items.joinToString(", ") { "${it.quantity}× ${it.name}" }

/** Tasks in [after] that were not in [before]: the ones that deserve a vibration. */
fun newTasks(before: TaskState, after: TaskState): List<WatchTask> {
    val known = before.tasks.mapTo(HashSet()) { it.key }
    return after.tasks.filter { it.key !in known }
}

private fun orderTask(order: Order, since: Long) =
    WatchTask(TaskKind.ORDER, order.id, order.table, summaryOf(order), since = since)

private fun TaskState.add(task: WatchTask) = copy(tasks = (tasks + task).sortedBy { it.since })

private fun TaskState.remove(key: String) =
    if (tasks.none { it.key == key }) this else copy(tasks = tasks.filterNot { it.key == key })
