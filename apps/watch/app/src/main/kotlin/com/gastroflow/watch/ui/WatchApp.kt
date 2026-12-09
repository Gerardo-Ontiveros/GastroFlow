package com.gastroflow.watch.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.SwipeToDismissBox
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import com.gastroflow.watch.ui.components.rememberNow
import com.gastroflow.watch.ui.screens.ServerScreen
import com.gastroflow.watch.ui.screens.StartScreen
import com.gastroflow.watch.ui.screens.TaskScreen
import com.gastroflow.watch.ui.screens.TasksScreen
import com.gastroflow.watch.ui.theme.GastroFlowTheme
import com.gastroflow.watch.ui.theme.Motion

/** How deep a screen is: going deeper zooms in, going back is the swipe itself. */
private val Route.depth: Int
    get() = when (this) {
        Route.Start, Route.Tasks -> 0
        Route.Server, is Route.Task -> 1
    }

/** Starting a new screen grows from 96 % while it fades in: Wear's own gesture, with our timing. */
private const val ENTER_SCALE = 0.96f

@Composable
fun WatchApp(vm: AppViewModel) {
    GastroFlowTheme {
        // The curved clock at the top of every screen, in DM Mono (GastroTypography.arc*).
        AppScaffold(timeText = { TimeText() }) {
            val stack by vm.stack.collectAsStateWithLifecycle()
            if (stack.isEmpty()) return@AppScaffold // reading the saved session: stay black
            val current = stack.last()
            val previous = stack.getOrNull(stack.lastIndex - 1)

            // Back button / gesture of the system when there is somewhere to go back to; otherwise the
            // system closes the app as usual.
            BackHandler(enabled = previous != null) { vm.back() }

            SwipeToDismissBox(
                onDismissed = { vm.back() },
                state = rememberSwipeToDismissBoxState(),
                backgroundKey = previous ?: "none",
                contentKey = current,
                userSwipeEnabled = previous != null,
            ) { isBackground ->
                if (isBackground) {
                    previous?.let { Screen(it, vm) }
                } else {
                    AnimatedContent(
                        targetState = current,
                        transitionSpec = {
                            if (targetState.depth > initialState.depth) {
                                (fadeIn(Motion.screen()) + scaleIn(Motion.screen(), initialScale = ENTER_SCALE)) togetherWith
                                    fadeOut(Motion.micro())
                            } else {
                                // Going back: the swipe already showed the screen underneath.
                                EnterTransition.None togetherWith ExitTransition.None
                            }
                        },
                        label = "screen",
                    ) { route -> Screen(route, vm) }
                }
            }
        }
    }
}

@Composable
private fun Screen(route: Route, vm: AppViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val connection by vm.connection.collectAsStateWithLifecycle()
    val waiterId by vm.waiterId.collectAsStateWithLifecycle()
    val server by vm.server.collectAsStateWithLifecycle()
    val draft by vm.draftServer.collectAsStateWithLifecycle()
    val action by vm.action.collectAsStateWithLifecycle()
    val now = rememberNow()

    when (route) {
        Route.Start -> StartScreen(
            server = draft ?: server,
            lastWaiter = waiterId,
            onEditServer = { vm.open(Route.Server) },
            onEnter = vm::enter,
        )
        Route.Server -> ServerScreen(initial = (draft ?: server).url, onSave = vm::saveServer)
        Route.Tasks -> TasksScreen(
            tasks = state.tasks,
            connection = connection,
            waiterId = waiterId,
            now = now,
            onOpen = { vm.open(Route.Task(it.key)) },
            onChangeWaiter = vm::changeWaiter,
        )
        is Route.Task -> TaskScreen(
            taskKey = route.key,
            task = state.find(route.key),
            action = action,
            now = now,
            actionFor = vm::actionFor,
            onPerform = vm::perform,
            onBack = { vm.back() },
        )
    }
}
