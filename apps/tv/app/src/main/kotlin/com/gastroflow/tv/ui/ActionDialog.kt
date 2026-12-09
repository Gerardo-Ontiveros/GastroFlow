package com.gastroflow.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import com.gastroflow.tv.data.protocol.Order
import com.gastroflow.tv.domain.OrderAction
import com.gastroflow.tv.domain.actionsFor
import com.gastroflow.tv.ui.theme.GastroColors
import com.gastroflow.tv.ui.theme.GastroText

/** Opens with OK on a card. It offers only what [actionsFor] allows for the order's status. */
@Composable
fun ActionDialog(order: Order, onAction: (OrderAction) -> Unit, onDismiss: () -> Unit) {
    val actions = actionsFor(order.status)
    val firstButton = remember { FocusRequester() }
    LaunchedEffect(order.id, order.status) {
        try {
            firstButton.requestFocus()
        } catch (_: IllegalStateException) {
            // The button is not on screen yet; the dialog will take focus by itself.
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .width(520.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(GastroColors.Surface)
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("${order.id} · Mesa ${order.table}", style = GastroText.Title)
            Text(order.items.joinToString(", ") { formatItem(it) }, style = GastroText.Body, color = GastroColors.Muted)

            if (actions.isEmpty()) {
                Text(
                    "Sin acciones: el mesero confirma la entrega desde su reloj.",
                    style = GastroText.Body,
                    textAlign = TextAlign.Start,
                )
            }
            actions.forEachIndexed { index, action ->
                DialogButton(
                    label = action.label,
                    danger = action == OrderAction.CANCEL,
                    onClick = { onAction(action) },
                    modifier = if (index == 0) Modifier.focusRequester(firstButton) else Modifier,
                )
            }
            DialogButton(
                label = "Cerrar",
                danger = false,
                onClick = onDismiss,
                modifier = if (actions.isEmpty()) Modifier.focusRequester(firstButton) else Modifier,
            )
        }
    }
}

@Composable
private fun DialogButton(label: String, danger: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = ButtonDefaults.colors(
            containerColor = GastroColors.SurfaceHigh,
            contentColor = GastroColors.OnSurface,
            focusedContainerColor = if (danger) GastroColors.Late else GastroColors.Brand,
            focusedContentColor = if (danger) GastroColors.OnSurface else GastroColors.Background,
        ),
    ) {
        Text(label, style = GastroText.Item)
    }
}
