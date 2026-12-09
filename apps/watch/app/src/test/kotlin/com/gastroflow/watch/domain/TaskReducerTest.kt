package com.gastroflow.watch.domain

import com.gastroflow.watch.SUMMARY
import com.gastroflow.watch.data.protocol.OrderReadyData
import com.gastroflow.watch.data.protocol.OrderStatus
import com.gastroflow.watch.data.protocol.TableRequest
import com.gastroflow.watch.data.protocol.TableRequestKind
import com.gastroflow.watch.data.protocol.TaskKind
import com.gastroflow.watch.order
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** `reduce` for every event the watch handles. */
class TaskReducerTest {
    private val start = reduce(TaskState(), TaskEvent.SessionStarted("waiter-1"))
    private val orderKey = taskKey(TaskKind.ORDER, "o-0007")
    private val requestKey = taskKey(TaskKind.REQUEST, "tr-0002")

    private fun ready(id: String = "o-0007", table: Int = 4, now: Long = 5_000) =
        TaskEvent.OrderReady(OrderReadyData(id, table, SUMMARY), now)

    private fun request(id: String = "tr-0002", kind: TableRequestKind = TableRequestKind.BILL, note: String = "", now: Long = 6_000) =
        TaskEvent.TableRequested(TableRequest(id, 4, kind, note), now)

    @Test
    fun `session started clears the list only when the waiter changes`() {
        val withTask = reduce(start, ready())
        assertSame(withTask, reduce(withTask, TaskEvent.SessionStarted("waiter-1")))
        val other = reduce(withTask, TaskEvent.SessionStarted("waiter-2"))
        assertEquals("waiter-2", other.waiterId)
        assertTrue(other.tasks.isEmpty())
    }

    @Test
    fun `order ready adds an order task with the summary`() {
        val state = reduce(start, ready())
        val task = state.tasks.single()
        assertEquals(TaskKind.ORDER, task.kind)
        assertEquals("o-0007", task.id)
        assertEquals(4, task.table)
        assertEquals(SUMMARY, task.summary)
        assertFalse(task.accepted)
        assertEquals(5_000, task.since)
    }

    @Test
    fun `order ready twice is one task`() {
        val once = reduce(start, ready())
        assertSame(once, reduce(once, ready(now = 9_000)))
    }

    @Test
    fun `table request adds a request task with kind and note`() {
        val task = reduce(start, request(note = "  en efectivo ")).tasks.single()
        assertEquals(TaskKind.REQUEST, task.kind)
        assertEquals("tr-0002", task.id)
        assertEquals(TableRequestKind.BILL, task.request)
        assertEquals("en efectivo", task.summary)
    }

    @Test
    fun `the same table request twice is one task`() {
        val once = reduce(start, request())
        assertSame(once, reduce(once, request(now = 9_000)))
    }

    @Test
    fun `tasks are ordered oldest first`() {
        val state = listOf(request(now = 6_000), ready("o-0009", now = 7_000), ready("o-0007", now = 5_000))
            .fold(start, ::reduce)
        assertEquals(listOf("o-0007", "tr-0002", "o-0009"), state.tasks.map { it.id })
    }

    @Test
    fun `sync rebuilds order tasks from the ready orders of this waiter only`() {
        val orders = listOf(
            order("o-0001", status = OrderStatus.READY, readyAt = 100),
            order("o-0002", status = OrderStatus.PREPARING),
            order("o-0003", status = OrderStatus.PENDING),
            order("o-0004", waiterId = "waiter-2", status = OrderStatus.READY),
        )
        val state = reduce(start, TaskEvent.Synced(orders, now = 9_000))
        val task = state.tasks.single()
        assertEquals("o-0001", task.id)
        assertEquals(SUMMARY, task.summary)
        assertEquals("the server's readyAt, not the time of the sync", 100, task.since)
    }

