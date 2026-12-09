package com.gastroflow.phone.data

import com.gastroflow.phone.BILL_JSON
import com.gastroflow.phone.DISH_JSON
import com.gastroflow.phone.ORDER_JSON
import com.gastroflow.phone.data.protocol.BillCreateData
import com.gastroflow.phone.data.protocol.BillPaidData
import com.gastroflow.phone.data.protocol.NewOrderData
import com.gastroflow.phone.data.protocol.NewOrderItem
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.PaymentMethod
import com.gastroflow.phone.data.protocol.Priority
import com.gastroflow.phone.data.protocol.ProtocolCodec
import com.gastroflow.phone.data.protocol.ServerMessage
import com.gastroflow.phone.data.protocol.TableRequestData
import com.gastroflow.phone.data.protocol.TableRequestKind
import com.gastroflow.phone.data.protocol.TableStatus
import com.gastroflow.phone.data.protocol.TaskKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every example of PROTOCOL.md that the phone receives, decoded; and everything it sends, encoded. */
class ProtocolCodecTest {

    private inline fun <reified T : ServerMessage> decode(json: String): T {
        val message = ProtocolCodec.decode(json)
        assertTrue("expected ${T::class.simpleName}, got $message", message is T)
        return message as T
    }

    private fun parse(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    // ---- Received ----

    @Test
    fun `sync brings orders, tables and the menu`() {
        val sync = decode<ServerMessage.Sync>(
            """{"type":"sync","requestId":"r1","data":{
                "orders":[$ORDER_JSON],
                "tables":[{"number":4,"capacity":4,"status":"occupied","waiterId":"waiter-1"},
                          {"number":1,"capacity":2,"status":"free","waiterId":null}],
                "menu":[$DISH_JSON]}}""",
        )
        assertEquals("r1", sync.requestId)
        assertEquals("o-0007", sync.data.orders.single().id)
        assertEquals(TableStatus.OCCUPIED, sync.data.tables[0].status)
        assertNull(sync.data.tables[1].waiterId)
        val dish = sync.data.menu.single()
        assertEquals(12000L, dish.price)
        assertEquals(mapOf("bun" to 1, "beef" to 1, "cheese" to 1, "lettuce" to 1), dish.ingredients)
        assertEquals(listOf("gluten", "dairy"), dish.allergens)
        assertTrue(dish.available)
    }

    @Test
    fun `order status brings the whole order`() {
        val msg = decode<ServerMessage.OrderStatusChanged>(
            """{"type":"order:status","data":{"order":${ORDER_JSON.replace("\"pending\"", "\"ready\"")}}}""",
        )
        assertEquals(OrderStatus.READY, msg.order.status)
        assertEquals("no onion", msg.order.items.single().notes)
        assertEquals(1733700000000L, msg.order.createdAt)
    }

    @Test
    fun `table status`() {
        val msg = decode<ServerMessage.TableStatusChanged>(
            """{"type":"table:status","data":{"table":{"number":4,"capacity":4,"status":"awaiting_bill","waiterId":"waiter-1"}}}""",
        )
        assertEquals(TableStatus.AWAITING_BILL, msg.table.status)
        assertEquals("waiter-1", msg.table.waiterId)
    }

    @Test
    fun `task accepted`() {
        val msg = decode<ServerMessage.TaskAccepted>(
            """{"type":"task:accepted","data":{"task":{"kind":"request","id":"tr-0002","table":4,"waiterId":"waiter-1","acceptedAt":1733700300000}}}""",
        )
        assertEquals(TaskKind.REQUEST, msg.task.kind)
        assertEquals("tr-0002", msg.task.id)
    }

    @Test
    fun `inventory depleted brings the full list, also empty`() {
        assertEquals(listOf("burger"), decode<ServerMessage.InventoryDepleted>("""{"type":"inventory:depleted","data":{"dishIds":["burger"]}}""").dishIds)
        assertEquals(emptyList<String>(), decode<ServerMessage.InventoryDepleted>("""{"type":"inventory:depleted","data":{"dishIds":[]}}""").dishIds)
    }

    @Test
    fun `ack of order new carries the order`() {
        val ack = decode<ServerMessage.Ack>("""{"type":"ack","requestId":"r2","data":{"ok":true,"order":$ORDER_JSON}}""")
        assertEquals("r2", ack.requestId)
        assertEquals("phone-1-1733700000000-3", ack.data.order?.clientOrderId)
    }

    @Test
    fun `ack of table request carries the table request`() {
        val ack = decode<ServerMessage.Ack>(
            """{"type":"ack","requestId":"r6","data":{"ok":true,"tableRequest":{"tableRequestId":"tr-0002","table":4,"kind":"bill","note":""}}}""",
        )
        assertEquals(TableRequestKind.BILL, ack.data.tableRequest?.kind)
    }

    @Test
    fun `ack of bill create carries the bill in cents`() {
        val bill = decode<ServerMessage.Ack>("""{"type":"ack","requestId":"r7","data":{"bill":$BILL_JSON}}""").data.bill!!
        assertEquals("b-0003", bill.id)
        assertEquals(28500L, bill.subtotal)
        assertEquals(2850L, bill.tip)
        assertEquals(31350L, bill.total)
        assertEquals(15675L, bill.perPerson)
        assertEquals(2, bill.lines.size)
        assertFalse(bill.paid)
        assertNull(bill.method)
    }

    @Test
    fun `ack of bill paid carries the method`() {
        val paid = BILL_JSON.replace("\"paid\": false", "\"paid\": true")
            .replace("\"method\": null", "\"method\": \"card\"")
            .replace("\"paidAt\": null", "\"paidAt\": 1733700900000")
        val bill = decode<ServerMessage.Ack>("""{"type":"ack","requestId":"r8","data":{"bill":$paid}}""").data.bill!!
        assertTrue(bill.paid)
        assertEquals(PaymentMethod.CARD, bill.method)
        assertEquals(1733700900000L, bill.paidAt)
    }

    @Test
    fun `error carries code and message`() {
        val error = decode<ServerMessage.Error>(
            """{"type":"error","requestId":"abc123","data":{"code":"OUT_OF_STOCK","message":"Not enough beef for 2 burgers"}}""",
        )
        assertEquals("OUT_OF_STOCK", error.code)
        assertEquals("Not enough beef for 2 burgers", error.message)
    }

    @Test
    fun `messages for other devices are ignored, garbage is null`() {
        assertTrue(ProtocolCodec.decode("""{"type":"order:late","data":{"orderId":"o-1","minutesLate":2}}""") is ServerMessage.Ignored)
        assertTrue(ProtocolCodec.decode("""{"type":"order:ready","data":{"orderId":"o-1","table":4,"summary":""}}""") is ServerMessage.Ignored)
        assertNull(ProtocolCodec.decode("not json"))
        assertNull(ProtocolCodec.decode("""{"type":"table:status","data":{"table":{"number":"x"}}}"""))
    }

    // ---- Sent ----

    @Test
    fun `register as phone with the waiter`() {
        val msg = parse(ProtocolCodec.encodeRegister("r1", "phone-1", "waiter-1"))
        assertEquals("register", msg["type"]!!.jsonPrimitive.content)
        val data = msg["data"]!!.jsonObject
        assertEquals("phone", data["role"]!!.jsonPrimitive.content)
        assertEquals("phone-1", data["deviceId"]!!.jsonPrimitive.content)
        assertEquals("waiter-1", data["waiterId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `order new matches the protocol example and skips missing notes`() {
        val data = NewOrderData(
            "phone-1-1733700000000-3", 4, Priority.NORMAL,
            listOf(NewOrderItem("burger", 2, "no onion"), NewOrderItem("lemonade", 1)),
        )
        val msg = parse(ProtocolCodec.encodeNewOrder("r2", data))
        assertEquals("order:new", msg["type"]!!.jsonPrimitive.content)
        assertEquals("r2", msg["requestId"]!!.jsonPrimitive.content)
        val sent = msg["data"]!!.jsonObject
        assertEquals("normal", sent["priority"]!!.jsonPrimitive.content)
        val items = sent["items"]!!.jsonArray
        assertEquals("no onion", items[0].jsonObject["notes"]!!.jsonPrimitive.content)
        assertFalse("notes" in items[1].jsonObject)
    }

    @Test
    fun `table request, bill create and bill paid`() {
        val request = parse(ProtocolCodec.encodeTableRequest("r6", TableRequestData(4, TableRequestKind.CUTLERY)))["data"]!!.jsonObject
        assertEquals("cutlery", request["kind"]!!.jsonPrimitive.content)
        assertEquals("", request["note"]!!.jsonPrimitive.content)

        val create = parse(ProtocolCodec.encodeBillCreate("r7", BillCreateData(4, 10, 2)))
        assertEquals("bill:create", create["type"]!!.jsonPrimitive.content)
        assertEquals("10", create["data"]!!.jsonObject["tipPercent"]!!.jsonPrimitive.content)
        assertEquals("2", create["data"]!!.jsonObject["splitBetween"]!!.jsonPrimitive.content)

        val paid = parse(ProtocolCodec.encodeBillPaid("r8", BillPaidData("b-0003", PaymentMethod.CASH)))["data"]!!.jsonObject
        assertEquals("b-0003", paid["billId"]!!.jsonPrimitive.content)
        assertEquals("cash", paid["method"]!!.jsonPrimitive.content)
    }
}
