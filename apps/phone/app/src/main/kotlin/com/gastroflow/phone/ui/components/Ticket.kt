package com.gastroflow.phone.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.Spacing

/**
 * The comanda motif (DESIGN.md section 5): a card whose top edge [top] and/or bottom edge [bottom]
 * is perforated with small semicircles, like paper torn from a kitchen printer.
 * The other corners keep the card radius (20).
 */
class PerforatedShape(
    private val top: Boolean = true,
    private val bottom: Boolean = false,
    private val hole: Dp = 5.dp,
    private val pitch: Dp = 16.dp,
    private val corner: Dp = 20.dp,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { hole.toPx() }
        val step = with(density) { pitch.toPx() }
        val c = with(density) { corner.toPx() }
        val topCorner = if (top) CornerRadius.Zero else CornerRadius(c)
        val bottomCorner = if (bottom) CornerRadius.Zero else CornerRadius(c)
        val body = Path().apply {
            addRoundRect(RoundRect(Rect(Offset.Zero, size), topCorner, topCorner, bottomCorner, bottomCorner))
        }
        val holes = Path()
        val count = ((size.width - step) / step).toInt().coerceAtLeast(1)
        val start = (size.width - (count - 1) * step) / 2
        for (i in 0 until count) {
            val x = start + i * step
            if (top) holes.addOval(Rect(Offset(x, 0f), r))
            if (bottom) holes.addOval(Rect(Offset(x, size.height), r))
        }
        return Outline.Generic(Path.combine(PathOperation.Difference, body, holes))
    }
}

/** A dotted line, the separator of every ticket. */
@Composable
fun DottedDivider(modifier: Modifier = Modifier, color: Color = Gastro.colors.hairline) {
    Canvas(modifier.fillMaxWidth().height(2.dp)) {
        val dot = 2.dp.toPx()
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2),
            end = Offset(size.width, size.height / 2),
            strokeWidth = dot,
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, dot * 2.5f)),
        )
    }
}

/**
 * Ticket card: perforated top edge, 1 px hairline border, and a 4 px bar on the left in the color of
 * the status (DESIGN.md section 5). Used for orders and, without the bar, for the cart summary.
 */
@Composable
fun TicketCard(
    modifier: Modifier = Modifier,
    barColor: Color? = null,
    borderColor: Color = Gastro.colors.hairline,
    perforatedBottom: Boolean = false,
    contentPadding: Dp = Spacing.l,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = PerforatedShape(top = true, bottom = perforatedBottom)
    Box(
        modifier
            .clip(shape)
            .background(Gastro.colors.surface)
            .border(Spacing.hairline, borderColor, shape),
    ) {
        if (barColor != null) StatusBar(barColor)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(
                    start = contentPadding + if (barColor != null) Spacing.statusBar else 0.dp,
                    end = contentPadding,
                    top = contentPadding + Spacing.xs,
                    bottom = contentPadding,
                ),
            content = content,
        )
    }
}

@Composable
private fun BoxScope.StatusBar(color: Color) {
    Box(
        Modifier
            .matchParentSize()
            .padding(top = Spacing.m, bottom = Spacing.m),
    ) {
        Box(Modifier.width(Spacing.statusBar).fillMaxHeight().background(color))
    }
}
