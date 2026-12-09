package com.gastroflow.watch.data.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

/** Message types of PROTOCOL.md that the watch sends or receives. */
object MessageType {
    const val REGISTER = "register"
    const val SYNC = "sync"
    const val ORDER_READY = "order:ready"
    const val ORDER_STATUS = "order:status"
    const val TABLE_REQUEST = "table:request"
    const val TASK_ACCEPTED = "task:accepted"
    const val TABLE_STATUS = "table:status"
    const val DELIVERY_CONFIRMED = "delivery:confirmed"
    const val ACK = "ack"
    const val ERROR = "error"
}

/** Error codes of PROTOCOL.md, section 2. */
object ErrorCode {
    const val INVALID_MESSAGE = "INVALID_MESSAGE"
    const val NOT_REGISTERED = "NOT_REGISTERED"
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

// ---- Data of the messages the watch sends ----

@Serializable
data class RegisterData(
    val role: String,
    val deviceId: String,
    val waiterId: String,
)

/** `data` of `task:accepted` (Watch → Server). */
@Serializable
data class TaskAcceptedData(
    val kind: TaskKind,
    val id: String,
)

/** `data` of `delivery:confirmed`. */
@Serializable
data class DeliveryConfirmedData(val orderId: String)

// ---- Data of the messages the watch receives ----

/** The watch gets only its waiter's active orders; `tables` and `menu` come empty (PROTOCOL.md). */
@Serializable
data class SyncData(
    val orders: List<Order> = emptyList(),
    /** Server clock when the sync was built: lets the watch correct its own clock. */
    val serverTime: Long? = null,
    /** Pending table requests of this waiter. Null from an older server (then the watch keeps its own). */
    val tableRequests: List<TableRequest>? = null,
    /** This waiter's orders that were accepted and are still ready ("en camino"). */
    val acceptedTasks: List<AcceptedTask>? = null,
)

/** `data` of `task:accepted` Server → Watch: ANOTHER watch of this waiter took the task. */
@Serializable
data class TaskNoticeData(val task: AcceptedTask)

/** `data` of `table:status`. */
@Serializable
data class TableStatusData(val table: Table)

/** `data` of `order:ready`: only for the watch of the waiter who took the order. */
@Serializable
data class OrderReadyData(
    val orderId: String,
    val table: Int,
    val summary: String = "",
)

/** `data` of `order:status`. It goes to EVERY client, so the watch filters by its waiter. */
@Serializable
data class OrderEventData(val order: Order)

/** `data` of an `ack`. `task:accepted` fills [task]; `delivery:confirmed` fills [order]. */
@Serializable
data class AckData(
    val ok: Boolean = true,
    val task: AcceptedTask? = null,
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
    data class OrderReady(val data: OrderReadyData) : ServerMessage
    data class OrderStatusChanged(val order: Order) : ServerMessage
    data class TableRequested(val request: TableRequest) : ServerMessage

    /** Another watch of the same waiter accepted a task. */
    data class TaskTaken(val task: AcceptedTask) : ServerMessage

    /** A table of this waiter changed (the watch cares about "free": the table was paid). */
    data class TableChanged(val table: Table) : ServerMessage
    data class Ack(val requestId: String?, val data: AckData) : ServerMessage
    data class Error(val requestId: String?, val code: String, val message: String) : ServerMessage

    /** A well-formed envelope with a type the watch does not use. */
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
        encode(MessageType.REGISTER, requestId, json.encodeToJsonElement(RegisterData("watch", deviceId, waiterId)))

    fun encodeTaskAccepted(requestId: String, data: TaskAcceptedData): String =
        encode(MessageType.TASK_ACCEPTED, requestId, json.encodeToJsonElement(data))

    fun encodeDeliveryConfirmed(requestId: String, data: DeliveryConfirmedData): String =
        encode(MessageType.DELIVERY_CONFIRMED, requestId, json.encodeToJsonElement(data))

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
        MessageType.ORDER_READY -> ServerMessage.OrderReady(json.decodeFromJsonElement<OrderReadyData>(e.data))
        MessageType.ORDER_STATUS ->
            ServerMessage.OrderStatusChanged(json.decodeFromJsonElement<OrderEventData>(e.data).order)
        MessageType.TABLE_REQUEST -> ServerMessage.TableRequested(json.decodeFromJsonElement<TableRequest>(e.data))
        MessageType.TASK_ACCEPTED -> ServerMessage.TaskTaken(json.decodeFromJsonElement<TaskNoticeData>(e.data).task)
        MessageType.TABLE_STATUS -> ServerMessage.TableChanged(json.decodeFromJsonElement<TableStatusData>(e.data).table)
        MessageType.ACK -> ServerMessage.Ack(e.requestId, json.decodeFromJsonElement<AckData>(e.data))
        MessageType.ERROR -> json.decodeFromJsonElement<ErrorData>(e.data)
            .let { ServerMessage.Error(e.requestId, it.code, it.message) }
        else -> ServerMessage.Ignored(e.type)
    }
}
