package com.gastroflow.phone.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextDecoration
import com.gastroflow.phone.R
import com.gastroflow.phone.data.protocol.NewOrderData
import com.gastroflow.phone.data.protocol.Order
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.Priority
import com.gastroflow.phone.domain.waiterName
import com.gastroflow.phone.ui.formatOrderId
import com.gastroflow.phone.ui.formatTime
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Motion
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing
import com.gastroflow.phone.ui.theme.statusColor

/**
 * An order as a kitchen ticket (DESIGN.md section 5): id and time in DM Mono, table and waiter as a
 * caps label, dotted lines, items with their notes in italics, and the 4 px bar of the status color.
 * [fresh] = it was just created here: the border glows achiote once (Motion.SCREEN), then fades.
 */
@Composable
fun OrderTicket(order: Order, fresh: Boolean, modifier: Modifier = Modifier) {
    val glow = remember(order.id) { Animatable(if (fresh) 1f else 0f) }
    LaunchedEffect(order.id, fresh) {
        if (fresh) glow.animateTo(0f, tween(Motion.SCREEN * 3, easing = Motion.Emphasized))
    }
    val cancelled = order.status == OrderStatus.CANCELLED
    TicketCard(
        modifier = modifier.alpha(if (cancelled || order.status == OrderStatus.DELIVERED) 0.75f else 1f),
        barColor = Gastro.colors.statusColor(order.status),
        borderColor = lerp(Gastro.colors.hairline, Palette.achiote, glow.value),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatOrderId(order.id), style = GastroType.monoStrong, color = Gastro.colors.text)
            Spacer(Modifier.weight(1f))
            Text(formatTime(order.createdAt), style = GastroType.mono, color = Gastro.colors.textMuted)
        }
        Row(
            Modifier.padding(top = Spacing.xs, bottom = Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "MESA ${order.table} · ${waiterName(order.waiterId).uppercase()}",
                style = GastroType.labelCaps,
                color = Gastro.colors.textMuted,
                modifier = Modifier.weight(1f),
            )
            StatusChip(order.status)
        }
        DottedDivider()
        Column(Modifier.padding(vertical = Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            order.items.forEach { item ->
                TicketItem(item.quantity, item.name, item.notes, struck = cancelled)
            }
        }
        if (order.priority == Priority.HIGH || order.status == OrderStatus.PREPARING || order.status == OrderStatus.PENDING) {
            DottedDivider()
            Row(Modifier.padding(top = Spacing.m), verticalAlignment = Alignment.CenterVertically) {
                if (order.priority == Priority.HIGH) PriorityChip()
                Spacer(Modifier.weight(1f))
                if (!cancelled) {
                    Text("${order.estimatedMinutes} min aprox.", style = GastroType.mono, color = Gastro.colors.textMuted)
                }
            }
        }
    }
}

/** `2×  Tacos al pastor` + the notes below in italics. */
@Composable
fun TicketItem(quantity: Int, name: String, notes: String?, struck: Boolean = false) {
    val decoration = if (struck) TextDecoration.LineThrough else null
    Row {
        Text(
            "$quantity×",
            style = GastroType.monoStrong.copy(textDecoration = decoration),
            color = Gastro.colors.text,
            modifier = Modifier.width(Spacing.xxl + Spacing.s),
        )
        Column(Modifier.weight(1f)) {
            Text(name, style = GastroType.bodyStrong.copy(textDecoration = decoration), color = Gastro.colors.text)
            if (!notes.isNullOrBlank()) {
                Text(notes, style = GastroType.note, color = Gastro.colors.textMuted)
            }
        }
    }
}

/** An order still in the outbox (no `ack` yet): dashed feeling, maiz bar, "Por enviar". */
@Composable
fun PendingTicket(order: NewOrderData, nameOf: (String) -> String, modifier: Modifier = Modifier) {
    TicketCard(modifier = modifier, barColor = Palette.maiz) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("POR ENVIAR", style = GastroType.labelCaps, color = Gastro.colors.textMuted, modifier = Modifier.weight(1f))
            GastroChip("Esperando señal", R.drawable.ic_cloud_off, Palette.maiz)
        }
        Text(
            order.clientOrderId,
            style = GastroType.mono,
            color = Gastro.colors.textMuted,
            modifier = Modifier.padding(top = Spacing.xs, bottom = Spacing.m),
        )
        DottedDivider()
        Column(Modifier.padding(top = Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            order.items.forEach { TicketItem(it.quantity, nameOf(it.dishId), it.notes) }
        }
    }
}
