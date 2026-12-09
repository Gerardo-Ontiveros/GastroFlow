package com.gastroflow.watch.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Text
import com.gastroflow.watch.R
import com.gastroflow.watch.ui.components.taskIcon
import com.gastroflow.watch.domain.TaskAction
import com.gastroflow.watch.domain.WatchTask
import com.gastroflow.watch.domain.actionLabel
import com.gastroflow.watch.domain.doneLabel
import com.gastroflow.watch.domain.elapsedLabel
import com.gastroflow.watch.domain.sendingLabel
import com.gastroflow.watch.domain.taskContext
import com.gastroflow.watch.domain.taskLabel
import com.gastroflow.watch.ui.ActionUi
import com.gastroflow.watch.ui.Phase
import com.gastroflow.watch.ui.components.ActionScaffold
import com.gastroflow.watch.ui.components.actionButtonSize
import com.gastroflow.watch.ui.components.rememberWatchSize
import com.gastroflow.watch.ui.components.WatchSize
import com.gastroflow.watch.ui.components.EmptyState
import com.gastroflow.watch.ui.components.GIcon
import com.gastroflow.watch.ui.components.screenRing
import com.gastroflow.watch.ui.theme.GastroType
import com.gastroflow.watch.ui.theme.Motion
import com.gastroflow.watch.ui.theme.Palette
import com.gastroflow.watch.ui.theme.Spacing
import com.gastroflow.watch.ui.theme.WatchColors
import com.gastroflow.watch.ui.theme.taskColor

/**
 * One task per screen (DESIGN.md section 9): the ring of the screen in the task color, the table
 * number ENORMOUS in Fraunces, one line of context, and one big button at the bottom edge.
 *
 * [task] is the live task (null when it left the list); [action] is what the button is doing.
 */
@Composable
fun TaskScreen(
    taskKey: String,
    task: WatchTask?,
    action: ActionUi?,
    now: Long,
    actionFor: (WatchTask) -> TaskAction,
    onPerform: (WatchTask) -> Unit,
    onBack: () -> Unit,
) {
    val mine = action?.takeIf { it.task.key == taskKey }
    // After "Confirmar entrega" the task leaves the list at once; the copy keeps the screen while it
    // says "Entregado".
    val shown = task ?: mine?.task
    if (shown == null) {
        GoneScreen(onBack)
        return
    }

    val phase = mine?.phase
    val nextAction = mine?.action ?: actionFor(shown)
    val accent = taskColor(shown.kind)
    val ringColor by animateColorAsState(
        if (nextAction == TaskAction.DELIVER) Palette.agave else accent,
        Motion.state(),
        label = "ring",
    )
    // The ring traces itself once (400 ms, no bounce) when the task opens, then stays still.
    val ring = remember(taskKey) { Animatable(0f) }
    LaunchedEffect(taskKey) { ring.animateTo(1f, Motion.screen()) }

    val listState = rememberTransformingLazyColumnState()
    val compact = rememberWatchSize() == WatchSize.COMPACT
    val error = mine?.error?.takeIf { phase == Phase.FAILED }

    ActionScaffold(
        listState = listState,
        modifier = Modifier.screenRing(ringColor) { ring.value },
        sideFraction = Spacing.TASK_EDGE_FRACTION,
        button = {
            val giveUp = phase == Phase.FAILED && mine?.retryable == false
            ActionButton(shown, nextAction, phase, retryable = !giveUp, onClick = { if (giveUp) onBack() else onPerform(shown) })
        },
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            item(key = "label") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GIcon(taskIcon(shown), tint = accent)
                    // On pure black every accent passes AA as text (DESIGN.md: never only color).
                    Text(taskLabel(shown), style = GastroType.labelCaps, color = accent, maxLines = 1)
                }
            }
            item(key = "table") {
                Text(
                    "${shown.table}",
                    style = if (compact) GastroType.tableNumberCompact else GastroType.tableNumber,
                    color = WatchColors.text,
                    modifier = Modifier.semantics { heading(); contentDescription = "Mesa ${shown.table}" },
                )
            }
            if (error != null) {
                // The error takes the place of the context and the meta, right under the number: in
                // two short lines it fits above the pinned button without scrolling.
                item(key = "error") { ErrorLine(error) }
            } else {
                item(key = "context") {
                    Text(
                        taskContext(shown),
                        style = GastroType.body,
                        color = WatchColors.text,
                        textAlign = TextAlign.Center,
                        maxLines = if (compact) 1 else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item(key = "meta") {
                    Text(
                        "${shown.id} · ${elapsedLabel(shown.since, now)}",
                        style = GastroType.mono,
                        color = WatchColors.textMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** The one action: "Aceptar" (achiote) or "Confirmar entrega" (agave), hugging the bottom edge. */
@Composable
private fun ActionButton(task: WatchTask, action: TaskAction, phase: Phase?, retryable: Boolean, onClick: () -> Unit) {
    val fill = if (action == TaskAction.DELIVER) Palette.agave else WatchColors.brand
    EdgeButton(
        // Always enabled: disabling it in the middle of the tap left Wear's "pressed" overlay stuck on
        // it. While sending, the label says so ("Aceptando…") and a second tap does nothing.
        onClick = { if (phase == null || phase == Phase.FAILED) onClick() },
        buttonSize = actionButtonSize(),
        colors = ButtonDefaults.buttonColors(
            containerColor = fill,
            contentColor = WatchColors.onAccent,
            iconColor = WatchColors.onAccent,
        ),
    ) {
        AnimatedContent(
            targetState = phase,
            transitionSpec = { fadeIn(Motion.micro()) togetherWith fadeOut(Motion.micro()) },
            label = "action",
        ) { current ->
            val text = when (current) {
                Phase.SENDING -> sendingLabel(action)
                Phase.DONE -> doneLabel(task.kind, action)
                Phase.FAILED -> if (retryable) "Reintentar" else "Volver"
                null -> actionLabel(action)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                if (current == Phase.DONE) GIcon(R.drawable.ic_check, tint = WatchColors.onAccent)
                // The edge button is as wide as the curve allows: "Confirmar entrega" goes in two lines.
                Text(text, style = GastroType.button, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * DESIGN.md voice: what happened and what to do. The icon in chile (never the only signal), the text
 * in masa at label size: two short lines that fit between the number and the button.
 */
@Composable
private fun ErrorLine(message: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = message
            liveRegion = LiveRegionMode.Assertive
        },
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GIcon(R.drawable.ic_warning, tint = WatchColors.error)
        Text(message, style = GastroType.label, color = WatchColors.text, maxLines = 2)
    }
}

/** The task was finished somewhere else (another watch of the same waiter, or the kitchen). */
@Composable
private fun GoneScreen(onBack: () -> Unit) {
    val listState = rememberTransformingLazyColumnState()
    ActionScaffold(
        listState = listState,
        button = {
            EdgeButton(
                onClick = onBack,
                buttonSize = actionButtonSize(),
                colors = ButtonDefaults.buttonColors(containerColor = WatchColors.surfaceRaised, contentColor = WatchColors.text),
            ) { Text("Volver", style = GastroType.button) }
        },
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "gone") {
                EmptyState(R.drawable.ic_check_circle, WatchColors.textMuted, "Ya se atendió.", "Nada que hacer aquí.")
            }
        }
    }
}
