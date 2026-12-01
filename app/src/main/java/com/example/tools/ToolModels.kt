package com.example.tools

import com.example.data.StepPhase
import com.example.data.TaskRepository
import com.example.service.AgentNotificationSink
import kotlinx.serialization.json.JsonObject

enum class ToolRiskLevel {
    LOW,
    MEDIUM,
    HIGH
}

sealed class ValidationResult {
    data object Valid : ValidationResult()
    data class Invalid(val reason: String) : ValidationResult()
}

data class ToolResult(
    val success: Boolean,
    val output: String,
    val isError: Boolean = !success,
    val outcomeState: String? = null,
    val requiresUserAction: Boolean = false,
    val confirmationPrompt: String? = null,
    val confirmationActionSummary: String? = null,
    val confirmationRisk: String? = null,
    val confirmationActionKey: String? = null,
    val finishSummary: String? = null,
    val finishVerificationNotes: String? = null
)

data class ToolExecutionContext(
    val taskId: Long,
    val stepIndex: Int,
    val phase: StepPhase,
    val conversationJson: String,
    val usedRequests: Int,
    val usedTokens: Int,
    val elapsedDurationMs: Long,
    val taskRepository: TaskRepository,
    val notificationSink: AgentNotificationSink,
    val approvedActions: Set<String> = emptySet(),
    val isCancelledOrPaused: suspend () -> Boolean
)

interface AgentTool {
    val name: String
    val description: String
    val inputSchema: JsonObject
    val riskLevel: ToolRiskLevel
    val timeoutMs: Long

    fun validateInput(args: JsonObject): ValidationResult
    suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult
}
