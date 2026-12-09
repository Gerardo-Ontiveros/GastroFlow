package com.gastroflow.phone.data.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Models of PROTOCOL.md, section 5. Field names match the JSON exactly. Money is always in cents. */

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

@Serializable
enum class TableStatus {
    @SerialName("free") FREE,
    @SerialName("occupied") OCCUPIED,
    @SerialName("awaiting_bill") AWAITING_BILL,
}

@Serializable
data class Table(
    val number: Int,
    val capacity: Int,
    val status: TableStatus,
    /** The waiter serving the table; `null` while it is free. */
    val waiterId: String? = null,
)

@Serializable
data class Dish(
    val id: String,
    val name: String,
    val category: String,
    /** Cents. */
    val price: Long,
    /** File name inside `assets/menu/`, e.g. `tacos_pastor.jpg`. */
    val photo: String = "",
    /** How much ONE portion uses of each ingredient. */
    val ingredients: Map<String, Int> = emptyMap(),
    val allergens: List<String> = emptyList(),
    val prepTimeMinutes: Int = 0,
    val available: Boolean = true,
)

@Serializable
data class BillLine(
    val description: String,
    val quantity: Int,
    val unitPrice: Long,
    val amount: Long,
)

@Serializable
enum class PaymentMethod {
    @SerialName("cash") CASH,
    @SerialName("card") CARD,
}

@Serializable
data class Bill(
    val id: String,
    val table: Int,
    val lines: List<BillLine>,
    val subtotal: Long,
    val tip: Long,
    val total: Long,
    /** `total / splitBetween`, rounded UP to the cent by the server. */
    val perPerson: Long,
    val tipPercent: Int,
    val splitBetween: Int,
    val paid: Boolean,
    val method: PaymentMethod? = null,
    val createdAt: Long,
    val paidAt: Long? = null,
)

@Serializable
enum class TableRequestKind {
    @SerialName("bill") BILL,
    @SerialName("waiter") WAITER,
    @SerialName("cutlery") CUTLERY,
    @SerialName("other") OTHER,
}

@Serializable
data class TableRequest(
    val tableRequestId: String,
    val table: Int,
    val kind: TableRequestKind,
    val note: String = "",
)

@Serializable
enum class TaskKind {
    @SerialName("order") ORDER,
    @SerialName("request") REQUEST,
}

/** A task the waiter's watch accepted (`task:accepted`, Server → Phone). */
@Serializable
data class AcceptedTask(
    val kind: TaskKind,
    val id: String,
    val table: Int,
    val waiterId: String,
    val acceptedAt: Long,
)
