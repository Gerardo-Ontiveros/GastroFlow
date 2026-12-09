package com.gastroflow.watch.data

import com.gastroflow.watch.data.protocol.TaskKind
import com.gastroflow.watch.data.repository.ActionResult
import com.gastroflow.watch.data.repository.TaskRepository
import com.gastroflow.watch.data.ws.ConnectionState
import com.gastroflow.watch.data.ws.GastroSocket
import com.gastroflow.watch.data.ws.LocalError
import com.gastroflow.watch.domain.TaskState
import com.gastroflow.watch.domain.WatchTask
import com.gastroflow.watch.domain.taskKey
import com.gastroflow.watch.orderJson
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The repository against a fake server: what the waiter sees and does, end to end. */
class TaskRepositoryTest {
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private lateinit var server: FakeServer
    private lateinit var socket: GastroSocket
    private lateinit var repo: TaskRepository
    private val buzzes = CopyOnWriteArrayList<List<WatchTask>>()

    private val orderKey = taskKey(TaskKind.ORDER, "o-0007")
    private val requestKey = taskKey(TaskKind.REQUEST, "tr-0002")

    @Before
    fun setUp() {
        server = FakeServer(
            onRequest = { type, id, data, _ ->
                when (type) {
                    "task:accepted" -> {
                        val kind = data["kind"]!!.jsonPrimitive.content
                        val taskId = data["id"]!!.jsonPrimitive.content
                        """{"type":"ack","requestId":"$id","data":{"ok":true,"task":{"kind":"$kind","id":"$taskId","table":4,"waiterId":"waiter-1","acceptedAt":1}}}"""
                    }
                    "delivery:confirmed" ->
                        """{"type":"ack","requestId":"$id","data":{"ok":true,"order":${orderJson(status = "delivered")}}}"""
                    else -> null
                }
            },
            syncData = """{"orders":[${orderJson()},${orderJson(id = "o-0008", status = "preparing")}],"tables":[]}""",
        )
        server.start()
        socket = GastroSocket(OkHttpClient(), scope, requestTimeoutMs = 500, backoff = { 50 })
        repo = TaskRepository(socket, scope, clock = { 1_000 })
        scope.launch { repo.arrivals.collect { buzzes += it } }
        repo.startSession("waiter-1")
    }

    @After
    fun tearDown() {
        socket.stop()
        scope.cancel()
        server.stop()
    }

    private fun connect() = runBlocking {
        socket.start(server.url, "watch-test", "waiter-1")
        withTimeout(3000) { socket.state.first { it == ConnectionState.CONNECTED } }
    }

    private fun awaitState(predicate: (TaskState) -> Boolean): TaskState = runBlocking {
        withTimeout(3000) { repo.state.first(predicate) }
    }

    @Test
    fun `the sync rebuilds the ready orders and buzzes once`() {
        connect()
        val state = awaitState { it.tasks.isNotEmpty() }
        assertEquals(listOf(orderKey), state.tasks.map { it.key })
        assertEquals(1, buzzes.size)
    }

    @Test
    fun `order ready and table request arrive live, each with its own buzz`() {
        connect()
        awaitState { it.tasks.size == 1 }
        server.push("""{"type":"table:request","data":{"tableRequestId":"tr-0002","table":4,"kind":"bill","note":""}}""")
        server.push("""{"type":"order:ready","data":{"orderId":"o-0009","table":6,"summary":"1× Pozole rojo"}}""")
        val state = awaitState { it.tasks.size == 3 }
        assertTrue(state.find(requestKey) != null)
        runBlocking { withTimeout(3000) { while (buzzes.size < 3) kotlinx.coroutines.delay(10) } }
        assertEquals(listOf(TaskKind.ORDER, TaskKind.REQUEST, TaskKind.ORDER), buzzes.map { it.single().kind })
    }

    @Test
    fun `accept then confirm delivery sends the protocol messages and empties the list`() = runBlocking {
        connect()
        val task = awaitState { it.tasks.isNotEmpty() }.tasks.single()

        assertEquals(ActionResult.Done, repo.accept(task))
        val sent = server.awaitReceived("task:accepted")["data"]!!.jsonObject
        assertEquals("order", sent["kind"]!!.jsonPrimitive.content)
        assertEquals("o-0007", sent["id"]!!.jsonPrimitive.content)
        assertTrue(repo.state.value.find(orderKey)!!.accepted)

        assertEquals(ActionResult.Done, repo.confirmDelivery(repo.state.value.find(orderKey)!!))
        assertEquals("o-0007", server.awaitReceived("delivery:confirmed")["data"]!!.jsonObject["orderId"]!!.jsonPrimitive.content)
        assertTrue(repo.state.value.tasks.isEmpty())
    }

