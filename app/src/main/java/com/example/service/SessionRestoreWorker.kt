package com.example.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.NemoApplication
import com.example.tasks.SessionWorkScheduler
import java.util.concurrent.TimeUnit

class SessionRestoreWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NemoApplication ?: return Result.success()
        val container = app.container
        val activeTasks = container.taskRepository.getActiveTasks()
        val activeSessions = container.sessionRepository.getActiveSessions()
        if (activeTasks.isNotEmpty() || activeSessions.isNotEmpty()) {
            container.serviceController.requestRestoreAll()
        }
        return Result.success()
    }

    companion object {
        const val PERIODIC_WORK_NAME = "nemo_session_restore_periodic"
        const val ON_CONNECT_WORK_NAME = "nemo_session_restore_on_connect"
    }
}

class AndroidSessionWorkScheduler(
    private val context: Context
) : SessionWorkScheduler {

    override fun syncMonitoringSchedule(hasActiveSessions: Boolean) {
        val wm = runCatching { WorkManager.getInstance(context.applicationContext) }.getOrNull() ?: return
        if (hasActiveSessions) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val periodic = PeriodicWorkRequestBuilder<SessionRestoreWorker>(
                15,
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            val onConnect = OneTimeWorkRequestBuilder<SessionRestoreWorker>()
                .setConstraints(constraints)
                .build()

            wm.enqueueUniquePeriodicWork(
                SessionRestoreWorker.PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                periodic
            )
            wm.enqueueUniqueWork(
                SessionRestoreWorker.ON_CONNECT_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                onConnect
            )
        } else {
            wm.cancelUniqueWork(SessionRestoreWorker.PERIODIC_WORK_NAME)
            wm.cancelUniqueWork(SessionRestoreWorker.ON_CONNECT_WORK_NAME)
        }
    }
}
