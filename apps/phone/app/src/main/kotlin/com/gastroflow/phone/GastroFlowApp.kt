package com.gastroflow.phone

import android.app.Application
import com.gastroflow.phone.data.repository.FloorRepository
import com.gastroflow.phone.data.settings.SettingsRepository
import com.gastroflow.phone.data.ws.GastroSocket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Builds the app's objects once. Small enough that a DI library would add more than it saves. */
class AppContainer(app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsRepository(app)

    private val httpClient = OkHttpClient.Builder()
        .pingInterval(15, TimeUnit.SECONDS) // detects a dead connection (phone lost wifi, server killed)
        .build()

    private val socket = GastroSocket(httpClient, scope)
    val floor = FloorRepository(socket, settings, scope, newClientOrderId = { settings.newClientOrderId() })

    init {
        // Connects when there is a waiter, and again whenever the waiter or the address changes.
        scope.launch {
            val deviceId = settings.deviceId()
            combine(settings.waiterId, settings.serverConfig) { waiter, config -> waiter to config }
                .distinctUntilChanged()
                .collect { (waiter, config) ->
                    if (waiter == null) {
                        socket.stop()
                    } else {
                        floor.waiterId = waiter
                        socket.start(config.url, deviceId, waiter)
                    }
                }
        }
    }

    /** Called by the start screen. The collector above already reacts to DataStore; this is a hint. */
    fun startSession(waiterId: String?) {
        if (waiterId != null) floor.waiterId = waiterId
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
