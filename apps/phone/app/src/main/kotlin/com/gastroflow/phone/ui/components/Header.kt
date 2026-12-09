package com.gastroflow.phone.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.gastroflow.phone.R
import com.gastroflow.phone.data.ws.ConnectionState
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Spacing

/**
 * The top of every screen after the start: back button, the connection indicator (always visible),
 * extra actions, and below them the title in Fraunces with an optional caps label above it.
 */
@Composable
fun ScreenHeader(
    title: String,
    connection: ConnectionState,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    onBack: (() -> Unit)? = null,
    pending: Int = 0,
    actions: @Composable RowScope.() -> Unit = {},
    trailingTitle: @Composable RowScope.() -> Unit = {},
) {
    Column(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = Spacing.l, end = Spacing.l, top = Spacing.s, bottom = Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            if (onBack != null) RoundIconButton(R.drawable.ic_arrow_back, "Volver", onBack)
            ConnectionIndicator(connection, pending = pending)
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                if (eyebrow != null) {
                    Text(eyebrow.uppercase(), style = GastroType.labelCaps, color = Gastro.colors.textMuted)
                }
                Text(title, style = GastroType.displayM, color = Gastro.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailingTitle()
        }
    }
}
