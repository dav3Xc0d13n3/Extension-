package com.example.agent

import com.example.ai.ChatCompletionRequest
import com.example.ai.ChatMessageDto
import com.example.ai.LlmClient
import com.example.ai.LlmStreamEvent
import com.example.data.StepStatus
import com.example.data.TaskStep
import com.example.data.UsageRepository
import com.example.settings.ProviderSettings
import com.example.settings.SafeLogger
import kotlinx.coroutines.flow.collect

data class ContextCompactionResult(
    val messages: List<ChatMessageDto>,
    val summaryText: String,
    val estimatedTokensBefore: Int,
    val estimatedTokensAfter: Int,
    val usedModelCall: Boolean,
    val droppedRawObservations: Int
)

data class StructuredAgentContext(
    val originalObjective: String,
    val constraints: List<String>,
    val unresolvedDecisions: List<String>,
    val rollingSummary: String
) {
    fun formatBlock(): String = buildString {
        appendLine("ORIGINAL OBJECTIVE: $originalObjective")
        if (constraints.isNotEmpty()) {
            appendLine("CONSTRAINTS:")
            constraints.forEach { appendLine("- $it") }
        }
        if (unresolvedDecisions.isNotEmpty()) {
            appendLine("UNRESOLVED DECISIONS / OPEN ITEMS:")
            unresolvedDecisions.forEach { appendLine("- $it") }
        }
        appendLine("ROLLING COMPLETED SUMMARY:")
        append(rollingSummary.ifBlank { "No steps completed yet." })
    }
}

