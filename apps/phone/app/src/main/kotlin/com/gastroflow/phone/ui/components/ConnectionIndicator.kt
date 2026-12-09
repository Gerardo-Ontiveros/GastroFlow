package com.gastroflow.phone.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gastroflow.phone.data.ws.ConnectionState
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroShapes
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Motion
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing

fun connectionLabel(state: ConnectionState): String = when (state) {
    ConnectionState.CONNECTED -> "En línea"
    ConnectionState.CONNECTING -> "Conectando…"
    ConnectionState.DISCONNECTED -> "Sin conexión"
}

/**
 * The connection dot (agave / maiz / chile), always with its word. While connecting, the dot breathes
 * slowly (2 s), never blinks.
 */
@Composable
fun ConnectionIndicator(state: ConnectionState, modifier: Modifier = Modifier, pending: Int = 0) {
    val target = when (state) {
        ConnectionState.CONNECTED -> Palette.agave
        ConnectionState.CONNECTING -> Palette.maiz
        ConnectionState.DISCONNECTED -> Palette.chile
    }
    val color by animateColorAsState(target, Motion.state(), label = "dot")
    val breathing = rememberInfiniteTransition(label = "breath")
    val pulse by breathing.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(1000, easing = Motion.Emphasized), RepeatMode.Reverse),
        label = "pulse",
    )
    val label = connectionLabel(state) + if (pending > 0) " · $pending por enviar" else ""
    Row(
        modifier
            .semantics { contentDescription = label }
            .background(Gastro.colors.surface, GastroShapes.pill)
            .border(Spacing.hairline, Gastro.colors.hairline, GastroShapes.pill)
            .padding(horizontal = Spacing.m, vertical = Spacing.xs + 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Box(
            Modifier
                .size(8.dp)
                .alpha(if (state == ConnectionState.CONNECTING) pulse else 1f)
                .background(color, GastroShapes.pill),
        )
        Text(label, style = GastroType.label, color = Gastro.colors.text)
    }
}
