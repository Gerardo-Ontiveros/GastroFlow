package com.gastroflow.watch.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gastroflow.watch.ui.theme.Spacing
import kotlinx.coroutines.delay

/** Small watches (192 dp) get a smaller hero number and edge button, so the context fits. */
enum class WatchSize { COMPACT, REGULAR }

@Composable
fun rememberWatchSize(): WatchSize =
    if (LocalConfiguration.current.screenWidthDp < Spacing.COMPACT_WIDTH_DP) WatchSize.COMPACT else WatchSize.REGULAR

/** The screen width times [fraction]: how far from the curved edge the content stays. */
@Composable
fun edgeInset(fraction: Float): Dp = (LocalConfiguration.current.screenWidthDp * fraction).dp

/**
 * The scaffold's top and bottom padding (room for the clock and the edge button) plus the side
 * margin of a list on a round screen (DESIGN: nothing touches the curved edge).
 */
@Composable
fun listPadding(scaffold: PaddingValues): PaddingValues {
    val side = edgeInset(Spacing.LIST_EDGE_FRACTION)
    return PaddingValues(
        start = side,
        end = side,
        top = scaffold.calculateTopPadding(),
        bottom = scaffold.calculateBottomPadding(),
    )
}

/** "Now", refreshed every [periodMs]: enough for "3 min" labels without waking the CPU every second. */
@Composable
fun rememberNow(periodMs: Long = 30_000): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(periodMs) {
        while (true) {
            delay(periodMs)
            now = System.currentTimeMillis()
        }
    }
    return now
}
