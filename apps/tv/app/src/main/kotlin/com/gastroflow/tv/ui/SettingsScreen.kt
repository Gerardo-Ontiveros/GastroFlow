package com.gastroflow.tv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import com.gastroflow.tv.data.settings.ServerConfig
import com.gastroflow.tv.ui.theme.GastroColors
import com.gastroflow.tv.ui.theme.GastroText

/** Change the server IP and port. On a physical TV this is how the TV finds the PC. */
@Composable
fun SettingsScreen(viewModel: BoardViewModel) {
    val saved by viewModel.serverConfig.collectAsStateWithLifecycle()
    val host = rememberTextFieldState(saved.host)
    val port = rememberTextFieldState(saved.port.toString())
    var invalid by remember { mutableStateOf(false) }
    val firstField = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstField.requestFocus() }
    // The saved value loads a moment after the screen opens: show it when it arrives.
    LaunchedEffect(saved) {
        host.setTextAndPlaceCursorAtEnd(saved.host)
        port.setTextAndPlaceCursorAtEnd(saved.port.toString())
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 96.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text("Ajustes del servidor", style = GastroText.Title, color = GastroColors.Brand)
        Text(
            "En el emulador usa 10.0.2.2. En una TV física usa la IP de la computadora (ipconfig).",
            style = GastroText.Body,
            color = GastroColors.Muted,
        )
        Field("IP o nombre del servidor", host, KeyboardType.Uri, onEdit = { invalid = false }, modifier = Modifier.focusRequester(firstField))
        Field("Puerto", port, KeyboardType.Number, DigitsOnly, onEdit = { invalid = false })
        Text(
            "Se conectará a: ws://${host.text.trim()}:${port.text.trim()}",
            style = GastroText.Body,
            color = GastroColors.Muted,
        )
        if (invalid) {
            Text("Dirección no válida: revisa la IP y que el puerto esté entre 1 y 65535.", style = GastroText.Item, color = GastroColors.Late)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SettingsButton("Guardar") { invalid = !viewModel.saveServer(host.text.toString(), port.text.toString()) }
            SettingsButton("Emulador (10.0.2.2:3000)") {
                host.setTextAndPlaceCursorAtEnd(ServerConfig.DEFAULT_HOST)
                port.setTextAndPlaceCursorAtEnd(ServerConfig.DEFAULT_PORT.toString())
                invalid = false
            }
            SettingsButton("Cancelar") { viewModel.closeSettings() }
        }
    }
}

@Composable
private fun Field(
    label: String,
    state: TextFieldState,
    keyboard: KeyboardType,
    filter: InputTransformation? = null,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.drop(1).collect { onEdit() } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = GastroText.Body, color = GastroColors.Muted)
        Box(
            Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(GastroColors.Surface)
                .border(
                    BorderStroke(if (focused) 4.dp else 1.dp, if (focused) GastroColors.Focus else GastroColors.SurfaceHigh),
                    RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            BasicTextField(
                state = state,
                inputTransformation = filter,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TextStyle(color = GastroColors.OnSurface, fontSize = GastroText.Title.fontSize),
                cursorBrush = SolidColor(GastroColors.Brand),
                keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            )
        }
    }
}

private val DigitsOnly = InputTransformation {
    if (!asCharSequence().all(Char::isDigit)) revertAllChanges()
}

@Composable
private fun SettingsButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.colors(
            containerColor = GastroColors.SurfaceHigh,
            contentColor = GastroColors.OnSurface,
            focusedContainerColor = GastroColors.Brand,
            focusedContentColor = GastroColors.Background,
        ),
    ) { Text(label, style = GastroText.Item) }
}
