package com.gastroflow.tv.ui

import com.gastroflow.tv.data.protocol.Order
import com.gastroflow.tv.data.protocol.OrderItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** `mm:ss`, with minutes above 59 kept as minutes (`75:03`). */
fun formatElapsed(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm:ss")

fun formatClock(nowMillis: Long): String =
    clockFormat.format(Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()))

fun formatItem(item: OrderItem): String = "${item.quantity}× ${item.name}"

/** How full the estimated time is: 0.5 = half used, above 1.0 = over the estimate. */
fun timeProgress(elapsedMillis: Long, order: Order): Float {
    val estimate = order.estimatedMinutes * 60_000L
    return if (estimate <= 0) 0f else elapsedMillis.toFloat() / estimate
}
