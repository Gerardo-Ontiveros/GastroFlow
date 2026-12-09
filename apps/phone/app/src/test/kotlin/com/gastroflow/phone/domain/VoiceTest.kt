package com.gastroflow.phone.domain

import com.gastroflow.phone.MENU
import com.gastroflow.phone.MENU_BY_ID
import com.gastroflow.phone.data.protocol.AcceptedTask
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.SyncData
import com.gastroflow.phone.data.protocol.TaskKind
import com.gastroflow.phone.order
import com.gastroflow.phone.table
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceTest {
    @Test
    fun `out of stock names the ingredient, the dish and what to try`() {
        val cart = Cart(4).setQuantity("tacos_pastor", 0).add("tacos_pastor").setQuantity("tacos_pastor", 2)
        assertEquals(
            "No alcanza el pastor para 2 órdenes de tacos al pastor. Prueba con menos.",
            outOfStockText("Not enough: pastor", cart, MENU_BY_ID),
        )
    }

    @Test
    fun `out of stock with one portion says it ran out`() {
        val cart = Cart(4).add("agua_horchata").add("pozole_rojo")
        assertEquals(
            "Se acabó la horchata: no alcanza para agua de horchata. Quítalo o cambia de platillo.",
            outOfStockText("Not enough: horchata", cart, MENU_BY_ID),
        )
    }

    @Test
    fun `plural ingredients agree with the verb`() {
        val cart = Cart(4).add("chilaquiles_rojos").setQuantity("chilaquiles_rojos", 3)
        assertEquals(
            "No alcanzan los totopos para 3 órdenes de chilaquiles rojos con huevo. Prueba con menos.",
            outOfStockText("Not enough: totopos, egg", cart, MENU_BY_ID),
        )
    }

    @Test
    fun `unknown shortage still says what to do`() {
        assertEquals(
            "No alcanzan los ingredientes para este pedido. Quita algún platillo y vuelve a enviarlo.",
            outOfStockText("Something else", Cart(4).add("tacos_pastor"), MENU_BY_ID),
        )
    }

    @Test
    fun `parse the server message`() {
        assertEquals(listOf("pastor", "tortilla"), parseMissingIngredients("Not enough: pastor, tortilla"))
        assertEquals(emptyList<String>(), parseMissingIngredients("Not enough"))
    }

    @Test
    fun `labels`() {
        assertEquals("Listo para servir", statusLabel(OrderStatus.READY))
        assertEquals("Mesero 2", waiterName("waiter-2"))
        assertEquals("Lácteos", allergenLabel("dairy"))
        assertEquals("Platos fuertes", categoryLabel("mains"))
    }

    // ---- Notices ----

    private val floor = com.gastroflow.phone.domain.reduce(
        FloorState(), FloorEvent.Synced(SyncData(listOf(order("o-1", OrderStatus.PREPARING)), listOf(table(4)), MENU)),
    )

    @Test
    fun `my order becoming ready is a notice, once`() {
        val ready = order("o-1", OrderStatus.READY)
        val after = reduce(floor, FloorEvent.OrderUpdated(ready))
        assertEquals("Mesa 4: listo para servir", orderNotice(floor, after, ready, "waiter-1")?.text)
        // The same event again: nothing new.
        assertNull(orderNotice(after, reduce(after, FloorEvent.OrderUpdated(ready)), ready, "waiter-1"))
    }

    @Test
    fun `delivered is a notice, preparing is not, other waiters are not`() {
        val delivered = order("o-1", OrderStatus.DELIVERED)
        assertEquals(NoticeKind.DELIVERED, orderNotice(floor, reduce(floor, FloorEvent.OrderUpdated(delivered)), delivered, "waiter-1")?.kind)
        val pending = order("o-9", OrderStatus.PENDING)
        assertNull(orderNotice(floor, reduce(floor, FloorEvent.OrderUpdated(pending)), pending, "waiter-1"))
        val theirs = order("o-8", OrderStatus.READY, waiterId = "waiter-2")
        assertNull(orderNotice(floor, reduce(floor, FloorEvent.OrderUpdated(theirs)), theirs, "waiter-1"))
    }

    @Test
    fun `task accepted by my watch`() {
        val task = AcceptedTask(TaskKind.ORDER, "o-1", 4, "waiter-1", 0)
        assertEquals("Tu reloj va por el pedido de la mesa 4", taskNotice(task, "waiter-1")?.text)
        assertNull(taskNotice(task, "waiter-2"))
    }
}
