package com.example

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NemoApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notificationHelper.ensureChannels()
        appScope.launch {
            container.taskCoordinator.recoverInterruptedTasksOnLaunch()
            container.sessionMonitorManager.recoverActiveSessions()
            if (container.settingsStore.settings.value.companionEnabled) {
                container.companionGateway.startServer()
            }
        }
    }
}
