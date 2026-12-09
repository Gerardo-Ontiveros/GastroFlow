package com.gastroflow.phone.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroShapes
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing

/** A text field in our own style: raised surface, hairline that turns achiote on focus. */
@Composable
fun GastroTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    style: TextStyle = GastroType.body,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    singleLine: Boolean = true,
    error: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor = when {
        error != null -> Palette.chile
        focused -> Palette.achiote
        else -> Gastro.colors.hairline
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        if (label != null) Text(label.uppercase(), style = GastroType.labelCaps, color = Gastro.colors.textMuted)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = style.copy(color = Gastro.colors.text),
            cursorBrush = SolidColor(Palette.achiote),
            keyboardOptions = keyboardOptions,
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            decorationBox = { inner ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Gastro.colors.surfaceRaised, GastroShapes.chip)
                        .border(if (focused) Spacing.hairline * 2 else Spacing.hairline, borderColor, GastroShapes.chip)
                        .padding(horizontal = Spacing.m, vertical = Spacing.m),
                ) {
                    if (value.isEmpty()) Text(placeholder, style = style, color = Gastro.colors.textMuted)
                    inner()
                }
            },
        )
        if (error != null) Text(error, style = GastroType.label, color = Gastro.colors.text)
    }
}
