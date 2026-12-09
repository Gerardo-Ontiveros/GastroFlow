package com.gastroflow.watch.domain

import com.gastroflow.watch.data.protocol.ErrorCode
import com.gastroflow.watch.data.protocol.TableRequestKind
import com.gastroflow.watch.data.protocol.TaskKind
import com.gastroflow.watch.data.ws.LocalError

/*
 * Every text of the watch, in the voice of DESIGN.md section 8: Spanish, short, warm, "tú".
 * On a 1.4-inch screen a sentence has to fit in two lines.
 */

fun waiterName(waiterId: String): String =
    waiterId.removePrefix("waiter-").toIntOrNull()?.let { "Mesero $it" } ?: waiterId

/** What a table asked for, after "Mesa 4": "Mesa 4 pide la cuenta". */
fun requestPhrase(kind: TableRequestKind): String = when (kind) {
    TableRequestKind.BILL -> "pide la cuenta"
    TableRequestKind.CUTLERY -> "pide cubiertos"
    TableRequestKind.WAITER -> "pide mesero"
    TableRequestKind.OTHER -> "te necesita"
}

/** The label of a task in CAPITALS (it goes with +0.08em of letter spacing). */
fun taskLabel(task: WatchTask): String = when {
    task.kind == TaskKind.ORDER && task.accepted -> "EN CAMINO"
    task.kind == TaskKind.ORDER -> "PEDIDO LISTO"
    else -> "SOLICITUD"
}

/** The one-line context under the table number: what to take, or what the table wants. */
fun taskContext(task: WatchTask): String = when (task.kind) {
    TaskKind.ORDER -> task.summary.ifBlank { "Listo para servir" }
    TaskKind.REQUEST -> {
        val phrase = requestPhrase(task.request ?: TableRequestKind.OTHER).replaceFirstChar { it.uppercase() }
        if (task.summary.isBlank()) phrase else "$phrase: ${task.summary}"
    }
}

/** The sentence for screen readers and for the list: "Pedido listo · Mesa 4 · 2× Tacos…". */
fun taskSentence(task: WatchTask): String = when (task.kind) {
    TaskKind.ORDER -> "${if (task.accepted) "En camino" else "Pedido listo"} · Mesa ${task.table} · ${taskContext(task)}"
    TaskKind.REQUEST -> "Mesa ${task.table} ${requestPhrase(task.request ?: TableRequestKind.OTHER)}"
}

/** How long a task has waited, for DM Mono: "ahora", "3 min", "1 h 05". */
fun elapsedLabel(since: Long, now: Long): String {
    val minutes = ((now - since).coerceAtLeast(0) / 60_000).toInt()
    return when {
        minutes < 1 -> "ahora"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60} h ${(minutes % 60).toString().padStart(2, '0')}"
    }
}

/** The two things a waiter can do with a task. */
enum class TaskAction { ACCEPT, DELIVER }

fun actionLabel(action: TaskAction): String = when (action) {
    TaskAction.ACCEPT -> "Aceptar"
    TaskAction.DELIVER -> "Confirmar entrega"
}

/** Passing failures (no wifi, no answer) can be retried; the server's "no" cannot. */
fun canRetry(code: String): Boolean = LocalError.isLocal(code)

fun sendingLabel(action: TaskAction): String = when (action) {
    TaskAction.ACCEPT -> "Aceptando…"
    TaskAction.DELIVER -> "Entregando…"
}

/** Shown for a moment when a task is done, before it leaves the list. */
fun doneLabel(kind: TaskKind, action: TaskAction): String = when {
    action == TaskAction.DELIVER -> "Entregado"
    kind == TaskKind.REQUEST -> "Enterado"
    else -> "En camino"
}

/**
 * Errors say what happened and what to do (DESIGN.md section 8). Never "Error 409". On the watch the
 * "what to do" of a passing failure is the button itself ("Reintentar"), so the text stays at two lines.
 */
fun failureText(code: String, action: TaskAction): String = when (code) {
    LocalError.NOT_CONNECTED -> "Sin conexión. Acércate al wifi."
    LocalError.TIMEOUT -> "El servidor no contestó."
    ErrorCode.NOT_FOUND -> "Esa tarea ya no existe. Vuelve a la lista."
    ErrorCode.FORBIDDEN -> "Esa tarea es de otro mesero."
    ErrorCode.INVALID_TRANSITION -> when (action) {
        TaskAction.ACCEPT -> "Ese pedido ya no está listo. Pregunta en cocina."
        TaskAction.DELIVER -> "Ese pedido ya se había entregado."
    }
    else -> "Algo salió mal. Inténtalo otra vez."
}

/**
 * The empty list, with intention (DESIGN.md section 10). The header already says the connection state,
 * so these say what it MEANS for the waiter, without repeating it.
 */
object EmptyText {
    const val TITLE = "Todo servido."
    const val BODY = "Te aviso cuando haya algo."
    const val CONNECTING_TITLE = "Un momento."
    const val CONNECTING_BODY = "Estoy conectando con el servidor."
    const val OFFLINE_TITLE = "No te llegan avisos."
    const val OFFLINE_BODY = "Acércate al wifi; sigo buscando el servidor."
}
