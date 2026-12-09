package com.gastroflow.watch.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.wear.compose.material3.Text
import com.gastroflow.watch.data.ws.ConnectionState
import com.gastroflow.watch.ui.theme.GastroShapes
import com.gastroflow.watch.ui.theme.GastroType
import com.gastroflow.watch.ui.theme.Motion
import com.gastroflow.watch.ui.theme.Palette
import com.gastroflow.watch.ui.theme.Spacing
import com.gastroflow.watch.ui.theme.WatchColors

fun connectionLabel(state: ConnectionState): String = when (state) {
    ConnectionState.CONNECTED -> "En línea"
    ConnectionState.CONNECTING -> "Conectando…"
    ConnectionState.DISCONNECTED -> "Sin conexión"
}

/**
 * Discreet: a dot (agave / maiz / chile, as on the TV and the phone) and one muted word, no pill.
 * While connecting the dot breathes slowly (2 s), never blinks; connected, nothing moves (battery).
 */
@Composable
fun ConnectionIndicator(state: ConnectionState, modifier: Modifier = Modifier) {
    val target = when (state) {
        ConnectionState.CONNECTED -> Palette.agave
        ConnectionState.CONNECTING -> Palette.maiz
        ConnectionState.DISCONNECTED -> Palette.chile
    }
    val color by animateColorAsState(target, Motion.state(), label = "dot")
    val label = connectionLabel(state)
    Row(
        modifier.clearAndSetSemantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        val dot = Modifier.size(Spacing.dot)
        if (state == ConnectionState.CONNECTING) {
            val breathing = rememberInfiniteTransition(label = "breath")
            val pulse by breathing.animateFloat(
                initialValue = 1f,
                targetValue = 0.35f,
                animationSpec = infiniteRepeatable(tween(1000, easing = Motion.Emphasized), RepeatMode.Reverse),
                label = "pulse",
            )
            Box(dot.alpha(pulse).background(color, GastroShapes.pill))
        } else {
            Box(dot.background(color, GastroShapes.pill))
        }
        Text(label, style = GastroType.label, color = WatchColors.textMuted)
    }
}
