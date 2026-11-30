package com.example.tasks

import com.example.agent.AgentEngine
import com.example.agent.TaskProgressListener
import com.example.ai.ChatMessageDto
import com.example.data.TaskRepository
import com.example.data.TaskStatus
import com.example.recovery.FailureSignal
import com.example.recovery.RecoveryEngine
import com.example.settings.SafeLogger
import com.example.settings.SettingsStore
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface AgentServiceController {
    fun requestStartTask(taskId: Long)
    fun requestStopIfNoActiveTasks()
    fun requestStartSessionMonitoring(sessionId: Long) {}
    fun requestEmergencyStopAll() {}
    fun requestRestoreAll() {}
}

class TaskCoordinator(
    private val taskRepository: TaskRepository,
    private val agentEngine: AgentEngine,
    private val settingsStore: SettingsStore,
    private val serviceController: AgentServiceController,
    private val logger: SafeLogger,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    },
    private val recoveryEngine: RecoveryEngine? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val runningJobs = ConcurrentHashMap<Long, Job>()

    suspend fun createAndStartTask(
        goal: String,
        maxRequests: Int? = null,
        maxTokens: Int? = null,
        maxDurationSec: Int? = null,
        maxRetries: Int? = null
    ): Long {
        val settings = settingsStore.settings.value
        val reqBudget = (maxRequests ?: settings.defaultMaxRequests).coerceIn(1, 200)
        val tokBudget = (maxTokens ?: settings.defaultMaxTokens).coerceIn(500, 1_000_000)
        val durBudgetMs = (maxDurationSec ?: settings.defaultMaxDurationSec).coerceIn(15, 3600) * 1000L
        val retryBudget = (maxRetries ?: settings.defaultMaxRetries).coerceIn(1, 30)

        val taskId = taskRepository.createTask(
            goal = goal,
            modelId = settings.selectedModel,
            maxRequests = reqBudget,
            maxTokens = tokBudget,
            maxDurationMs = durBudgetMs,
            maxRetries = retryBudget,
            maxReplans = settings.maxReplansPerTask
        )
        serviceController.requestStartTask(taskId)
        return taskId
    }

    /**
     * Executes a task inside the provided coroutine scope (typically AgentForegroundService)
     * or falls back to internal scope in unit/Robolectric tests.
     */
    fun launchTaskExecution(
        taskId: Long,
        executionScope: CoroutineScope = scope,
        progressListener: TaskProgressListener? = null,
        onFinished: (Long) -> Unit = {}
    ): Job {
        runningJobs[taskId]?.let { existing ->
            if (existing.isActive) return existing
        }

        val job = executionScope.launch(ioDispatcher) {
            try {
                val task = taskRepository.getTask(taskId) ?: return@launch
                if (task.status == TaskStatus.CANCELLED || task.status == TaskStatus.COMPLETED) {
                    logger.i(TAG, "Ignoring launch for terminal task $taskId (${task.status})")
                    return@launch
                }
                agentEngine.runTask(
                    taskId = taskId,
                    settings = settingsStore.settings.value,
                    progressListener = progressListener
                )
            } finally {
                runningJobs.remove(taskId)
                onFinished(taskId)
            }
        }
        runningJobs[taskId] = job
        return job
    }

    suspend fun pauseTask(taskId: Long) {
        agentEngine.signalPause(taskId)
        val task = taskRepository.getTask(taskId) ?: return
        if (!task.status.isTerminal && task.status != TaskStatus.PAUSED) {
            taskRepository.updateStatus(taskId, TaskStatus.PAUSED, errorMessage = "Paused by user")
            taskRepository.logEvent(taskId, "STATUS", "Task paused", "Paused by user")
        }
        runningJobs[taskId]?.cancel()
        runningJobs.remove(taskId)
        serviceController.requestStopIfNoActiveTasks()
    }

    /**
     * Resumes a paused task ONLY if budgets have not been reached.
     * When a budget limit was hit, the user must explicitly raise the budget via [raiseBudgetAndResume].
     */
    suspend fun resumeTask(taskId: Long): Boolean {
        val task = taskRepository.getTask(taskId) ?: return false
        if (task.status == TaskStatus.CANCELLED || task.status == TaskStatus.COMPLETED) {
            logger.w(TAG, "Refusing to resume terminal task $taskId (${task.status})")
            return false
        }
        if (task.isBudgetExhausted || !task.budgetPauseReason.isNullOrBlank()) {
            val msg = task.budgetPauseReason ?: "Budget limit reached. Raise task budget before resuming."
            taskRepository.logEvent(taskId, "BUDGET", "Resume blocked — budget limit", msg)
            return false
        }
        agentEngine.clearSignals(taskId)
        val updated = task.copy(
            status = TaskStatus.RUNNING,
            errorMessage = null,
            rateLimitResumeAtMs = null
        )
        taskRepository.updateTask(updated)
        taskRepository.logEvent(taskId, "STATUS", "Resuming task", "Resuming from last saved checkpoint")
        serviceController.requestStartTask(taskId)
        return true
    }

    suspend fun raiseBudgetAndResume(
        taskId: Long,
        newMaxRequests: Int,
        newMaxTokens: Int,
        newMaxDurationSec: Int,
        newMaxRetries: Int
    ): Boolean {
        val task = taskRepository.getTask(taskId) ?: return false
        if (task.status.isTerminal) return false

        val safeReq = maxOf(newMaxRequests, task.usedRequests + 1).coerceIn(1, 500)
        val safeTok = maxOf(newMaxTokens, task.usedTokens + 1000).coerceIn(500, 2_000_000)
        val safeDurMs = maxOf(newMaxDurationSec * 1000L, task.elapsedDurationMs + 30_000L).coerceIn(15_000L, 7_200_000L)
        val safeRetries = maxOf(newMaxRetries, task.usedRetries + 1).coerceIn(1, 50)

        agentEngine.clearSignals(taskId)
        val updated = task.copy(
            status = TaskStatus.RUNNING,
            maxRequests = safeReq,
            maxTokens = safeTok,
            maxDurationMs = safeDurMs,
            maxRetries = safeRetries,
            budgetPauseReason = null,
            errorMessage = null
        )
        taskRepository.updateTask(updated)
        taskRepository.logEvent(
            taskId = taskId,
            eventType = "BUDGET",
            title = "Budget raised by user",
            detail = "New limits: $safeReq req, $safeTok tok, ${safeDurMs / 1000L}s, $safeRetries retries"
        )
        serviceController.requestStartTask(taskId)
        return true
    }

    suspend fun resumeFromRateLimitCooldown(taskId: Long) {
        val task = taskRepository.getTask(taskId) ?: return
        if (task.status.isTerminal || task.isBudgetExhausted) return
        agentEngine.clearSignals(taskId)
        val updated = task.copy(
            status = TaskStatus.RUNNING,
            rateLimitResumeAtMs = null,
            errorMessage = null
        )
        taskRepository.updateTask(updated)
        taskRepository.logEvent(
            taskId = taskId,
            eventType = "RATE_LIMIT",
            title = "Auto-resumed after cooldown",
            detail = "WorkManager resumed rate-limited task"
        )
        serviceController.requestStartTask(taskId)
    }

    suspend fun stopTask(taskId: Long) {
        agentEngine.signalCancel(taskId)
        val task = taskRepository.getTask(taskId)
        if (task != null && task.status != TaskStatus.COMPLETED) {
            taskRepository.updateStatus(taskId, TaskStatus.CANCELLED)
            taskRepository.logEvent(taskId, "STATUS", "Task stopped", "Cancelled by user")
        }
        runningJobs[taskId]?.cancel()
        runningJobs.remove(taskId)
        serviceController.requestStopIfNoActiveTasks()
    }

    suspend fun stopAllTasks(reason: String = "Emergency Stop triggered by user") {
        val open = taskRepository.openTasks.first()
        open.forEach { task ->
            agentEngine.signalCancel(task.id)
            if (!task.status.isTerminal) {
                taskRepository.updateStatus(task.id, TaskStatus.CANCELLED, errorMessage = reason)
                taskRepository.logEvent(task.id, "EMERGENCY_STOP", "Emergency Stop", reason)
            }
            runningJobs[task.id]?.cancel()
            runningJobs.remove(task.id)
        }
        runningJobs.values.forEach { it.cancel() }
        runningJobs.clear()
        serviceController.requestStopIfNoActiveTasks()
    }

    suspend fun deleteTask(taskId: Long) {
        stopTask(taskId)
        taskRepository.deleteTask(taskId)
    }

    suspend fun clearHistory() {
        taskRepository.clearHistory()
    }

    suspend fun submitConfirmation(taskId: Long, approved: Boolean) {
        val task = taskRepository.getTask(taskId) ?: return
        if (task.status != TaskStatus.WAITING_FOR_USER) return

        val decisionLabel = if (approved) "APPROVED" else "DENIED"
        val messages = runCatching {
            json.decodeFromString<List<ChatMessageDto>>(task.conversationJson).toMutableList()
        }.getOrDefault(mutableListOf())

        messages.add(
            ChatMessageDto(
                role = "user",
                content = "User confirmation decision for '${task.pendingConfirmationPrompt}': $decisionLabel. " +
                    if (approved) "Proceed with the action." else "Do NOT perform that action; adapt or finish safely."
            )
        )

        val approvedSet = runCatching {
            json.decodeFromString<List<String>>(task.approvedActionsJson).toMutableSet()
        }.getOrDefault(mutableSetOf())
        if (approved && !task.pendingConfirmationActionKey.isNullOrBlank()) {
            approvedSet.add(task.pendingConfirmationActionKey)
        }

        val updatedConv = json.encodeToString(messages)
        val updated = task.copy(
            status = TaskStatus.RUNNING,
            pendingConfirmationPrompt = null,
            pendingConfirmationAction = null,
            pendingConfirmationRisk = null,
            pendingConfirmationToolCallId = null,
            pendingConfirmationActionKey = null,
            approvedActionsJson = json.encodeToString(approvedSet.toList()),
            confirmationDecision = decisionLabel,
            conversationJson = updatedConv
        )
        taskRepository.updateTask(updated)
        taskRepository.logEvent(
            taskId = taskId,
            eventType = "CONFIRMATION",
            title = "Confirmation $decisionLabel",
            detail = task.pendingConfirmationPrompt.orEmpty()
        )
        taskRepository.saveCheckpoint(
            taskId = taskId,
            stepIndex = updated.currentStepIndex,
            phase = updated.currentPhase,
            summary = "Confirmation $decisionLabel",
            conversationJson = updatedConv,
            usedRequests = updated.usedRequests,
            usedTokens = updated.usedTokens,
            elapsedDurationMs = updated.elapsedDurationMs
        )
        serviceController.requestStartTask(taskId)
    }

    suspend fun recoverInterruptedTasksOnLaunch() {
        val active = taskRepository.getActiveTasks()
        for (task in active) {
            if (runningJobs[task.id]?.isActive != true) {
                recoveryEngine?.evaluateAndRecord(
                    signal = FailureSignal.ProcessRecreationSignal(
                        taskId = task.id,
                        sourceLabel = "AppLaunch",
                        detail = "Restored interrupted task #${task.id} from Room checkpoint"
                    )
                )
                taskRepository.logEvent(
                    taskId = task.id,
                    eventType = "RECOVERY",
                    title = "Recovering interrupted task",
                    detail = "Resuming from last Room checkpoint after process restart"
                )
                serviceController.requestStartTask(task.id)
            }
        }
    }

    companion object {
        private const val TAG = "TaskCoordinator"
    }
}
