package com.gastroflow.tv.data.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

/** Message types of PROTOCOL.md that the TV sends or receives. */
object MessageType {
    const val REGISTER = "register"
    const val SYNC = "sync"
    const val ORDER_NEW = "order:new"
    const val ORDER_STATUS = "order:status"
    const val ORDER_LATE = "order:late"
    const val ACK = "ack"
    const val ERROR = "error"
}

/** The envelope shared by every message (PROTOCOL.md, section 2). */
@Serializable
data class Envelope(
    val type: String,
    val requestId: String? = null,
    val data: JsonElement = JsonObject(emptyMap()),
)

// ---- Data of the messages the TV sends ----

@Serializable
data class RegisterData(
    val role: String,
    val deviceId: String,
)

@Serializable
data class OrderStatusRequest(
    val orderId: String,
    val status: OrderStatus,
)

// ---- Data of the messages the TV receives ----

@Serializable
data class SyncData(
    val orders: List<Order> = emptyList(),
    val tables: List<Table> = emptyList(),
    val menu: List<Dish> = emptyList(),
)

/** `data` of `order:new` and `order:status`. */
@Serializable
data class OrderEventData(val order: Order)

@Serializable
data class OrderLateData(
    val orderId: String,
    val minutesLate: Int,
)

/** `data` of an `ack`. For `order:status` the server also sends the updated order. */
@Serializable
data class AckData(
    val ok: Boolean = true,
    val order: Order? = null,
)

@Serializable
data class ErrorData(
    val code: String,
    val message: String = "",
)

/** A message from the server, already decoded. */
sealed interface ServerMessage {
    data class Sync(val requestId: String?, val data: SyncData) : ServerMessage
    data class OrderNew(val order: Order) : ServerMessage
    data class OrderStatusChanged(val order: Order) : ServerMessage
    data class OrderLate(val orderId: String, val minutesLate: Int) : ServerMessage
    data class Ack(val requestId: String?, val data: AckData) : ServerMessage
    data class Error(val requestId: String?, val code: String, val message: String) : ServerMessage

    /** A well-formed envelope with a type the TV does not use (e.g. `inventory:depleted`). */
    data class Ignored(val type: String) : ServerMessage
}

object ProtocolCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun encode(type: String, requestId: String?, data: JsonElement): String =
        json.encodeToString(Envelope.serializer(), Envelope(type, requestId, data))

    fun encodeRegister(requestId: String, deviceId: String): String =
        encode(
            MessageType.REGISTER,
            requestId,
            json.encodeToJsonElement(RegisterData(role = "tv", deviceId = deviceId)),
        )

    fun encodeStatusRequest(requestId: String, orderId: String, status: OrderStatus): String =
        encode(
            MessageType.ORDER_STATUS,
            requestId,
            json.encodeToJsonElement(OrderStatusRequest(orderId, status)),
        )

    /** Returns `null` when the text is not valid JSON or its `data` does not match its `type`. */
    fun decode(text: String): ServerMessage? = try {
        val envelope = json.decodeFromString(Envelope.serializer(), text)
        decodeEnvelope(envelope)
    } catch (_: kotlinx.serialization.SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun decodeEnvelope(e: Envelope): ServerMessage = when (e.type) {
        MessageType.SYNC -> ServerMessage.Sync(e.requestId, json.decodeFromJsonElement<SyncData>(e.data))
        MessageType.ORDER_NEW -> ServerMessage.OrderNew(json.decodeFromJsonElement<OrderEventData>(e.data).order)
        MessageType.ORDER_STATUS ->
            ServerMessage.OrderStatusChanged(json.decodeFromJsonElement<OrderEventData>(e.data).order)
        MessageType.ORDER_LATE -> json.decodeFromJsonElement<OrderLateData>(e.data)
            .let { ServerMessage.OrderLate(it.orderId, it.minutesLate) }
        MessageType.ACK -> ServerMessage.Ack(e.requestId, json.decodeFromJsonElement<AckData>(e.data))
        MessageType.ERROR -> json.decodeFromJsonElement<ErrorData>(e.data)
            .let { ServerMessage.Error(e.requestId, it.code, it.message) }
        else -> ServerMessage.Ignored(e.type)
    }
}
