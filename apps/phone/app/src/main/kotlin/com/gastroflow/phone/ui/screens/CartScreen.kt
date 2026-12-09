package com.gastroflow.phone.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.gastroflow.phone.R
import com.gastroflow.phone.data.protocol.Priority
import com.gastroflow.phone.data.ws.ConnectionState
import com.gastroflow.phone.domain.Cart
import com.gastroflow.phone.domain.CartLine
import com.gastroflow.phone.domain.FloorState
import com.gastroflow.phone.domain.amount
import com.gastroflow.phone.domain.formatPesos
import com.gastroflow.phone.domain.total
import com.gastroflow.phone.ui.components.DottedDivider
import com.gastroflow.phone.ui.components.EmptyState
import com.gastroflow.phone.ui.components.GIcon
import com.gastroflow.phone.ui.components.GastroTextField
import com.gastroflow.phone.ui.components.PrimaryButton
import com.gastroflow.phone.ui.components.ScreenHeader
import com.gastroflow.phone.ui.components.SecondaryButton
import com.gastroflow.phone.ui.components.TicketCard
import com.gastroflow.phone.ui.components.grain
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroShapes
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Motion
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing

/** The order before it goes to the kitchen: quantities, notes, priority and a ticket-style summary. */
@Composable
fun CartScreen(
    cart: Cart?,
    floor: FloorState,
    connection: ConnectionState,
    pending: Int,
    sending: Boolean,
    error: String?,
    onBack: () -> Unit,
    onQuantity: (String, Int) -> Unit,
    onNotes: (String, String) -> Unit,
    onPriority: (Priority) -> Unit,
    onSend: () -> Unit,
) {
    val menu = floor.menu.associateBy { it.id }
    Column(Modifier.fillMaxSize().background(Gastro.colors.background).grain().imePadding()) {
        ScreenHeader(
            title = "Tu pedido",
            eyebrow = cart?.let { "Mesa ${it.table}" },
            connection = connection,
            pending = pending,
            onBack = onBack,
        )
        if (cart == null || cart.isEmpty) {
            EmptyState(
                icon = R.drawable.ic_shopping_bag,
                title = "Aún no hay nada aquí",
                body = "Vuelve al menú y elige los platillos de la mesa.",
            )
            return@Column
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            AnimatedVisibility(error != null, enter = expandVertically(Motion.state()) + fadeIn(Motion.state()), exit = shrinkVertically(Motion.state()) + fadeOut(Motion.micro())) {
                ErrorCard(error.orEmpty())
            }
            TicketCard(perforatedBottom = true) {
                Text("COMANDA · MESA ${cart.table}", style = GastroType.labelCaps, color = Gastro.colors.textMuted)
                DottedDivider(Modifier.padding(vertical = Spacing.m))
                cart.lines.forEachIndexed { index, line ->
                    CartLineRow(
                        line = line,
                        name = menu[line.dishId]?.name ?: line.dishId,
                        amount = line.amount(menu),
                        unavailable = line.dishId in floor.depleted,
                        onQuantity = { onQuantity(line.dishId, it) },
                        onNotes = { onNotes(line.dishId, it) },
                    )
                    if (index < cart.lines.lastIndex) DottedDivider(Modifier.padding(vertical = Spacing.m))
                }
                DottedDivider(Modifier.padding(vertical = Spacing.m))
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text("TOTAL", style = GastroType.labelCaps, color = Gastro.colors.textMuted)
                        Text("${cart.itemCount} platillos", style = GastroType.mono, color = Gastro.colors.textMuted)
                    }
                    Text(formatPesos(cart.total(menu)), style = GastroType.displayM, color = Gastro.colors.text)
                }
            }
            Text("PRIORIDAD", style = GastroType.labelCaps, color = Gastro.colors.textMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                SecondaryButton(
                    "Normal",
                    onClick = { onPriority(Priority.NORMAL) },
                    selected = cart.priority == Priority.NORMAL,
                    icon = R.drawable.ic_schedule,
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton(
                    "Alta",
                    onClick = { onPriority(Priority.HIGH) },
                    selected = cart.priority == Priority.HIGH,
                    icon = R.drawable.ic_priority_high,
                    accent = Palette.maiz,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                if (cart.priority == Priority.HIGH) "Cocina la pone al frente de la fila." else "Entra a la fila en orden de llegada.",
                style = GastroType.label,
                color = Gastro.colors.textMuted,
                modifier = Modifier.padding(bottom = Spacing.l),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .background(Gastro.colors.surface)
                .border(Spacing.hairline, Gastro.colors.hairline)
                .navigationBarsPadding()
                .padding(Spacing.l),
        ) {
            PrimaryButton(
                text = if (connection == ConnectionState.CONNECTED) "Enviar a cocina" else "Guardar y enviar al conectar",
                icon = R.drawable.ic_send,
                trailing = formatPesos(cart.total(menu)),
                onClick = onSend,
                loading = sending,
                enabled = cart.lines.none { it.dishId in floor.depleted },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CartLineRow(
    line: CartLine,
    name: String,
    amount: Long,
    unavailable: Boolean,
    onQuantity: (Int) -> Unit,
    onNotes: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Row(verticalAlignment = Alignment.Top) {
            Text(name, style = GastroType.bodyStrong, color = Gastro.colors.text, modifier = Modifier.weight(1f))
            Text(formatPesos(amount), style = GastroType.monoStrong, color = Gastro.colors.text, modifier = Modifier.padding(start = Spacing.m))
        }
        if (unavailable) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                GIcon(R.drawable.ic_warning, null, tint = Palette.chile, size = Spacing.l)
                Text("Se acabó mientras pedías. Quítalo para enviar.", style = GastroType.label, color = Gastro.colors.text)
            }
        }
        Stepper(line.quantity, onQuantity)
        GastroTextField(
            value = line.notes,
            onValueChange = onNotes,
            placeholder = "Notas: sin cebolla, bien dorado…",
            style = GastroType.note,
        )
    }
}

/** What went wrong and what to do (DESIGN.md voice), with a chile border and icon. */
@Composable
fun ErrorCard(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Gastro.colors.surface, GastroShapes.card)
            .border(Spacing.hairline * 2, Palette.chile, GastroShapes.card)
            .padding(Spacing.l),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        GIcon(R.drawable.ic_warning, null, tint = Palette.chile, size = Spacing.xl)
        Text(text, style = GastroType.bodyStrong, color = Gastro.colors.text, modifier = Modifier.weight(1f))
    }
}
