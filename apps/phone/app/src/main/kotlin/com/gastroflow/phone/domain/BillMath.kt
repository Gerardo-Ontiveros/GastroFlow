package com.gastroflow.phone.domain

/** Tip buttons of the bill screen, in percent. */
val TIP_OPTIONS = listOf(0, 10, 15, 20)

/** PROTOCOL.md: `tipPercent` 0–30 and `splitBetween` 1–10. */
const val MAX_TIP_PERCENT = 30
val SPLIT_RANGE = 1..10

/** A custom tip typed by the waiter: whole percent, 0–30. Null when it is not valid. */
fun parseTipPercent(text: String): Int? =
    text.trim().removeSuffix("%").trim().toIntOrNull()?.takeIf { it in 0..MAX_TIP_PERCENT }

/** Same math as the server (`bill:create`), to preview the numbers before the `ack` arrives. */
data class BillEstimate(val subtotal: Long, val tip: Long, val total: Long, val perPerson: Long)

fun estimateBill(subtotal: Long, tipPercent: Int, splitBetween: Int): BillEstimate {
    // tip = subtotal × % / 100, rounded to the nearest cent (half up), as Math.round in the server.
    val tip = (subtotal * tipPercent + 50) / 100
    val total = subtotal + tip
    val split = splitBetween.coerceIn(SPLIT_RANGE)
    // perPerson is rounded UP: nobody pays less than their share.
    val perPerson = (total + split - 1) / split
    return BillEstimate(subtotal, tip, total, perPerson)
}
