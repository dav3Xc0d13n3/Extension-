package com.example

import android.app.Application
import com.example.settings.CrashHandler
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
        CrashHandler.install(this, container.safeLogger)
        container.notificationHelper.ensureChannels()
        appScope.launch {
            if (CrashHandler.consumeCrashFlag(this@NemoApplication)) {
                container.safeLogger.w("NemoApp", "Recovered from previous crash; saved redacted crash report.")
            }
            container.taskCoordinator.recoverInterruptedTasksOnLaunch()
            container.sessionMonitorManager.recoverActiveSessions()
            val hasActivePaired = container.pairedDeviceRepository.getActiveDevices()
                .any { !it.isRevoked && it.expiresAt > System.currentTimeMillis() }
            if (container.settingsStore.settings.value.companionEnabled || hasActivePaired) {
                container.companionGateway.startServer()
                container.serviceController.requestEnsureCompanionAlive()
            }
        }
    }
}
