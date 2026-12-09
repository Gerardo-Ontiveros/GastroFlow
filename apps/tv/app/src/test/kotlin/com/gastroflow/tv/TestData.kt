package com.gastroflow.tv

import com.gastroflow.tv.data.protocol.Order
import com.gastroflow.tv.data.protocol.OrderItem
import com.gastroflow.tv.data.protocol.OrderStatus
import com.gastroflow.tv.data.protocol.Priority

fun order(
    id: String,
    status: OrderStatus = OrderStatus.PENDING,
    priority: Priority = Priority.NORMAL,
    createdAt: Long = 1_000,
    startedAt: Long? = null,
    readyAt: Long? = null,
    estimatedMinutes: Int = 15,
) = Order(
    id = id,
    clientOrderId = "phone-1-$id",
    table = 4,
    waiterId = "waiter-1",
    items = listOf(OrderItem("burger", "Burger", 2, "no onion")),
    priority = priority,
    status = status,
    createdAt = createdAt,
    startedAt = startedAt,
    readyAt = readyAt,
    estimatedMinutes = estimatedMinutes,
)

/** The `Order` example of PROTOCOL.md, section 5. */
const val ORDER_JSON = """{
  "id": "o-0007",
  "clientOrderId": "phone-1-1733700000000-3",
  "table": 4,
  "waiterId": "waiter-1",
  "items": [
    { "dishId": "burger", "name": "Burger", "quantity": 2, "notes": "no onion" }
  ],
  "priority": "normal",
  "status": "pending",
  "createdAt": 1733700000000,
  "startedAt": null,
  "readyAt": null,
  "deliveredAt": null,
  "estimatedMinutes": 15
}"""