    @Test
    fun `accepting a request completes it`() = runBlocking {
        connect()
        server.push("""{"type":"table:request","data":{"tableRequestId":"tr-0002","table":4,"kind":"cutlery","note":""}}""")
        val request = awaitState { it.find(requestKey) != null }.find(requestKey)!!
        assertEquals(ActionResult.Done, repo.accept(request))
        assertEquals(null, repo.state.value.find(requestKey))
    }

    @Test
    fun `a server error comes back with its code and the task stays`() = runBlocking {
        server.onRequest = { _, id, _, _ ->
            """{"type":"error","requestId":"$id","data":{"code":"INVALID_TRANSITION","message":"not ready"}}"""
        }
        connect()
        val task = awaitState { it.tasks.isNotEmpty() }.tasks.single()
        val result = repo.accept(task)
        assertEquals("INVALID_TRANSITION", (result as ActionResult.Failed).code)
        assertTrue(repo.state.value.find(orderKey) != null)
    }

    @Test
    fun `without connection the action fails locally`() = runBlocking {
        val task = WatchTask(TaskKind.ORDER, "o-0007", 4, since = 0)
        assertEquals(LocalError.NOT_CONNECTED, (repo.accept(task) as ActionResult.Failed).code)
    }

    @Test
    fun `after a reconnection the sync rebuilds the list without buzzing again`() {
        connect()
        awaitState { it.tasks.isNotEmpty() }
        server.push("""{"type":"table:request","data":{"tableRequestId":"tr-0002","table":4,"kind":"waiter","note":""}}""")
        awaitState { it.tasks.size == 2 }
        runBlocking { withTimeout(3000) { while (buzzes.size < 2) kotlinx.coroutines.delay(10) } }

        // While the watch was away the kitchen delivered o-0007 by hand and readied o-0008.
        server.syncData = """{"orders":[${orderJson(id = "o-0008", readyAt = 2_000)}],"tables":[]}"""
        server.drop()
        runBlocking { withTimeout(3000) { socket.state.first { it != ConnectionState.CONNECTED } } }
        val state = awaitState { it.find(taskKey(TaskKind.ORDER, "o-0008")) != null }

        assertEquals(setOf(requestKey, taskKey(TaskKind.ORDER, "o-0008")), state.tasks.map { it.key }.toSet())
        runBlocking { withTimeout(3000) { while (buzzes.size < 3) kotlinx.coroutines.delay(10) } }
        assertEquals("only o-0008 is new", "o-0008", buzzes.last().single().id)
    }

    @Test
    fun `after a restart the sync brings back the pending requests and en camino`() {
        server.syncData = """{"orders":[${orderJson()}],"tables":[],"serverTime":1000,
            "tableRequests":[{"tableRequestId":"tr-0002","table":4,"kind":"bill","note":"","createdAt":900}],
            "acceptedTasks":[{"kind":"order","id":"o-0007","table":4,"waiterId":"waiter-1","acceptedAt":950}]}"""
        connect()
        val state = awaitState { it.tasks.size == 2 }
        assertTrue(state.find(orderKey)!!.accepted)
        assertEquals(900, state.find(requestKey)!!.since)
        runBlocking { withTimeout(3000) { while (buzzes.isEmpty()) kotlinx.coroutines.delay(10) } }
        assertEquals("one batch, one buzz", 1, buzzes.size)
    }

    @Test
    fun `another watch accepting the request or the table being paid removes it, without buzzing`() {
        connect()
        awaitState { it.tasks.size == 1 }
        server.push("""{"type":"table:request","data":{"tableRequestId":"tr-0002","table":4,"kind":"waiter","note":""}}""")
        server.push("""{"type":"table:request","data":{"tableRequestId":"tr-0003","table":6,"kind":"bill","note":""}}""")
        awaitState { it.tasks.size == 3 }
        runBlocking { withTimeout(3000) { while (buzzes.size < 3) kotlinx.coroutines.delay(10) } }

        server.push("""{"type":"task:accepted","data":{"task":{"kind":"request","id":"tr-0002","table":4,"waiterId":"waiter-1","acceptedAt":1}}}""")
        awaitState { it.find(requestKey) == null }
        server.push("""{"type":"table:status","data":{"table":{"number":6,"capacity":6,"status":"free","waiterId":null}}}""")
        val state = awaitState { it.tasks.size == 1 }
        assertEquals(listOf(orderKey), state.tasks.map { it.key })
        assertEquals("nothing new, nothing buzzes", 3, buzzes.size)
    }
}
