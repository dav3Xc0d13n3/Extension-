package com.example.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.NemoApplication
import com.example.agent.TaskProgressListener
import com.example.data.AgentTask
import com.example.data.SessionRepository
import com.example.data.SessionStatus
import com.example.data.StepPhase
import com.example.data.TaskRepository
import com.example.data.TaskStatus
import com.example.tasks.AgentServiceController
import com.example.tasks.SessionMonitorManager
import com.example.tasks.TaskCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AndroidServiceController(
    private val context: Context
) : AgentServiceController {

    override fun requestStartTask(taskId: Long) {
        val intent = Intent(context, AgentForegroundService::class.java).apply {
            action = AgentForegroundService.ACTION_START_TASK
            putExtra(AgentForegroundService.EXTRA_TASK_ID, taskId)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    override fun requestStopIfNoActiveTasks() {
        val intent = Intent(context, AgentForegroundService::class.java).apply {
            action = AgentForegroundService.ACTION_CHECK_IDLE
        }
        runCatching { context.startService(intent) }
    }

    override fun requestStartSessionMonitoring(sessionId: Long) {
        val intent = Intent(context, AgentForegroundService::class.java).apply {
            action = AgentForegroundService.ACTION_START_SESSION
            putExtra(AgentForegroundService.EXTRA_SESSION_ID, sessionId)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    override fun requestEmergencyStopAll() {
        val intent = Intent(context, AgentForegroundService::class.java).apply {
            action = AgentForegroundService.ACTION_EMERGENCY_STOP_ALL
        }
        runCatching { context.startService(intent) }
    }

    override fun requestRestoreAll() {
        val intent = Intent(context, AgentForegroundService::class.java).apply {
            action = AgentForegroundService.ACTION_RESTORE_ALL
        }
        ContextCompat.startForegroundService(context, intent)
    }

    override fun requestEnsureCompanionAlive() {
        val intent = Intent(context, AgentForegroundService::class.java).apply {
            action = AgentForegroundService.ACTION_ENSURE_COMPANION_ALIVE
        }
        ContextCompat.startForegroundService(context, intent)
    }
}

class AgentForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notificationHelper: AgentNotificationHelper

    override fun onCreate() {
        super.onCreate()
        val app = application as NemoApplication
        notificationHelper = app.container.notificationHelper
        notificationHelper.ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as NemoApplication
        val coordinator = app.container.taskCoordinator
        val repository = app.container.taskRepository
        val sessionRepository = app.container.sessionRepository
        val sessionManager = app.container.sessionMonitorManager

        val action = intent?.action
        val taskId = intent?.getLongExtra(EXTRA_TASK_ID, -1L) ?: -1L
        val sessionId = intent?.getLongExtra(EXTRA_SESSION_ID, -1L) ?: -1L

        when (action) {
            ACTION_PAUSE_TASK -> {
                if (taskId > 0L) {
                    serviceScope.launch {
                        coordinator.pauseTask(taskId)
                        stopIfIdle(repository, sessionRepository)
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_RESUME_TASK -> {
                if (taskId > 0L) {
                    serviceScope.launch {
                        coordinator.resumeTask(taskId)
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_STOP_TASK -> {
                if (taskId > 0L) {
                    serviceScope.launch {
                        coordinator.stopTask(taskId)
                        stopIfIdle(repository, sessionRepository)
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_STOP_SESSION -> {
                if (sessionId > 0L) {
                    serviceScope.launch {
                        sessionManager.stopSession(sessionId, byUserClose = false)
                        stopIfIdle(repository, sessionRepository)
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_APPROVE_CONFIRMATION -> {
                if (taskId > 0L) {
                    serviceScope.launch {
                        coordinator.submitConfirmation(taskId, approved = true)
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_DENY_CONFIRMATION -> {
                if (taskId > 0L) {
                    serviceScope.launch {
                        coordinator.submitConfirmation(taskId, approved = false)
                        stopIfIdle(repository, sessionRepository)
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_EMERGENCY_STOP_ALL -> {
                serviceScope.launch {
                    coordinator.stopAllTasks()
                    sessionManager.stopAllSessions()
                    app.container.companionGateway.stopServer()
                    stopForegroundCompat()
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_CHECK_IDLE -> {
                serviceScope.launch {
                    stopIfIdle(repository, sessionRepository)
                }
                return START_NOT_STICKY
            }
            ACTION_ENSURE_COMPANION_ALIVE -> {
                val gateway = app.container.companionGateway
                val status = gateway.serverStatus.value
                promoteCompanionForeground(status.statusLabel, status.port)
                serviceScope.launch {
                    val activeDevices = app.container.pairedDeviceRepository.getActiveDevices()
                    val shouldRun = app.container.settingsStore.settings.value.companionEnabled || activeDevices.isNotEmpty()
                    if (shouldRun && status.state == com.example.companion.CompanionServerState.OFF) {
                        gateway.startServer()
                    }
                    stopIfIdle(repository, sessionRepository)
                }
                return START_STICKY
            }
            ACTION_START_SESSION -> {
                promoteToForeground(
                    taskId = sessionId.coerceAtLeast(1L),
                    goal = "Website Session Monitor Active",
                    status = TaskStatus.RUNNING,
                    phase = StepPhase.OBSERVE,
                    currentStep = 0,
                    totalSteps = 0,
                    detail = "Checking local session health (no AI calls)"
                )
                serviceScope.launch {
                    if (sessionId > 0L) {
                        val session = sessionRepository.getSession(sessionId)
                        if (session == null || session.status != SessionStatus.MONITORING) {
                            stopIfIdle(repository, sessionRepository)
                            return@launch
                        }
                        launchSessionInService(sessionId, sessionManager, repository, sessionRepository)
                    } else {
                        resumeAllActive(coordinator, repository, sessionManager, sessionRepository)
                    }
                }
                return START_STICKY
            }
            ACTION_START_TASK -> {
                promoteToForeground(
                    taskId = taskId.coerceAtLeast(1L),
                    goal = "Starting autonomous task...",
                    status = TaskStatus.RUNNING,
                    phase = StepPhase.PLAN,
                    currentStep = 0,
                    totalSteps = 0,
                    detail = "Initializing agent loop"
                )
                serviceScope.launch {
                    if (taskId > 0L) {
                        val task = repository.getTask(taskId)
                        if (task == null || task.status == TaskStatus.CANCELLED || task.status == TaskStatus.COMPLETED) {
                            stopIfIdle(repository, sessionRepository)
                            return@launch
                        }
                        launchInService(taskId, coordinator, repository, sessionRepository)
                    } else {
                        resumeAllActive(coordinator, repository, sessionManager, sessionRepository)
                    }
                }
                return START_STICKY
            }
            ACTION_RESTORE_ALL, null -> {
                promoteToForeground(
                    taskId = 1L,
                    goal = "Restoring NEMO AI tasks & sessions...",
                    status = TaskStatus.RUNNING,
                    phase = StepPhase.SAVE,
                    currentStep = 0,
                    totalSteps = 0,
                    detail = "Restoring from Room database"
                )
                serviceScope.launch {
                    resumeAllActive(coordinator, repository, sessionManager, sessionRepository)
                }
                return START_STICKY
            }
            else -> {
                serviceScope.launch {
                    stopIfIdle(repository, sessionRepository)
                }
                return START_NOT_STICKY
            }
        }
    }

    private suspend fun resumeAllActive(
        coordinator: TaskCoordinator,
        repository: TaskRepository,
        sessionManager: SessionMonitorManager,
        sessionRepository: SessionRepository
    ) {
        val activeTasks = repository.getActiveTasks()
        val activeSessions = sessionRepository.getActiveSessions()
            .filter { it.status == SessionStatus.MONITORING }

        if (activeTasks.isEmpty() && activeSessions.isEmpty()) {
            stopIfIdle(repository, sessionRepository)
            return
        }
        activeTasks.forEach { task ->
            launchInService(task.id, coordinator, repository, sessionRepository)
        }
        activeSessions.forEach { session ->
            launchSessionInService(session.id, sessionManager, repository, sessionRepository)
        }
    }

    private fun launchInService(
        taskId: Long,
        coordinator: TaskCoordinator,
        repository: TaskRepository,
        sessionRepository: SessionRepository
    ) {
        coordinator.launchTaskExecution(
            taskId = taskId,
            executionScope = serviceScope,
            progressListener = object : TaskProgressListener {
                override fun onProgressChanged(
                    task: AgentTask,
                    phase: StepPhase,
                    detail: String
                ) {
                    notificationHelper.updateActiveNotification(
                        taskId = task.id,
                        goal = task.goal,
                        status = task.status,
                        phase = phase,
                        currentStep = task.currentStepIndex,
                        totalSteps = task.totalSteps,
                        detail = detail
                    )
                }
            },
            onFinished = {
                serviceScope.launch {
                    stopIfIdle(repository, sessionRepository)
                }
            }
        )
    }

    private fun launchSessionInService(
        sessionId: Long,
        sessionManager: SessionMonitorManager,
        repository: TaskRepository,
        sessionRepository: SessionRepository
    ) {
        sessionManager.launchSessionMonitoring(
            sessionId = sessionId,
            executionScope = serviceScope,
            onStopped = {
                serviceScope.launch {
                    stopIfIdle(repository, sessionRepository)
                }
            }
        )
    }

    private suspend fun stopIfIdle(
        repository: TaskRepository,
        sessionRepository: SessionRepository
    ) {
        val activeTasks = repository.getActiveTasks()
        val activeSessions = sessionRepository.getActiveSessions()
        if (activeTasks.isEmpty() && activeSessions.isEmpty()) {
            val app = application as NemoApplication
            val companionEnabled = app.container.settingsStore.settings.value.companionEnabled
            val pairedActive = app.container.pairedDeviceRepository.getActiveDevices().isNotEmpty()
            val status = app.container.companionGateway.serverStatus.value
            if (companionEnabled || pairedActive || status.state == com.example.companion.CompanionServerState.LISTENING) {
                promoteCompanionForeground(status.statusLabel, status.port)
                return
            }
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun promoteCompanionForeground(statusLabel: String, port: Int) {
        val notification = notificationHelper.buildCompanionAliveNotification(statusLabel, port)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                AgentNotificationHelper.FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(
                AgentNotificationHelper.FOREGROUND_NOTIFICATION_ID,
                notification
            )
        }
    }

    private fun promoteToForeground(
        taskId: Long,
        goal: String,
        status: TaskStatus,
        phase: StepPhase,
        currentStep: Int,
        totalSteps: Int,
        detail: String
    ) {
        val notification = notificationHelper.buildActiveTaskNotification(
            taskId = taskId,
            goal = goal,
            status = status,
            phase = phase,
            currentStep = currentStep,
            totalSteps = totalSteps,
            detail = detail
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                AgentNotificationHelper.FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(
                AgentNotificationHelper.FOREGROUND_NOTIFICATION_ID,
                notification
            )
        }
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_TASK = "com.example.action.START_TASK"
        const val ACTION_PAUSE_TASK = "com.example.action.PAUSE_TASK"
        const val ACTION_RESUME_TASK = "com.example.action.RESUME_TASK"
        const val ACTION_STOP_TASK = "com.example.action.STOP_TASK"
        const val ACTION_STOP_SESSION = "com.example.action.STOP_SESSION"
        const val ACTION_APPROVE_CONFIRMATION = "com.example.action.APPROVE_CONFIRMATION"
        const val ACTION_DENY_CONFIRMATION = "com.example.action.DENY_CONFIRMATION"
        const val ACTION_CHECK_IDLE = "com.example.action.CHECK_IDLE"
        const val ACTION_START_SESSION = "com.example.action.START_SESSION"
        const val ACTION_EMERGENCY_STOP_ALL = "com.example.action.EMERGENCY_STOP_ALL"
        const val ACTION_RESTORE_ALL = "com.example.action.RESTORE_ALL"
        const val ACTION_ENSURE_COMPANION_ALIVE = "com.example.action.ENSURE_COMPANION_ALIVE"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_SESSION_ID = "extra_session_id"
    }
}
