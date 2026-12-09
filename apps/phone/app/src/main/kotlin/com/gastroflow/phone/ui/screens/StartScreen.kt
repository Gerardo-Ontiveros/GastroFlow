package com.gastroflow.phone.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gastroflow.phone.R
import com.gastroflow.phone.data.settings.ServerConfig
import com.gastroflow.phone.domain.waiterName
import com.gastroflow.phone.ui.components.GIcon
import com.gastroflow.phone.ui.components.GastroTextField
import com.gastroflow.phone.ui.components.PrimaryButton
import com.gastroflow.phone.ui.components.RoundIconButton
import com.gastroflow.phone.ui.components.grain
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroShapes
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Motion
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing

val WAITERS = listOf("waiter-1", "waiter-2")

/** Who is working and where the server is. Saved, so the next launch goes straight to the tables. */
@Composable
fun StartScreen(
    initialWaiter: String?,
    initialServer: ServerConfig,
    dark: Boolean,
    onToggleTheme: () -> Unit,
    onEnter: (waiterId: String, server: String) -> Boolean,
) {
    var waiter by rememberSaveable { mutableStateOf(initialWaiter ?: WAITERS.first()) }
    var server by rememberSaveable { mutableStateOf(initialServer.url) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize().background(Gastro.colors.background).grain()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl),
        ) {
            Row(Modifier.fillMaxWidth().padding(top = Spacing.s), horizontalArrangement = Arrangement.End) {
                RoundIconButton(
                    if (dark) R.drawable.ic_light_mode else R.drawable.ic_dark_mode,
                    if (dark) "Tema claro" else "Tema oscuro",
                    onToggleTheme,
                )
            }
            Spacer(Modifier.height(Spacing.xxxl))
            Logo()
            Spacer(Modifier.height(Spacing.m))
            Text(
                "Comandas del salón a la cocina, sin papelitos.",
                style = GastroType.body,
                color = Gastro.colors.textMuted,
            )
            Spacer(Modifier.height(Spacing.xxxl))

            Text("¿QUIÉN TRABAJA HOY?", style = GastroType.labelCaps, color = Gastro.colors.textMuted)
            Spacer(Modifier.height(Spacing.m))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                WAITERS.forEach { id ->
                    WaiterCard(id, selected = id == waiter, onClick = { waiter = id }, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(Spacing.xl))
            GastroTextField(
                value = server,
                onValueChange = { server = it; error = null },
                label = "Servidor",
                placeholder = "ws://10.0.2.2:3000",
                style = GastroType.mono,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                error = error,
            )
            Text(
                "En el emulador déjalo así. En un teléfono real usa la IP de la compu.",
                style = GastroType.hint,
                color = Gastro.colors.textMuted,
                modifier = Modifier.padding(top = Spacing.s),
            )
            Spacer(Modifier.height(Spacing.xxl))
            PrimaryButton(
                text = "Entrar al salón",
                icon = R.drawable.ic_arrow_forward,
                onClick = {
                    if (!onEnter(waiter, server)) error = "Esa dirección no sirve. Escríbela como ws://IP:3000."
                },
                modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xl),
            )
        }
    }
}

/** "GastroFlow" in Fraunces with a small achiote ring: the table seen from above. */
@Composable
private fun Logo() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Box(
            Modifier.size(36.dp).border(5.dp, Palette.achiote, GastroShapes.pill),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(10.dp).background(Gastro.colors.text, GastroShapes.pill))
        }
        Text("GastroFlow", style = GastroType.displayL, color = Gastro.colors.text)
    }
}

@Composable
private fun WaiterCard(id: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val border by animateColorAsState(if (selected) Palette.achiote else Gastro.colors.hairline, Motion.micro(), label = "w")
    Column(
        modifier
            .background(Gastro.colors.surface, GastroShapes.card)
            .border(if (selected) 2.dp else Spacing.hairline, border, GastroShapes.card)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GIcon(R.drawable.ic_person, null, tint = if (selected) Palette.achiote else Gastro.colors.textMuted, size = 24.dp)
            Spacer(Modifier.weight(1f))
            if (selected) GIcon(R.drawable.ic_check_circle, "Elegido", tint = Palette.achiote)
        }
        Text(waiterName(id), style = GastroType.title, color = Gastro.colors.text)
        Text(id, style = GastroType.mono, color = Gastro.colors.textMuted)
    }
}
