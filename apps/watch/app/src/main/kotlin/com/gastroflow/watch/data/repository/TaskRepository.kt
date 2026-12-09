package com.gastroflow.watch.data.repository

import com.gastroflow.watch.data.protocol.DeliveryConfirmedData
import com.gastroflow.watch.data.protocol.ProtocolCodec
import com.gastroflow.watch.data.protocol.ServerMessage
import com.gastroflow.watch.data.protocol.TableStatus
import com.gastroflow.watch.data.protocol.TaskAcceptedData
import com.gastroflow.watch.data.protocol.TaskKind
import com.gastroflow.watch.data.ws.ConnectionState
import com.gastroflow.watch.data.ws.GastroSocket
import com.gastroflow.watch.data.ws.Reply
import com.gastroflow.watch.domain.TaskEvent
import com.gastroflow.watch.domain.TaskState
import com.gastroflow.watch.domain.WatchTask
import com.gastroflow.watch.domain.newTasks
import com.gastroflow.watch.domain.reduce
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Outcome of an action of the waiter. */
sealed interface ActionResult {
    data object Done : ActionResult
    data class Failed(val code: String, val message: String) : ActionResult
}

/**
 * The single source of truth of the watch: applies every server message with [reduce] and sends the
 * waiter's two actions (`task:accepted`, `delivery:confirmed`), waiting for their `ack`.
 */
class TaskRepository(
    private val socket: GastroSocket,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(TaskState())
    val state: StateFlow<TaskState> = _state.asStateFlow()

    val connection: StateFlow<ConnectionState> = socket.state

    private val _arrivals = MutableSharedFlow<List<WatchTask>>(extraBufferCapacity = 16)

    /** Tasks never seen before, in batches (a `sync` can bring several): each batch is one vibration. */
    val arrivals: SharedFlow<List<WatchTask>> = _arrivals.asSharedFlow()

    /** Keys already announced in this session, so a reconnection does not buzz again for them. */
    private val announced = HashSet<String>()
    private val lock = Any()

    init {
        scope.launch { socket.messages.collect(::apply) }
    }

    /** A waiter starts (or changes): the list starts empty until the `sync`. */
    fun startSession(waiterId: String) = applyEvent(TaskEvent.SessionStarted(waiterId))

    suspend fun accept(task: WatchTask): ActionResult {
        val reply = socket.request { ProtocolCodec.encodeTaskAccepted(it, TaskAcceptedData(task.kind, task.id)) }
        return when (reply) {
            is Reply.Ok -> {
                val accepted = reply.data.task
                applyEvent(TaskEvent.Accepted(accepted?.kind ?: task.kind, accepted?.id ?: task.id))
                ActionResult.Done
            }
            is Reply.Failed -> ActionResult.Failed(reply.code, reply.message)
        }
    }

    suspend fun confirmDelivery(task: WatchTask): ActionResult {
        require(task.kind == TaskKind.ORDER) { "Only an order can be delivered" }
        val reply = socket.request { ProtocolCodec.encodeDeliveryConfirmed(it, DeliveryConfirmedData(task.id)) }
        return when (reply) {
            is Reply.Ok -> {
                applyEvent(TaskEvent.Delivered(task.id))
                ActionResult.Done
            }
            is Reply.Failed -> ActionResult.Failed(reply.code, reply.message)
        }
    }

    private fun apply(message: ServerMessage) {
        val now = clock()
        val event = when (message) {
            is ServerMessage.Sync -> with(message.data) {
                TaskEvent.Synced(orders, now, serverTime, tableRequests, acceptedTasks)
            }
            is ServerMessage.OrderReady -> TaskEvent.OrderReady(message.data, now)
            is ServerMessage.OrderStatusChanged -> TaskEvent.OrderChanged(message.order, now)
            is ServerMessage.TableRequested -> TaskEvent.TableRequested(message.request, now)
            // Another watch of this waiter took it: it leaves this list too (or becomes "en camino").
            is ServerMessage.TaskTaken ->
                if (message.task.waiterId == _state.value.waiterId) TaskEvent.Accepted(message.task.kind, message.task.id) else return
            is ServerMessage.TableChanged ->
                if (message.table.status == TableStatus.FREE) TaskEvent.TableFreed(message.table.number) else return
            else -> return
        }
        applyEvent(event)
    }

    private fun applyEvent(event: TaskEvent) {
        val fresh = synchronized(lock) {
            val before = _state.value
            val after = reduce(before, event)
            _state.value = after
            if (event is TaskEvent.SessionStarted && after !== before) announced.clear()
            newTasks(before, after).filter { announced.add(it.key) }
        }
        if (fresh.isNotEmpty()) _arrivals.tryEmit(fresh)
    }
}
