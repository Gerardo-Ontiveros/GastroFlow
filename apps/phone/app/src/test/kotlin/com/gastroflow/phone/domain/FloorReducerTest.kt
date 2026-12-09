package com.gastroflow.phone.domain

import com.gastroflow.phone.BILL_JSON
import com.gastroflow.phone.HORCHATA
import com.gastroflow.phone.MENU
import com.gastroflow.phone.TACOS
import com.gastroflow.phone.data.protocol.Bill
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.ProtocolCodec
import com.gastroflow.phone.data.protocol.SyncData
import com.gastroflow.phone.data.protocol.TableStatus
import com.gastroflow.phone.order
import com.gastroflow.phone.table
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FloorReducerTest {
    private val bill: Bill = ProtocolCodec.json.decodeFromString(Bill.serializer(), BILL_JSON)

    private fun synced(vararg tables: com.gastroflow.phone.data.protocol.Table) =
        reduce(FloorState(), FloorEvent.Synced(SyncData(tables = tables.toList(), menu = MENU)))

    // ---- sync ----

    @Test
    fun `sync fills tables, menu and availability`() {
        val menu = MENU.map { if (it.id == "pozole_rojo") it.copy(available = false) else it }
        val state = reduce(FloorState(), FloorEvent.Synced(SyncData(listOf(order("o-1")), listOf(table(4)), menu)))
        assertTrue(state.synced)
        assertEquals(setOf("o-1"), state.orders.keys)
        assertEquals(TableStatus.OCCUPIED, state.tables[4]?.status)
        assertEquals(setOf("pozole_rojo"), state.depleted)
        assertFalse(state.isAvailable(menu.first { it.id == "pozole_rojo" }))
    }

    @Test
    fun `sync keeps delivered orders of tables that are still occupied`() {
        val before = synced(table(4), table(5)).let {
            reduce(it, FloorEvent.OrderUpdated(order("o-1", OrderStatus.DELIVERED, table = 4)))
        }.let { reduce(it, FloorEvent.OrderUpdated(order("o-2", OrderStatus.DELIVERED, table = 5))) }
        // After the reconnect table 5 is free: its visit ended while we were offline.
        val after = reduce(before, FloorEvent.Synced(SyncData(emptyList(), listOf(table(4), table(5, TableStatus.FREE)), MENU)))
        assertEquals(setOf("o-1"), after.orders.keys)
    }

    @Test
    fun `sync replaces the orders the server sends`() {
        val before = reduce(synced(table(4)), FloorEvent.OrderUpdated(order("o-1", OrderStatus.PENDING)))
        val after = reduce(before, FloorEvent.Synced(SyncData(listOf(order("o-1", OrderStatus.READY)), listOf(table(4)), MENU)))
        assertEquals(OrderStatus.READY, after.orders["o-1"]?.status)
    }

    // ---- order:status / ack of order:new ----

    @Test
    fun `order update inserts and moves forward`() {
        var state = reduce(synced(table(4)), FloorEvent.OrderUpdated(order("o-1")))
        state = reduce(state, FloorEvent.OrderUpdated(order("o-1", OrderStatus.PREPARING)))
        assertEquals(OrderStatus.PREPARING, state.orders["o-1"]?.status)
    }

    @Test
    fun `an order never goes back`() {
        val ready = reduce(synced(table(4)), FloorEvent.OrderUpdated(order("o-1", OrderStatus.READY)))
        assertSame(ready, reduce(ready, FloorEvent.OrderUpdated(order("o-1", OrderStatus.PREPARING))))
    }

    @Test
    fun `a finished order does not change any more`() {
        val delivered = reduce(synced(table(4)), FloorEvent.OrderUpdated(order("o-1", OrderStatus.DELIVERED)))
        assertSame(delivered, reduce(delivered, FloorEvent.OrderUpdated(order("o-1", OrderStatus.CANCELLED))))
    }

    @Test
    fun `cancelled and delivered orders stay visible in the table`() {
        var state = reduce(synced(table(4)), FloorEvent.OrderUpdated(order("o-1", OrderStatus.CANCELLED)))
        state = reduce(state, FloorEvent.OrderUpdated(order("o-2", OrderStatus.DELIVERED, createdAt = 2_000)))
        // Cancelled last, the rest newest first.
        assertEquals(listOf("o-2", "o-1"), state.ordersFor(4).map { it.id })
    }

    @Test
    fun `a late event about a table that already left is ignored`() {
        val state = synced(table(4, TableStatus.FREE))
        assertSame(state, reduce(state, FloorEvent.OrderUpdated(order("o-1", OrderStatus.DELIVERED))))
    }

    // ---- table:status ----

    @Test
    fun `table status replaces the table`() {
        val state = reduce(synced(table(4)), FloorEvent.TableChanged(table(4, TableStatus.AWAITING_BILL)))
        assertEquals(TableStatus.AWAITING_BILL, state.tables[4]?.status)
    }

    @Test
    fun `a free table forgets its visit but keeps other tables`() {
        var state = synced(table(4), table(5))
        state = reduce(state, FloorEvent.OrderUpdated(order("o-1", table = 4)))
        state = reduce(state, FloorEvent.OrderUpdated(order("o-2", table = 5)))
        state = reduce(state, FloorEvent.BillUpdated(bill))
        state = reduce(state, FloorEvent.TableChanged(table(4, TableStatus.FREE)))
        assertEquals(setOf("o-2"), state.orders.keys)
        assertNull("the open bill goes away", state.bills[4])
        assertNull(state.tables[4]?.waiterId)
    }

    @Test
    fun `a paid bill survives the table becoming free`() {
        var state = reduce(synced(table(4)), FloorEvent.BillUpdated(bill.copy(paid = true)))
        state = reduce(state, FloorEvent.TableChanged(table(4, TableStatus.FREE)))
        assertTrue(state.bills[4]!!.paid)
        assertNull(state.openBill(4))
    }

    // ---- inventory:depleted ----

    @Test
    fun `inventory depleted replaces the list, it does not add to it`() {
        var state = reduce(synced(table(4)), FloorEvent.InventoryDepleted(listOf("tacos_pastor")))
        assertFalse(state.isAvailable(TACOS))
        state = reduce(state, FloorEvent.InventoryDepleted(listOf("agua_horchata")))
        assertTrue("tacos came back", state.isAvailable(TACOS))
        assertFalse(state.isAvailable(HORCHATA))
        state = reduce(state, FloorEvent.InventoryDepleted(emptyList()))
        assertTrue(state.depleted.isEmpty())
    }

    // ---- bills ----

    @Test
    fun `bill update keeps the last bill of the table`() {
        var state = reduce(synced(table(4)), FloorEvent.BillUpdated(bill))
        state = reduce(state, FloorEvent.BillUpdated(bill.copy(tipPercent = 15, tip = 4275)))
        assertEquals(15, state.openBill(4)?.tipPercent)
    }

    @Test
    fun `menu by category keeps the server order`() {
        val state = synced(table(4))
        assertEquals(listOf("tacos", "soups", "drinks", "mains"), state.menuByCategory().map { it.first })
    }
}
