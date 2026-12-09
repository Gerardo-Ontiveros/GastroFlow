package com.gastroflow.tv.ui

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import com.gastroflow.tv.data.protocol.Order
import com.gastroflow.tv.data.ws.ConnectionState
import com.gastroflow.tv.ui.theme.GastroColors
import com.gastroflow.tv.ui.theme.GastroText

/** Root of the UI: board or settings, plus the beep for new orders. */
@Composable
fun AppScreen(viewModel: BoardViewModel) {
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    NewOrderBeep(viewModel)
    Box(Modifier.fillMaxSize().background(GastroColors.Background)) {
        when (screen) {
            Screen.BOARD -> BoardScreen(viewModel)
            Screen.SETTINGS -> {
                BackHandler { viewModel.closeSettings() }
                SettingsScreen(viewModel)
            }
        }
    }
}

@Composable
private fun NewOrderBeep(viewModel: BoardViewModel) {
    val tone = remember {
        try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
        } catch (_: RuntimeException) {
            null // no audio on this device: the animation still works
        }
    }
    DisposableEffect(tone) { onDispose { tone?.release() } }
    LaunchedEffect(tone) {
        viewModel.newOrderSound.collect { tone?.startTone(ToneGenerator.TONE_PROP_ACK, 250) }
    }
}

@Composable
fun BoardScreen(viewModel: BoardViewModel) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val focusRequester = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    val total = ui.columns.pending.size + ui.columns.preparing.size + ui.columns.ready.size

    // If the focused card leaves the board (delivered, cancelled), focus would be lost and the
    // remote would do nothing. Give it back to the first card.
    LaunchedEffect(total, hasFocus, ui.selectedId) {
        if (total > 0 && !hasFocus && ui.selectedId == null) {
            try {
                focusRequester.requestFocus()
            } catch (_: IllegalStateException) {
                // The first card is not laid out yet; the next change will try again.
            }
        }
    }

    Box(Modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus }) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TopBar(ui, onSettings = viewModel::openSettings)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                val firstId = (ui.columns.pending + ui.columns.preparing + ui.columns.ready).firstOrNull()?.id
                BoardColumn("Pendiente", ui.columns.pending, ui, viewModel, firstId, focusRequester, Modifier.weight(1f))
                BoardColumn("En preparación", ui.columns.preparing, ui, viewModel, firstId, focusRequester, Modifier.weight(1f))
                BoardColumn("Listo", ui.columns.ready, ui, viewModel, firstId, focusRequester, Modifier.weight(1f))
            }
        }

        ui.message?.let { MessageBanner(it, Modifier.align(Alignment.BottomCenter)) }
    }

    ui.selected?.let { order ->
        ActionDialog(order, onAction = { viewModel.perform(order.id, it) }, onDismiss = viewModel::closeActions)
    }
    // The order may disappear while the dialog is open (e.g. someone else delivered it).
    LaunchedEffect(ui.selectedId, ui.selected) {
        if (ui.selectedId != null && ui.selected == null) viewModel.closeActions()
    }
}

@Composable
private fun TopBar(ui: BoardUiState, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("GastroFlow", style = GastroText.Title, color = GastroColors.Brand)
        Text(" Cocina", style = GastroText.Title)
        Spacer(Modifier.weight(1f))
        Counter("Pendiente", ui.columns.pending.size)
        Counter("En preparación", ui.columns.preparing.size)
        Counter("Listo", ui.columns.ready.size)
        Spacer(Modifier.weight(1f))
        ConnectionIndicator(ui.connection)
        Spacer(Modifier.size(16.dp))
        Text(formatClock(ui.now), style = GastroText.Clock, maxLines = 1)
        Spacer(Modifier.size(16.dp))
        Button(
            onClick = onSettings,
            colors = ButtonDefaults.colors(
                containerColor = GastroColors.SurfaceHigh,
                contentColor = GastroColors.OnSurface,
                focusedContainerColor = GastroColors.Brand,
                focusedContentColor = GastroColors.Background,
            ),
        ) { Text("Ajustes", style = GastroText.Body) }
    }
}

@Composable
private fun Counter(label: String, count: Int) {
    Row(
        Modifier.padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("$count", style = GastroText.Title, color = GastroColors.Brand)
        Text(label, style = GastroText.Body, color = GastroColors.Muted, maxLines = 1)
    }
}

@Composable
private fun ConnectionIndicator(state: ConnectionState) {
    val (color, label) = when (state) {
        ConnectionState.CONNECTED -> GastroColors.Ok to "Conectado"
        ConnectionState.CONNECTING -> GastroColors.Warn to "Conectando…"
        ConnectionState.DISCONNECTED -> GastroColors.Late to "Sin conexión"
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(color))
        Text(label, style = GastroText.Body, maxLines = 1)
    }
}

@Composable
private fun BoardColumn(
    title: String,
    orders: List<Order>,
    ui: BoardUiState,
    viewModel: BoardViewModel,
    firstId: String?,
    firstRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    var focusInside by remember { mutableStateOf(false) }
    // A new card at the top would stay hidden above the scroll position. Show it, unless the
    // user is browsing this column with the remote (then we must not move the list under them).
    val topId = orders.firstOrNull()?.id
    LaunchedEffect(topId) { if (!focusInside) listState.animateScrollToItem(0) }

    Column(
        modifier.fillMaxSize().onFocusChanged { focusInside = it.hasFocus },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = GastroText.Header, color = GastroColors.Muted)
        if (orders.isEmpty()) {
            Text("Sin pedidos", style = GastroText.Body, color = GastroColors.Muted)
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp, horizontal = 6.dp),
        ) {
            items(orders, key = { it.id }) { order ->
                OrderCard(
                    order = order,
                    now = ui.now,
                    minutesLate = ui.late[order.id],
                    isNew = order.id in ui.newIds,
                    isBusy = order.id in ui.busyIds,
                    onClick = { viewModel.openActions(order.id) },
                    modifier = Modifier
                        .animateItem()
                        .then(if (order.id == firstId) Modifier.focusRequester(firstRequester) else Modifier),
                )
            }
        }
    }
}

@Composable
private fun MessageBanner(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(bottom = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(GastroColors.Late)
            .padding(horizontal = 28.dp, vertical = 16.dp),
    ) {
        Text(text, style = GastroText.Item, color = Color.White)
    }
}
