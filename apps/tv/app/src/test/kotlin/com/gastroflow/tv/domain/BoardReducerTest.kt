package com.gastroflow.tv.domain

import com.gastroflow.tv.data.protocol.OrderStatus
import com.gastroflow.tv.data.protocol.Priority
import com.gastroflow.tv.order
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardReducerTest {

    private val empty = BoardState()

    private fun BoardState.ids() = orders.keys

    @Test
    fun `order new adds a pending order`() {
        val state = reduce(empty, BoardEvent.OrderCreated(order("o-1")))
        assertEquals(setOf("o-1"), state.ids())
        assertEquals(listOf("o-1"), state.columns().pending.map { it.id })
    }

    @Test
    fun `order new twice does not duplicate`() {
        val once = reduce(empty, BoardEvent.OrderCreated(order("o-1")))
        val twice = reduce(once, BoardEvent.OrderCreated(order("o-1")))
        assertEquals(1, twice.orders.size)
    }

    @Test
    fun `order status moves the order between columns`() {
        var state = reduce(empty, BoardEvent.OrderCreated(order("o-1")))
        state = reduce(state, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.PREPARING, startedAt = 2_000)))
        assertTrue(state.columns().pending.isEmpty())
        assertEquals(listOf("o-1"), state.columns().preparing.map { it.id })
        state = reduce(state, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.READY, readyAt = 3_000)))
        assertTrue(state.columns().preparing.isEmpty())
        assertEquals(listOf("o-1"), state.columns().ready.map { it.id })
    }

    @Test
    fun `order status that arrives before order new is kept and the late order new does not undo it`() {
        var state = reduce(empty, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.PREPARING, startedAt = 2_000)))
        assertEquals(OrderStatus.PREPARING, state.orders.getValue("o-1").status)

        state = reduce(state, BoardEvent.OrderCreated(order("o-1")))
        assertEquals("a late order:new must not send the order back to pending", OrderStatus.PREPARING, state.orders.getValue("o-1").status)
        assertEquals(1, state.orders.size)
    }

    @Test
    fun `delivered leaves the board`() {
        var state = reduce(empty, BoardEvent.OrderCreated(order("o-1", OrderStatus.READY, readyAt = 5)))
        state = reduce(state, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.DELIVERED)))
        assertTrue(state.orders.isEmpty())
    }

    @Test
    fun `cancelled leaves the board`() {
        var state = reduce(empty, BoardEvent.OrderCreated(order("o-1")))
        state = reduce(state, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.CANCELLED)))
        assertTrue(state.orders.isEmpty())
    }

    @Test
    fun `a delivered order does not come back with a late event`() {
        var state = reduce(empty, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.DELIVERED)))
        assertTrue(state.orders.isEmpty())
        state = reduce(state, BoardEvent.OrderCreated(order("o-1")))
        state = reduce(state, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.PREPARING)))
        assertTrue("delivered order resurrected", state.orders.isEmpty())
    }

    @Test
    fun `sync replaces everything`() {
        var state = reduce(empty, BoardEvent.OrderCreated(order("old-1")))
        state = reduce(state, BoardEvent.OrderCreated(order("old-2")))
        state = reduce(state, BoardEvent.Synced(listOf(order("new-1"), order("new-2", OrderStatus.READY, readyAt = 9))))
        assertEquals(setOf("new-1", "new-2"), state.ids())
    }

    @Test
    fun `sync with no orders empties the board`() {
        val state = reduce(reduce(empty, BoardEvent.OrderCreated(order("o-1"))), BoardEvent.Synced(emptyList()))
        assertTrue(state.orders.isEmpty())
    }

    @Test
    fun `sync does not show finished orders`() {
        val state = reduce(empty, BoardEvent.Synced(listOf(order("a", OrderStatus.DELIVERED), order("b", OrderStatus.CANCELLED), order("c"))))
        assertEquals(setOf("c"), state.ids())
    }

    @Test
    fun `sync forgets finished orders so an id can come back after a reconnect`() {
        var state = reduce(empty, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.DELIVERED)))
        state = reduce(state, BoardEvent.Synced(listOf(order("o-1", OrderStatus.READY, readyAt = 1))))
        assertEquals(setOf("o-1"), state.ids())
    }

    @Test
    fun `order late marks the order`() {
        var state = reduce(empty, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.PREPARING, startedAt = 1)))
        state = reduce(state, BoardEvent.OrderLate("o-1", 3))
        assertEquals(3, state.late["o-1"])
    }

    @Test
    fun `order late can arrive before the order`() {
        var state = reduce(empty, BoardEvent.OrderLate("o-1", 2))
        state = reduce(state, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.PREPARING, startedAt = 1)))
        assertEquals(2, state.late["o-1"])
    }

    @Test
    fun `late mark goes away when the order is ready or finished`() {
        var state = reduce(empty, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.PREPARING, startedAt = 1)))
        state = reduce(state, BoardEvent.OrderLate("o-1", 3))
        state = reduce(state, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.READY, readyAt = 5)))
        assertNull(state.late["o-1"])
    }

    @Test
    fun `order late for a finished order is ignored`() {
        var state = reduce(empty, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.DELIVERED)))
        state = reduce(state, BoardEvent.OrderLate("o-1", 3))
        assertTrue(state.late.isEmpty())
    }

    @Test
    fun `sync keeps the late mark of orders still preparing and drops the others`() {
        var state = reduce(empty, BoardEvent.OrderStatusChanged(order("a", OrderStatus.PREPARING, startedAt = 1)))
        state = reduce(state, BoardEvent.OrderStatusChanged(order("b", OrderStatus.PREPARING, startedAt = 1)))
        state = reduce(state, BoardEvent.OrderLate("a", 4))
        state = reduce(state, BoardEvent.OrderLate("b", 1))
        state = reduce(state, BoardEvent.Synced(listOf(order("a", OrderStatus.PREPARING, startedAt = 1), order("c"))))
        assertEquals(mapOf("a" to 4), state.late)
    }

    @Test
    fun `reduce is pure`() {
        val before = reduce(empty, BoardEvent.OrderCreated(order("o-1")))
        val copy = before.copy()
        reduce(before, BoardEvent.OrderStatusChanged(order("o-1", OrderStatus.PREPARING)))
        assertEquals(copy, before)
        assertSame(before.orders, before.orders)
    }

    // ---- Columns ----

    @Test
    fun `pending and preparing follow the queue order`() {
        val state = reduce(
            empty,
            BoardEvent.Synced(
                listOf(
                    order("n-late", createdAt = 300),
                    order("n-early", createdAt = 100),
                    order("h-late", priority = Priority.HIGH, createdAt = 400),
                    order("h-early", priority = Priority.HIGH, createdAt = 200),
                    order("p-2", OrderStatus.PREPARING, createdAt = 50, startedAt = 60),
                    order("p-1", OrderStatus.PREPARING, priority = Priority.HIGH, createdAt = 90, startedAt = 95),
                ),
            ),
        )
        val columns = state.columns()
        assertEquals(listOf("h-early", "h-late", "n-early", "n-late"), columns.pending.map { it.id })
        assertEquals(listOf("p-1", "p-2"), columns.preparing.map { it.id })
    }

    @Test
    fun `same priority and time are ordered by id`() {
        val state = reduce(empty, BoardEvent.Synced(listOf(order("b", createdAt = 1), order("a", createdAt = 1))))
        assertEquals(listOf("a", "b"), state.columns().pending.map { it.id })
    }

    @Test
    fun `ready column is ordered by readyAt`() {
        val state = reduce(
            empty,
            BoardEvent.Synced(
                listOf(
                    order("r-3", OrderStatus.READY, priority = Priority.HIGH, readyAt = 300),
                    order("r-1", OrderStatus.READY, readyAt = 100),
                    order("r-2", OrderStatus.READY, readyAt = 200),
                ),
            ),
        )
        assertEquals(listOf("r-1", "r-2", "r-3"), state.columns().ready.map { it.id })
    }

    // ---- Transitions and actions ----

    @Test
    fun `canTransition matches the server table`() {
        val allowed = setOf(
            OrderStatus.PENDING to OrderStatus.PREPARING,
            OrderStatus.PENDING to OrderStatus.CANCELLED,
            OrderStatus.PREPARING to OrderStatus.READY,
            OrderStatus.READY to OrderStatus.DELIVERED,
        )
        for (from in OrderStatus.entries) for (to in OrderStatus.entries) {
            assertEquals("$from -> $to", (from to to) in allowed, canTransition(from, to))
        }
    }

    @Test
    fun `actions by status`() {
        assertEquals(listOf(OrderAction.START, OrderAction.CANCEL), actionsFor(OrderStatus.PENDING))
        assertEquals(listOf(OrderAction.MARK_READY), actionsFor(OrderStatus.PREPARING))
        assertTrue(actionsFor(OrderStatus.READY).isEmpty())
        assertTrue(actionsFor(OrderStatus.DELIVERED).isEmpty())
        assertTrue(actionsFor(OrderStatus.CANCELLED).isEmpty())
    }

    @Test
    fun `every offered action is a valid transition`() {
        for (status in OrderStatus.entries) {
            actionsFor(status).forEach { assertTrue(canTransition(status, it.target)) }
        }
    }

    // ---- Time ----

    @Test
    fun `timer counts from createdAt when pending and from startedAt when preparing`() {
        val pending = order("a", createdAt = 1_000)
        val preparing = order("b", OrderStatus.PREPARING, createdAt = 1_000, startedAt = 61_000)
        assertEquals(9_000L, elapsedMillis(pending, 10_000))
        assertEquals(9_000L, elapsedMillis(preparing, 70_000))
    }

    @Test
    fun `timer never goes negative and ready has none`() {
        assertEquals(0L, elapsedMillis(order("a", createdAt = 5_000), 1_000))
        assertNull(elapsedMillis(order("a", OrderStatus.READY, readyAt = 1), 100))
        assertFalse(timerStart(order("a", OrderStatus.READY)) != null)
    }
}
