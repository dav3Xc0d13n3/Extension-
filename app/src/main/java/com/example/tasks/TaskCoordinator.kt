package com.example.tasks

import com.example.agent.AgentEngine
import com.example.agent.TaskProgressListener
import com.example.ai.ChatMessageDto
import com.example.data.TaskRepository
import com.example.data.TaskStatus
import com.example.settings.SafeLogger
import com.example.settings.SettingsStore
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface AgentServiceController {
    fun requestStartTask(taskId: Long)
    fun requestStopIfNoActiveTasks()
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
    }
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val runningJobs = ConcurrentHashMap<Long, Job>()

    suspend fun createAndStartTask(
        goal: String,
        maxRequests: Int? = null,
        maxTokens: Int? = null,
        maxDurationSec: Int? = null
    ): Long {
        val settings = settingsStore.settings.value
        val reqBudget = (maxRequests ?: settings.defaultMaxRequests).coerceIn(1, 200)
        val tokBudget = (maxTokens ?: settings.defaultMaxTokens).coerceIn(500, 1_000_000)
        val durBudgetMs = (maxDurationSec ?: settings.defaultMaxDurationSec).coerceIn(15, 3600) * 1000L

        val taskId = taskRepository.createTask(
            goal = goal,
            modelId = settings.selectedModel,
            maxRequests = reqBudget,
            maxTokens = tokBudget,
            maxDurationMs = durBudgetMs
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

    suspend fun resumeTask(taskId: Long) {
        val task = taskRepository.getTask(taskId) ?: return
        if (task.status == TaskStatus.CANCELLED || task.status == TaskStatus.COMPLETED) {
            logger.w(TAG, "Refusing to resume terminal task $taskId (${task.status})")
            return
        }
        agentEngine.clearSignals(taskId)
        // If user is resuming after hitting a budget limit, allow continued execution with a warning if exhausted
        var updated = task.copy(
            status = TaskStatus.RUNNING,
            errorMessage = null
        )
        if (updated.usedRequests >= updated.maxRequests) {
            updated = updated.copy(maxRequests = updated.usedRequests + 10)
        }
        if (updated.usedTokens >= updated.maxTokens) {
            updated = updated.copy(maxTokens = updated.usedTokens + 16_000)
        }
        if (updated.elapsedDurationMs >= updated.maxDurationMs) {
            updated = updated.copy(maxDurationMs = updated.elapsedDurationMs + 180_000L)
        }
        taskRepository.updateTask(updated)
        taskRepository.logEvent(taskId, "STATUS", "Resuming task", "Resuming from last saved checkpoint")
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

    suspend fun deleteTask(taskId: Long) {
        stopTask(taskId)
        taskRepository.deleteTask(taskId)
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
        val updatedConv = json.encodeToString(messages)
        val updated = task.copy(
            status = TaskStatus.RUNNING,
            pendingConfirmationPrompt = null,
            pendingConfirmationAction = null,
            pendingConfirmationRisk = null,
            pendingConfirmationToolCallId = null,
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
