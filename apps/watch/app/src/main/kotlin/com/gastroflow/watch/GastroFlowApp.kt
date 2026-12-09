package com.gastroflow.watch

import android.app.Application
import com.gastroflow.watch.data.device.Buzzer
import com.gastroflow.watch.data.protocol.TaskKind
import com.gastroflow.watch.data.repository.TaskRepository
import com.gastroflow.watch.data.settings.SettingsRepository
import com.gastroflow.watch.data.ws.GastroSocket
import com.gastroflow.watch.domain.Vibrations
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
        .pingInterval(15, TimeUnit.SECONDS) // detects a dead connection (watch lost wifi, server killed)
        .build()

    private val socket = GastroSocket(httpClient, scope)
    val tasks = TaskRepository(socket, scope)
    private val buzzer = Buzzer(app)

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
                        tasks.startSession(waiter) // before the sync, so the sync fills the right list
                        socket.start(config.url, deviceId, waiter)
                    }
                }
        }
        // Every new task buzzes once, with its own pattern. A batch (a sync) buzzes once: an order
        // wins over a request, because food gets cold.
        scope.launch {
            tasks.arrivals.collect { batch ->
                val kind = if (batch.any { it.kind == TaskKind.ORDER }) TaskKind.ORDER else TaskKind.REQUEST
                buzzer.play(Vibrations.patternFor(kind))
            }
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
