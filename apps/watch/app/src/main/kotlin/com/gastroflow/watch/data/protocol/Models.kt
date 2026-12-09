package com.gastroflow.watch.data.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Models of PROTOCOL.md, section 5, that reach the watch. Field names match the JSON exactly.
 * The watch never sees money, tables or the menu: the `sync` gives it only `orders`.
 */

@Serializable
enum class OrderStatus {
    @SerialName("pending") PENDING,
    @SerialName("preparing") PREPARING,
    @SerialName("ready") READY,
    @SerialName("delivered") DELIVERED,
    @SerialName("cancelled") CANCELLED,
}

@Serializable
enum class Priority {
    @SerialName("normal") NORMAL,
    @SerialName("high") HIGH,
}

@Serializable
data class OrderItem(
    val dishId: String,
    val name: String,
    val quantity: Int,
    val notes: String? = null,
)

@Serializable
data class Order(
    val id: String,
    val clientOrderId: String = "",
    val table: Int,
    val waiterId: String,
    val items: List<OrderItem> = emptyList(),
    val priority: Priority = Priority.NORMAL,
    val status: OrderStatus,
    val createdAt: Long = 0,
    val startedAt: Long? = null,
    val readyAt: Long? = null,
    val deliveredAt: Long? = null,
    val estimatedMinutes: Int = 0,
)

@Serializable
enum class TableRequestKind {
    @SerialName("bill") BILL,
    @SerialName("waiter") WAITER,
    @SerialName("cutlery") CUTLERY,
    @SerialName("other") OTHER,
}

/**
 * `data` of `table:request` as the WATCH receives it: with its own id (PROTOCOL.md, section 4).
 * `createdAt` is in the SERVER clock; null from servers older than block B3.
 */
@Serializable
data class TableRequest(
    val tableRequestId: String,
    val table: Int,
    val kind: TableRequestKind,
    val note: String = "",
    val createdAt: Long? = null,
)

@Serializable
enum class TableStatus {
    @SerialName("free") FREE,
    @SerialName("occupied") OCCUPIED,
    @SerialName("awaiting_bill") AWAITING_BILL,
}

/** A table, as in `table:status`. The watch only needs to know when one is freed (paid). */
@Serializable
data class Table(
    val number: Int,
    val status: TableStatus,
    val capacity: Int = 0,
    val waiterId: String? = null,
)

/** What `task:accepted` accepts: going for a ready order, or attending a table request. */
@Serializable
enum class TaskKind {
    @SerialName("order") ORDER,
    @SerialName("request") REQUEST,
}

@Serializable
data class AcceptedTask(
    val kind: TaskKind,
    val id: String,
    val table: Int,
    val waiterId: String,
    val acceptedAt: Long,
)
