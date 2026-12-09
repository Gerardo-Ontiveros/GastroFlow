package com.gastroflow.tv.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.gastroflow.tv.data.protocol.Order
import com.gastroflow.tv.data.protocol.OrderStatus
import com.gastroflow.tv.data.protocol.Priority
import com.gastroflow.tv.domain.elapsedMillis
import com.gastroflow.tv.ui.theme.GastroColors
import com.gastroflow.tv.ui.theme.GastroText

private val CardShape = RoundedCornerShape(16.dp)

@Composable
fun OrderCard(
    order: Order,
    now: Long,
    minutesLate: Int?,
    isNew: Boolean,
    isBusy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLate = minutesLate != null
    val pulse by rememberInfiniteTransition(label = "new").animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "pulse",
    )
    val restingBorder = when {
        isLate -> BorderStroke(3.dp, GastroColors.Late)
        isNew -> BorderStroke(4.dp, GastroColors.Brand.copy(alpha = pulse))
        else -> BorderStroke(1.dp, GastroColors.SurfaceHigh)
    }
    val container = if (isLate) GastroColors.LateSurface else GastroColors.Surface

    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(CardShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = container,
            contentColor = GastroColors.OnSurface,
            focusedContainerColor = if (isLate) Color(0xFF5E2227) else GastroColors.SurfaceHigh,
            focusedContentColor = GastroColors.OnSurface,
            pressedContainerColor = GastroColors.SurfaceHigh,
            pressedContentColor = GastroColors.OnSurface,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(restingBorder, shape = CardShape),
            focusedBorder = Border(BorderStroke(4.dp, GastroColors.Focus), shape = CardShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
    ) {
        Box {
            CardContent(order, now, minutesLate, isNew)
            if (isBusy) BusyOverlay()
        }
    }
}

@Composable
private fun CardContent(order: Order, now: Long, minutesLate: Int?, isNew: Boolean) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(order.id, style = GastroText.CardId)
            Text("Mesa ${order.table}", style = GastroText.Header, color = GastroColors.Brand)
        }
        if (isNew || order.priority == Priority.HIGH) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isNew) Badge("NUEVO", GastroColors.Brand, GastroColors.Background)
                if (order.priority == Priority.HIGH) Badge("PRIORIDAD ALTA", GastroColors.Late, Color.White)
            }
        }

        order.items.forEach { item ->
            Column {
                Text(formatItem(item), style = GastroText.Item)
                if (!item.notes.isNullOrBlank()) {
                    Text(
                        "↳ ${item.notes}",
                        style = GastroText.Body,
                        color = GastroColors.Warn,
                        fontStyle = FontStyle.Italic,
                    )
                }
            }
        }

        Text("Mesero: ${order.waiterId}", style = GastroText.Body, color = GastroColors.Muted)
        TimerRow(order, now, minutesLate)
    }
}

@Composable
private fun TimerRow(order: Order, now: Long, minutesLate: Int?) {
    when (order.status) {
        OrderStatus.READY -> {
            val waiting = order.readyAt?.let { (now - it).coerceAtLeast(0) }
            Text(
                if (waiting != null) "Esperando entrega ${formatElapsed(waiting)}" else "Listo para entregar",
                style = GastroText.Item,
                color = GastroColors.Ok,
            )
        }
        else -> {
            val elapsed = elapsedMillis(order, now) ?: return
            val progress = timeProgress(elapsed, order)
            val color = when {
                minutesLate != null || progress >= 1f -> GastroColors.Late
                progress >= 0.8f -> GastroColors.Warn
                else -> GastroColors.Ok
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(formatElapsed(elapsed), style = GastroText.Timer, color = color)
                Text("/ ${order.estimatedMinutes} min", style = GastroText.Body, color = GastroColors.Muted)
                Spacer(Modifier.weight(1f))
                if (minutesLate != null) Badge("+$minutesLate min", GastroColors.Late, Color.White)
            }
            ProgressBar(progress.coerceIn(0f, 1f), color)
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float, color: Color) {
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(GastroColors.SurfaceHigh)) {
        Box(Modifier.fillMaxWidth(fraction).height(8.dp).background(color))
    }
}

@Composable
fun Badge(text: String, background: Color, content: Color) {
    Box(
        Modifier.clip(RoundedCornerShape(8.dp)).background(background).padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, color = content, style = GastroText.Body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
    }
}

/** Covers the card while its request waits for the `ack`. */
@Composable
private fun BoxScope.BusyOverlay() {
    Box(
        Modifier.matchParentSize().background(Color(0xCC0E1116)),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Spinner(Modifier.size(28.dp))
            Text("Enviando…", style = GastroText.Item)
        }
    }
}
