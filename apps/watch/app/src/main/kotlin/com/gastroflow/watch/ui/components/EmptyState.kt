package com.gastroflow.watch.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material3.Text
import com.gastroflow.watch.ui.theme.GastroType
import com.gastroflow.watch.ui.theme.Spacing
import com.gastroflow.watch.ui.theme.WatchColors

/** DESIGN.md section 10: an empty list always says something with intention ("Todo servido."). */
@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    tint: Color,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(vertical = Spacing.m),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        GIcon(icon, tint = tint, size = Spacing.iconHero)
        Text(title, style = GastroType.title, color = WatchColors.text, textAlign = TextAlign.Center)
        Text(body, style = GastroType.body, color = WatchColors.textMuted, textAlign = TextAlign.Center)
    }
}
