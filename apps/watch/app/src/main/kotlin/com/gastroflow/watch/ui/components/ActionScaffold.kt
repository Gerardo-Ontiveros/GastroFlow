package com.gastroflow.watch.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.ScreenScaffold
import com.gastroflow.watch.ui.theme.Spacing

/**
 * A screen with ONE main action pinned to the bottom edge, always at full size.
 *
 * Why not ScreenScaffold's own `edgeButton` slot: there the button collapses while the list is not
 * scrolled to the end, and its text fades with it (measured: noche at ~50 %, contrast ~2:1). The main
 * action of a task has to be obvious at a glance (DESIGN.md: "Botones grandes de una sola acción"),
 * so here it does not depend on the scroll. The content gets [Spacing.edgeButtonArea] at the bottom
 * (the compact one on small watches: use [actionButtonSize] for the button).
 */
/** Medium on regular watches, Small on 192 dp ones (it must match the room left by ActionScaffold). */
@Composable
fun actionButtonSize(): EdgeButtonSize =
    if (rememberWatchSize() == WatchSize.COMPACT) EdgeButtonSize.Small else EdgeButtonSize.Medium

@Composable
fun ActionScaffold(
    listState: TransformingLazyColumnState,
    modifier: Modifier = Modifier,
    sideFraction: Float = Spacing.LIST_EDGE_FRACTION,
    button: @Composable BoxScope.() -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    val side = edgeInset(sideFraction)
    ScreenScaffold(scrollState = listState, modifier = modifier) { scaffold ->
        Box(Modifier.fillMaxSize()) {
            content(
                PaddingValues(
                    start = side,
                    end = side,
                    top = scaffold.calculateTopPadding(),
                    bottom = if (rememberWatchSize() == WatchSize.COMPACT) Spacing.edgeButtonAreaCompact else Spacing.edgeButtonArea,
                ),
            )
            Box(Modifier.align(Alignment.BottomCenter)) { button() }
        }
    }
}
