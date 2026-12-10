package com.gastroflow.phone.domain

import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.Table
import com.gastroflow.phone.data.protocol.TableStatus
import com.gastroflow.phone.order
import com.gastroflow.phone.table
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TableAccessTest {
    private fun floor(t: Table, vararg statuses: OrderStatus) = FloorState(
        tables = mapOf(t.number to t),
        orders = statuses.mapIndexed { i, s -> order("o-$i", s, table = t.number) }.associateBy { it.id },
    )

    @Test
    fun `a free table can take its first order, but no requests or bill`() {
        val access = floor(table(4, TableStatus.FREE)).accessTo(4, "waiter-1")
        assertTrue(access.canOrder)
        assertFalse(access.canRequest)
        assertFalse(access.canBill)
        assertNull(access.reason)
    }

    @Test
    fun `another waiter's table allows nothing and says who serves it`() {
        val access = floor(table(4, waiterId = "waiter-2"), OrderStatus.DELIVERED).accessTo(4, "waiter-1")
        assertFalse(access.canOrder)
        assertFalse(access.canRequest)
        assertFalse(access.canBill)
        assertEquals("La atiende Mesero 2", access.reason)
    }

    @Test
    fun `no bill while an order is still in the kitchen or ready`() {
        for (status in listOf(OrderStatus.PENDING, OrderStatus.PREPARING, OrderStatus.READY)) {
            val access = floor(table(4), OrderStatus.DELIVERED, status).accessTo(4, "waiter-1")
            assertTrue(access.canOrder)
            assertTrue(access.canRequest)
            assertFalse("$status", access.canBill)
            assertEquals("Falta 1 pedido por entregar antes de cobrar", access.reason)
        }
    }

    @Test
    fun `orders waiting in the outbox also block the bill`() {
        val access = floor(table(4), OrderStatus.DELIVERED, OrderStatus.READY).accessTo(4, "waiter-1", queued = 1)
        assertFalse(access.canBill)
        assertEquals("Faltan 2 pedidos por entregar antes de cobrar", access.reason)
    }

    @Test
    fun `everything delivered or cancelled allows the bill`() {
        val access = floor(table(4), OrderStatus.DELIVERED, OrderStatus.CANCELLED).accessTo(4, "waiter-1")
        assertTrue(access.canBill)
        assertNull(access.reason)
    }

    @Test
    fun `only cancelled orders leave nothing to bill`() {
        assertFalse(floor(table(4), OrderStatus.CANCELLED).accessTo(4, "waiter-1").canBill)
    }
}
