package com.gastroflow.phone.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gastroflow.phone.R
import com.gastroflow.phone.ui.MessageKind
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroShapes
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing

/**
 * The notice bar. Inverted surface (tinta on light, masa on dark) so it stands out without a shadow,
 * and an accent icon that says what kind of notice it is: agave = ready, azul talavera = the watch,
 * chile = something failed.
 */
@Composable
fun GastroSnackbar(text: String, kind: MessageKind, modifier: Modifier = Modifier) {
    val colors = Gastro.colors
    val background = if (colors.isDark) Palette.masa else Palette.tinta
    val content = if (colors.isDark) Palette.tinta else Palette.papel
    val (icon, accent) = when (kind) {
        MessageKind.READY -> R.drawable.ic_notifications to Palette.agave
        MessageKind.SUCCESS -> R.drawable.ic_check_circle to Palette.agave
        MessageKind.TASK -> R.drawable.ic_room_service to Palette.azulTalavera
        MessageKind.ERROR -> R.drawable.ic_warning to Palette.chile
        MessageKind.INFO -> R.drawable.ic_info to Palette.maiz
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.l, vertical = Spacing.s)
            .background(background, GastroShapes.chip)
            .padding(horizontal = Spacing.l, vertical = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Box(Modifier.size(32.dp).background(accent, GastroShapes.pill), contentAlignment = Alignment.Center) {
            GIcon(icon, null, tint = Palette.noche, size = 18.dp)
        }
        Text(text, style = GastroType.bodyStrong, color = content, modifier = Modifier.weight(1f))
    }
}
