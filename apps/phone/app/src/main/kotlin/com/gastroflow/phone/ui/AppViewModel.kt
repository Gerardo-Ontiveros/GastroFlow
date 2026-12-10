package com.gastroflow.phone.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.gastroflow.phone.data.protocol.Bill
import com.gastroflow.phone.data.protocol.ErrorCode
import com.gastroflow.phone.data.protocol.NewOrderData
import com.gastroflow.phone.data.protocol.PaymentMethod
import com.gastroflow.phone.data.protocol.Priority
import com.gastroflow.phone.data.protocol.TableRequestKind
import com.gastroflow.phone.data.repository.FloorRepository
import com.gastroflow.phone.data.repository.OrderResult
import com.gastroflow.phone.data.repository.Result
import com.gastroflow.phone.data.settings.ServerConfig
import com.gastroflow.phone.data.settings.SettingsRepository
import com.gastroflow.phone.data.ws.ConnectionState
import com.gastroflow.phone.domain.Cart
import com.gastroflow.phone.domain.CartLine
import com.gastroflow.phone.domain.FloorState
import com.gastroflow.phone.domain.NoticeKind
import com.gastroflow.phone.domain.SPLIT_RANGE
import com.gastroflow.phone.domain.failureText
import com.gastroflow.phone.domain.outOfStockText
import com.gastroflow.phone.domain.requestSent
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What kind of snackbar: decides its icon and accent. */
enum class MessageKind { INFO, SUCCESS, READY, TASK, ERROR }

data class UiMessage(val text: String, val kind: MessageKind = MessageKind.INFO)

/** State of the bill screen. */
data class BillUi(
    val table: Int,
    val tipPercent: Int = DEFAULT_TIP,
    /** True when the waiter chose "Otra" and types the percent. */
    val customTip: Boolean = false,
    val splitBetween: Int = 1,
    val bill: Bill? = null,
    val loading: Boolean = false,
    /** The table has nothing to charge (server: NOT_FOUND). */
    val nothingToCharge: Boolean = false,
    val method: PaymentMethod = PaymentMethod.CARD,
    val paying: Boolean = false,
    /** Set when the payment went through: the screen shows the confirmation. */
    val paid: Bill? = null,
    val error: String? = null,
) {
    companion object {
        const val DEFAULT_TIP = 10
    }
}

data class SessionUi(
    val waiterId: String? = null,
    val server: ServerConfig = ServerConfig(),
    val dark: Boolean = false,
    /** False until DataStore answered: avoids flashing the start screen on every launch. */
    val loaded: Boolean = false,
)

