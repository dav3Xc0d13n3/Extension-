package com.example.agent

import com.example.ai.ChatCompletionRequest
import com.example.ai.ChatMessageDto
import com.example.ai.FunctionCallDto
import com.example.ai.LlmClient
import com.example.ai.LlmException
import com.example.ai.LlmStreamEvent
import com.example.ai.ToolCallDto
import com.example.data.AgentTask
import com.example.data.StepPhase
import com.example.data.StepStatus
import com.example.data.TaskRepository
import com.example.data.TaskStatus
import com.example.data.TaskStep
import com.example.service.AgentNotificationSink
import com.example.settings.ProviderSettings
import com.example.settings.SafeLogger
import com.example.tools.ToolExecutionContext
import com.example.tools.ToolRegistry
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class StreamingAgentState(
    val activeTaskId: Long? = null,
    val phase: StepPhase = StepPhase.PLAN,
    val streamingText: String = "",
    val activeToolName: String? = null,
    val statusBanner: String? = null,
    val isStreaming: Boolean = false
)

interface TaskProgressListener {
    fun onProgressChanged(
        task: AgentTask,
        phase: StepPhase,
        detail: String
    )
}

class AgentEngine(
    private val llmClient: LlmClient,
    private val toolRegistry: ToolRegistry,
    private val taskRepository: TaskRepository,
    private val notificationSink: AgentNotificationSink,
    private val logger: SafeLogger,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    },
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private class TaskInterruptedException(val targetStatus: TaskStatus) : Exception()

    private val _streamingState = MutableStateFlow(StreamingAgentState())
    val streamingState: StateFlow<StreamingAgentState> = _streamingState.asStateFlow()

    private val cancelSignals = ConcurrentHashMap.newKeySet<Long>()
    private val pauseSignals = ConcurrentHashMap.newKeySet<Long>()

    fun signalCancel(taskId: Long) {
        cancelSignals.add(taskId)
    }

    fun signalPause(taskId: Long) {
        pauseSignals.add(taskId)
    }

    fun clearSignals(taskId: Long) {
        cancelSignals.remove(taskId)
        pauseSignals.remove(taskId)
    }

    private suspend fun checkControlSignal(taskId: Long): TaskStatus? {
        if (cancelSignals.contains(taskId)) return TaskStatus.CANCELLED
        if (pauseSignals.contains(taskId)) return TaskStatus.PAUSED
        val dbStatus = taskRepository.getTask(taskId)?.status
        return when (dbStatus) {
            TaskStatus.CANCELLED -> TaskStatus.CANCELLED
            TaskStatus.PAUSED -> TaskStatus.PAUSED
            else -> null
        }
    }

    suspend fun runTask(
        taskId: Long,
        settings: ProviderSettings,
        progressListener: TaskProgressListener? = null
    ) {
        clearSignals(taskId)
        var task = taskRepository.getTask(taskId) ?: return
        if (task.status == TaskStatus.CANCELLED || task.status == TaskStatus.COMPLETED) {
            logger.i(TAG, "Skipping task $taskId because status is ${task.status}")
            return
        }
        if (settings.apiKey.isBlank()) {
            failTask(task, "NVIDIA API key is missing. Open Settings to configure it.", progressListener)
            return
        }
        val activeModel = task.modelId.ifBlank { settings.selectedModel }
        if (activeModel.isBlank()) {
            failTask(task, "No model selected. Run 'Test connection' in Settings and pick a model.", progressListener)
            return
        }
        if (task.modelId != activeModel) {
            task = task.copy(modelId = activeModel)
            taskRepository.updateTask(task)
        }

        // Restore from latest checkpoint if task was previously running / paused / killed
        val latestCheckpoint = taskRepository.getLatestCheckpoint(taskId)
        val conversation = mutableListOf<ChatMessageDto>()
        if (latestCheckpoint != null) {
            val restored = runCatching {
                json.decodeFromString<List<ChatMessageDto>>(latestCheckpoint.conversationJson)
            }.getOrNull()
            if (!restored.isNullOrEmpty()) {
                conversation.addAll(restored)
                task = task.copy(
                    currentStepIndex = maxOf(task.currentStepIndex, latestCheckpoint.stepIndex),
                    usedRequests = maxOf(task.usedRequests, latestCheckpoint.usedRequests),
                    usedTokens = maxOf(task.usedTokens, latestCheckpoint.usedTokens),
                    elapsedDurationMs = maxOf(task.elapsedDurationMs, latestCheckpoint.elapsedDurationMs),
                    conversationJson = latestCheckpoint.conversationJson
                )
                taskRepository.updateTask(task)
                taskRepository.logEvent(
                    taskId = taskId,
                    eventType = "RESUME",
                    title = "Resumed from checkpoint #${latestCheckpoint.id}",
                    detail = "Restored step ${task.currentStepIndex + 1} (${latestCheckpoint.phase.name}): ${latestCheckpoint.summary}"
                )
            }
        } else if (task.conversationJson.isNotBlank() && task.conversationJson != "[]") {
            val savedMsgs = runCatching {
                json.decodeFromString<List<ChatMessageDto>>(task.conversationJson)
            }.getOrNull()
            if (!savedMsgs.isNullOrEmpty()) {
                conversation.addAll(savedMsgs)
            }
        }

        try {
            // 1. PLAN PHASE (only once up-front if planJson is not yet created)
            if (task.planJson.isNullOrBlank()) {
                if (abortIfSignaled(task, conversation, progressListener)) return
                if (!checkBudgetBeforeRequest(task, conversation, progressListener)) return

                task = task.copy(status = TaskStatus.PLANNING, currentPhase = StepPhase.PLAN)
                taskRepository.updateTask(task)
                progressListener?.onProgressChanged(task, StepPhase.PLAN, "Planning steps...")

                val planMessages = listOf(
                    ChatMessageDto(role = "system", content = PromptSecurity.SYSTEM_PROMPT),
                    ChatMessageDto(role = "user", content = PromptSecurity.buildPlanPrompt(task.goal))
                )
                val reqStart = nowMs()
                val planResult = executeLlmTurn(
                    taskId = taskId,
                    phase = StepPhase.PLAN,
                    baseUrl = settings.baseUrl,
                    apiKey = settings.apiKey,
                    request = ChatCompletionRequest(
                        model = activeModel,
                        messages = planMessages,
                        tools = null,
                        stream = true
                    ),
                    onRetryStatus = { reason ->
                        task = task.copy(status = TaskStatus.RETRYING)
                        taskRepository.updateTask(task)
                        taskRepository.logEvent(taskId, "RETRY", "Retrying API request", reason)
                    }
                )
                val reqElapsed = (nowMs() - reqStart).coerceAtLeast(1L)
                task = task.copy(
                    usedRequests = task.usedRequests + 1,
                    usedTokens = task.usedTokens + planResult.totalTokens,
                    elapsedDurationMs = task.elapsedDurationMs + reqElapsed
                )

                if (abortIfSignaled(task, conversation, progressListener)) return

                val parsedPlan = PromptSecurity.parsePlanPayload(planResult.assistantContent, json)
                val stepDrafts = parsedPlan?.steps?.takeIf { it.isNotEmpty() } ?: listOf(
                    PlanStepDraft(
                        title = "Execute goal",
                        description = task.goal
                    )
                )
                val steps = stepDrafts.mapIndexed { idx, draft ->
                    TaskStep(
                        taskId = taskId,
                        stepIndex = idx,
                        phase = StepPhase.EXECUTE,
                        title = draft.title.ifBlank { "Step ${idx + 1}" },
                        description = draft.description.ifBlank { draft.title },
                        status = StepStatus.PENDING
                    )
                }
                taskRepository.replacePlanSteps(taskId, steps)

                conversation.clear()
                conversation.add(ChatMessageDto(role = "system", content = PromptSecurity.SYSTEM_PROMPT))
                conversation.add(
                    ChatMessageDto(
                        role = "user",
                        content = PromptSecurity.buildExecutionContextPrompt(task.goal, steps)
                    )
                )

                val planSummary = parsedPlan?.plan_summary?.ifBlank { null }
                    ?: "Created ${steps.size}-step execution plan."
                val serializedConv = json.encodeToString(conversation)
                task = task.copy(
                    status = TaskStatus.RUNNING,
                    currentPhase = StepPhase.SAVE,
                    planJson = json.encodeToString(steps.map { it.title }),
                    totalSteps = steps.size,
                    currentStepIndex = 0,
                    conversationJson = serializedConv
                )
                taskRepository.updateTask(task)
                taskRepository.logEvent(
                    taskId = taskId,
                    eventType = "PLAN",
                    title = "Plan created (${steps.size} steps)",
                    detail = steps.joinToString("\n") { "${it.stepIndex + 1}. ${it.title}" }
                )
                taskRepository.saveCheckpoint(
                    taskId = taskId,
                    stepIndex = 0,
                    phase = StepPhase.SAVE,
                    summary = planSummary,
                    conversationJson = serializedConv,
                    usedRequests = task.usedRequests,
                    usedTokens = task.usedTokens,
                    elapsedDurationMs = task.elapsedDurationMs
                )
                if (!checkBudgetAfterRequest(task, conversation, progressListener)) return
            }

            // Ensure conversation has system & user context if resuming from edge state
            if (conversation.isEmpty()) {
                val existingSteps = taskRepository.getSteps(taskId)
                conversation.add(ChatMessageDto(role = "system", content = PromptSecurity.SYSTEM_PROMPT))
                conversation.add(
                    ChatMessageDto(
                        role = "user",
                        content = PromptSecurity.buildExecutionContextPrompt(task.goal, existingSteps)
                    )
                )
            }

            // 2. EXECUTE -> OBSERVE -> VERIFY -> SAVE LOOP
            var noToolNudges = 0
            while (true) {
                coroutineContext.ensureActive()
                if (abortIfSignaled(task, conversation, progressListener)) return
                if (!checkBudgetBeforeRequest(task, conversation, progressListener)) return

                task = task.copy(status = TaskStatus.RUNNING, currentPhase = StepPhase.EXECUTE)
                taskRepository.updateTask(task)
                progressListener?.onProgressChanged(
                    task,
                    StepPhase.EXECUTE,
                    "Executing step ${task.currentStepIndex + 1}"
                )

                val reqStart = nowMs()
                val result = executeLlmTurn(
                    taskId = taskId,
                    phase = StepPhase.EXECUTE,
                    baseUrl = settings.baseUrl,
                    apiKey = settings.apiKey,
                    request = ChatCompletionRequest(
                        model = activeModel,
                        messages = conversation,
                        tools = toolRegistry.toOpenAiTools(),
                        toolChoice = "auto",
                        stream = true
                    ),
                    onRetryStatus = { reason ->
                        task = task.copy(status = TaskStatus.RETRYING)
                        taskRepository.updateTask(task)
                        taskRepository.logEvent(taskId, "RETRY", "Retrying API request", reason)
                    }
                )
                val reqElapsed = (nowMs() - reqStart).coerceAtLeast(1L)
                task = task.copy(
                    status = TaskStatus.RUNNING,
                    usedRequests = task.usedRequests + 1,
                    usedTokens = task.usedTokens + result.totalTokens,
                    elapsedDurationMs = task.elapsedDurationMs + reqElapsed
                )

                if (abortIfSignaled(task, conversation, progressListener)) return

                val assistantDto = ChatMessageDto(
                    role = "assistant",
                    content = result.assistantContent.ifBlank { null },
                    toolCalls = result.toolCalls.takeIf { it.isNotEmpty() }?.map {
                        ToolCallDto(
                            id = it.id,
                            type = "function",
                            function = FunctionCallDto(name = it.name, arguments = it.argumentsJson)
                        )
                    }
                )
                conversation.add(assistantDto)

                if (result.assistantContent.isNotBlank()) {
                    taskRepository.logEvent(
                        taskId = taskId,
                        eventType = "ASSISTANT",
                        title = "Assistant response",
                        detail = result.assistantContent
                    )
                }

                if (result.toolCalls.isEmpty()) {
                    noToolNudges++
                    if (noToolNudges >= 3) {
                        failTask(
                            task,
                            "Agent stopped without calling finish_task and passing verification.",
                            progressListener
                        )
                        return
                    }
                    conversation.add(
                        ChatMessageDto(
                            role = "user",
                            content = "Please invoke an appropriate tool to make progress or call finish_task when ready for verification. Do not claim completion without finish_task."
                        )
                    )
                    task = saveLoopCheckpoint(task, conversation, StepPhase.SAVE, "Waiting for tool action")
                    if (!checkBudgetAfterRequest(task, conversation, progressListener)) return
                    continue
                }

                noToolNudges = 0
                var pendingFinishSummary: String? = null
                var pendingFinishNotes: String? = null

                for (toolCall in result.toolCalls) {
                    if (abortIfSignaled(task, conversation, progressListener)) return

                    _streamingState.value = _streamingState.value.copy(
                        activeTaskId = taskId,
                        phase = StepPhase.EXECUTE,
                        activeToolName = toolCall.name
                    )

                    taskRepository.logEvent(
                        taskId = taskId,
                        eventType = "TOOL_CALL",
                        title = "Tool: ${toolCall.name}",
                        detail = toolCall.argumentsJson
                    )

                    val planSteps = taskRepository.getSteps(taskId)
                    val activePlanStep = planSteps.getOrNull(task.currentStepIndex)
                    if (activePlanStep != null) {
                        taskRepository.updateStep(
                            activePlanStep.copy(
                                status = StepStatus.RUNNING,
                                toolName = toolCall.name,
                                toolInputJson = toolCall.argumentsJson,
                                startedAt = activePlanStep.startedAt ?: nowMs()
                            )
                        )
                    }

                    val toolStart = nowMs()
                    val toolResult = if (toolCall.parseError != null) {
                        com.example.tools.ToolResult(
                            success = false,
                            output = "Tool call parse error for '${toolCall.name}': ${toolCall.parseError}",
                            isError = true
                        )
                    } else {
                        toolRegistry.executeTool(
                            name = toolCall.name,
                            rawArgsJson = toolCall.argumentsJson,
                            ctx = ToolExecutionContext(
                                taskId = taskId,
                                stepIndex = task.currentStepIndex,
                                phase = StepPhase.OBSERVE,
                                conversationJson = json.encodeToString(conversation),
                                usedRequests = task.usedRequests,
                                usedTokens = task.usedTokens,
                                elapsedDurationMs = task.elapsedDurationMs,
                                taskRepository = taskRepository,
                                notificationSink = notificationSink,
                                isCancelledOrPaused = { checkControlSignal(taskId) != null }
                            )
                        )
                    }
                    val toolDuration = (nowMs() - toolStart).coerceAtLeast(0L)
                    task = task.copy(elapsedDurationMs = task.elapsedDurationMs + toolDuration)

                    // OBSERVE PHASE
                    task = task.copy(currentPhase = StepPhase.OBSERVE)
                    progressListener?.onProgressChanged(task, StepPhase.OBSERVE, "Observed ${toolCall.name}")

                    conversation.add(
                        ChatMessageDto(
                            role = "tool",
                            name = toolCall.name,
                            toolCallId = toolCall.id,
                            content = toolResult.output
                        )
                    )
                    taskRepository.logEvent(
                        taskId = taskId,
                        eventType = "TOOL_RESULT",
                        title = "${toolCall.name} (${if (toolResult.success) "OK" else "ERROR"})",
                        detail = toolResult.output
                    )

                    if (activePlanStep != null && !toolResult.requiresUserAction) {
                        taskRepository.updateStep(
                            activePlanStep.copy(
                                status = if (toolResult.success) StepStatus.COMPLETED else StepStatus.FAILED,
                                toolName = toolCall.name,
                                toolInputJson = toolCall.argumentsJson,
                                toolOutput = toolResult.output,
                                completedAt = nowMs()
                            )
                        )
                        val nextIdx = (task.currentStepIndex + 1).coerceAtMost((task.totalSteps - 1).coerceAtLeast(0))
                        task = task.copy(currentStepIndex = nextIdx)
                    }

                    if (toolResult.requiresUserAction) {
                        val serializedConv = json.encodeToString(conversation)
                        task = task.copy(
                            status = TaskStatus.WAITING_FOR_USER,
                            currentPhase = StepPhase.SAVE,
                            pendingConfirmationPrompt = toolResult.confirmationPrompt,
                            pendingConfirmationAction = toolResult.confirmationActionSummary,
                            pendingConfirmationRisk = toolResult.confirmationRisk,
                            pendingConfirmationToolCallId = toolCall.id,
                            confirmationDecision = null,
                            conversationJson = serializedConv
                        )
                        taskRepository.updateTask(task)
                        taskRepository.logEvent(
                            taskId = taskId,
                            eventType = "CONFIRMATION",
                            title = "Waiting for user confirmation",
                            detail = toolResult.confirmationPrompt.orEmpty()
                        )
                        taskRepository.saveCheckpoint(
                            taskId = taskId,
                            stepIndex = task.currentStepIndex,
                            phase = StepPhase.SAVE,
                            summary = "Paused for user confirmation: ${toolResult.confirmationPrompt}",
                            conversationJson = serializedConv,
                            usedRequests = task.usedRequests,
                            usedTokens = task.usedTokens,
                            elapsedDurationMs = task.elapsedDurationMs
                        )
                        progressListener?.onProgressChanged(
                            task,
                            StepPhase.SAVE,
                            "Waiting for user confirmation"
                        )
                        clearStreamingState()
                        return
                    }

                    if (toolResult.finishSummary != null) {
                        pendingFinishSummary = toolResult.finishSummary
                        pendingFinishNotes = toolResult.finishVerificationNotes
                    }
                }

                _streamingState.value = _streamingState.value.copy(activeToolName = null)

                // VERIFY PHASE (mandatory after finish_task before COMPLETED)
                if (pendingFinishSummary != null) {
                    if (abortIfSignaled(task, conversation, progressListener)) return
                    if (!checkBudgetBeforeRequest(task, conversation, progressListener)) return

                    task = task.copy(currentPhase = StepPhase.VERIFY)
                    taskRepository.updateTask(task)
                    progressListener?.onProgressChanged(task, StepPhase.VERIFY, "Verifying completion...")

                    val verifyMessages = conversation + ChatMessageDto(
                        role = "user",
                        content = PromptSecurity.buildVerificationPrompt(
                            goal = task.goal,
                            finishSummary = pendingFinishSummary,
                            verificationNotes = pendingFinishNotes.orEmpty()
                        )
                    )

                    val verifyStart = nowMs()
                    val verifyResult = executeLlmTurn(
                        taskId = taskId,
                        phase = StepPhase.VERIFY,
                        baseUrl = settings.baseUrl,
                        apiKey = settings.apiKey,
                        request = ChatCompletionRequest(
                            model = activeModel,
                            messages = verifyMessages,
                            tools = null,
                            stream = true
                        ),
                        onRetryStatus = { reason ->
                            task = task.copy(status = TaskStatus.RETRYING)
                            taskRepository.updateTask(task)
                            taskRepository.logEvent(taskId, "RETRY", "Retrying verification", reason)
                        }
                    )
                    val verifyElapsed = (nowMs() - verifyStart).coerceAtLeast(1L)
                    task = task.copy(
                        status = TaskStatus.RUNNING,
                        usedRequests = task.usedRequests + 1,
                        usedTokens = task.usedTokens + verifyResult.totalTokens,
                        elapsedDurationMs = task.elapsedDurationMs + verifyElapsed
                    )

                    if (abortIfSignaled(task, conversation, progressListener)) return

                    val parsedVerify = PromptSecurity.parseVerificationPayload(verifyResult.assistantContent, json)
                    val verified = parsedVerify?.verified == true
                    val verifyNotes = parsedVerify?.verification_notes?.ifBlank { null }
                        ?: verifyResult.assistantContent.ifBlank { pendingFinishNotes.orEmpty() }

                    taskRepository.insertStep(
                        TaskStep(
                            taskId = taskId,
                            stepIndex = task.totalSteps,
                            phase = StepPhase.VERIFY,
                            title = "Final verification",
                            description = "Verify task completion against original goal",
                            status = if (verified) StepStatus.COMPLETED else StepStatus.FAILED,
                            toolName = "verify",
                            toolOutput = verifyNotes,
                            startedAt = verifyStart,
                            completedAt = nowMs()
                        )
                    )
                    taskRepository.logEvent(
                        taskId = taskId,
                        eventType = "VERIFY",
                        title = if (verified) "Verification PASSED" else "Verification FAILED",
                        detail = verifyNotes
                    )

                    if (verified) {
                        val allSteps = taskRepository.getSteps(taskId)
                        allSteps.filter { it.status == StepStatus.PENDING || it.status == StepStatus.RUNNING }
                            .forEach { pending ->
                                taskRepository.updateStep(
                                    pending.copy(status = StepStatus.COMPLETED, completedAt = nowMs())
                                )
                            }
                        val serializedConv = json.encodeToString(conversation)
                        task = task.copy(
                            status = TaskStatus.COMPLETED,
                            currentPhase = StepPhase.SAVE,
                            resultSummary = pendingFinishSummary,
                            verificationNotes = verifyNotes,
                            conversationJson = serializedConv
                        )
                        taskRepository.updateTask(task)
                        taskRepository.saveCheckpoint(
                            taskId = taskId,
                            stepIndex = task.currentStepIndex,
                            phase = StepPhase.SAVE,
                            summary = "Completed & verified: $pendingFinishSummary",
                            conversationJson = serializedConv,
                            usedRequests = task.usedRequests,
                            usedTokens = task.usedTokens,
                            elapsedDurationMs = task.elapsedDurationMs
                        )
                        notificationSink.showAlertNotification(
                            taskId,
                            "NEMO AI Task Completed",
                            pendingFinishSummary
                        )
                        progressListener?.onProgressChanged(task, StepPhase.SAVE, "Completed")
                        clearStreamingState()
                        return
                    } else {
                        conversation.add(
                            ChatMessageDto(
                                role = "user",
                                content = "Verification failed: $verifyNotes. Address the gap and call finish_task again when ready."
                            )
                        )
                    }
                }

                // SAVE PHASE after every execute/observe iteration
                task = saveLoopCheckpoint(
                    task = task,
                    conversation = conversation,
                    phase = StepPhase.SAVE,
                    summary = "Completed execute/observe cycle (step ${task.currentStepIndex + 1})"
                )
                if (!checkBudgetAfterRequest(task, conversation, progressListener)) return
            }
        } catch (e: LlmException) {
            if (checkControlSignal(taskId) == TaskStatus.CANCELLED) {
                markCancelled(task, conversation, progressListener)
            } else {
                failTask(task, logger.redact(e.message ?: "NVIDIA API error"), progressListener)
            }
        } catch (e: TaskInterruptedException) {
            if (e.targetStatus == TaskStatus.CANCELLED) {
                markCancelled(task, conversation, progressListener)
            } else {
                pauseTask(task, conversation, "Paused by user", progressListener)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (checkControlSignal(taskId) == TaskStatus.CANCELLED) {
                markCancelled(task, conversation, progressListener)
            } else if (checkControlSignal(taskId) == TaskStatus.PAUSED) {
                pauseTask(task, conversation, "Paused by user", progressListener)
            }
            throw e
        } catch (e: Exception) {
            failTask(task, logger.redact(e.message ?: "Unexpected agent failure"), progressListener)
        } finally {
            clearStreamingState()
        }
    }

    private suspend fun executeLlmTurn(
        taskId: Long,
        phase: StepPhase,
        baseUrl: String,
        apiKey: String,
        request: ChatCompletionRequest,
        onRetryStatus: suspend (String) -> Unit
    ): com.example.ai.ChatCompletionResult {
        val textBuffer = StringBuilder()
        var finalResult: com.example.ai.ChatCompletionResult? = null
        _streamingState.value = StreamingAgentState(
            activeTaskId = taskId,
            phase = phase,
            streamingText = "",
            isStreaming = true
        )

        llmClient.streamChatCompletion(baseUrl, apiKey, request).collect { event ->
            checkControlSignal(taskId)?.let { signal ->
                throw TaskInterruptedException(signal)
            }
            when (event) {
                is LlmStreamEvent.ContentDelta -> {
                    textBuffer.append(event.text)
                    _streamingState.value = _streamingState.value.copy(
                        activeTaskId = taskId,
                        phase = phase,
                        streamingText = textBuffer.toString(),
                        statusBanner = null,
                        isStreaming = true
                    )
                }
                is LlmStreamEvent.ToolCallDelta -> {
                    event.name?.let { toolName ->
                        _streamingState.value = _streamingState.value.copy(
                            activeTaskId = taskId,
                            phase = phase,
                            activeToolName = toolName,
                            isStreaming = true
                        )
                    }
                }
                is LlmStreamEvent.Retrying -> {
                    onRetryStatus(event.reason)
                    _streamingState.value = _streamingState.value.copy(
                        activeTaskId = taskId,
                        phase = phase,
                        statusBanner = event.reason,
                        isStreaming = true
                    )
                }
                is LlmStreamEvent.Completed -> {
                    finalResult = event.result
                }
            }
        }

        return finalResult ?: throw LlmException.ApiError(-1, "Stream ended without completion event.")
    }

    private suspend fun saveLoopCheckpoint(
        task: AgentTask,
        conversation: MutableList<ChatMessageDto>,
        phase: StepPhase,
        summary: String
    ): AgentTask {
        val serializedConv = json.encodeToString(conversation)
        val updated = task.copy(
            currentPhase = phase,
            conversationJson = serializedConv
        )
        taskRepository.updateTask(updated)
        taskRepository.saveCheckpoint(
            taskId = task.id,
            stepIndex = updated.currentStepIndex,
            phase = phase,
            summary = summary,
            conversationJson = serializedConv,
            usedRequests = updated.usedRequests,
            usedTokens = updated.usedTokens,
            elapsedDurationMs = updated.elapsedDurationMs
        )
        return updated
    }

    private suspend fun abortIfSignaled(
        task: AgentTask,
        conversation: List<ChatMessageDto>,
        progressListener: TaskProgressListener?
    ): Boolean {
        return when (checkControlSignal(task.id)) {
            TaskStatus.CANCELLED -> {
                markCancelled(task, conversation, progressListener)
                true
            }
            TaskStatus.PAUSED -> {
                pauseTask(task, conversation, "Paused by user", progressListener)
                true
            }
            else -> false
        }
    }

    private suspend fun checkBudgetBeforeRequest(
        task: AgentTask,
        conversation: List<ChatMessageDto>,
        progressListener: TaskProgressListener?
    ): Boolean = evaluateBudgets(task, conversation, progressListener)

    private suspend fun checkBudgetAfterRequest(
        task: AgentTask,
        conversation: List<ChatMessageDto>,
        progressListener: TaskProgressListener?
    ): Boolean = evaluateBudgets(task, conversation, progressListener)

    private suspend fun evaluateBudgets(
        task: AgentTask,
        conversation: List<ChatMessageDto>,
        progressListener: TaskProgressListener?
    ): Boolean {
        val reason = when {
            task.usedRequests >= task.maxRequests ->
                "Request budget reached (${task.usedRequests}/${task.maxRequests} requests)."
            task.usedTokens >= task.maxTokens ->
                "Token budget reached (${task.usedTokens}/${task.maxTokens} tokens)."
            task.elapsedDurationMs >= task.maxDurationMs ->
                "Duration budget reached (${task.elapsedDurationMs / 1000}s/${task.maxDurationMs / 1000}s)."
            else -> null
        } ?: return true

        taskRepository.logEvent(task.id, "BUDGET", "Budget reached — task paused", reason)
        notificationSink.showAlertNotification(task.id, "NEMO AI Budget Reached", reason)
        pauseTask(task, conversation, reason, progressListener)
        return false
    }

    private suspend fun pauseTask(
        task: AgentTask,
        conversation: List<ChatMessageDto>,
        reason: String,
        progressListener: TaskProgressListener?
    ) {
        val serializedConv = json.encodeToString(conversation)
        val updated = task.copy(
            status = TaskStatus.PAUSED,
            currentPhase = StepPhase.SAVE,
            conversationJson = serializedConv,
            errorMessage = reason
        )
        taskRepository.updateTask(updated)
        taskRepository.saveCheckpoint(
            taskId = task.id,
            stepIndex = updated.currentStepIndex,
            phase = StepPhase.SAVE,
            summary = reason,
            conversationJson = serializedConv,
            usedRequests = updated.usedRequests,
            usedTokens = updated.usedTokens,
            elapsedDurationMs = updated.elapsedDurationMs
        )
        progressListener?.onProgressChanged(updated, StepPhase.SAVE, reason)
    }

    private suspend fun markCancelled(
        task: AgentTask,
        conversation: List<ChatMessageDto>,
        progressListener: TaskProgressListener?
    ) {
        val serializedConv = json.encodeToString(conversation)
        val updated = task.copy(
            status = TaskStatus.CANCELLED,
            conversationJson = serializedConv
        )
        taskRepository.updateTask(updated)
        taskRepository.getSteps(task.id)
            .filter { it.status == StepStatus.RUNNING || it.status == StepStatus.PENDING }
            .forEach { step ->
                taskRepository.updateStep(step.copy(status = StepStatus.CANCELLED))
            }
        taskRepository.logEvent(task.id, "STATUS", "Task stopped", "Cancelled by user.")
        progressListener?.onProgressChanged(updated, updated.currentPhase, "Stopped")
    }

    private suspend fun failTask(
        task: AgentTask,
        message: String,
        progressListener: TaskProgressListener?
    ) {
        val safeMsg = logger.redact(message)
        val updated = task.copy(
            status = TaskStatus.FAILED,
            errorMessage = safeMsg
        )
        taskRepository.updateTask(updated)
        taskRepository.logEvent(task.id, "ERROR", "Task failed", safeMsg)
        notificationSink.showAlertNotification(task.id, "NEMO AI Task Failed", safeMsg)
        progressListener?.onProgressChanged(updated, updated.currentPhase, safeMsg)
    }

    private fun clearStreamingState() {
        _streamingState.value = StreamingAgentState()
    }

    companion object {
        private const val TAG = "AgentEngine"
    }
}
