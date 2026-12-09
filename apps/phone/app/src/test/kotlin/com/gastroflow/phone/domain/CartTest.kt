package com.gastroflow.phone.domain

import com.gastroflow.phone.MENU_BY_ID
import com.gastroflow.phone.data.protocol.NewOrderItem
import com.gastroflow.phone.data.protocol.Priority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CartTest {
    private val empty = Cart(table = 4)

    @Test
    fun `adding the same dish twice grows one line`() {
        val cart = empty.add("tacos_pastor").add("tacos_pastor").add("agua_horchata")
        assertEquals(2, cart.lines.size)
        assertEquals(2, cart.quantityOf("tacos_pastor"))
        assertEquals(3, cart.itemCount)
    }

    @Test
    fun `quantity zero removes, and the top is 20 like the server`() {
        val cart = empty.add("tacos_pastor")
        assertTrue(cart.setQuantity("tacos_pastor", 0).isEmpty)
        assertEquals(MAX_QUANTITY, cart.setQuantity("tacos_pastor", 99).quantityOf("tacos_pastor"))
    }

    @Test
    fun `total is the sum of price times quantity, in cents`() {
        val cart = empty.add("tacos_pastor").add("tacos_pastor").add("agua_horchata").add("pozole_rojo")
        // 2 × 9500 + 4000 + 14500
        assertEquals(37_500L, cart.total(MENU_BY_ID))
        assertEquals(19_000L, cart.lines.first().amount(MENU_BY_ID))
    }

    @Test
    fun `a dish that left the menu counts zero`() {
        assertEquals(0L, empty.add("burger").total(MENU_BY_ID))
    }

    @Test
    fun `notes are per line, trimmed, and not sent when blank`() {
        val cart = empty.add("tacos_pastor").add("agua_horchata")
            .setNotes("tacos_pastor", "  sin cebolla ")
            .setNotes("agua_horchata", "   ")
            .withPriority(Priority.HIGH)
        val order = cart.toNewOrder("phone-1-1-1")
        assertEquals("phone-1-1-1", order.clientOrderId)
        assertEquals(4, order.table)
        assertEquals(Priority.HIGH, order.priority)
        assertEquals(listOf(NewOrderItem("tacos_pastor", 1, "sin cebolla"), NewOrderItem("agua_horchata", 1, null)), order.items)
    }

    @Test
    fun `notes are cut at the limit`() {
        val cart = empty.add("tacos_pastor").setNotes("tacos_pastor", "x".repeat(500))
        assertEquals(MAX_NOTES, cart.lines.single().notes.length)
    }

    @Test
    fun `lines whose dish ran out`() {
        val cart = empty.add("tacos_pastor").add("pozole_rojo")
        assertEquals(listOf("pozole_rojo"), cart.unavailableLines(setOf("pozole_rojo")).map { it.dishId })
    }
}
