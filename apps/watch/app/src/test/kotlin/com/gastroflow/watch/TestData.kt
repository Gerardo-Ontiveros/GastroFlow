package com.gastroflow.watch

import com.gastroflow.watch.data.protocol.Order
import com.gastroflow.watch.data.protocol.OrderItem
import com.gastroflow.watch.data.protocol.OrderStatus

/** An order exactly as the server sends it (PROTOCOL.md, section 5). */
fun orderJson(
    id: String = "o-0007",
    table: Int = 4,
    waiterId: String = "waiter-1",
    status: String = "ready",
    readyAt: Long? = 1_733_700_900_000,
): String = """
    {"id":"$id","clientOrderId":"phone-1-1733700000000-3","table":$table,"waiterId":"$waiterId",
     "items":[{"dishId":"tacos_pastor","name":"Tacos al pastor","quantity":2,"notes":"sin cebolla"},
              {"dishId":"agua_horchata","name":"Agua de horchata","quantity":1,"notes":null}],
     "priority":"normal","status":"$status","createdAt":1733700000000,"startedAt":1733700300000,
     "readyAt":${readyAt ?: "null"},"deliveredAt":null,"estimatedMinutes":15}
""".trimIndent()

fun order(
    id: String = "o-0007",
    table: Int = 4,
    waiterId: String = "waiter-1",
    status: OrderStatus = OrderStatus.READY,
    readyAt: Long? = 1_000,
) = Order(
    id = id,
    table = table,
    waiterId = waiterId,
    items = listOf(OrderItem("tacos_pastor", "Tacos al pastor", 2), OrderItem("agua_horchata", "Agua de horchata", 1)),
    status = status,
    readyAt = readyAt,
)

const val SUMMARY = "2× Tacos al pastor, 1× Agua de horchata"
