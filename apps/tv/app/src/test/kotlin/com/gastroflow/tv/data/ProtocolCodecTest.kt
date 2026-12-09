package com.gastroflow.tv.data

import com.gastroflow.tv.ORDER_JSON
import com.gastroflow.tv.data.protocol.OrderStatus
import com.gastroflow.tv.data.protocol.Priority
import com.gastroflow.tv.data.protocol.ProtocolCodec
import com.gastroflow.tv.data.protocol.ServerMessage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every example of PROTOCOL.md that the TV receives, copied as it is written there. */
class ProtocolCodecTest {

    @Test
    fun `order model example`() {
        val message = ProtocolCodec.decode("""{"type":"order:new","data":{"order":$ORDER_JSON}}""")
        val order = (message as ServerMessage.OrderNew).order
        assertEquals("o-0007", order.id)
        assertEquals("phone-1-1733700000000-3", order.clientOrderId)
        assertEquals(4, order.table)
        assertEquals("waiter-1", order.waiterId)
        assertEquals(1, order.items.size)
        assertEquals("burger", order.items[0].dishId)
        assertEquals("Burger", order.items[0].name)
        assertEquals(2, order.items[0].quantity)
        assertEquals("no onion", order.items[0].notes)
        assertEquals(Priority.NORMAL, order.priority)
        assertEquals(OrderStatus.PENDING, order.status)
        assertEquals(1733700000000L, order.createdAt)
        assertNull(order.startedAt)
        assertNull(order.readyAt)
        assertNull(order.deliveredAt)
        assertEquals(15, order.estimatedMinutes)
    }

    @Test
    fun `item without notes`() {
        val json = """{"type":"order:new","data":{"order":{
            "id":"o-1","clientOrderId":"c","table":2,"waiterId":"w",
            "items":[{"dishId":"lemonade","name":"Lemonade","quantity":1}],
            "priority":"high","status":"pending","createdAt":5,"estimatedMinutes":3}}}"""
        val order = (ProtocolCodec.decode(json) as ServerMessage.OrderNew).order
        assertNull(order.items[0].notes)
        assertEquals(Priority.HIGH, order.priority)
        assertNull(order.startedAt) // fields the server leaves out default to null
    }

    @Test
    fun `sync with orders tables and menu`() {
        val json = """{
          "type": "sync",
          "requestId": "r1",
          "data": {
            "orders": [ $ORDER_JSON ],
            "tables": [ { "number": 4, "capacity": 4, "status": "occupied", "waiterId": "waiter-1" } ],
            "menu": [ { "id": "burger", "name": "Burger", "category": "mains", "price": 12000,
                        "photo": "burger.jpg", "ingredients": { "bun": 1, "beef": 1 },
                        "allergens": ["gluten", "dairy"], "prepTimeMinutes": 15, "available": true } ]
          }
        }"""
        val sync = ProtocolCodec.decode(json) as ServerMessage.Sync
        assertEquals("r1", sync.requestId)
        assertEquals(1, sync.data.orders.size)
        assertEquals("o-0007", sync.data.orders[0].id)
        assertEquals(4, sync.data.tables[0].number)
        assertEquals("occupied", sync.data.tables[0].status)
        assertEquals("burger", sync.data.menu[0].id)
    }

    @Test
    fun `sync for the tv has only orders`() {
        val sync = ProtocolCodec.decode("""{"type":"sync","requestId":"r1","data":{"orders":[],"tables":[]}}""")
        assertTrue((sync as ServerMessage.Sync).data.orders.isEmpty())
        assertTrue(sync.data.menu.isEmpty())
    }

    @Test
    fun `order status`() {
        val json = """{ "type": "order:status", "data": { "order": ${ORDER_JSON.replace("pending", "preparing")} } }"""
        val order = (ProtocolCodec.decode(json) as ServerMessage.OrderStatusChanged).order
        assertEquals(OrderStatus.PREPARING, order.status)
    }

    @Test
    fun `every status value`() {
        val statuses = listOf("pending", "preparing", "ready", "delivered", "cancelled")
        val parsed = statuses.map {
            val json = """{"type":"order:status","data":{"order":${ORDER_JSON.replace("\"pending\"", "\"$it\"")}}}"""
            (ProtocolCodec.decode(json) as ServerMessage.OrderStatusChanged).order.status
        }
        assertEquals(OrderStatus.entries, parsed)
    }

