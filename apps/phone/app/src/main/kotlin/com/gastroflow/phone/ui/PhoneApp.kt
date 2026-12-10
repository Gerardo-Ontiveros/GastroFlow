package com.gastroflow.phone.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gastroflow.phone.ui.components.GastroSnackbar
import com.gastroflow.phone.ui.screens.BillScreen
import com.gastroflow.phone.ui.screens.CartScreen
import com.gastroflow.phone.ui.screens.MenuScreen
import com.gastroflow.phone.ui.screens.StartScreen
import com.gastroflow.phone.ui.screens.TableScreen
import com.gastroflow.phone.ui.screens.TablesScreen
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroFlowTheme
import com.gastroflow.phone.ui.theme.Motion
import com.gastroflow.phone.ui.theme.Spacing

/** Status and navigation bar icons follow the APP theme (dark icons on masa, light ones on noche). */
@Composable
private fun SystemBars(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    SideEffect {
        val window = (view.context as Activity).window
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

/** The whole app: theme, the current screen with its transition, and the notices. */
@Composable
fun PhoneApp(vm: AppViewModel, onExit: () -> Unit) {
    val session by vm.session.collectAsStateWithLifecycle()
    GastroFlowTheme(dark = session.dark) {
        SystemBars(dark = session.dark)
        if (!session.loaded) {
            Box(Modifier.fillMaxSize().background(Gastro.colors.background))
            return@GastroFlowTheme
        }
        val route by vm.route.collectAsStateWithLifecycle()
        val floor by vm.floor.collectAsStateWithLifecycle()
        val connection by vm.connection.collectAsStateWithLifecycle()
        val pending by vm.pendingOrders.collectAsStateWithLifecycle()
        val cart by vm.cart.collectAsStateWithLifecycle()
        val sending by vm.sending.collectAsStateWithLifecycle()
        val cartError by vm.cartError.collectAsStateWithLifecycle()
        val busy by vm.busyRequest.collectAsStateWithLifecycle()
        val bill by vm.bill.collectAsStateWithLifecycle()
        val fresh by vm.freshOrders.collectAsStateWithLifecycle()

        val snackbar = remember { SnackbarHostState() }
        var kind by remember { mutableStateOf(MessageKind.INFO) }
        LaunchedEffect(Unit) {
            vm.messages.collect { message ->
                kind = message.kind
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(message.text, duration = SnackbarDuration.Short)
            }
        }
        BackHandler { if (!vm.back()) onExit() }

        Box(Modifier.fillMaxSize().background(Gastro.colors.background)) {
            AnimatedContent(
                targetState = route,
                transitionSpec = {
                    // Forward: the new screen comes from the right. Back: from the left. 400 ms, no bounce.
                    val forward = targetState.depth >= initialState.depth
                    val sign = if (forward) 1 else -1
                    (slideInHorizontally(Motion.screen()) { sign * it / 4 } + fadeIn(Motion.screen())) togetherWith
                        (slideOutHorizontally(Motion.screen()) { -sign * it / 4 } + fadeOut(Motion.state()))
                },
                label = "screen",
            ) { screen ->
                val waiterId = session.waiterId.orEmpty()
                when (screen) {
                    Route.Start -> StartScreen(
                        initialWaiter = session.waiterId,
                        initialServer = session.server,
                        dark = session.dark,
                        onToggleTheme = vm::toggleTheme,
                        onEnter = vm::login,
                    )
                    Route.Tables -> TablesScreen(
                        floor = floor,
                        connection = connection,
                        waiterId = waiterId,
                        pending = pending.size,
                        dark = session.dark,
                        onToggleTheme = vm::toggleTheme,
                        onLogout = vm::logout,
                        onOpenTable = { vm.open(Route.Table(it)) },
                    )
                    is Route.Table -> TableScreen(
                        number = screen.number,
                        floor = floor,
                        waiterId = waiterId,
                        connection = connection,
                        pending = pending,
                        fresh = fresh,
                        busyRequest = busy,
                        onBack = { vm.back() },
                        onRequest = { kind, note -> vm.request(screen.number, kind, note) },
                        onTakeOrder = { vm.openMenu(screen.number) },
                        onBill = { vm.openBill(screen.number) },
                    )
                    is Route.Menu -> MenuScreen(
                        table = screen.table,
                        floor = floor,
                        connection = connection,
                        pending = pending.size,
                        cart = cart,
                        onBack = { vm.back() },
                        onAdd = vm::addDish,
                        onQuantity = vm::setQuantity,
                        onOpenCart = { vm.open(Route.Cart(screen.table)) },
                    )
                    is Route.Cart -> CartScreen(
                        cart = cart,
                        floor = floor,
                        connection = connection,
                        pending = pending.size,
                        sending = sending,
                        error = cartError,
                        onBack = { vm.back() },
                        onQuantity = vm::setQuantity,
                        onNotes = vm::setNotes,
                        onPriority = vm::setPriority,
                        onSend = vm::sendOrder,
                    )
                    is Route.Bill -> BillScreen(
                        ui = bill,
                        connection = connection,
                        pending = pending.size,
                        onBack = { vm.back() },
                        onTip = vm::setTip,
                        onCustomTip = vm::chooseCustomTip,
                        onSplit = vm::setSplit,
                        onMethod = vm::setMethod,
                        onPay = vm::pay,
                        onDone = vm::finishBill,
                    )
                }
            }
            SnackbarHost(
                snackbar,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = Spacing.xxxl + Spacing.xxl),
            ) { data -> GastroSnackbar(data.visuals.message, kind) }
        }
    }
}