class ContextManager(
    private val usageRepository: UsageRepository? = null,
    private val logger: SafeLogger = SafeLogger()
) {

    fun estimateTokens(messages: List<ChatMessageDto>): Int {
        val totalChars = messages.sumOf { msg ->
            (msg.content?.length ?: 0) +
                (msg.name?.length ?: 0) +
                (msg.toolCalls?.sumOf { it.function.name.length + it.function.arguments.length } ?: 0) +
                16
        }
        return (totalChars / 4).coerceAtLeast(1)
    }

    fun buildLocalSummary(
        goal: String,
        steps: List<TaskStep>,
        messages: List<ChatMessageDto>,
        constraints: List<String>,
        unresolvedDecisions: List<String>
    ): StructuredAgentContext {
        val completedSteps = steps.filter { it.status == StepStatus.COMPLETED }
            .map { step ->
                val outSnippet = step.toolOutput?.replace('\n', ' ')?.take(90).orEmpty()
                val suffix = if (outSnippet.isNotBlank()) " -> $outSnippet" else ""
                "Step ${step.stepIndex + 1} (${step.title})$suffix"
            }

        val completedToolMsgs = messages.filter { it.role == "tool" }
            .dropLast(RECENT_RAW_TOOL_KEEP)
            .map { msg ->
                val preview = msg.content.orEmpty().replace('\n', ' ').take(80)
                "${msg.name ?: "tool"}: $preview"
            }

        val openSteps = steps.filter { it.status == StepStatus.FAILED || it.status == StepStatus.PENDING }
            .map { "${it.status.name}: Step ${it.stepIndex + 1} (${it.title})" }

        val mergedUnresolved = (unresolvedDecisions + openSteps).distinct().take(8)
        val rolling = buildString {
            if (completedSteps.isNotEmpty()) {
                appendLine("Completed steps: ${completedSteps.joinToString("; ")}")
            }
            if (completedToolMsgs.isNotEmpty()) {
                append("Archived observations (${completedToolMsgs.size}): ${completedToolMsgs.takeLast(5).joinToString(" | ")}")
            }
        }.trim()

        return StructuredAgentContext(
            originalObjective = goal,
            constraints = constraints.distinct(),
            unresolvedDecisions = mergedUnresolved,
            rollingSummary = rolling
        )
    }

    /**
     * Compacts conversation context cleanly:
     * 1. Retains original objective, constraints, unresolved decisions, and rolling summary.
     * 2. Drops old raw tool observations using a cheap local template first.
     * 3. Calls [llmClient] ONLY when token estimate still exceeds [thresholdTokens] and API is available.
     */
    suspend fun compactIfNeeded(
        taskId: Long,
        goal: String,
        steps: List<TaskStep>,
        messages: List<ChatMessageDto>,
        constraints: List<String>,
        unresolvedDecisions: List<String>,
        thresholdTokens: Int,
        modelId: String,
        settings: ProviderSettings,
        apiAvailable: Boolean,
        llmClient: LlmClient?
    ): ContextCompactionResult {
        val tokensBefore = estimateTokens(messages)
        if (messages.size <= MIN_MESSAGES_TO_COMPACT && tokensBefore <= thresholdTokens) {
            val localCtx = buildLocalSummary(goal, steps, messages, constraints, unresolvedDecisions)
            return ContextCompactionResult(
                messages = messages,
                summaryText = localCtx.formatBlock(),
                estimatedTokensBefore = tokensBefore,
                estimatedTokensAfter = tokensBefore,
                usedModelCall = false,
                droppedRawObservations = 0
            )
        }

        val systemMsg = messages.firstOrNull { it.role == "system" }
            ?: ChatMessageDto(role = "system", content = PromptSecurity.SYSTEM_PROMPT)

        val tail = takeSafeRecentTail(messages.drop(1), RECENT_TAIL_MESSAGES)
        val droppedTools = (messages.size - 1 - tail.size).coerceAtLeast(0)

        val localCtx = buildLocalSummary(goal, steps, messages, constraints, unresolvedDecisions)
        var compactedMessages = buildList {
            add(systemMsg)
            add(ChatMessageDto(role = "user", content = localCtx.formatBlock()))
            addAll(tail)
        }

        var tokensAfter = estimateTokens(compactedMessages)
        var usedModelCall = false
        var finalSummary = localCtx.formatBlock()

        // Only make a model call if STILL above threshold after cheap local template compaction
        if (tokensAfter > thresholdTokens && apiAvailable && llmClient != null && settings.apiKey.isNotBlank() && modelId.isNotBlank()) {
            val modelSummary = summarizeViaModel(
                taskId = taskId,
                goal = goal,
                localContext = localCtx,
                modelId = modelId,
                settings = settings,
                llmClient = llmClient
            )
            if (!modelSummary.isNullOrBlank()) {
                usedModelCall = true
                val upgradedCtx = localCtx.copy(rollingSummary = modelSummary)
                finalSummary = upgradedCtx.formatBlock()
                compactedMessages = buildList {
                    add(systemMsg)
                    add(ChatMessageDto(role = "user", content = finalSummary))
                    addAll(tail.takeLast(2))
                }
                tokensAfter = estimateTokens(compactedMessages)
            }
        }

        return ContextCompactionResult(
            messages = compactedMessages,
            summaryText = finalSummary,
            estimatedTokensBefore = tokensBefore,
            estimatedTokensAfter = tokensAfter,
            usedModelCall = usedModelCall,
            droppedRawObservations = droppedTools
        )
    }

    private fun takeSafeRecentTail(nonSystem: List<ChatMessageDto>, maxKeep: Int): List<ChatMessageDto> {
        if (nonSystem.size <= maxKeep) return nonSystem
        var startIdx = (nonSystem.size - maxKeep).coerceAtLeast(0)
        // Avoid orphaned role="tool" message without its preceding assistant tool_calls message
        while (startIdx > 0 && nonSystem[startIdx].role == "tool") {
            startIdx--
        }
        return nonSystem.subList(startIdx, nonSystem.size)
    }

    private suspend fun summarizeViaModel(
        taskId: Long,
        goal: String,
        localContext: StructuredAgentContext,
        modelId: String,
        settings: ProviderSettings,
        llmClient: LlmClient
    ): String? {
        return runCatching {
            val req = ChatCompletionRequest(
                model = modelId,
                messages = listOf(
                    ChatMessageDto(
                        role = "system",
                        content = "Compress completed execution steps into 3-5 terse bullet points. Preserve facts only."
                    ),
                    ChatMessageDto(
                        role = "user",
                        content = "Goal: $goal\nDraft Summary:\n${localContext.rollingSummary.take(2500)}"
                    )
                ),
                tools = null,
                stream = false,
                maxTokens = 250
            )
            var resultContent: String? = null
            llmClient.streamChatCompletion(settings.baseUrl, settings.apiKey, req).collect { ev ->
                if (ev is LlmStreamEvent.Completed) {
                    resultContent = ev.result.assistantContent.trim()
                    usageRepository?.recordUsage(
                        taskId = taskId,
                        taskGoalSnapshot = goal,
                        modelId = modelId,
                        requests = 1,
                        promptTokens = ev.result.promptTokens,
                        completionTokens = ev.result.completionTokens,
                        totalTokens = ev.result.totalTokens
                    )
                }
            }
            resultContent
        }.onFailure {
            logger.w(TAG, "Optional model context compaction skipped: ${it.message}")
        }.getOrNull()
    }

    companion object {
        private const val TAG = "ContextManager"
        private const val MIN_MESSAGES_TO_COMPACT = 6
        private const val RECENT_TAIL_MESSAGES = 4
        private const val RECENT_RAW_TOOL_KEEP = 2
    }
}
