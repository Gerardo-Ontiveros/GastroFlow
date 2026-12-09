package com.gastroflow.tv.data.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Models of PROTOCOL.md, section 5. Field names match the JSON exactly. */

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
    val clientOrderId: String,
    val table: Int,
    val waiterId: String,
    val items: List<OrderItem>,
    val priority: Priority,
    val status: OrderStatus,
    val createdAt: Long,
    val startedAt: Long? = null,
    val readyAt: Long? = null,
    val deliveredAt: Long? = null,
    val estimatedMinutes: Int,
)

/** `Table.status` values: "free" | "occupied" | "awaiting_bill". */
@Serializable
data class Table(
    val number: Int,
    val capacity: Int,
    val status: String,
    val waiterId: String? = null,
)

/** Only the fields the TV reads. The `menu` of the sync is for phones, so it is ignored. */
@Serializable
data class Dish(
    val id: String,
    val name: String,
    val available: Boolean = true,
)
