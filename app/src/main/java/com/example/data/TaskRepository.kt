package com.example.data

import kotlinx.coroutines.flow.Flow

class TaskRepository(
    private val taskDao: AgentTaskDao,
    private val stepDao: TaskStepDao,
    private val checkpointDao: TaskCheckpointDao,
    private val eventDao: TaskEventDao
) {
    val allTasks: Flow<List<AgentTask>> = taskDao.observeAllTasks()
    val openTasks: Flow<List<AgentTask>> = taskDao.observeOpenTasks()
    val historyTasks: Flow<List<AgentTask>> = taskDao.observeHistoryTasks()

    fun observeTask(taskId: Long): Flow<AgentTask?> = taskDao.observeTask(taskId)
    fun observeSteps(taskId: Long): Flow<List<TaskStep>> = stepDao.observeStepsForTask(taskId)
    fun observeCheckpoints(taskId: Long): Flow<List<TaskCheckpoint>> = checkpointDao.observeCheckpoints(taskId)
    fun observeEvents(taskId: Long): Flow<List<TaskEvent>> = eventDao.observeEventsForTask(taskId)

    suspend fun getTask(taskId: Long): AgentTask? = taskDao.getTaskById(taskId)

    suspend fun getActiveTasks(): List<AgentTask> = taskDao.getActiveTasks()

    suspend fun getRateLimitedTasks(): List<AgentTask> = taskDao.getRateLimitedTasks()

    suspend fun getSteps(taskId: Long): List<TaskStep> = stepDao.getStepsForTask(taskId)

    suspend fun getEvents(taskId: Long): List<TaskEvent> = eventDao.getEventsForTask(taskId)

    suspend fun getLatestCheckpoint(taskId: Long): TaskCheckpoint? =
        checkpointDao.getLatestCheckpoint(taskId)

    suspend fun createTask(
        goal: String,
        modelId: String,
        maxRequests: Int,
        maxTokens: Int,
        maxDurationMs: Long,
        maxRetries: Int = 6,
        maxReplans: Int = 2,
        maxIterations: Int = 25
    ): Long {
        val now = System.currentTimeMillis()
        val task = AgentTask(
            goal = goal.trim(),
            status = TaskStatus.CREATED,
            modelId = modelId,
            maxRequests = maxRequests,
            maxTokens = maxTokens,
            maxDurationMs = maxDurationMs,
            maxRetries = maxRetries,
            maxReplans = maxReplans,
            maxIterations = maxIterations,
            createdAt = now,
            updatedAt = now
        )
        val id = taskDao.insertTask(task)
        logEvent(id, "STATUS", "Task created", "Goal: ${task.goal}")
        return id
    }

    suspend fun pauseAllActive(reason: String): Int =
        taskDao.pauseAllActive(reason = reason, updatedAt = System.currentTimeMillis())

    suspend fun updateTask(task: AgentTask) {
        taskDao.updateTask(task.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun updateStatus(
        taskId: Long,
        status: TaskStatus,
        phase: StepPhase? = null,
        errorMessage: String? = null
    ) {
        val current = taskDao.getTaskById(taskId) ?: return
        val updated = current.copy(
            status = status,
            currentPhase = phase ?: current.currentPhase,
            errorMessage = errorMessage ?: if (status != TaskStatus.FAILED) null else current.errorMessage,
            updatedAt = System.currentTimeMillis()
        )
        taskDao.updateTask(updated)
    }

    suspend fun replacePlanSteps(taskId: Long, steps: List<TaskStep>) {
        stepDao.deleteStepsForTask(taskId)
        stepDao.insertSteps(steps)
    }

    suspend fun insertStep(step: TaskStep): Long = stepDao.insertStep(step)

    suspend fun updateStep(step: TaskStep) = stepDao.updateStep(step)

    suspend fun saveCheckpoint(
        taskId: Long,
        stepIndex: Int,
        phase: StepPhase,
        summary: String,
        conversationJson: String,
        stateJson: String = "{}",
        usedRequests: Int,
        usedTokens: Int,
        elapsedDurationMs: Long
    ): Long {
        val checkpoint = TaskCheckpoint(
            taskId = taskId,
            stepIndex = stepIndex,
            phase = phase,
            summary = summary,
            conversationJson = conversationJson,
            stateJson = stateJson,
            usedRequests = usedRequests,
            usedTokens = usedTokens,
            elapsedDurationMs = elapsedDurationMs
        )
        val id = checkpointDao.insertCheckpoint(checkpoint)
        logEvent(
            taskId = taskId,
            eventType = "CHECKPOINT",
            title = "Checkpoint saved (step ${stepIndex + 1})",
            detail = summary
        )
        return id
    }

    suspend fun logEvent(
        taskId: Long,
        eventType: String,
        title: String,
        detail: String
    ) {
        eventDao.insertEvent(
            TaskEvent(
                taskId = taskId,
                eventType = eventType,
                title = title,
                detail = detail
            )
        )
    }

    suspend fun deleteTask(taskId: Long) {
        taskDao.deleteTaskById(taskId)
    }

    suspend fun clearHistory() {
        taskDao.deleteAllHistoryTasks()
    }
}
