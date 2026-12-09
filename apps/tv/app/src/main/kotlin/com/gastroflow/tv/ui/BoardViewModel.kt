package com.gastroflow.tv.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.gastroflow.tv.data.protocol.Order
import com.gastroflow.tv.data.repository.OrdersRepository
import com.gastroflow.tv.data.settings.ServerConfig
import com.gastroflow.tv.data.settings.SettingsRepository
import com.gastroflow.tv.data.ws.ConnectionState
import com.gastroflow.tv.data.ws.Reply
import com.gastroflow.tv.domain.BoardColumns
import com.gastroflow.tv.domain.OrderAction
import com.gastroflow.tv.domain.columns
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Screen { BOARD, SETTINGS }

/** Everything the board screen draws. */
data class BoardUiState(
    val columns: BoardColumns = BoardColumns(emptyList(), emptyList(), emptyList()),
    /** Minutes late announced by `order:late`, by order id. */
    val late: Map<String, Int> = emptyMap(),
    val connection: ConnectionState = ConnectionState.CONNECTING,
    /** Current time in ms; changes every second so the timers move. */
    val now: Long = 0L,
    /** Orders with a request waiting for its ack. */
    val busyIds: Set<String> = emptySet(),
    /** Orders that just arrived (they are highlighted for a few seconds). */
    val newIds: Set<String> = emptySet(),
    /** Order whose action dialog is open. */
    val selectedId: String? = null,
    /** Error to show in the banner. */
    val message: String? = null,
) {
    val selected: Order?
        get() = selectedId?.let { id ->
            (columns.pending + columns.preparing + columns.ready).firstOrNull { it.id == id }
        }
}

class BoardViewModel(
    private val orders: OrdersRepository,
    private val settings: SettingsRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val busyIds = MutableStateFlow<Set<String>>(emptySet())
    private val newIds = MutableStateFlow<Set<String>>(emptySet())
    private val selectedId = MutableStateFlow<String?>(null)
    private val message = MutableStateFlow<String?>(null)
    private var messageJob: Job? = null

    private val ticker = flow {
        while (true) {
            val now = clock()
            emit(now)
            delay(1000 - now % 1000) // tick on the second, so the clock does not drift
        }
    }

    private val _screen = MutableStateFlow(Screen.BOARD)
    val screen: StateFlow<Screen> = _screen

    private val _newOrderSound = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** Emits once for each new order; the UI plays a short beep. */
    val newOrderSound: SharedFlow<Unit> = _newOrderSound.asSharedFlow()

    val serverConfig: StateFlow<ServerConfig> = settings.serverConfig
        .stateIn(viewModelScope, SharingStarted.Eagerly, ServerConfig())

    val state: StateFlow<BoardUiState> = combine(
        orders.board, orders.connection, ticker, busyIds, newIds,
    ) { board, connection, now, busy, new ->
        BoardUiState(
            columns = board.columns(),
            late = board.late,
            connection = connection,
            now = now,
            busyIds = busy,
            newIds = new,
        )
    }.combine(selectedId) { ui, selected -> ui.copy(selectedId = selected) }
        .combine(message) { ui, msg -> ui.copy(message = msg) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, BoardUiState(now = clock()))

    init {
        viewModelScope.launch {
            orders.newOrders.collect { id ->
                newIds.update { it + id }
                _newOrderSound.tryEmit(Unit)
                launch {
                    delay(NEW_ORDER_HIGHLIGHT_MS)
                    newIds.update { it - id }
                }
            }
        }
    }

    fun openActions(orderId: String) {
        selectedId.value = orderId
    }

    fun closeActions() {
        selectedId.value = null
    }

    /** Sends the status change and waits for the ack. The board moves when `order:status` arrives. */
    fun perform(orderId: String, action: OrderAction) {
        selectedId.value = null
        busyIds.update { it + orderId }
        viewModelScope.launch {
            try {
                val reply = orders.changeStatus(orderId, action.target)
                if (reply is Reply.Failed) showMessage(reply.message.ifBlank { reply.code })
            } finally {
                busyIds.update { it - orderId }
            }
        }
    }

    fun dismissMessage() {
        message.value = null
    }

    fun openSettings() {
        _screen.value = Screen.SETTINGS
    }

    fun closeSettings() {
        _screen.value = Screen.BOARD
    }

    /** Returns false when the address is not valid (nothing is saved). */
    fun saveServer(host: String, port: String): Boolean {
        val config = ServerConfig.validate(host, port) ?: return false
        viewModelScope.launch { settings.saveServerConfig(config) }
        _screen.value = Screen.BOARD
        return true
    }

    private fun showMessage(text: String) {
        message.value = text
        messageJob?.cancel()
        messageJob = viewModelScope.launch {
            delay(MESSAGE_MS)
            message.value = null
        }
    }

    companion object {
        private const val NEW_ORDER_HIGHLIGHT_MS = 5_000L
        private const val MESSAGE_MS = 6_000L

        fun factory(orders: OrdersRepository, settings: SettingsRepository): ViewModelProvider.Factory =
            viewModelFactory { initializer { BoardViewModel(orders, settings) } }
    }
}
