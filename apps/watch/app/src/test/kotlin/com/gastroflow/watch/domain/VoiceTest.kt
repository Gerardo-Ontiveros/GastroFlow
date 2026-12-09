package com.gastroflow.watch.domain

import com.gastroflow.watch.SUMMARY
import com.gastroflow.watch.data.protocol.ErrorCode
import com.gastroflow.watch.data.protocol.TableRequestKind
import com.gastroflow.watch.data.protocol.TaskKind
import com.gastroflow.watch.data.ws.LocalError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTest {
    private val order = WatchTask(TaskKind.ORDER, "o-0007", 4, SUMMARY, since = 0)
    private fun request(kind: TableRequestKind, note: String = "") =
        WatchTask(TaskKind.REQUEST, "tr-0002", 4, note, request = kind, since = 0)

    @Test
    fun `the list sentences read like the task says`() {
        assertEquals("Pedido listo · Mesa 4 · $SUMMARY", taskSentence(order))
        assertEquals("Mesa 4 pide la cuenta", taskSentence(request(TableRequestKind.BILL)))
        assertEquals("Mesa 4 pide cubiertos", taskSentence(request(TableRequestKind.CUTLERY)))
        assertEquals("Mesa 4 pide mesero", taskSentence(request(TableRequestKind.WAITER)))
        assertEquals("Mesa 4 te necesita", taskSentence(request(TableRequestKind.OTHER)))
    }

    @Test
    fun `context of a request adds its note`() {
        assertEquals("Pide la cuenta", taskContext(request(TableRequestKind.BILL)))
        assertEquals("Pide la cuenta: con tarjeta", taskContext(request(TableRequestKind.BILL, "con tarjeta")))
        assertEquals(SUMMARY, taskContext(order))
        assertEquals("Listo para servir", taskContext(order.copy(summary = "")))
    }

    @Test
    fun `labels are capitals and change once accepted`() {
        assertEquals("PEDIDO LISTO", taskLabel(order))
        assertEquals("EN CAMINO", taskLabel(order.copy(accepted = true)))
        assertEquals("SOLICITUD", taskLabel(request(TableRequestKind.BILL)))
    }

    @Test
    fun `elapsed time is short`() {
        assertEquals("ahora", elapsedLabel(since = 0, now = 59_000))
        assertEquals("3 min", elapsedLabel(since = 0, now = 3 * 60_000))
        assertEquals("1 h 05", elapsedLabel(since = 0, now = 65 * 60_000))
        assertEquals("a clock slightly behind the server is not negative", "ahora", elapsedLabel(since = 5_000, now = 0))
    }

    @Test
    fun `errors say what happened and what to do, never the code`() {
        val codes = listOf(LocalError.NOT_CONNECTED, LocalError.TIMEOUT, ErrorCode.NOT_FOUND, ErrorCode.FORBIDDEN, ErrorCode.INVALID_TRANSITION, "WHATEVER")
        for (action in TaskAction.entries) {
            for (code in codes) {
                val text = failureText(code, action)
                assertFalse("$code leaks into \"$text\"", text.contains(code))
                assertTrue(text.endsWith("."))
            }
        }
        assertEquals("Ese pedido ya no está listo. Pregunta en cocina.", failureText(ErrorCode.INVALID_TRANSITION, TaskAction.ACCEPT))
        assertEquals("Ese pedido ya se había entregado.", failureText(ErrorCode.INVALID_TRANSITION, TaskAction.DELIVER))
    }

    @Test
    fun `only passing failures offer a retry`() {
        assertTrue(canRetry(LocalError.NOT_CONNECTED))
        assertTrue(canRetry(LocalError.TIMEOUT))
        for (code in listOf(ErrorCode.NOT_FOUND, ErrorCode.FORBIDDEN, ErrorCode.INVALID_TRANSITION)) {
            assertFalse("$code cannot be fixed by retrying", canRetry(code))
        }
    }

    @Test
    fun `button texts`() {
        assertEquals("Aceptar", actionLabel(TaskAction.ACCEPT))
        assertEquals("Confirmar entrega", actionLabel(TaskAction.DELIVER))
        assertEquals("Entregado", doneLabel(TaskKind.ORDER, TaskAction.DELIVER))
        assertEquals("Enterado", doneLabel(TaskKind.REQUEST, TaskAction.ACCEPT))
        assertEquals("En camino", doneLabel(TaskKind.ORDER, TaskAction.ACCEPT))
    }

    @Test
    fun `order and request vibrate differently`() {
        val order = Vibrations.patternFor(TaskKind.ORDER)
        val request = Vibrations.patternFor(TaskKind.REQUEST)
        assertFalse(order.contentEquals(request))
        assertEquals("order: two long pulses", 2, order.buzzes().size)
        assertEquals("request: three short taps", 3, request.buzzes().size)
        assertTrue(order.buzzes().min() > request.buzzes().max())
        assertEquals("starts at once", 0L, order.first())
    }

    /** The odd positions of a waveform are the buzzes (even ones are pauses). */
    private fun LongArray.buzzes() = filterIndexed { i, _ -> i % 2 == 1 }

    @Test
    fun `waiter names`() {
        assertEquals("Mesero 1", waiterName("waiter-1"))
        assertEquals("ana", waiterName("ana"))
    }
}
