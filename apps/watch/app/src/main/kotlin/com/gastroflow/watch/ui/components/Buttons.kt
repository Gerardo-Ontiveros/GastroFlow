package com.gastroflow.watch.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import com.gastroflow.watch.ui.theme.GastroShapes
import com.gastroflow.watch.ui.theme.GastroType
import com.gastroflow.watch.ui.theme.Spacing
import com.gastroflow.watch.ui.theme.WatchColors

/**
 * A full-width row button on carbon (choose a waiter, the server, change waiter): icon, a main line
 * and an optional second line. [selected] adds an achiote border; the check is in the text, not only
 * the color.
 */
@Composable
fun RowButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    secondary: String? = null,
    secondaryStyle: TextStyle = GastroType.label,
    iconTint: Color = WatchColors.textMuted,
    selected: Boolean = false,
    transformation: SurfaceTransformation? = null,
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = GastroShapes.button,
        colors = ButtonDefaults.buttonColors(
            containerColor = WatchColors.surface,
            contentColor = WatchColors.text,
            secondaryContentColor = WatchColors.textMuted,
            iconColor = iconTint,
        ),
        border = BorderStroke(if (selected) Spacing.cardBorder else Spacing.hairline, if (selected) WatchColors.brand else WatchColors.hairline),
        transformation = transformation,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            GIcon(icon, tint = iconTint)
            Column {
                Text(label, style = GastroType.bodyStrong, color = WatchColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (secondary != null) {
                    Text(secondary, style = secondaryStyle, color = WatchColors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
