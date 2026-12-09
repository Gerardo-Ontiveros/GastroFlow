package com.gastroflow.tv.data

import com.gastroflow.tv.data.protocol.OrderStatus
import com.gastroflow.tv.data.repository.OrdersRepository
import com.gastroflow.tv.data.ws.ConnectionState
import com.gastroflow.tv.data.ws.GastroSocket
import com.gastroflow.tv.data.ws.Reply
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The repository against a fake server: the whole path from the wire to the board. */
class OrdersRepositoryTest {
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private lateinit var server: FakeKitchenServer
    private lateinit var socket: GastroSocket
    private lateinit var repository: OrdersRepository

    @Before
    fun setUp() {
        server = FakeKitchenServer()
        server.start()
        socket = GastroSocket(OkHttpClient(), scope, requestTimeoutMs = 500, backoff = { 50 })
        repository = OrdersRepository(socket, scope)
        socket.start(server.url, "tv-test")
        runBlocking { withTimeout(3000) { repository.connection.first { it == ConnectionState.CONNECTED } } }
    }

    @After
    fun tearDown() {
        socket.stop()
        scope.cancel()
        server.stop()
    }

    private fun awaitBoard(what: String, check: (com.gastroflow.tv.domain.BoardState) -> Boolean) = runBlocking {
        try {
            withTimeout(3000) { repository.board.first(check) }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("board never reached: $what (is ${repository.board.value})", e)
        }
    }

    @Test
    fun `order new reaches the board and is announced once`() = runBlocking {
        val announced = async { withTimeout(3000) { repository.newOrders.first() } }
        kotlinx.coroutines.delay(50) // let the collector subscribe
        server.push("""{"type":"order:new","data":{"order":${server.orderJson()}}}""")

        assertEquals("o-0007", announced.await())
        awaitBoard("o-0007 on board") { "o-0007" in it.orders }
        Unit
    }

    @Test
    fun `status event moves the order and late event marks it`() {
        server.push("""{"type":"order:new","data":{"order":${server.orderJson()}}}""")
        server.push("""{"type":"order:status","data":{"order":${server.orderJson("preparing")}}}""")
        server.push("""{"type":"order:late","data":{"orderId":"o-0007","minutesLate":2}}""")

        val board = awaitBoard("late mark") { it.late["o-0007"] == 2 }
        assertEquals(OrderStatus.PREPARING, board.orders.getValue("o-0007").status)
    }

    @Test
    fun `delivered order leaves the board`() {
        server.push("""{"type":"order:new","data":{"order":${server.orderJson()}}}""")
        awaitBoard("order on board") { "o-0007" in it.orders }
        server.push("""{"type":"order:status","data":{"order":${server.orderJson("delivered")}}}""")
        awaitBoard("order gone") { it.orders.isEmpty() }
    }

    @Test
    fun `change status resolves with the ack`() = runBlocking {
        assertTrue(repository.changeStatus("o-0007", OrderStatus.PREPARING) is Reply.Ok)
    }

    @Test
    fun `the new sync after a reconnect replaces the board`() {
        server.push("""{"type":"order:new","data":{"order":${server.orderJson()}}}""")
        awaitBoard("order on board") { "o-0007" in it.orders }

        server.dropConnection() // the fake answers every register with an empty sync
        awaitBoard("board replaced by the empty sync") { it.orders.isEmpty() }
    }
}
