package com.gastroflow.tv

import android.app.Application
import com.gastroflow.tv.data.repository.OrdersRepository
import com.gastroflow.tv.data.settings.SettingsRepository
import com.gastroflow.tv.data.ws.GastroSocket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Builds the app's objects once. Small enough that a DI library would add more than it saves. */
class AppContainer(app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsRepository(app)

    private val httpClient = OkHttpClient.Builder()
        .pingInterval(15, TimeUnit.SECONDS) // detects a dead connection (TV lost Wi-Fi, server killed)
        .build()

    private val socket = GastroSocket(httpClient, scope)
    val orders = OrdersRepository(socket, scope)

    init {
        // Connects now, and again with the new address whenever the settings change.
        scope.launch {
            val deviceId = settings.deviceId()
            settings.serverConfig.distinctUntilChanged().collect { socket.start(it.url, deviceId) }
        }
    }
}

class GastroFlowApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
