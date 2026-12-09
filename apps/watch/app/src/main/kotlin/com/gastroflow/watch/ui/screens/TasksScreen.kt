package com.gastroflow.watch.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.gastroflow.watch.R
import com.gastroflow.watch.data.ws.ConnectionState
import com.gastroflow.watch.domain.EmptyText
import com.gastroflow.watch.domain.WatchTask
import com.gastroflow.watch.domain.waiterName
import com.gastroflow.watch.ui.components.ConnectionIndicator
import com.gastroflow.watch.ui.components.EmptyState
import com.gastroflow.watch.ui.components.RowButton
import com.gastroflow.watch.ui.components.TaskCard
import com.gastroflow.watch.ui.components.listPadding
import com.gastroflow.watch.ui.theme.GastroType
import com.gastroflow.watch.ui.theme.Motion
import com.gastroflow.watch.ui.theme.Palette
import com.gastroflow.watch.ui.theme.Spacing
import com.gastroflow.watch.ui.theme.WatchColors

fun taskCountLabel(count: Int): String = when (count) {
    0 -> "SIN PENDIENTES"
    1 -> "1 TAREA"
    else -> "$count TAREAS"
}

/**
 * The main screen: every pending task, oldest first. Scrolls with the finger, the bezel or the
 * crown (TransformingLazyColumn handles rotary input by itself). Items shrink at the curved edges.
 */
@Composable
fun TasksScreen(
    tasks: List<WatchTask>,
    connection: ConnectionState,
    waiterId: String?,
    now: Long,
    onOpen: (WatchTask) -> Unit,
    onChangeWaiter: () -> Unit,
) {
    val listState = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = listPadding(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            item(key = "header") {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    ConnectionIndicator(connection)
                    // Offline and empty, "SIN PENDIENTES" could be false: the watch just does not know.
                    if (connection == ConnectionState.CONNECTED || tasks.isNotEmpty()) {
                        Text(taskCountLabel(tasks.size), style = GastroType.labelCaps, color = WatchColors.textMuted)
                    }
                }
            }

            if (tasks.isEmpty()) {
                item(key = "empty") {
                    when (connection) {
                        ConnectionState.CONNECTED ->
                            EmptyState(R.drawable.ic_check_circle, Palette.agave, EmptyText.TITLE, EmptyText.BODY)
                        ConnectionState.CONNECTING ->
                            EmptyState(R.drawable.ic_sync, Palette.maiz, EmptyText.CONNECTING_TITLE, EmptyText.CONNECTING_BODY)
                        ConnectionState.DISCONNECTED ->
                            EmptyState(R.drawable.ic_cloud_off, Palette.chile, EmptyText.OFFLINE_TITLE, EmptyText.OFFLINE_BODY)
                    }
                }
            }

            items(tasks, key = { it.key }) { task ->
                TaskCard(
                    task = task,
                    now = now,
                    onClick = { onOpen(task) },
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = Motion.state(),
                            placementSpec = Motion.state(),
                            fadeOutSpec = Motion.state(),
                        )
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                )
            }

            item(key = "change-waiter") {
                RowButton(
                    icon = R.drawable.ic_logout,
                    label = "Cambiar mesero",
                    secondary = waiterId?.let(::waiterName),
                    onClick = onChangeWaiter,
                    modifier = Modifier.transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                )
            }
        }
    }
}
