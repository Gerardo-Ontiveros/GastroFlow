package com.gastroflow.phone.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.domain.allergenLabel
import com.gastroflow.phone.domain.statusLabel
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroShapes
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Motion
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing
import com.gastroflow.phone.ui.theme.statusColor

/**
 * The base chip: radius 12, the accent as a faint tint + border + icon, and the text in the normal
 * text color (accents are not legible as text on `papel`, see Color.kt).
 */
@Composable
fun GastroChip(
    text: String,
    @DrawableRes icon: Int?,
    accent: Color,
    modifier: Modifier = Modifier,
    strikethrough: Boolean = false,
    caps: Boolean = false,
) {
    val tint by animateColorAsState(accent, Motion.state(), label = "chip")
    Row(
        modifier
            .background(tint.copy(alpha = 0.14f), GastroShapes.chip)
            .border(Spacing.hairline, tint.copy(alpha = 0.45f), GastroShapes.chip)
            .padding(horizontal = Spacing.s, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        if (icon != null) GIcon(icon, contentDescription = null, tint = tint, size = 16.dp)
        Text(
            if (caps) text.uppercase() else text,
            style = (if (caps) GastroType.labelCaps else GastroType.label)
                .copy(textDecoration = if (strikethrough) TextDecoration.LineThrough else null),
            color = Gastro.colors.text,
        )
    }
}

/** Order status: color + icon + text, never just the color (DESIGN.md section 2). */
@Composable
fun StatusChip(status: OrderStatus, modifier: Modifier = Modifier) {
    GastroChip(
        text = statusLabel(status),
        icon = statusIcon(status),
        accent = Gastro.colors.statusColor(status),
        modifier = modifier,
        strikethrough = status == OrderStatus.CANCELLED,
    )
}

/** Allergen: small chip with its icon (DESIGN.md section 9, Teléfono). */
@Composable
fun AllergenChip(allergen: String, modifier: Modifier = Modifier) {
    GastroChip(
        text = allergenLabel(allergen),
        icon = allergenIcon(allergen),
        accent = Gastro.colors.textMuted,
        modifier = modifier,
    )
}

/** High priority: `maiz` chip with `noche` text (DESIGN.md section 5). */
@Composable
fun PriorityChip(modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(Palette.maiz, GastroShapes.chip)
            .padding(horizontal = Spacing.s, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        GIcon(com.gastroflow.phone.R.drawable.ic_priority_high, null, tint = Palette.noche, size = 14.dp)
        Text("ALTA", style = GastroType.labelCaps, color = Palette.noche)
    }
}