class AppViewModel(
    private val floorRepo: FloorRepository,
    private val settings: SettingsRepository,
    private val startSession: (waiterId: String?) -> Unit,
) : ViewModel() {

    val floor: StateFlow<FloorState> = floorRepo.floor
    val connection: StateFlow<ConnectionState> = floorRepo.connection
    val pendingOrders: StateFlow<List<NewOrderData>> = floorRepo.pendingOrders

    private val _session = MutableStateFlow(SessionUi())
    val session: StateFlow<SessionUi> = _session.asStateFlow()

    private val _stack = MutableStateFlow<List<Route>>(listOf(Route.Start))
    val route: StateFlow<Route> = _stack.map { it.last() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Route.Start)

    private val _cart = MutableStateFlow<Cart?>(null)
    val cart: StateFlow<Cart?> = _cart.asStateFlow()

    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    /** The OUT_OF_STOCK explanation, shown inside the cart (not as a snackbar: it needs reading). */
    private val _cartError = MutableStateFlow<String?>(null)
    val cartError: StateFlow<String?> = _cartError.asStateFlow()

    private val _busyRequest = MutableStateFlow<TableRequestKind?>(null)
    val busyRequest: StateFlow<TableRequestKind?> = _busyRequest.asStateFlow()

    private val _bill = MutableStateFlow<BillUi?>(null)
    val bill: StateFlow<BillUi?> = _bill.asStateFlow()
    private var billJob: Job? = null

    /** Ids of the orders this phone just created: their ticket glows once. */
    private val _freshOrders = MutableStateFlow<Set<String>>(emptySet())
    val freshOrders: StateFlow<Set<String>> = _freshOrders.asStateFlow()

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    init {
        viewModelScope.launch {
            // First launch decides the start screen; later changes only update the theme and address.
            val waiter = settings.waiterId.first()
            _session.value = SessionUi(waiter, settings.serverConfig.first(), settings.darkTheme.first(), loaded = true)
            if (waiter != null) _stack.value = listOf(Route.Tables)
            settings.darkTheme.collect { dark -> _session.update { it.copy(dark = dark) } }
        }
        viewModelScope.launch {
            floorRepo.notices.collect { notice ->
                val kind = when (notice.kind) {
                    NoticeKind.READY -> MessageKind.READY
                    NoticeKind.DELIVERED -> MessageKind.SUCCESS
                    NoticeKind.TASK_ACCEPTED -> MessageKind.TASK
                }
                say(notice.text, kind)
            }
        }
        viewModelScope.launch {
            floorRepo.outboxEvents.collect { event ->
                val table = event.order.table
                when (val result = event.result) {
                    is OrderResult.Sent -> say("Volvió la señal: pedido de la mesa $table enviado", MessageKind.SUCCESS)
                    is OrderResult.Rejected -> say(
                        "El pedido de la mesa $table no entró. " + rejectionText(result, cartOf(event.order)),
                        MessageKind.ERROR,
                    )
                    is OrderResult.Queued -> Unit
                }
            }
        }
    }

    // ---- Session ----

    fun login(waiterId: String, serverText: String): Boolean {
        val config = ServerConfig.parse(serverText) ?: return false
        viewModelScope.launch {
            settings.saveSession(waiterId, config)
            floorRepo.reset()
            startSession(waiterId)
        }
        _session.update { it.copy(waiterId = waiterId, server = config) }
        _stack.value = listOf(Route.Tables)
        return true
    }

    fun logout() {
        // The outbox is sent with the waiter of the CURRENT session: changing waiter now would send
        // those orders in the name of the next one.
        val waiting = pendingOrders.value.size
        if (waiting > 0) {
            say(
                "Tienes $waiting ${if (waiting == 1) "pedido" else "pedidos"} por enviar. Espera la señal antes de cambiar de mesero.",
                MessageKind.ERROR,
            )
            return
        }
        viewModelScope.launch {
            settings.clearWaiter()
            startSession(null)
            floorRepo.reset()
        }
        _session.update { it.copy(waiterId = null) }
        _cart.value = null
        _bill.value = null
        _stack.value = listOf(Route.Start)
    }

    fun toggleTheme() {
        val dark = !_session.value.dark
        _session.update { it.copy(dark = dark) }
        viewModelScope.launch { settings.setDarkTheme(dark) }
    }

    // ---- Navigation ----

    fun open(route: Route) {
        _stack.update { it + route }
    }

    /** Returns false when there is nothing to go back to (the activity then closes). */
    fun back(): Boolean {
        val stack = _stack.value
        if (stack.size <= 1) return false
        if (stack.last() is Route.Bill) closeBill()
        _stack.value = stack.dropLast(1)
        return true
    }

    private fun backTo(route: Route) {
        _stack.update { stack ->
            val index = stack.indexOfLast { it == route }
            if (index >= 0) stack.take(index + 1) else stack + route
        }
    }

    // ---- Cart ----

    fun openMenu(table: Int) {
        if (_cart.value?.table != table) _cart.value = Cart(table)
        _cartError.value = null
        open(Route.Menu(table))
    }

    fun addDish(dishId: String) = editCart { it.add(dishId) }
    fun setQuantity(dishId: String, quantity: Int) = editCart { it.setQuantity(dishId, quantity) }
    fun setNotes(dishId: String, notes: String) = editCart { it.setNotes(dishId, notes) }
    fun setPriority(priority: Priority) = editCart { it.withPriority(priority) }

    private fun editCart(change: (Cart) -> Cart) {
        _cart.update { cart -> cart?.let(change) }
        _cartError.value = null
    }

    fun sendOrder() {
        val cart = _cart.value ?: return
        if (cart.isEmpty || _sending.value) return
        _sending.value = true
        _cartError.value = null
        viewModelScope.launch {
            try {
                when (val result = floorRepo.sendOrder(cart)) {
                    is OrderResult.Sent -> {
                        _cart.value = null
                        markFresh(result.order.id)
                        say("Pedido ${result.order.id.uppercase()} en cocina", MessageKind.SUCCESS)
                        backTo(Route.Table(cart.table))
                    }
                    is OrderResult.Queued -> {
                        _cart.value = null
                        say("Sin señal. Guardé el pedido y lo envío en cuanto vuelva.", MessageKind.INFO)
                        backTo(Route.Table(cart.table))
                    }
                    is OrderResult.Rejected -> _cartError.value = rejectionText(result, cart)
                }
            } finally {
                _sending.value = false
            }
        }
    }

    private fun rejectionText(result: OrderResult.Rejected, cart: Cart): String =
        if (result.code == ErrorCode.OUT_OF_STOCK) {
            outOfStockText(result.message, cart, floor.value.menu.associateBy { it.id })
        } else {
            failureText(result.code, "enviar el pedido")
        }

    private fun cartOf(order: NewOrderData) = Cart(
        table = order.table,
        lines = order.items.map { CartLine(it.dishId, it.quantity, it.notes.orEmpty()) },
        priority = order.priority,
    )

    private fun markFresh(id: String) {
        _freshOrders.update { it + id }
        viewModelScope.launch {
            delay(FRESH_MS)
            _freshOrders.update { it - id }
        }
    }

    // ---- Table requests ----

    fun request(table: Int, kind: TableRequestKind, note: String = "") {
        if (_busyRequest.value != null) return
        _busyRequest.value = kind
        viewModelScope.launch {
            try {
                when (val result = floorRepo.requestForTable(table, kind, note.trim())) {
                    is Result.Ok -> say(requestSent(kind, table), MessageKind.TASK)
                    is Result.Failed -> say(
                        if (result.code == ErrorCode.INVALID_TRANSITION) {
                            if (kind == TableRequestKind.BILL) "Aún hay pedidos sin entregar en la mesa $table."
                            else "La mesa $table está libre: no hay a quién avisar."
                        }
                        else failureText(result.code, "avisar a tu reloj"),
                        MessageKind.ERROR,
                    )
                }
            } finally {
                _busyRequest.value = null
            }
        }
    }

    // ---- Bill ----

    fun openBill(table: Int) {
        _bill.value = BillUi(table = table)
        open(Route.Bill(table))
        recalculate(immediately = true)
    }

    fun setTip(percent: Int, custom: Boolean = false) {
        _bill.update { it?.copy(tipPercent = percent, customTip = custom, error = null) }
        recalculate()
    }

    fun chooseCustomTip() {
        _bill.update { it?.copy(customTip = true) }
    }

    fun setSplit(people: Int) {
        _bill.update { it?.copy(splitBetween = people.coerceIn(SPLIT_RANGE), error = null) }
        recalculate()
    }

    fun setMethod(method: PaymentMethod) {
        _bill.update { it?.copy(method = method) }
    }

    /**
     * Sends `bill:create` with the current tip and split. The server recalculates the SAME bill, so
     * changing the tip five times does not create five bills. Small pause first: tapping + + + sends one.
     */
    private fun recalculate(immediately: Boolean = false) {
        billJob?.cancel()
        billJob = viewModelScope.launch {
            if (!immediately) delay(BILL_DEBOUNCE_MS)
            val ui = _bill.value ?: return@launch // read after the pause: the last tap wins
            _bill.update { it?.copy(loading = true) }
            when (val result = floorRepo.createBill(ui.table, ui.tipPercent, ui.splitBetween)) {
                is Result.Ok -> _bill.update { it?.copy(bill = result.value, loading = false, nothingToCharge = false) }
                is Result.Failed -> _bill.update {
                    it?.copy(
                        loading = false,
                        nothingToCharge = result.code == ErrorCode.NOT_FOUND,
                        error = when (result.code) {
                            ErrorCode.NOT_FOUND -> null
                            // The server only bills a table once every order was delivered.
                            ErrorCode.INVALID_TRANSITION -> "Aún hay pedidos sin entregar en la mesa ${ui.table}. Entrégalos y vuelve a pedir la cuenta."
                            else -> failureText(result.code, "calcular la cuenta")
                        },
                    )
                }
            }
        }
    }

    fun pay() {
        val ui = _bill.value ?: return
        val bill = ui.bill ?: return
        if (ui.paying || ui.loading) return
        _bill.update { it?.copy(paying = true, error = null) }
        viewModelScope.launch {
            when (val result = floorRepo.payBill(bill.id, ui.method)) {
                is Result.Ok -> _bill.update { it?.copy(paying = false, paid = result.value) }
                is Result.Failed -> {
                    _bill.update { it?.copy(paying = false) }
                    if (result.code == ErrorCode.INVALID_TRANSITION) {
                        // Outdated: an order arrived (or was cancelled) after the bill. Recalculate it.
                        _bill.update { it?.copy(error = "Cambió algo en la mesa. Actualicé la cuenta: revísala y cobra otra vez.") }
                        recalculate(immediately = true)
                    } else {
                        _bill.update { it?.copy(error = failureText(result.code, "cobrar")) }
                    }
                }
            }
        }
    }

    /** After the confirmation: back to the floor plan. */
    fun finishBill() {
        closeBill()
        _stack.value = listOf(Route.Tables)
    }

    private fun closeBill() {
        billJob?.cancel()
        _bill.value = null
    }

    private fun say(text: String, kind: MessageKind) {
        _messages.tryEmit(UiMessage(text, kind))
    }

    companion object {
        private const val FRESH_MS = 3_000L
        private const val BILL_DEBOUNCE_MS = 300L

        fun factory(
            repo: FloorRepository,
            settings: SettingsRepository,
            startSession: (String?) -> Unit,
        ): ViewModelProvider.Factory = viewModelFactory { initializer { AppViewModel(repo, settings, startSession) } }
    }
}
