package com.gastroflow.watch.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import com.gastroflow.watch.ui.theme.GastroShapes
import com.gastroflow.watch.ui.theme.Spacing

/**
 * DESIGN.md section 9: "Pedido listo = borde de pantalla agave. Solicitud de mesa = borde azulTalavera."
 * A ring that follows the edge of the screen (a circle on round watches, the dialog radius on square
 * ones). [progress] (0..1, read while drawing) draws it clockwise from 12 o'clock: it traces itself once when the task
 * opens, then stays still.
 */
@Composable
fun Modifier.screenRing(color: Color, progress: () -> Float = { 1f }): Modifier {
    val round = LocalConfiguration.current.isScreenRound
    return drawWithContent {
        drawContent()
        // Read here, in the draw phase: the ring animates without recomposing the screen.
        val progress = progress()
        if (progress <= 0f) return@drawWithContent
        val stroke = Spacing.screenRing.toPx()
        val inset = stroke / 2
        val area = Size(size.width - stroke, size.height - stroke)
        if (round) {
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceAtMost(1f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = area,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        } else {
            val radius = GastroShapes.dialog.topStart.toPx(size, this)
            drawRoundRect(
                color = color.copy(alpha = color.alpha * progress.coerceAtMost(1f)),
                topLeft = Offset(inset, inset),
                size = area,
                cornerRadius = CornerRadius(radius),
                style = Stroke(width = stroke),
            )
        }
    }
}
