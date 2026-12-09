package com.gastroflow.watch.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Text
import com.gastroflow.watch.R
import com.gastroflow.watch.ui.components.GIcon
import com.gastroflow.watch.ui.components.ActionScaffold
import com.gastroflow.watch.ui.components.actionButtonSize
import com.gastroflow.watch.ui.theme.GastroShapes
import com.gastroflow.watch.ui.theme.GastroType
import com.gastroflow.watch.ui.theme.Spacing
import com.gastroflow.watch.ui.theme.WatchColors

/**
 * Types the server address with the watch keyboard. Accepts `ws://ip:port`, `ip:port` or `ip`.
 * The emulator default (10.0.2.2:3000) works without touching this screen.
 */
@Composable
fun ServerScreen(initial: String, onSave: (String) -> String?) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val save = { error = onSave(text) }
    val listState = rememberTransformingLazyColumnState()

    ActionScaffold(
        listState = listState,
        button = {
            EdgeButton(
                onClick = save,
                buttonSize = actionButtonSize(),
                colors = ButtonDefaults.buttonColors(containerColor = WatchColors.brand, contentColor = WatchColors.onAccent),
            ) {
                Text("Guardar", style = GastroType.button)
            }
        },
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "label") { SectionLabel("SERVIDOR") }
            item(key = "field") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .border(
                            Spacing.hairline,
                            if (error != null) WatchColors.error else WatchColors.hairline,
                            GastroShapes.chip,
                        )
                        .padding(horizontal = Spacing.m, vertical = Spacing.m),
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it; error = null },
                        singleLine = true,
                        textStyle = GastroType.mono.copy(color = WatchColors.text, textAlign = TextAlign.Center),
                        cursorBrush = SolidColor(WatchColors.brand),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { save() }),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Dirección del servidor" },
                    )
                }
            }
            item(key = "hint") {
                val message = error
                if (message == null) {
                    Text(
                        "En el emulador: 10.0.2.2:3000",
                        style = GastroType.label,
                        color = WatchColors.textMuted,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                        GIcon(R.drawable.ic_warning, tint = WatchColors.error)
                        Text(message, style = GastroType.label, color = WatchColors.text, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}
