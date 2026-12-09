package com.gastroflow.watch.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.gastroflow.watch.data.protocol.TaskKind
import com.gastroflow.watch.data.repository.ActionResult
import com.gastroflow.watch.data.repository.TaskRepository
import com.gastroflow.watch.data.settings.ServerConfig
import com.gastroflow.watch.data.settings.SettingsRepository
import com.gastroflow.watch.data.ws.ConnectionState
import com.gastroflow.watch.domain.TaskAction
import com.gastroflow.watch.domain.TaskState
import com.gastroflow.watch.domain.WatchTask
import com.gastroflow.watch.domain.canRetry
import com.gastroflow.watch.domain.failureText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where an action of the task screen is. */
enum class Phase { SENDING, FAILED, DONE }

/**
 * The action in progress on the task screen. [task] is a copy taken when the button was pressed:
 * when the task leaves the list (delivered), the screen still has something to show while it
 * says "Entregado".
 */
data class ActionUi(
    val task: WatchTask,
    val action: TaskAction,
    val phase: Phase,
    val error: String? = null,
    /** After a failure: "Reintentar" (no wifi, no answer) or "Volver" (the server said no). */
    val retryable: Boolean = true,
)

/** How long the "done" confirmation stays before the task screen closes by itself. */
const val DONE_HOLD_MS = 900L

class AppViewModel(
    private val tasks: TaskRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    val state: StateFlow<TaskState> = tasks.state
    val connection: StateFlow<ConnectionState> = tasks.connection

    val server: StateFlow<ServerConfig> = settings.serverConfig
        .stateIn(viewModelScope, SharingStarted.Eagerly, ServerConfig())

    val waiterId: StateFlow<String?> = settings.waiterId
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Empty until the saved session is read: then Start, or straight to the tasks. */
    private val _stack = MutableStateFlow<List<Route>>(emptyList())
    val stack: StateFlow<List<Route>> = _stack.asStateFlow()

    private val _action = MutableStateFlow<ActionUi?>(null)
    val action: StateFlow<ActionUi?> = _action.asStateFlow()

    init {
        viewModelScope.launch {
            val saved = settings.waiterId.first()
            _stack.value = listOf(if (saved == null) Route.Start else Route.Tasks)
        }
    }

    // ---- Navigation ----

    fun open(route: Route) {
        if (route is Route.Task) _action.value = null
        _stack.update { it + route }
    }

    /** Swipe or back button. False when there is nothing to go back to (the activity closes). */
    fun back(): Boolean {
        val stack = _stack.value
        if (stack.size <= 1) return false
        if (stack.last() is Route.Task && _action.value?.phase != Phase.SENDING) _action.value = null
        _stack.value = stack.dropLast(1)
        return true
    }

    // ---- Session ----

    /** The address typed on the start screen, saved together with the waiter on "enter". */
    private val _draftServer = MutableStateFlow<ServerConfig?>(null)
    val draftServer: StateFlow<ServerConfig?> = _draftServer.asStateFlow()

    /** Returns the error to show, or null when the address is valid (and goes back to the start screen). */
    fun saveServer(text: String): String? {
        val config = ServerConfig.parse(text) ?: return "Revisa la dirección. Ejemplo: ws://192.168.1.5:3000"
        _draftServer.value = config
        back()
        return null
    }

    fun enter(waiterId: String) {
        viewModelScope.launch {
            settings.saveSession(waiterId, _draftServer.value ?: server.value)
            _draftServer.value = null
            _stack.value = listOf(Route.Tasks)
        }
    }

    fun changeWaiter() {
        viewModelScope.launch {
            settings.clearWaiter()
            _action.value = null
            _stack.value = listOf(Route.Start)
        }
    }

    // ---- The one action of the task screen ----

    /** "Aceptar" for a new task; "Confirmar entrega" for an order already accepted. */
    fun actionFor(task: WatchTask): TaskAction =
        if (task.kind == TaskKind.ORDER && task.accepted) TaskAction.DELIVER else TaskAction.ACCEPT

    fun perform(task: WatchTask) {
        if (_action.value?.phase == Phase.SENDING) return
        val action = actionFor(task)
        _action.value = ActionUi(task, action, Phase.SENDING)
        viewModelScope.launch {
            val result = when (action) {
                TaskAction.ACCEPT -> tasks.accept(task)
                TaskAction.DELIVER -> tasks.confirmDelivery(task)
            }
            when (result) {
                is ActionResult.Failed ->
                    _action.value = ActionUi(task, action, Phase.FAILED, failureText(result.code, action), canRetry(result.code))
                ActionResult.Done -> {
                    _action.value = ActionUi(task, action, Phase.DONE)
                    delay(DONE_HOLD_MS)
                    // An accepted order stays on screen (next: "Confirmar entrega"). Anything that
                    // left the list closes its screen.
                    val finished = !(task.kind == TaskKind.ORDER && action == TaskAction.ACCEPT)
                    if (finished && _stack.value.lastOrNull() == Route.Task(task.key)) back()
                    if (_action.value?.task?.key == task.key) _action.value = null
                }
            }
        }
    }

    companion object {
        fun factory(tasks: TaskRepository, settings: SettingsRepository): ViewModelProvider.Factory =
            viewModelFactory { initializer { AppViewModel(tasks, settings) } }
    }
}
