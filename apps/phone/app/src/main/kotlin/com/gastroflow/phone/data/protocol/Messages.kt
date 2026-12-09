package com.gastroflow.phone.data.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

/** Message types of PROTOCOL.md that the phone sends or receives. */
object MessageType {
    const val REGISTER = "register"
    const val SYNC = "sync"
    const val ORDER_NEW = "order:new"
    const val ORDER_STATUS = "order:status"
    const val TABLE_REQUEST = "table:request"
    const val TABLE_STATUS = "table:status"
    const val TASK_ACCEPTED = "task:accepted"
    const val BILL_CREATE = "bill:create"
    const val BILL_PAID = "bill:paid"
    const val INVENTORY_DEPLETED = "inventory:depleted"
    const val ACK = "ack"
    const val ERROR = "error"
}

/** Error codes of PROTOCOL.md, section 2. */
object ErrorCode {
    const val INVALID_MESSAGE = "INVALID_MESSAGE"
    const val NOT_REGISTERED = "NOT_REGISTERED"
    const val OUT_OF_STOCK = "OUT_OF_STOCK"
    const val INVALID_TRANSITION = "INVALID_TRANSITION"
    const val NOT_FOUND = "NOT_FOUND"
    const val FORBIDDEN = "FORBIDDEN"
}

/** The envelope shared by every message (PROTOCOL.md, section 2). */
@Serializable
data class Envelope(
    val type: String,
    val requestId: String? = null,
    val data: JsonElement = JsonObject(emptyMap()),
)

// ---- Data of the messages the phone sends ----

@Serializable
data class RegisterData(
    val role: String,
    val deviceId: String,
    val waiterId: String,
)

@Serializable
data class NewOrderItem(
    val dishId: String,
    val quantity: Int,
    val notes: String? = null,
)

/** `data` of `order:new`. Also what the outbox stores, so a retry sends exactly the same thing. */
@Serializable
data class NewOrderData(
    val clientOrderId: String,
    val table: Int,
    val priority: Priority,
    val items: List<NewOrderItem>,
)

@Serializable
data class TableRequestData(
    val table: Int,
    val kind: TableRequestKind,
    val note: String = "",
)

@Serializable
data class BillCreateData(
    val table: Int,
    val tipPercent: Int,
    val splitBetween: Int,
)

@Serializable
data class BillPaidData(
    val billId: String,
    val method: PaymentMethod,
)

// ---- Data of the messages the phone receives ----

@Serializable
data class SyncData(
    val orders: List<Order> = emptyList(),
    val tables: List<Table> = emptyList(),
    val menu: List<Dish> = emptyList(),
)

/** `data` of `order:status`. */
@Serializable
data class OrderEventData(val order: Order)

@Serializable
data class TableStatusData(val table: Table)

@Serializable
data class TaskAcceptedData(val task: AcceptedTask)

@Serializable
data class InventoryDepletedData(val dishIds: List<String> = emptyList())

/** `data` of an `ack`. Each request fills a different field. */
@Serializable
data class AckData(
    val ok: Boolean = true,
    val order: Order? = null,
    val tableRequest: TableRequest? = null,
    val bill: Bill? = null,
)

@Serializable
data class ErrorData(
    val code: String,
    val message: String = "",
)

/** A message from the server, already decoded. */
sealed interface ServerMessage {
    data class Sync(val requestId: String?, val data: SyncData) : ServerMessage
    data class OrderStatusChanged(val order: Order) : ServerMessage
    data class TableStatusChanged(val table: Table) : ServerMessage
    data class TaskAccepted(val task: AcceptedTask) : ServerMessage
    data class InventoryDepleted(val dishIds: List<String>) : ServerMessage
    data class Ack(val requestId: String?, val data: AckData) : ServerMessage
    data class Error(val requestId: String?, val code: String, val message: String) : ServerMessage

    /** A well-formed envelope with a type the phone does not use. */
    data class Ignored(val type: String) : ServerMessage
}

object ProtocolCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    fun encode(type: String, requestId: String?, data: JsonElement): String =
        json.encodeToString(Envelope.serializer(), Envelope(type, requestId, data))

    fun encodeRegister(requestId: String, deviceId: String, waiterId: String): String =
        encode(MessageType.REGISTER, requestId, json.encodeToJsonElement(RegisterData("phone", deviceId, waiterId)))

    fun encodeNewOrder(requestId: String, data: NewOrderData): String =
        encode(MessageType.ORDER_NEW, requestId, json.encodeToJsonElement(data))

    fun encodeTableRequest(requestId: String, data: TableRequestData): String =
        encode(MessageType.TABLE_REQUEST, requestId, json.encodeToJsonElement(data))

    fun encodeBillCreate(requestId: String, data: BillCreateData): String =
        encode(MessageType.BILL_CREATE, requestId, json.encodeToJsonElement(data))

    fun encodeBillPaid(requestId: String, data: BillPaidData): String =
        encode(MessageType.BILL_PAID, requestId, json.encodeToJsonElement(data))

    /** Returns `null` when the text is not valid JSON or its `data` does not match its `type`. */
    fun decode(text: String): ServerMessage? = try {
        decodeEnvelope(json.decodeFromString(Envelope.serializer(), text))
    } catch (_: kotlinx.serialization.SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun decodeEnvelope(e: Envelope): ServerMessage = when (e.type) {
        MessageType.SYNC -> ServerMessage.Sync(e.requestId, json.decodeFromJsonElement<SyncData>(e.data))
        MessageType.ORDER_STATUS ->
            ServerMessage.OrderStatusChanged(json.decodeFromJsonElement<OrderEventData>(e.data).order)
        MessageType.TABLE_STATUS ->
            ServerMessage.TableStatusChanged(json.decodeFromJsonElement<TableStatusData>(e.data).table)
        MessageType.TASK_ACCEPTED ->
            ServerMessage.TaskAccepted(json.decodeFromJsonElement<TaskAcceptedData>(e.data).task)
        MessageType.INVENTORY_DEPLETED ->
            ServerMessage.InventoryDepleted(json.decodeFromJsonElement<InventoryDepletedData>(e.data).dishIds)
        MessageType.ACK -> ServerMessage.Ack(e.requestId, json.decodeFromJsonElement<AckData>(e.data))
        MessageType.ERROR -> json.decodeFromJsonElement<ErrorData>(e.data)
            .let { ServerMessage.Error(e.requestId, it.code, it.message) }
        else -> ServerMessage.Ignored(e.type)
    }
}