    @Test
    fun `sync drops order tasks that are no longer ready and keeps requests and accepted flags`() {
        val before = listOf(ready("o-0007"), ready("o-0008"), request(), TaskEvent.Accepted(TaskKind.ORDER, "o-0007"))
            .fold(start, ::reduce)
        val after = reduce(before, TaskEvent.Synced(listOf(order("o-0007", readyAt = 1)), now = 9_000))
        assertEquals(setOf(orderKey, requestKey), after.tasks.map { it.key }.toSet())
        assertTrue("accepted survives a reconnection", after.find(orderKey)!!.accepted)
        assertEquals("keeps the first time it was seen", 5_000, after.find(orderKey)!!.since)
    }

    @Test
    fun `order status ready of this waiter adds the task like order ready`() {
        val state = reduce(start, TaskEvent.OrderChanged(order(readyAt = 300), now = 9_000))
        assertEquals(orderKey, state.tasks.single().key)
        assertEquals("live events use the watch clock, not readyAt", 9_000, state.tasks.single().since)
        assertSame(state, reduce(state, ready()))
    }

    @Test
    fun `a server clock ahead of the watch does not push a live order below newer requests`() {
        // Measured in the emulator: the watch was 9 s behind the server.
        val state = listOf(
            TaskEvent.OrderChanged(order(readyAt = 19_000 + 9_000), now = 19_000),
            request(now = 20_000),
        ).fold(start, ::reduce)
        assertEquals(listOf(TaskKind.ORDER, TaskKind.REQUEST), state.tasks.map { it.kind })
    }

    @Test
    fun `sync never puts a task in the future`() {
        val state = reduce(start, TaskEvent.Synced(listOf(order(readyAt = 50_000)), now = 9_000))
        assertEquals(9_000, state.tasks.single().since)
    }

    @Test
    fun `order status of another waiter is ignored`() {
        assertSame(start, reduce(start, TaskEvent.OrderChanged(order(waiterId = "waiter-2"), now = 1)))
    }

    @Test
    fun `order delivered or cancelled elsewhere removes its task`() {
        val withTask = reduce(start, ready())
        for (status in listOf(OrderStatus.DELIVERED, OrderStatus.CANCELLED, OrderStatus.PREPARING)) {
            val state = reduce(withTask, TaskEvent.OrderChanged(order(status = status), now = 1))
            assertTrue("$status removes it", state.tasks.isEmpty())
        }
    }

    @Test
    fun `order status about an unknown order changes nothing`() {
        assertSame(start, reduce(start, TaskEvent.OrderChanged(order(status = OrderStatus.PREPARING), now = 1)))
    }

    @Test
    fun `accepting an order keeps it as on its way`() {
        val state = reduce(reduce(start, ready()), TaskEvent.Accepted(TaskKind.ORDER, "o-0007"))
        assertTrue(state.tasks.single().accepted)
    }

    @Test
    fun `accepting a request completes it`() {
        val state = reduce(reduce(start, request()), TaskEvent.Accepted(TaskKind.REQUEST, "tr-0002"))
        assertTrue(state.tasks.isEmpty())
    }

    @Test
    fun `delivered removes the order and is harmless twice`() {
        val gone = reduce(reduce(start, ready()), TaskEvent.Delivered("o-0007"))
        assertTrue(gone.tasks.isEmpty())
        assertSame(gone, reduce(gone, TaskEvent.Delivered("o-0007")))
    }

    @Test
    fun `new tasks are the keys that were not there before`() {
        val one = reduce(start, ready())
        val two = reduce(one, request())
        assertEquals(listOf(requestKey), newTasks(one, two).map { it.key })
        assertTrue(newTasks(two, reduce(two, TaskEvent.Accepted(TaskKind.ORDER, "o-0007"))).isEmpty())
        assertNull(newTasks(two, two).firstOrNull())
    }

    @Test
    fun `summary is the same text the server puts in order ready`() {
        assertEquals(SUMMARY, summaryOf(order()))
    }
}
