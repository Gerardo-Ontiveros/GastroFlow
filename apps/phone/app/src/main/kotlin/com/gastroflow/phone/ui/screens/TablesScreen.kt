package com.gastroflow.phone.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gastroflow.phone.R
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.Table
import com.gastroflow.phone.data.protocol.TableStatus
import com.gastroflow.phone.data.ws.ConnectionState
import com.gastroflow.phone.domain.FloorState
import com.gastroflow.phone.domain.ordersFor
import com.gastroflow.phone.domain.sortedTables
import com.gastroflow.phone.domain.readyLabel
import com.gastroflow.phone.domain.tableCountLabel
import com.gastroflow.phone.domain.tableStatusLabel
import com.gastroflow.phone.domain.waiterName
import com.gastroflow.phone.ui.components.EmptyState
import com.gastroflow.phone.ui.components.GIcon
import com.gastroflow.phone.ui.components.RoundIconButton
import com.gastroflow.phone.ui.components.ScreenHeader
import com.gastroflow.phone.ui.components.grain
import com.gastroflow.phone.ui.components.tableIcon
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroShapes
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Motion
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing
import com.gastroflow.phone.ui.theme.tableColor

/** The floor plan: 8 tables in a grid, each with a status ring and its big number. */
@Composable
fun TablesScreen(
    floor: FloorState,
    connection: ConnectionState,
    waiterId: String,
    pending: Int,
    dark: Boolean,
    onToggleTheme: () -> Unit,
    onLogout: () -> Unit,
    onOpenTable: (Int) -> Unit,
) {
    val tables = floor.sortedTables()
    Column(Modifier.fillMaxSize().background(Gastro.colors.background).grain()) {
        ScreenHeader(
            title = "Salón",
            eyebrow = waiterName(waiterId) + " · $waiterId",
            connection = connection,
            pending = pending,
            actions = {
                RoundIconButton(
                    if (dark) R.drawable.ic_light_mode else R.drawable.ic_dark_mode,
                    if (dark) "Tema claro" else "Tema oscuro",
                    onToggleTheme,
                )
                RoundIconButton(R.drawable.ic_logout, "Cambiar mesero", onLogout)
            },
        )
        when {
            tables.isEmpty() && !floor.synced -> EmptyState(
                icon = R.drawable.ic_sync,
                title = if (connection == ConnectionState.DISCONNECTED) "Sin señal con la cocina" else "Buscando la cocina…",
                body = if (connection == ConnectionState.DISCONNECTED) {
                    "Revisa el wifi y que el servidor esté prendido. Reintento solo."
                } else {
                    "En cuanto conecte verás las mesas del salón."
                },
                accent = if (connection == ConnectionState.DISCONNECTED) Palette.chile else Palette.maiz,
            )
            tables.isEmpty() -> EmptyState(
                icon = R.drawable.ic_table_restaurant,
                title = "El salón está vacío",
                body = "El servidor no tiene mesas registradas. Pídele a cocina que reinicie la base.",
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(start = Spacing.l, end = Spacing.l, bottom = Spacing.xxl),
                horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
                modifier = Modifier.navigationBarsPadding(),
            ) {
                item(span = { GridItemSpan(2) }) { FloorSummary(tables) }
                items(tables, key = { it.number }) { table ->
                    val ready = floor.ordersFor(table.number).count { it.status == OrderStatus.READY }
                    TableTile(table, waiterId, readyCount = ready, onClick = { onOpenTable(table.number) })
                }
            }
        }
    }
}

/** "3 libres · 4 ocupadas · 1 pide la cuenta", each with its colored dot. */
@Composable
private fun FloorSummary(tables: List<Table>) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.l),
    ) {
        TableStatus.entries.forEach { status ->
            val n = tables.count { it.status == status }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Box(Modifier.padding(end = 2.dp).background(tableColor(status), GastroShapes.pill).padding(4.dp))
                Text("$n", style = GastroType.monoStrong, color = Gastro.colors.text)
                Text(tableCountLabel(status, n), style = GastroType.label, color = Gastro.colors.textMuted)
            }
        }
    }
}

@Composable
private fun TableTile(table: Table, me: String, readyCount: Int, onClick: () -> Unit) {
    val ring by animateColorAsState(tableColor(table.status), Motion.state(), label = "ring")
    val status = tableStatusLabel(table.status)
    val mine = table.waiterId == me
    Column(
        Modifier
            .semantics { contentDescription = "Mesa ${table.number}, $status" }
            .background(Gastro.colors.surface, GastroShapes.card)
            .border(Spacing.hairline, Gastro.colors.hairline, GastroShapes.card)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${table.capacity} lugares", style = GastroType.mono, color = Gastro.colors.textMuted, modifier = Modifier.weight(1f))
            if (readyCount > 0) {
                // Icon AND text: color is never the only signal.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    GIcon(R.drawable.ic_notifications, null, tint = Palette.agave, size = Spacing.l)
                    Text(readyLabel(readyCount), style = GastroType.label, color = Gastro.colors.text)
                }
            }
        }
        Box(Modifier.fillMaxWidth().aspectRatio(1.35f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 6.dp.toPx()
                val radius = size.minDimension / 2 - stroke
                drawCircle(ring, radius, style = Stroke(stroke))
            }
            Text("${table.number}", style = GastroType.displayL, color = Gastro.colors.text)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            GIcon(tableIcon(table.status), null, tint = ring, size = Spacing.l + Spacing.xs)
            Text(status, style = GastroType.bodyStrong, color = Gastro.colors.text)
        }
        Text(
            when {
                table.waiterId == null -> "Sin mesero"
                mine -> "Tu mesa"
                else -> waiterName(table.waiterId)
            },
            style = GastroType.label,
            color = Gastro.colors.textMuted,
        )
    }
}
