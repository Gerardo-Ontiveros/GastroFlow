package com.gastroflow.phone.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroShapes
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Spacing

/**
 * An empty list with intention (DESIGN.md section 10): an icon inside a dashed-feeling ring,
 * a short Fraunces title that says how things are, and a line that says what to do.
 */
@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    accent: Color = Gastro.colors.textMuted,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = Spacing.xxl, vertical = Spacing.xxxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Box(
            Modifier.size(72.dp).border(Spacing.hairline, Gastro.colors.hairline, GastroShapes.pill),
            contentAlignment = Alignment.Center,
        ) {
            GIcon(icon, null, tint = accent, size = 32.dp)
        }
        Text(title, style = GastroType.title, color = Gastro.colors.text, textAlign = TextAlign.Center)
        Text(body, style = GastroType.body, color = Gastro.colors.textMuted, textAlign = TextAlign.Center)
        if (action != null) Box(Modifier.padding(top = Spacing.s)) { action() }
    }
}