    @Test
    fun `order late`() {
        val message = ProtocolCodec.decode("""{ "type": "order:late", "data": { "orderId": "o-0007", "minutesLate": 2 } }""")
        assertEquals(ServerMessage.OrderLate("o-0007", 2), message)
    }

    @Test
    fun `ack`() {
        val message = ProtocolCodec.decode("""{ "type": "ack", "requestId": "abc123", "data": { "ok": true } }""")
        val ack = message as ServerMessage.Ack
        assertEquals("abc123", ack.requestId)
        assertTrue(ack.data.ok)
        assertNull(ack.data.order)
    }

    @Test
    fun `ack of order status carries the order`() {
        val json = """{"type":"ack","requestId":"r3","data":{"ok":true,"order":$ORDER_JSON}}"""
        val ack = ProtocolCodec.decode(json) as ServerMessage.Ack
        assertEquals("o-0007", ack.data.order?.id)
    }

    @Test
    fun `error`() {
        val json = """{
          "type": "error",
          "requestId": "abc123",
          "data": { "code": "OUT_OF_STOCK", "message": "Not enough beef for 2 burgers" }
        }"""
        val error = ProtocolCodec.decode(json) as ServerMessage.Error
        assertEquals("abc123", error.requestId)
        assertEquals("OUT_OF_STOCK", error.code)
        assertEquals("Not enough beef for 2 burgers", error.message)
    }

    @Test
    fun `every error code of the protocol is accepted`() {
        listOf("INVALID_MESSAGE", "NOT_REGISTERED", "OUT_OF_STOCK", "INVALID_TRANSITION", "NOT_FOUND", "FORBIDDEN").forEach {
            val error = ProtocolCodec.decode("""{"type":"error","requestId":"x","data":{"code":"$it","message":"m"}}""")
            assertEquals(it, (error as ServerMessage.Error).code)
        }
    }

    @Test
    fun `messages for other devices are ignored without failing`() {
        listOf(
            """{ "type": "inventory:depleted", "data": { "dishIds": ["burger"] } }""",
            """{ "type": "order:ready", "data": { "orderId": "o-0007", "table": 4, "summary": "2× Burger" } }""",
            """{ "type": "table:status", "data": { "table": { "number": 4, "status": "awaiting_bill", "waiterId": "waiter-1" } } }""",
        ).forEach { assertTrue(it, ProtocolCodec.decode(it) is ServerMessage.Ignored) }
    }

    @Test
    fun `unknown fields are ignored`() {
        val json = """{"type":"order:late","extra":1,"data":{"orderId":"o-1","minutesLate":1,"future":"x"}}"""
        assertEquals(ServerMessage.OrderLate("o-1", 1), ProtocolCodec.decode(json))
    }

    @Test
    fun `garbage gives null instead of crashing`() {
        assertNull(ProtocolCodec.decode("not json"))
        assertNull(ProtocolCodec.decode("""{"data":{}}"""))
        assertNull(ProtocolCodec.decode("""{"type":"order:late","data":{"orderId":"o-1"}}"""))
        assertNull(ProtocolCodec.decode("""{"type":"order:new","data":{"order":{"id":"o-1"}}}"""))
    }

    @Test
    fun `register message matches the protocol`() {
        val sent = Json.parseToJsonElement(ProtocolCodec.encodeRegister("r1", "tv-abc")).jsonObject
        assertEquals("register", sent.str("type"))
        assertEquals("r1", sent.str("requestId"))
        val data = sent["data"]!!.jsonObject
        assertEquals("tv", data.str("role"))
        assertEquals("tv-abc", data.str("deviceId"))
        assertFalse("the TV must not send waiterId", "waiterId" in data)
    }

    @Test
    fun `order status request matches the protocol`() {
        val sent = Json.parseToJsonElement(
            ProtocolCodec.encodeStatusRequest("r3", "o-0007", OrderStatus.PREPARING),
        ).jsonObject
        assertEquals("order:status", sent.str("type"))
        assertEquals("r3", sent.str("requestId"))
        assertEquals("o-0007", sent["data"]!!.jsonObject.str("orderId"))
        assertEquals("preparing", sent["data"]!!.jsonObject.str("status"))
        assertNotNull(sent)
    }

    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content
}
