package com.gastroflow.phone.domain

import com.gastroflow.phone.data.protocol.AcceptedTask
import com.gastroflow.phone.data.protocol.Order
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.TaskKind

enum class NoticeKind { READY, DELIVERED, TASK_ACCEPTED }

/** A short notice for the snackbar. */
data class Notice(val kind: NoticeKind, val table: Int, val text: String)

/**
 * The notice for an `order:status`, or null. Only for MY orders, and only when the status really
 * moved to `ready` or `delivered` (a repeated event does not notify twice).
 */
fun orderNotice(before: FloorState, after: FloorState, order: Order, waiterId: String): Notice? {
    if (order.waiterId != waiterId) return null
    val was = before.orders[order.id]?.status
    val now = after.orders[order.id]?.status ?: return null
    if (was == now) return null
    return when (now) {
        OrderStatus.READY -> Notice(NoticeKind.READY, order.table, "Mesa ${order.table}: listo para servir")
        OrderStatus.DELIVERED -> Notice(NoticeKind.DELIVERED, order.table, "Mesa ${order.table}: pedido entregado")
        else -> null
    }
}

/** The notice for `task:accepted`. The server only sends it to the phones of the same waiter. */
fun taskNotice(task: AcceptedTask, waiterId: String): Notice? {
    if (task.waiterId != waiterId) return null
    val text = when (task.kind) {
        TaskKind.ORDER -> "Tu reloj va por el pedido de la mesa ${task.table}"
        TaskKind.REQUEST -> "Tu reloj atiende la solicitud de la mesa ${task.table}"
    }
    return Notice(NoticeKind.TASK_ACCEPTED, task.table, text)
}
