package com.gastroflow.watch.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.gastroflow.watch.R
import com.gastroflow.watch.data.settings.ServerConfig
import com.gastroflow.watch.domain.waiterName
import com.gastroflow.watch.ui.components.RowButton
import com.gastroflow.watch.ui.components.listPadding
import com.gastroflow.watch.ui.theme.GastroShapes
import com.gastroflow.watch.ui.theme.GastroType
import com.gastroflow.watch.ui.theme.Spacing
import com.gastroflow.watch.ui.theme.WatchColors

/** The same two waiters as the phone (the server's seed). */
val WAITERS = listOf("waiter-1", "waiter-2")

/**
 * Who wears the watch, and where the server is. One tap on a waiter enters: a big single-action
 * button, no form to fill in on a 1.4-inch screen.
 */
@Composable
fun StartScreen(
    server: ServerConfig,
    lastWaiter: String?,
    onEditServer: () -> Unit,
    onEnter: (String) -> Unit,
) {
    val listState = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = listPadding(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            item(key = "brand") { Brand() }
            item(key = "who") { SectionLabel("ENTRA COMO") }
            items(WAITERS, key = { it }) { waiter ->
                RowButton(
                    icon = R.drawable.ic_person,
                    label = waiterName(waiter),
                    secondary = if (waiter == lastWaiter) "Último en este reloj" else null,
                    selected = waiter == lastWaiter,
                    iconTint = if (waiter == lastWaiter) WatchColors.brand else WatchColors.textMuted,
                    onClick = { onEnter(waiter) },
                    modifier = Modifier.transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                )
            }
            item(key = "server-label") { SectionLabel("SERVIDOR") }
            item(key = "server") {
                RowButton(
                    icon = R.drawable.ic_dns,
                    label = "Cambiar",
                    secondary = server.url.removePrefix("ws://"),
                    secondaryStyle = GastroType.mono,
                    onClick = onEditServer,
                    modifier = Modifier.transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                )
            }
        }
    }
}

/** The wordmark: a small achiote table (the launcher icon) and the name in Manrope. */
@Composable
private fun Brand() {
    Column(
        Modifier.fillMaxWidth().padding(bottom = Spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Box(Modifier.size(Spacing.dot).background(WatchColors.brand, GastroShapes.pill))
            Text("GastroFlow", style = GastroType.title, color = WatchColors.text, modifier = Modifier.semantics { heading() })
        }
        Text("Reloj del mesero", style = GastroType.label, color = WatchColors.textMuted, textAlign = TextAlign.Center)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = GastroType.labelCaps,
        color = WatchColors.textMuted,
        modifier = modifier.fillMaxWidth().padding(top = Spacing.xs),
        textAlign = TextAlign.Center,
    )
}
