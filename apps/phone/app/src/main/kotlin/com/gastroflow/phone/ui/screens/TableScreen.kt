package com.gastroflow.phone.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import com.gastroflow.phone.R
import com.gastroflow.phone.data.protocol.NewOrderData
import com.gastroflow.phone.data.protocol.TableRequestKind
import com.gastroflow.phone.data.protocol.TableStatus
import com.gastroflow.phone.data.ws.ConnectionState
import com.gastroflow.phone.domain.FloorState
import com.gastroflow.phone.domain.dish
import com.gastroflow.phone.domain.accessTo
import com.gastroflow.phone.domain.ordersFor
import com.gastroflow.phone.domain.requestLabel
import com.gastroflow.phone.domain.tableStatusLabel
import com.gastroflow.phone.ui.components.EmptyState
import com.gastroflow.phone.ui.components.GastroChip
import com.gastroflow.phone.ui.components.GastroTextField
import com.gastroflow.phone.ui.components.OrderTicket
import com.gastroflow.phone.ui.components.PendingTicket
import com.gastroflow.phone.ui.components.PrimaryButton
import com.gastroflow.phone.ui.components.ScreenHeader
import com.gastroflow.phone.ui.components.SecondaryButton
import com.gastroflow.phone.ui.components.grain
import com.gastroflow.phone.ui.components.requestIcon
import com.gastroflow.phone.ui.components.tableIcon
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroShapes
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Motion
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing
import com.gastroflow.phone.ui.theme.tableColor

private val REQUESTS = listOf(TableRequestKind.WAITER, TableRequestKind.CUTLERY, TableRequestKind.OTHER)

/** One table: its orders as tickets with live status, quick requests, and "Pedir cuenta". */
@Composable
fun TableScreen(
    number: Int,
    floor: FloorState,
    waiterId: String,
    connection: ConnectionState,
    pending: List<NewOrderData>,
    fresh: Set<String>,
    busyRequest: TableRequestKind?,
    onBack: () -> Unit,
    onRequest: (TableRequestKind, String) -> Unit,
    onTakeOrder: () -> Unit,
    onBill: () -> Unit,
) {
    val table = floor.tables[number]
    val status = table?.status ?: TableStatus.FREE
    val orders = floor.ordersFor(number)
    val waiting = pending.filter { it.table == number }
    val free = status == TableStatus.FREE
    val access = floor.accessTo(number, waiterId, queued = waiting.size)
    var askNote by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(Gastro.colors.background).grain()) {
        ScreenHeader(
            title = "Mesa $number",
            eyebrow = table?.let { "${it.capacity} lugares" },
            connection = connection,
            pending = pending.size,
            onBack = onBack,
            trailingTitle = {
                GastroChip(tableStatusLabel(status), tableIcon(status), tableColor(status), Modifier.padding(bottom = Spacing.xs))
            },
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.l),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            REQUESTS.forEach { kind ->
                SecondaryButton(
                    text = requestLabel(kind),
                    icon = requestIcon(kind),
                    enabled = access.canRequest && busyRequest == null,
                    selected = busyRequest == kind,
                    accent = Palette.azulTalavera,
                    stacked = true,
                    onClick = { if (kind == TableRequestKind.OTHER) askNote = true else onRequest(kind, "") },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (free) {
            Text(
                "La mesa está libre: los avisos se activan con el primer pedido.",
                style = GastroType.hint,
                color = Gastro.colors.textMuted,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
            )
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            if (orders.isEmpty() && waiting.isEmpty()) {
                item {
                    EmptyState(
                        icon = R.drawable.ic_table_restaurant,
                        title = if (free) "Mesa lista para recibir" else "Aún sin comandas",
                        body = if (free) "Cuando se sienten, toma la orden y aquí verás cada pedido." else "Toma la orden; los pedidos aparecen aquí con su estado en vivo.",
                        accent = tableColor(status),
                    )
                }
            }
            items(waiting, key = { it.clientOrderId }) { order ->
                PendingTicket(order, nameOf = { floor.dish(it)?.name ?: it })
            }
            items(orders, key = { it.id }) { order ->
                // A new order slides in from above (DESIGN.md section 7).
                val appear = remember(order.id) { MutableTransitionState(order.id !in fresh).apply { targetState = true } }
                AnimatedVisibility(
                    visibleState = appear,
                    modifier = Modifier.animateItem(
                        fadeInSpec = Motion.state(),
                        placementSpec = Motion.state(),
                        fadeOutSpec = Motion.micro(),
                    ),
                    enter = slideInVertically(tween(Motion.SCREEN, easing = Motion.Emphasized)) { -it / 3 } +
                        fadeIn(tween(Motion.SCREEN, easing = Motion.Emphasized)),
                ) {
                    OrderTicket(order, fresh = order.id in fresh)
                }
            }
        }
        access.reason?.let { reason ->
            Text(
                reason,
                style = GastroType.hint,
                color = Gastro.colors.textMuted,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(Gastro.colors.surface)
                .border(Spacing.hairline, Gastro.colors.hairline)
                .navigationBarsPadding()
                .padding(Spacing.l),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SecondaryButton(
                text = "Tomar orden",
                icon = R.drawable.ic_restaurant_menu,
                onClick = onTakeOrder,
                enabled = access.canOrder,
                modifier = Modifier.weight(1f),
            )
            PrimaryButton(
                text = "Pedir cuenta",
                icon = R.drawable.ic_receipt_long,
                onClick = onBill,
                enabled = access.canBill,
                modifier = Modifier.weight(1.2f),
            )
        }
    }

    if (askNote) {
        NoteDialog(
            onDismiss = { askNote = false },
            onSend = { note -> askNote = false; onRequest(TableRequestKind.OTHER, note) },
        )
    }
}

/** "Otra cosa": a short note for the watch. The only dialog of the app, so the only shadow (warm, 30 %). */
@Composable
private fun NoteDialog(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = GastroShapes.dialog,
        containerColor = Gastro.colors.surface,
        modifier = Modifier.shadow(Spacing.xl, GastroShapes.dialog, ambientColor = Palette.shadow, spotColor = Palette.shadow),
        title = { Text("¿Qué necesita la mesa?", style = GastroType.title, color = Gastro.colors.text) },
        text = {
            GastroTextField(
                value = note,
                onValueChange = { note = it.take(200) },
                placeholder = "Ej. una silla para bebé",
                singleLine = false,
            )
        },
        confirmButton = { PrimaryButton("Avisar", onClick = { onSend(note) }, enabled = note.isNotBlank()) },
        dismissButton = { SecondaryButton("Cancelar", onClick = onDismiss) },
    )
}
