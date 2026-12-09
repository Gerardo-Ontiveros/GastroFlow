package com.gastroflow.watch.data

import com.gastroflow.watch.data.protocol.DeliveryConfirmedData
import com.gastroflow.watch.data.protocol.OrderStatus
import com.gastroflow.watch.data.protocol.ProtocolCodec
import com.gastroflow.watch.data.protocol.ServerMessage
import com.gastroflow.watch.data.protocol.TableRequestKind
import com.gastroflow.watch.data.protocol.TableStatus
import com.gastroflow.watch.data.protocol.TaskAcceptedData
import com.gastroflow.watch.data.protocol.TaskKind
import com.gastroflow.watch.orderJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Everything the watch receives, decoded from the exact JSON of PROTOCOL.md; and what it sends. */
class ProtocolCodecTest {

    private inline fun <reified T : ServerMessage> decode(json: String): T {
        val message = ProtocolCodec.decode(json)
        assertTrue("expected ${T::class.simpleName}, got $message", message is T)
        return message as T
    }

    @Test
    fun `sync of a watch brings the waiter's orders and empty tables`() {
        val sync = decode<ServerMessage.Sync>(
            """{"type":"sync","requestId":"wt-1","data":{"orders":[${orderJson()}],"tables":[]}}""",
        )
        assertEquals("wt-1", sync.requestId)
        val order = sync.data.orders.single()
        assertEquals("o-0007", order.id)
        assertEquals(OrderStatus.READY, order.status)
        assertEquals(4, order.table)
        assertEquals("waiter-1", order.waiterId)
        assertEquals(2, order.items.first().quantity)
        assertEquals("sin cebolla", order.items.first().notes)
        assertNull(order.items.last().notes)
        assertEquals(1_733_700_900_000, order.readyAt)
    }

    @Test
    fun `sync without orders is an empty list, not an error`() {
        val sync = decode<ServerMessage.Sync>("""{"type":"sync","requestId":"wt-1","data":{"orders":[],"tables":[]}}""")
        assertTrue(sync.data.orders.isEmpty())
    }

    @Test
    fun `order ready carries id, table and summary`() {
        val ready = decode<ServerMessage.OrderReady>(
            """{"type":"order:ready","data":{"orderId":"o-0007","table":4,"summary":"2× Tacos al pastor, 1× Agua de horchata"}}""",
        )
        assertEquals("o-0007", ready.data.orderId)
        assertEquals(4, ready.data.table)
        assertEquals("2× Tacos al pastor, 1× Agua de horchata", ready.data.summary)
    }

    @Test
    fun `order status carries the whole order`() {
        val changed = decode<ServerMessage.OrderStatusChanged>(
            """{"type":"order:status","data":{"order":${orderJson(status = "delivered")}}}""",
        )
        assertEquals(OrderStatus.DELIVERED, changed.order.status)
    }

    @Test
    fun `table request for the watch has its own id and a note that may be missing`() {
        val withNote = decode<ServerMessage.TableRequested>(
            """{"type":"table:request","data":{"tableRequestId":"tr-0002","table":4,"kind":"bill","note":"en efectivo"}}""",
        )
        assertEquals("tr-0002", withNote.request.tableRequestId)
        assertEquals(TableRequestKind.BILL, withNote.request.kind)
        assertEquals("en efectivo", withNote.request.note)

        val noNote = decode<ServerMessage.TableRequested>(
            """{"type":"table:request","data":{"tableRequestId":"tr-0003","table":2,"kind":"cutlery"}}""",
        )
        assertEquals(TableRequestKind.CUTLERY, noNote.request.kind)
        assertEquals("", noNote.request.note)
    }

    @Test
    fun `every request kind decodes`() {
        val kinds = listOf("bill" to TableRequestKind.BILL, "waiter" to TableRequestKind.WAITER, "cutlery" to TableRequestKind.CUTLERY, "other" to TableRequestKind.OTHER)
        for ((wire, kind) in kinds) {
            val msg = decode<ServerMessage.TableRequested>(
                """{"type":"table:request","data":{"tableRequestId":"tr-1","table":1,"kind":"$wire","note":""}}""",
            )
            assertEquals(kind, msg.request.kind)
        }
    }

    @Test
    fun `ack of task accepted brings the task, ack of delivery brings the order`() {
        val accepted = decode<ServerMessage.Ack>(
            """{"type":"ack","requestId":"wt-4","data":{"ok":true,"task":{"kind":"request","id":"tr-0002","table":4,"waiterId":"waiter-1","acceptedAt":1733700300000}}}""",
        )
        assertEquals("wt-4", accepted.requestId)
        assertEquals(TaskKind.REQUEST, accepted.data.task!!.kind)
        assertEquals("tr-0002", accepted.data.task!!.id)

        val delivered = decode<ServerMessage.Ack>(
            """{"type":"ack","requestId":"wt-5","data":{"ok":true,"order":${orderJson(status = "delivered")}}}""",
        )
        assertEquals(OrderStatus.DELIVERED, delivered.data.order!!.status)
    }

