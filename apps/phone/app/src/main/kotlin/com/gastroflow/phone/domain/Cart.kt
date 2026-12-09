package com.gastroflow.phone.domain

import com.gastroflow.phone.data.protocol.Dish
import com.gastroflow.phone.data.protocol.NewOrderData
import com.gastroflow.phone.data.protocol.NewOrderItem
import com.gastroflow.phone.data.protocol.Priority

const val MAX_QUANTITY = 20
const val MAX_NOTES = 120

/** One dish in the cart, with its own notes ("sin cebolla"). */
data class CartLine(
    val dishId: String,
    val quantity: Int,
    val notes: String = "",
)

/** The order being built for one table. Immutable: every change returns a new cart. */
data class Cart(
    val table: Int,
    val lines: List<CartLine> = emptyList(),
    val priority: Priority = Priority.NORMAL,
) {
    val isEmpty: Boolean get() = lines.isEmpty()

    /** Number of portions (2 tacos + 1 agua = 3). */
    val itemCount: Int get() = lines.sumOf { it.quantity }

    fun quantityOf(dishId: String): Int = lines.firstOrNull { it.dishId == dishId }?.quantity ?: 0

    /** Adds one portion; a dish that is already in the cart just grows. */
    fun add(dishId: String): Cart =
        if (lines.any { it.dishId == dishId }) setQuantity(dishId, quantityOf(dishId) + 1)
        else copy(lines = lines + CartLine(dishId, 1))

    /** Sets the quantity, between 0 (removes the line) and [MAX_QUANTITY]. */
    fun setQuantity(dishId: String, quantity: Int): Cart {
        if (quantity <= 0) return remove(dishId)
        val clamped = quantity.coerceAtMost(MAX_QUANTITY)
        return copy(lines = lines.map { if (it.dishId == dishId) it.copy(quantity = clamped) else it })
    }

    fun remove(dishId: String): Cart = copy(lines = lines.filterNot { it.dishId == dishId })

    fun setNotes(dishId: String, notes: String): Cart =
        copy(lines = lines.map { if (it.dishId == dishId) it.copy(notes = notes.take(MAX_NOTES)) else it })

    fun withPriority(priority: Priority): Cart = copy(priority = priority)

    /** The `data` of `order:new`. Blank notes are not sent. */
    fun toNewOrder(clientOrderId: String): NewOrderData = NewOrderData(
        clientOrderId = clientOrderId,
        table = table,
        priority = priority,
        items = lines.map { NewOrderItem(it.dishId, it.quantity, it.notes.trim().ifEmpty { null }) },
    )
}

/** Price of one line in cents (0 if the dish is not on the menu any more). */
fun CartLine.amount(menu: Map<String, Dish>): Long = (menu[dishId]?.price ?: 0L) * quantity

/** Total of the cart in cents. Integer math: no cent is ever lost to rounding. */
fun Cart.total(menu: Map<String, Dish>): Long = lines.sumOf { it.amount(menu) }

/** Lines whose dish ran out after it was added. */
fun Cart.unavailableLines(depleted: Set<String>): List<CartLine> = lines.filter { it.dishId in depleted }
