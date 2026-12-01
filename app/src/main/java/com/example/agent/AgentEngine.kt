package com.example.agent

import com.example.ai.ChatCompletionRequest
import com.example.ai.ChatMessageDto
import com.example.ai.FunctionCallDto
import com.example.ai.GlobalRateLimitCoordinator
import com.example.ai.LlmClient
import com.example.ai.LlmException
import com.example.ai.LlmStreamEvent
import com.example.ai.ToolCallDto
import com.example.browser.BrowserController
import com.example.data.AgentTask
import com.example.data.StepPhase
import com.example.data.StepStatus
import com.example.data.TaskRepository
import com.example.data.TaskStatus
import com.example.data.TaskStep
import com.example.data.UsageRepository
import com.example.recovery.FailureSignal
import com.example.recovery.RecoveryEngine
import com.example.recovery.RecoveryStrategy
import com.example.recovery.StuckTaskWatchdog
import com.example.service.AgentNotificationSink
import com.example.service.RateLimitResumeScheduler
import com.example.settings.ProviderSettings
import com.example.settings.SafeLogger
import com.example.tools.ToolExecutionContext
import com.example.tools.ToolRegistry
import com.example.voice.VoiceOutputController
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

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
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val recoveryEngine: RecoveryEngine = RecoveryEngine(logger = logger, nowMs = nowMs),
    private val contextManager: ContextManager = ContextManager(logger = logger),
    private val usageRepository: UsageRepository? = null,
    private val rateLimitCoordinator: GlobalRateLimitCoordinator? = null,
    private val rateLimitResumeScheduler: RateLimitResumeScheduler? = null,
    private val stuckWatchdog: StuckTaskWatchdog? = null,
    private val voiceOutput: VoiceOutputController? = null,
    private val browserController: BrowserController? = null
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
            rateLimitCoordinator?.recordUnavailable("NVIDIA API key is missing.")
            pauseForAttention(
                task = task,
                conversation = emptyList(),
                prompt = "NVIDIA API key is missing. Add your key in Settings to run AI tasks.",
                progressListener = progressListener
            )
            return
        }
        val activeModel = task.modelId.ifBlank { settings.selectedModel }
        if (activeModel.isBlank()) {
            pauseForAttention(
                task = task,
                conversation = emptyList(),
                prompt = "No model selected. Run 'Test connection' in Settings and pick a model.",
                progressListener = progressListener
            )
            return
        }
        if (task.modelId != activeModel) {
            task = task.copy(modelId = activeModel)
            taskRepository.updateTask(task)
        }

        // Check global rate-limit cooldown before making any API call
        if (rateLimitCoordinator?.isInCooldown() == true) {
            val remMs = rateLimitCoordinator.remainingCooldownMs().coerceAtLeast(1_000L)
            suspendForRateLimit(
                task = task,
                conversation = parseConversation(task.conversationJson),
                cooldownMs = remMs,
                settings = settings,
                reason = "Global rate-limit cooldown active (${remMs / 1000L}s remaining).",
                progressListener = progressListener
            )
            return
        }

        // Restore from latest checkpoint if task was previously running / paused / killed
        val latestCheckpoint = taskRepository.getLatestCheckpoint(taskId)
        val conversation = mutableListOf<ChatMessageDto>()
        if (latestCheckpoint != null) {
            val restored = parseConversation(latestCheckpoint.conversationJson)
            if (restored.isNotEmpty()) {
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
            conversation.addAll(parseConversation(task.conversationJson))
        }

        voiceOutput?.setHasActiveTask(true)
        stuckWatchdog?.startWatching(
            taskId = taskId,
            timeoutMs = settings.stuckTimeoutSec.coerceAtLeast(15) * 1000L
        ) { stuckTaskId, idleMs ->
            val current = taskRepository.getTask(stuckTaskId) ?: return@startWatching
            val decision = recoveryEngine.evaluateAndRecord(
                signal = FailureSignal.StuckTaskFailure(
                    taskId = stuckTaskId,
                    idleMs = idleMs,
                    phase = current.currentPhase.name
                ),
                replanCount = current.replanCount,
                maxReplans = current.maxReplans,
                hasCheckpoint = taskRepository.getLatestCheckpoint(stuckTaskId) != null
            )
            taskRepository.logEvent(
                taskId = stuckTaskId,
                eventType = "RECOVERY",
                title = "Watchdog: ${decision.strategy.name}",
                detail = decision.outcome
            )
            signalPause(stuckTaskId)
            notificationSink.showAttentionNotification(
                taskId = stuckTaskId,
                title = "NEMO AI Task Watchdog",
                message = decision.userPrompt ?: decision.outcome,
                withApproveDenyActions = false
            )
        }

        try {
            // Check budgets & daily usage caps immediately on entry/resume
            if (!checkBudget(task, conversation, settings, progressListener)) return

            // If paused waiting for user plan approval, keep paused until approved
            if (task.planApprovalPending) {
                clearStreamingState()
                return
            }

            // 1. PLAN PHASE (only once up-front if planJson is not yet created)
            if (task.planJson.isNullOrBlank()) {
                if (abortIfSignaled(task, conversation, progressListener)) return
                if (!checkBudget(task, conversation, settings, progressListener)) return

                task = task.copy(status = TaskStatus.PLANNING, currentPhase = StepPhase.PLAN)
                taskRepository.updateTask(task)
                progressListener?.onProgressChanged(task, StepPhase.PLAN, "Planning steps...")
                stuckWatchdog?.markProgress(taskId)

                val planMessages = listOf(
                    ChatMessageDto(role = "system", content = PromptSecurity.SYSTEM_PROMPT),
                    ChatMessageDto(role = "user", content = PromptSecurity.buildPlanPrompt(task.goal))
                )
                val reqStart = nowMs()
                val planResult = executeLlmTurnWithRecovery(
                    task = task,
                    conversation = conversation,
                    phase = StepPhase.PLAN,
                    baseUrl = settings.baseUrl,
                    apiKey = settings.apiKey,
                    request = ChatCompletionRequest(
                        model = activeModel,
                        messages = planMessages,
                        tools = null,
                        stream = true
                    ),
                    settings = settings,
                    progressListener = progressListener
                ) ?: return

                val reqElapsed = (nowMs() - reqStart).coerceAtLeast(1L)
                task = planResult.first.copy(
                    usedRequests = planResult.first.usedRequests + 1,
                    usedTokens = planResult.first.usedTokens + planResult.second.totalTokens,
                    elapsedDurationMs = planResult.first.elapsedDurationMs + reqElapsed
                )
                recordUsage(task, planResult.second.promptTokens, planResult.second.completionTokens, planResult.second.totalTokens)
                stuckWatchdog?.markProgress(taskId)

                if (abortIfSignaled(task, conversation, progressListener)) return

                val parsedPlan = PromptSecurity.parsePlanPayload(planResult.second.assistantContent, json)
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
                val needsPlanApproval = settings.askBeforeRunningPlans &&
                    !task.confirmationDecision.equals("APPROVED", ignoreCase = true)

                task = task.copy(
                    status = if (needsPlanApproval) TaskStatus.WAITING_FOR_USER else TaskStatus.RUNNING,
                    currentPhase = StepPhase.SAVE,
                    planJson = json.encodeToString(steps.map { it.title }),
                    planApprovalPending = needsPlanApproval,
                    pendingConfirmationPrompt = if (needsPlanApproval) {
                        "Approve ${steps.size}-step execution plan for '${task.goal.take(60)}'?"
                    } else null,
                    pendingConfirmationAction = if (needsPlanApproval) {
                        steps.joinToString("\n") { "${it.stepIndex + 1}. ${it.title}" }
                    } else null,
                    pendingConfirmationRisk = if (needsPlanApproval) "PLAN" else null,
                    pendingConfirmationActionKey = if (needsPlanApproval) "plan_approval" else null,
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
                if (needsPlanApproval) {
                    progressListener?.onProgressChanged(task, StepPhase.PLAN, "Awaiting plan approval")
                    notificationSink.showAttentionNotification(
                        taskId = taskId,
                        title = "NEMO AI Plan Ready for Review",
                        message = "Review and approve ${steps.size}-step plan for '${task.goal.take(60)}'",
                        withApproveDenyActions = true
                    )
                    clearStreamingState()
                    return
                }
                if (!checkBudget(task, conversation, settings, progressListener)) return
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

            // Seed duplicate guard from already-COMPLETED steps persisted in Room
            val succeededCallSignatures = mutableMapOf<String, String>()
            taskRepository.getSteps(taskId)
                .filter { it.status == StepStatus.COMPLETED && !it.toolName.isNullOrBlank() }
                .forEach { completedStep ->
                    val sig = canonicalToolSignature(
                        toolName = completedStep.toolName!!,
                        rawArgsJson = completedStep.toolInputJson.orEmpty()
                    )
                    succeededCallSignatures[sig] = completedStep.toolOutput.orEmpty()
                }

            // 2. EXECUTE -> OBSERVE -> VERIFY -> SAVE LOOP
            var noToolNudges = 0
            var iterationsUsed = 0
            var consecutiveNoProgressCalls = 0
            val maxIterations = minOf(task.maxIterations, settings.maxIterationsPerTask).coerceIn(1, 100)

            while (true) {
                coroutineContext.ensureActive()
                if (abortIfSignaled(task, conversation, progressListener)) return
                if (!checkBudget(task, conversation, settings, progressListener)) return

                if (iterationsUsed >= maxIterations) {
                    pauseForAttention(
                        task = task,
                        conversation = conversation,
                        prompt = "Reached maximum iterations ($maxIterations) for this task. Review the Trace tab or raise Max Iterations in Settings.",
                        progressListener = progressListener
                    )
                    return
                }
                iterationsUsed++

                // Re-inject latest COMPLETED / PENDING plan status BEFORE every model call
                val currentSteps = taskRepository.getSteps(taskId)
                syncPlanStatusIntoConversation(conversation, currentSteps)

                // Context compaction before LLM call
                val compaction = contextManager.compactIfNeeded(
                    taskId = taskId,
                    goal = task.goal,
                    steps = currentSteps,
                    messages = conversation,
                    constraints = listOf(
                        "Requests ${task.usedRequests}/${task.maxRequests}",
                        "Tokens ${task.usedTokens}/${task.maxTokens}",
                        "Retries ${task.usedRetries}/${task.maxRetries}",
                        "Replans ${task.replanCount}/${task.maxReplans}",
                        "Iteration $iterationsUsed/$maxIterations"
                    ),
                    unresolvedDecisions = listOfNotNull(task.pendingConfirmationPrompt),
                    thresholdTokens = settings.contextSummaryThresholdTokens,
                    modelId = activeModel,
                    settings = settings,
                    apiAvailable = rateLimitCoordinator?.apiHealthState?.value?.isOfflineOrDown != true,
                    llmClient = llmClient
                )
                if (compaction.droppedRawObservations > 0 || compaction.usedModelCall) {
                    conversation.clear()
                    conversation.addAll(compaction.messages)
                    taskRepository.logEvent(
                        taskId = taskId,
                        eventType = "CONTEXT",
                        title = if (compaction.usedModelCall) "Context summarized (model)" else "Context compacted (local)",
                        detail = "Dropped ${compaction.droppedRawObservations} old entries; est. ${compaction.estimatedTokensBefore} -> ${compaction.estimatedTokensAfter} tokens"
                    )
                }

                task = task.copy(status = TaskStatus.RUNNING, currentPhase = StepPhase.EXECUTE)
                taskRepository.updateTask(task)
                progressListener?.onProgressChanged(
                    task,
                    StepPhase.EXECUTE,
                    "Executing step ${task.currentStepIndex + 1}"
                )
                stuckWatchdog?.markProgress(taskId)

                val reqStart = nowMs()
                val turnPair = executeLlmTurnWithRecovery(
                    task = task,
                    conversation = conversation,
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
                    settings = settings,
                    progressListener = progressListener
                ) ?: return

                task = turnPair.first
                val result = turnPair.second
                val reqElapsed = (nowMs() - reqStart).coerceAtLeast(1L)
                task = task.copy(
                    status = TaskStatus.RUNNING,
                    usedRequests = task.usedRequests + 1,
                    usedTokens = task.usedTokens + result.totalTokens,
                    elapsedDurationMs = task.elapsedDurationMs + reqElapsed
                )
                recordUsage(task, result.promptTokens, result.completionTokens, result.totalTokens)
                stuckWatchdog?.markProgress(taskId)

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
                    consecutiveNoProgressCalls++
                    if (consecutiveNoProgressCalls >= 2) {
                        pauseForAttention(
                            task = task,
                            conversation = conversation,
                            prompt = "Paused after $consecutiveNoProgressCalls consecutive turns without tool progress.",
                            progressListener = progressListener
                        )
                        return
                    }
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
                    if (!checkBudget(task, conversation, settings, progressListener)) return
                    continue
                }

                noToolNudges = 0
                var pendingFinishSummary: String? = null
                var pendingFinishNotes: String? = null
                var turnMadeProgress = false

                for (toolCall in result.toolCalls) {
                    if (abortIfSignaled(task, conversation, progressListener)) return

                    _streamingState.value = _streamingState.value.copy(
                        activeTaskId = taskId,
                        phase = StepPhase.EXECUTE,
                        activeToolName = toolCall.name
                    )

                    val callSignature = canonicalToolSignature(toolCall.name, toolCall.argumentsJson)
                    val priorOutput = succeededCallSignatures[callSignature]
                    if (priorOutput != null) {
                        val duplicateMsg = "already done: '${toolCall.name}' with identical arguments already succeeded earlier in this task. Move to the next pending step or call finish_task."
                        conversation.add(
                            ChatMessageDto(
                                role = "tool",
                                name = toolCall.name,
                                toolCallId = toolCall.id,
                                content = duplicateMsg
                            )
                        )
                        taskRepository.logEvent(
                            taskId = taskId,
                            eventType = "DUPLICATE_GUARD",
                            title = "Blocked duplicate: ${toolCall.name}",
                            detail = logger.redact(callSignature)
                        )
                        continue
                    }

                    val redactedArgs = logger.redact(toolCall.argumentsJson)
                    taskRepository.logEvent(
                        taskId = taskId,
                        eventType = "TOOL_CALL",
                        title = "Tool: ${toolCall.name}",
                        detail = redactedArgs
                    )

                    val planSteps = taskRepository.getSteps(taskId)
                    val activePlanStep = planSteps.firstOrNull {
                        it.phase == StepPhase.EXECUTE && (it.status == StepStatus.PENDING || it.status == StepStatus.RUNNING)
                    } ?: planSteps.getOrNull(task.currentStepIndex)

                    if (activePlanStep != null) {
                        taskRepository.updateStep(
                            activePlanStep.copy(
                                status = StepStatus.RUNNING,
                                toolName = toolCall.name,
                                toolInputJson = toolCall.argumentsJson,
                                redactedArgs = redactedArgs,
                                startedAt = activePlanStep.startedAt ?: nowMs()
                            )
                        )
                    }

                    val approvedActionsSet = runCatching {
                        json.decodeFromString<List<String>>(task.approvedActionsJson).toSet()
                    }.getOrDefault(emptySet())

                    val toolStart = nowMs()
                    val toolResult = if (toolCall.parseError != null) {
                        com.example.tools.ToolResult(
                            success = false,
                            output = "Tool call parse error for '${toolCall.name}': ${toolCall.parseError}",
                            isError = true,
                            outcomeState = "FAILED"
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
                                approvedActions = approvedActionsSet,
                                isCancelledOrPaused = { checkControlSignal(taskId) != null }
                            )
                        )
                    }
                    val toolDuration = (nowMs() - toolStart).coerceAtLeast(0L)
                    task = task.copy(elapsedDurationMs = task.elapsedDurationMs + toolDuration)
                    stuckWatchdog?.markProgress(taskId)

                    // OBSERVE PHASE
                    task = task.copy(currentPhase = StepPhase.OBSERVE)
                    progressListener?.onProgressChanged(task, StepPhase.OBSERVE, "Observed ${toolCall.name}")

                    val redactedToolOutput = logger.redact(toolResult.output)
                    conversation.add(
                        ChatMessageDto(
                            role = "tool",
                            name = toolCall.name,
                            toolCallId = toolCall.id,
                            content = redactedToolOutput
                        )
                    )
                    val resolvedOutcome = toolResult.outcomeState
                        ?: if (toolResult.success) "EXECUTED" else "FAILED"
                    taskRepository.logEvent(
                        taskId = taskId,
                        eventType = "TOOL_RESULT",
                        title = "${toolCall.name} ($resolvedOutcome)",
                        detail = redactedToolOutput
                    )

                    if (toolResult.success && !toolResult.requiresUserAction) {
                        succeededCallSignatures[callSignature] = redactedToolOutput
                        turnMadeProgress = true
                    } else if (!toolResult.success && !toolResult.requiresUserAction) {
                        succeededCallSignatures.remove(callSignature)
                    }

                    if (activePlanStep != null && !toolResult.requiresUserAction) {
                        val stepSucceeded = toolResult.success
                        taskRepository.updateStep(
                            activePlanStep.copy(
                                status = if (stepSucceeded) StepStatus.COMPLETED else StepStatus.FAILED,
                                toolName = toolCall.name,
                                toolInputJson = toolCall.argumentsJson,
                                redactedArgs = redactedArgs,
                                toolOutput = redactedToolOutput,
                                outcomeState = resolvedOutcome,
                                completedAt = nowMs()
                            )
                        )
                        if (stepSucceeded) {
                            recoveryEngine.recordActionSuccess(
                                taskId,
                                "${toolCall.name}:${toolCall.argumentsJson.trim().take(80)}"
                            )
                            voiceOutput?.narrateVerifiedStep(
                                stepTitle = activePlanStep.title,
                                stepVerified = true,
                                settings = settings,
                                eventId = "step_${taskId}_${activePlanStep.id}"
                            )
                            val nextIdx = (activePlanStep.stepIndex + 1).coerceAtMost((task.totalSteps - 1).coerceAtLeast(0))
                            task = task.copy(currentStepIndex = nextIdx)
                        }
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
                            pendingConfirmationActionKey = toolResult.confirmationActionKey,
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
                        notificationSink.showAttentionNotification(
                            taskId = taskId,
                            title = "NEMO AI Confirmation Required",
                            message = toolResult.confirmationPrompt ?: "Approve pending action?",
                            withApproveDenyActions = true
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

                    // Route every tool failure through central RecoveryEngine
                    if (!toolResult.success) {
                        val hasCheckpoint = taskRepository.getLatestCheckpoint(taskId) != null
                        val decision = recoveryEngine.evaluateAndRecord(
                            signal = FailureSignal.ToolFailure(
                                taskId = taskId,
                                toolName = toolCall.name,
                                rawArgs = toolCall.argumentsJson,
                                output = toolResult.output,
                                isParseOrValidationError = toolCall.parseError != null ||
                                    toolResult.output.startsWith("Validation error", ignoreCase = true)
                            ),
                            replanCount = task.replanCount,
                            maxReplans = task.maxReplans,
                            hasCheckpoint = hasCheckpoint,
                            canReloadSafely = browserController != null
                        )
                        task = task.copy(usedRetries = task.usedRetries + 1)
                        taskRepository.logEvent(
                            taskId = taskId,
                            eventType = "RECOVERY",
                            title = "Recovery: ${decision.failureType.name} -> ${decision.strategy.name}",
                            detail = decision.outcome
                        )

                        when (decision.strategy) {
                            RecoveryStrategy.WAIT -> {
                                if (decision.waitMs > 0L) delay(decision.waitMs)
                            }
                            RecoveryStrategy.RELOAD_IF_SAFE -> {
                                browserController?.reloadIfSafe(force = false)
                            }
                            RecoveryStrategy.REPLAN -> {
                                task = task.copy(replanCount = task.replanCount + 1)
                            }
                            RecoveryStrategy.RESTORE_CHECKPOINT -> {
                                val cp = taskRepository.getLatestCheckpoint(taskId)
                                val cpMsgs = cp?.let { parseConversation(it.conversationJson) }.orEmpty()
                                if (cpMsgs.isNotEmpty()) {
                                    conversation.clear()
                                    conversation.addAll(cpMsgs)
                                }
                            }
                            RecoveryStrategy.ASK_USER, RecoveryStrategy.PAUSE_SAFELY -> {
                                val reason = decision.userPrompt ?: decision.outcome
                                notificationSink.showAttentionNotification(
                                    taskId = taskId,
                                    title = "NEMO AI Needs Attention",
                                    message = reason,
                                    withApproveDenyActions = false
                                )
                                pauseTask(task, conversation, reason, progressListener)
                                clearStreamingState()
                                return
                            }
                            else -> Unit
                        }

                        decision.modelGuidance?.let { guidance ->
                            conversation.add(
                                ChatMessageDto(
                                    role = "user",
                                    content = "RECOVERY GUIDANCE (${decision.strategy.name}): $guidance"
                                )
                            )
                        }
                        if (!checkBudget(task, conversation, settings, progressListener)) return
                    }

                    if (toolResult.finishSummary != null) {
                        pendingFinishSummary = toolResult.finishSummary
                        pendingFinishNotes = toolResult.finishVerificationNotes
                    }
                }

                if (turnMadeProgress) {
                    consecutiveNoProgressCalls = 0
                } else {
                    consecutiveNoProgressCalls++
                    if (consecutiveNoProgressCalls >= 2) {
                        pauseForAttention(
                            task = task,
                            conversation = conversation,
                            prompt = "Paused after 2 consecutive calls without progress (repeated or failing tool calls). Review the Trace tab before resuming.",
                            progressListener = progressListener
                        )
                        return
                    }
                }

                _streamingState.value = _streamingState.value.copy(activeToolName = null)

                // VERIFY PHASE (mandatory after finish_task before COMPLETED)
                if (pendingFinishSummary != null) {
                    if (abortIfSignaled(task, conversation, progressListener)) return
                    if (!checkBudget(task, conversation, settings, progressListener)) return

                    task = task.copy(currentPhase = StepPhase.VERIFY)
                    taskRepository.updateTask(task)
                    progressListener?.onProgressChanged(task, StepPhase.VERIFY, "Verifying completion...")
                    stuckWatchdog?.markProgress(taskId)

                    val verifyMessages = conversation + ChatMessageDto(
                        role = "user",
                        content = PromptSecurity.buildVerificationPrompt(
                            goal = task.goal,
                            finishSummary = pendingFinishSummary,
                            verificationNotes = pendingFinishNotes.orEmpty()
                        )
                    )

                    val verifyStart = nowMs()
                    val verifyPair = executeLlmTurnWithRecovery(
                        task = task,
                        conversation = conversation,
                        phase = StepPhase.VERIFY,
                        baseUrl = settings.baseUrl,
                        apiKey = settings.apiKey,
                        request = ChatCompletionRequest(
                            model = activeModel,
                            messages = verifyMessages,
                            tools = null,
                            stream = true
                        ),
                        settings = settings,
                        progressListener = progressListener
                    ) ?: return

                    task = verifyPair.first
                    val verifyResult = verifyPair.second
                    val verifyElapsed = (nowMs() - verifyStart).coerceAtLeast(1L)
                    task = task.copy(
                        status = TaskStatus.RUNNING,
                        usedRequests = task.usedRequests + 1,
                        usedTokens = task.usedTokens + verifyResult.totalTokens,
                        elapsedDurationMs = task.elapsedDurationMs + verifyElapsed
                    )
                    recordUsage(task, verifyResult.promptTokens, verifyResult.completionTokens, verifyResult.totalTokens)
                    stuckWatchdog?.markProgress(taskId)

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
                            toolOutput = logger.redact(verifyNotes),
                            outcomeState = if (verified) "VERIFIED" else "FAILED",
                            startedAt = verifyStart,
                            completedAt = nowMs()
                        )
                    )
                    taskRepository.logEvent(
                        taskId = taskId,
                        eventType = "VERIFY",
                        title = if (verified) "Verification PASSED" else "Verification FAILED",
                        detail = logger.redact(verifyNotes)
                    )

                    if (verified) {
                        val allSteps = taskRepository.getSteps(taskId)
                        allSteps.filter { it.status == StepStatus.PENDING || it.status == StepStatus.RUNNING }
                            .forEach { pending ->
                                taskRepository.updateStep(
                                    pending.copy(status = StepStatus.COMPLETED, outcomeState = "VERIFIED", completedAt = nowMs())
                                )
                            }
                        val serializedConv = json.encodeToString(conversation)
                        task = task.copy(
                            status = TaskStatus.COMPLETED,
                            currentPhase = StepPhase.SAVE,
                            resultSummary = pendingFinishSummary,
                            verificationNotes = verifyNotes,
                            conversationJson = serializedConv,
                            budgetPauseReason = null,
                            rateLimitResumeAtMs = null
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
                        notificationSink.showResultNotification(
                            taskId = taskId,
                            title = "NEMO AI Task Completed",
                            message = pendingFinishSummary,
                            isSuccess = true
                        )
                        voiceOutput?.narrateTaskCompletion(
                            summary = pendingFinishSummary,
                            taskVerified = true,
                            settings = settings,
                            eventId = "complete_${taskId}"
                        )
                        progressListener?.onProgressChanged(task, StepPhase.SAVE, "Completed")
                        clearStreamingState()
                        return
                    } else {
                        // Allow finish_task to be re-invoked after verification failure
                        succeededCallSignatures.keys.removeAll { it.startsWith("finish_task:") }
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
                if (!checkBudget(task, conversation, settings, progressListener)) return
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
            stuckWatchdog?.stopWatching(taskId)
            voiceOutput?.setHasActiveTask(false)
            clearStreamingState()
        }
    }

    private suspend fun executeLlmTurnWithRecovery(
        task: AgentTask,
        conversation: MutableList<ChatMessageDto>,
        phase: StepPhase,
        baseUrl: String,
        apiKey: String,
        request: ChatCompletionRequest,
        settings: ProviderSettings,
        progressListener: TaskProgressListener?
    ): Pair<AgentTask, com.example.ai.ChatCompletionResult>? {
        var currentTask = task
        while (true) {
            if (rateLimitCoordinator?.isInCooldown() == true) {
                val remMs = rateLimitCoordinator.remainingCooldownMs().coerceAtLeast(1_000L)
                suspendForRateLimit(
                    task = currentTask,
                    conversation = conversation,
                    cooldownMs = remMs,
                    settings = settings,
                    reason = "Global rate-limit cooldown active (${remMs / 1000L}s remaining).",
                    progressListener = progressListener
                )
                return null
            }

            try {
                val res = executeLlmTurn(
                    taskId = currentTask.id,
                    phase = phase,
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    request = request,
                    onRetryStatus = { reason ->
                        currentTask = currentTask.copy(status = TaskStatus.RETRYING)
                        taskRepository.updateTask(currentTask)
                        taskRepository.logEvent(currentTask.id, "RETRY", "Retrying API request", reason)
                    }
                )
                return currentTask to res
            } catch (e: LlmException) {
                if (checkControlSignal(currentTask.id) == TaskStatus.CANCELLED) {
                    markCancelled(currentTask, conversation, progressListener)
                    return null
                }
                if (checkControlSignal(currentTask.id) == TaskStatus.PAUSED) {
                    pauseTask(currentTask, conversation, "Paused by user", progressListener)
                    return null
                }

                val isRateLimit = e is LlmException.RateLimitError
                val isNetOrTimeout = e is LlmException.NetworkError || e is LlmException.TimeoutError
                val isUnauth = e is LlmException.UnauthorizedError
                val isCtx = e is LlmException.ContextLengthError
                val statusCode = (e as? LlmException.ApiError)?.statusCode ?: if (isRateLimit) 429 else null

                val cooldownFrom429 = if (isRateLimit) {
                    rateLimitCoordinator?.recordRateLimitHit(forceCooldown = true) ?: 15_000L
                } else {
                    null
                }

                val decision = recoveryEngine.evaluateAndRecord(
                    signal = FailureSignal.ApiFailure(
                        taskId = currentTask.id,
                        phase = phase.name,
                        throwable = e,
                        statusCode = statusCode,
                        isRateLimit = isRateLimit,
                        isNetworkOrTimeout = isNetOrTimeout,
                        isContextLength = isCtx,
                        isUnauthorized = isUnauth
                    ),
                    replanCount = currentTask.replanCount,
                    maxReplans = currentTask.maxReplans,
                    hasCheckpoint = taskRepository.getLatestCheckpoint(currentTask.id) != null,
                    globalRateLimitCooldownMs = cooldownFrom429
                )

                currentTask = currentTask.copy(usedRetries = currentTask.usedRetries + 1)
                taskRepository.logEvent(
                    taskId = currentTask.id,
                    eventType = "RECOVERY",
                    title = "API recovery: ${decision.failureType.name} -> ${decision.strategy.name}",
                    detail = decision.outcome
                )

                if (decision.suspendForRateLimit) {
                    suspendForRateLimit(
                        task = currentTask,
                        conversation = conversation,
                        cooldownMs = decision.waitMs.coerceAtLeast(1_000L),
                        settings = settings,
                        reason = decision.userPrompt ?: e.message ?: "Rate limited (HTTP 429)",
                        progressListener = progressListener
                    )
                    return null
                }

                if (decision.shouldPause) {
                    val prompt = logger.redact(decision.userPrompt ?: e.message ?: "API unavailable")
                    notificationSink.showAttentionNotification(
                        taskId = currentTask.id,
                        title = "NEMO AI Paused Safely",
                        message = prompt,
                        withApproveDenyActions = false
                    )
                    pauseTask(currentTask, conversation, prompt, progressListener)
                    return null
                }

                if (!checkBudget(currentTask, conversation, settings, progressListener)) {
                    return null
                }

                if (decision.waitMs > 0L) {
                    delay(decision.waitMs)
                }
                if (decision.strategy == RecoveryStrategy.REPLAN) {
                    currentTask = currentTask.copy(replanCount = currentTask.replanCount + 1)
                }
            }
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
                    stuckWatchdog?.markProgress(taskId)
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
                    stuckWatchdog?.markProgress(taskId)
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

    private suspend fun recordUsage(
        task: AgentTask,
        promptTokens: Int,
        completionTokens: Int,
        totalTokens: Int
    ) {
        usageRepository?.recordUsage(
            taskId = task.id,
            taskGoalSnapshot = task.goal,
            modelId = task.modelId,
            requests = 1,
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            totalTokens = totalTokens,
            timestamp = nowMs()
        )
    }

    private suspend fun suspendForRateLimit(
        task: AgentTask,
        conversation: List<ChatMessageDto>,
        cooldownMs: Long,
        settings: ProviderSettings,
        reason: String,
        progressListener: TaskProgressListener?
    ) {
        val resumeAt = nowMs() + cooldownMs
        val serializedConv = json.encodeToString(conversation)
        val updated = task.copy(
            status = TaskStatus.PAUSED,
            currentPhase = StepPhase.SAVE,
            rateLimitResumeAtMs = resumeAt,
            conversationJson = serializedConv,
            errorMessage = reason
        )
        taskRepository.updateTask(updated)
        taskRepository.logEvent(
            taskId = task.id,
            eventType = "RATE_LIMIT",
            title = "Suspended for rate-limit cooldown",
            detail = if (settings.autoResumeRateLimited) {
                "$reason Auto-resume scheduled via WorkManager."
            } else {
                "$reason Auto-resume disabled in Settings."
            }
        )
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
        notificationSink.showAttentionNotification(
            taskId = task.id,
            title = "NEMO AI Rate-Limit Cooldown",
            message = reason,
            withApproveDenyActions = false
        )
        if (settings.autoResumeRateLimited) {
            rateLimitResumeScheduler?.scheduleResume(task.id, cooldownMs)
        }
        progressListener?.onProgressChanged(updated, StepPhase.SAVE, reason)
        clearStreamingState()
    }

    private suspend fun pauseForAttention(
        task: AgentTask,
        conversation: List<ChatMessageDto>,
        prompt: String,
        progressListener: TaskProgressListener?
    ) {
        notificationSink.showAttentionNotification(
            taskId = task.id,
            title = "NEMO AI Needs Attention",
            message = prompt,
            withApproveDenyActions = false
        )
        pauseTask(task, conversation, prompt, progressListener)
        clearStreamingState()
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

    private suspend fun checkBudget(
        task: AgentTask,
        conversation: List<ChatMessageDto>,
        settings: ProviderSettings,
        progressListener: TaskProgressListener?
    ): Boolean {
        val dailyTotals = usageRepository?.getTodayTotals(nowMs())
        val reason = when {
            task.usedRequests >= task.maxRequests ->
                "Request budget reached (${task.usedRequests}/${task.maxRequests} requests). Raise budget to continue."
            task.usedTokens >= task.maxTokens ->
                "Token budget reached (${task.usedTokens}/${task.maxTokens} tokens). Raise budget to continue."
            task.elapsedDurationMs >= task.maxDurationMs ->
                "Duration budget reached (${task.elapsedDurationMs / 1000}s/${task.maxDurationMs / 1000}s). Raise budget to continue."
            task.usedRetries >= task.maxRetries ->
                "Retry budget reached (${task.usedRetries}/${task.maxRetries} retries). Raise budget to continue."
            dailyTotals != null && dailyTotals.requests >= settings.dailyRequestCap ->
                "Daily request cap reached (${dailyTotals.requests}/${settings.dailyRequestCap} requests today). Raise daily cap in Usage/Settings to continue."
            dailyTotals != null && dailyTotals.totalTokens >= settings.dailyTokenCap ->
                "Daily token cap reached (${dailyTotals.totalTokens}/${settings.dailyTokenCap} tokens today). Raise daily cap in Usage/Settings to continue."
            else -> null
        } ?: return true

        val updated = task.copy(budgetPauseReason = reason)
        taskRepository.logEvent(task.id, "BUDGET", "Budget reached — task paused", reason)
        notificationSink.showResultNotification(
            taskId = task.id,
            title = "NEMO AI Budget Reached",
            message = reason,
            isSuccess = false
        )
        pauseTask(updated, conversation, reason, progressListener)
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
        notificationSink.showResultNotification(
            taskId = task.id,
            title = "NEMO AI Task Failed",
            message = safeMsg,
            isSuccess = false
        )
        progressListener?.onProgressChanged(updated, updated.currentPhase, safeMsg)
    }

    private fun syncPlanStatusIntoConversation(
        conversation: MutableList<ChatMessageDto>,
        steps: List<TaskStep>
    ) {
        if (steps.isEmpty()) return
        val statusMsg = ChatMessageDto(
            role = "user",
            content = PromptSecurity.buildPlanStatusUpdate(steps)
        )
        val existingIdx = conversation.indexOfLast {
            it.role == "user" && it.content?.contains(PromptSecurity.PLAN_STATUS_MARKER) == true
        }
        if (existingIdx >= 0) {
            conversation[existingIdx] = statusMsg
        } else {
            conversation.add(statusMsg)
        }
    }

    private fun canonicalToolSignature(toolName: String, rawArgsJson: String): String {
        val parsed = runCatching { json.parseToJsonElement(rawArgsJson) }.getOrNull()
        val normalized = parsed?.let { canonicalizeElement(it) } ?: rawArgsJson.trim()
        return "$toolName:$normalized"
    }

    private fun canonicalizeElement(element: JsonElement): String {
        return when (element) {
            is JsonObject -> element.entries.sortedBy { it.key }
                .joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) ->
                    "\"$k\":${canonicalizeElement(v)}"
                }
            is kotlinx.serialization.json.JsonArray -> element.joinToString(prefix = "[", postfix = "]", separator = ",") {
                canonicalizeElement(it)
            }
            else -> element.toString()
        }
    }

    private fun parseConversation(rawJson: String): List<ChatMessageDto> {
        if (rawJson.isBlank() || rawJson == "[]") return emptyList()
        return runCatching { json.decodeFromString<List<ChatMessageDto>>(rawJson) }.getOrDefault(emptyList())
    }

    private fun clearStreamingState() {
        _streamingState.value = StreamingAgentState()
    }

    companion object {
        private const val TAG = "AgentEngine"
    }
}