    @Test
    fun `error keeps its code and message`() {
        val error = decode<ServerMessage.Error>(
            """{"type":"error","requestId":"wt-4","data":{"code":"INVALID_TRANSITION","message":"Order o-0007 is preparing"}}""",
        )
        assertEquals("wt-4", error.requestId)
        assertEquals("INVALID_TRANSITION", error.code)
    }

    @Test
    fun `messages for other devices are ignored, garbage is null`() {
        assertEquals("inventory:depleted", decode<ServerMessage.Ignored>("""{"type":"inventory:depleted","data":{}}""").type)
        assertEquals("order:new", decode<ServerMessage.Ignored>("""{"type":"order:new","data":{}}""").type)
        assertNull(ProtocolCodec.decode("not json"))
        assertNull(ProtocolCodec.decode("""{"type":"order:ready","data":{"table":4}}""")) // no orderId
        assertNull(ProtocolCodec.decode("""{"type":"order:status","data":{"order":{"id":"o-1"}}}"""))
    }

    @Test
    fun `unknown fields from a newer server do not break the watch`() {
        val ready = decode<ServerMessage.OrderReady>(
            """{"type":"order:ready","data":{"orderId":"o-1","table":3,"summary":"1× Pozole","priority":"high"}}""",
        )
        assertEquals(3, ready.data.table)
    }

    @Test
    fun `the watch sync brings server time, pending requests and accepted orders`() {
        val sync = decode<ServerMessage.Sync>(
            """{"type":"sync","data":{"orders":[${orderJson()}],"tables":[],"serverTime":1733700950000,
               "tableRequests":[{"tableRequestId":"tr-0002","table":4,"kind":"bill","note":"","createdAt":1733700940000}],
               "acceptedTasks":[{"kind":"order","id":"o-0007","table":4,"waiterId":"waiter-1","acceptedAt":1733700945000}]}}""",
        )
        assertEquals(1_733_700_950_000, sync.data.serverTime)
        val request = sync.data.tableRequests!!.single()
        assertEquals("tr-0002", request.tableRequestId)
        assertEquals(1_733_700_940_000, request.createdAt)
        assertEquals("o-0007", sync.data.acceptedTasks!!.single().id)
    }

    @Test
    fun `a sync from an older server leaves the new fields null`() {
        val sync = decode<ServerMessage.Sync>("""{"type":"sync","data":{"orders":[],"tables":[]}}""")
        assertNull(sync.data.serverTime)
        assertNull(sync.data.tableRequests)
        assertNull(sync.data.acceptedTasks)
    }

    @Test
    fun `task accepted from the server is another watch taking a task, table status brings the table`() {
        val taken = decode<ServerMessage.TaskTaken>(
            """{"type":"task:accepted","data":{"task":{"kind":"request","id":"tr-0002","table":4,"waiterId":"waiter-1","acceptedAt":1}}}""",
        )
        assertEquals(TaskKind.REQUEST, taken.task.kind)
        assertEquals("tr-0002", taken.task.id)
        val table = decode<ServerMessage.TableChanged>(
            """{"type":"table:status","data":{"table":{"number":4,"capacity":4,"status":"free","waiterId":null}}}""",
        ).table
        assertEquals(4, table.number)
        assertEquals(TableStatus.FREE, table.status)
        assertNull(table.waiterId)
    }

    @Test
    fun `register says role watch with its waiter`() {
        val msg = Json.parseToJsonElement(ProtocolCodec.encodeRegister("wt-1", "watch-abc", "waiter-2")).jsonObject
        assertEquals("register", msg["type"]!!.jsonPrimitive.content)
        val data = msg["data"]!!.jsonObject
        assertEquals("watch", data["role"]!!.jsonPrimitive.content)
        assertEquals("watch-abc", data["deviceId"]!!.jsonPrimitive.content)
        assertEquals("waiter-2", data["waiterId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `task accepted and delivery confirmed are encoded as PROTOCOL md`() {
        assertEquals(
            """{"type":"task:accepted","requestId":"wt-4","data":{"kind":"order","id":"o-0007"}}""",
            ProtocolCodec.encodeTaskAccepted("wt-4", TaskAcceptedData(TaskKind.ORDER, "o-0007")),
        )
        assertEquals(
            """{"type":"task:accepted","requestId":"wt-6","data":{"kind":"request","id":"tr-0002"}}""",
            ProtocolCodec.encodeTaskAccepted("wt-6", TaskAcceptedData(TaskKind.REQUEST, "tr-0002")),
        )
        assertEquals(
            """{"type":"delivery:confirmed","requestId":"wt-5","data":{"orderId":"o-0007"}}""",
            ProtocolCodec.encodeDeliveryConfirmed("wt-5", DeliveryConfirmedData("o-0007")),
        )
    }
}
