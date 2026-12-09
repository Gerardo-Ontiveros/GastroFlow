package com.gastroflow.watch.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import com.gastroflow.watch.domain.WatchTask
import com.gastroflow.watch.domain.elapsedLabel
import com.gastroflow.watch.domain.taskContext
import com.gastroflow.watch.domain.taskLabel
import com.gastroflow.watch.domain.taskSentence
import com.gastroflow.watch.ui.theme.GastroShapes
import com.gastroflow.watch.ui.theme.GastroType
import com.gastroflow.watch.ui.theme.Spacing
import com.gastroflow.watch.ui.theme.WatchColors
import com.gastroflow.watch.ui.theme.taskColor

/**
 * One task in the list, as a small comanda: the table number in Fraunces on the left, and on the
 * right the label (icon in the task color), the context in Manrope and the id and time in DM Mono.
 * The 2 dp border carries the color of the task; the text never does (contrast on carbon).
 */
@Composable
fun TaskCard(
    task: WatchTask,
    now: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    transformation: SurfaceTransformation? = null,
) {
    val accent = taskColor(task.kind)
    val sentence = taskSentence(task)
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = sentence },
        shape = GastroShapes.card,
        colors = CardDefaults.cardColors(containerColor = WatchColors.surface, contentColor = WatchColors.text),
        border = BorderStroke(Spacing.cardBorder, accent),
        transformation = transformation,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
            Text("${task.table}", style = GastroType.displayM, color = WatchColors.text)
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    GIcon(taskIcon(task), tint = accent)
                    Text(taskLabel(task), style = GastroType.labelCaps, color = WatchColors.textMuted, maxLines = 1)
                }
                Text(
                    taskContext(task),
                    style = GastroType.body,
                    color = WatchColors.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${task.id} · ${elapsedLabel(task.since, now)}",
                    style = GastroType.mono,
                    color = WatchColors.textMuted,
                    maxLines = 1,
                )
            }
        }
    }
}
