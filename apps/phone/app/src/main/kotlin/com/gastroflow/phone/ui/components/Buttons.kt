package com.gastroflow.phone.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroShapes
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Motion
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing

/** A slight press: 0.98 in 150 ms, no bounce. */
@Composable
private fun pressScale(source: MutableInteractionSource): Float {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, Motion.micro(), label = "press")
    return scale
}

/** The main action of a screen: achiote fill, noche text (5.2:1), radius 12. Only one per screen. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    trailing: String? = null,
) {
    val source = remember { MutableInteractionSource() }
    val active = enabled && !loading
    val fill by animateColorAsState(
        if (enabled) Palette.achiote else Gastro.colors.hairline, Motion.state(), label = "fill",
    )
    val content = if (enabled) Gastro.colors.onAccent else Gastro.colors.textMuted
    Row(
        modifier
            .scale(pressScale(source))
            .defaultMinSize(minHeight = 56.dp)
            .background(fill, GastroShapes.button)
            .clickable(source, indication = null, enabled = active, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.xl, vertical = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterHorizontally),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), color = content, strokeWidth = 2.dp)
        } else if (icon != null) {
            GIcon(icon, null, tint = content)
        }
        Text(text, style = GastroType.button, color = content, textAlign = TextAlign.Center)
        if (trailing != null) {
            Text("·", style = GastroType.button, color = content)
            Text(trailing, style = GastroType.monoBody, color = content)
        }
    }
}

/**
 * A quieter action: surface + hairline border. [stacked] puts the icon above the text (three in a row
 * still fit on a phone); [compact] narrows the side padding (five tip buttons in a row).
 */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    accent: Color = Palette.achiote,
    stacked: Boolean = false,
    compact: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val border by animateColorAsState(if (selected) accent else Gastro.colors.hairline, Motion.micro(), label = "b")
    val fill by animateColorAsState(
        if (selected) accent.copy(alpha = 0.14f) else Gastro.colors.surface, Motion.micro(), label = "f",
    )
    val box = modifier
        .scale(pressScale(source))
        .alpha(if (enabled) 1f else 0.5f)
        .defaultMinSize(minHeight = Spacing.touch)
        .background(fill, GastroShapes.button)
        .border(if (selected) 2.dp else Spacing.hairline, border, GastroShapes.button)
        .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = if (compact) Spacing.xs else Spacing.l, vertical = Spacing.s)
    val iconTint = if (selected) accent else Gastro.colors.text
    if (stacked) {
        Column(box, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (icon != null) GIcon(icon, null, tint = iconTint, size = Spacing.xl)
            Text(text, style = GastroType.label, color = Gastro.colors.text, textAlign = TextAlign.Center)
        }
    } else {
        Row(
            box,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterHorizontally),
        ) {
            if (icon != null) GIcon(icon, null, tint = iconTint)
            Text(text, style = GastroType.bodyStrong, color = Gastro.colors.text, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

/** Round icon button with a hairline ring (back, theme, +/-). */
@Composable
fun RoundIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .scale(pressScale(source))
            .size(40.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .background(if (filled) Palette.achiote else Gastro.colors.surface, GastroShapes.pill)
            .border(Spacing.hairline, if (filled) Palette.achiote else Gastro.colors.hairline, GastroShapes.pill)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        GIcon(icon, contentDescription, tint = if (filled) Gastro.colors.onAccent else Gastro.colors.text)
    }
}
