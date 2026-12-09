package com.gastroflow.watch.ui.theme

import androidx.compose.ui.unit.dp

/** DESIGN.md section 4: multiples of 4. Plus what a small round screen needs. */
object Spacing {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 48.dp

    /** 1 px lines between layers (DESIGN.md: depth without generic shadows). */
    val hairline = 1.dp

    /** Border of a task card, in the color of the task. */
    val cardBorder = 2.dp

    /** The ring around the screen of a task (DESIGN.md section 9: "borde de pantalla"). */
    val screenRing = 4.dp

    /** Connection dot. */
    val dot = 8.dp

    /** Icons inside text rows; [iconHero] for the empty state and the "done" check. */
    val icon = 18.dp
    val iconHero = 32.dp

    /**
     * Room the content leaves at the bottom for the pinned EdgeButton (Medium: 70 dp + its own margin),
     * so the last line can scroll above it instead of under it.
     */
    val edgeButtonArea = 80.dp

    /** The same on small watches, where the button is EdgeButtonSize.Small (56 dp). */
    val edgeButtonAreaCompact = 64.dp

    /** Below this width a watch is "small" (the 192 dp ones): see `rememberWatchSize()`. */
    const val COMPACT_WIDTH_DP = 225

    /** Minimum touch target. */
    val touch = 48.dp

    /**
     * Nothing touches the curved edge: lists keep this fraction of the screen width on each side
     * (Wear OS guideline, 5.2 %), and single-task screens keep the inscribed square's margin (~10 %
     * at the height where text goes).
     */
    const val LIST_EDGE_FRACTION = 0.052f
    const val TASK_EDGE_FRACTION = 0.10f
}
