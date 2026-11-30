package com.example.recovery

enum class FailureType {
    NETWORK,
    API_ERROR,
    RATE_LIMIT,
    PERMISSION_MISSING,
    ELEMENT_NOT_FOUND,
    UNEXPECTED_NAVIGATION,
    BROWSER_CRASH,
    INVALID_TOOL_CALL,
    STUCK_TASK,
    PROCESS_RECREATION
}

enum class RecoveryStrategy {
    RETRY,
    WAIT,
    REINSPECT,
    RELOAD_IF_SAFE,
    RESTORE_CHECKPOINT,
    REPLAN,
    ASK_USER,
    PAUSE_SAFELY
}

sealed class FailureSignal {
    abstract val taskId: Long?
    abstract val sessionId: Long?
    abstract val sourceLabel: String
    abstract val actionSignature: String
    abstract val detail: String

    data class ToolFailure(
        override val taskId: Long,
        val toolName: String,
        val rawArgs: String,
        val output: String,
        val isParseOrValidationError: Boolean = false,
        val isPermissionMissing: Boolean = false,
        val isNotFound: Boolean = false,
        val isUnexpectedNavigation: Boolean = false,
        val isBrowserCrash: Boolean = false,
        val isNetworkError: Boolean = false
    ) : FailureSignal() {
        override val sessionId: Long? = null
        override val sourceLabel: String = "Tool:$toolName"
        override val actionSignature: String = "$toolName:${rawArgs.trim().take(80)}"
        override val detail: String = output
    }

    data class ApiFailure(
        override val taskId: Long,
        val phase: String,
        val throwable: Throwable,
        val statusCode: Int? = null,
        val isRateLimit: Boolean = false,
        val isNetworkOrTimeout: Boolean = false,
        val isContextLength: Boolean = false,
        val isUnauthorized: Boolean = false,
        val retryAfterMs: Long? = null
    ) : FailureSignal() {
        override val sessionId: Long? = null
        override val sourceLabel: String = "API:$phase"
        override val actionSignature: String = "api:$phase:${statusCode ?: throwable::class.java.simpleName}"
        override val detail: String = throwable.message ?: throwable::class.java.simpleName
    }

    data class MonitorFailure(
        override val sessionId: Long,
        val sessionName: String,
        val healthStateName: String,
        override val detail: String,
        val isNetworkUnavailable: Boolean = false,
        val isBrowserCrash: Boolean = false,
        val isLoginRequired: Boolean = false,
        val isUnsavedWorkBlocked: Boolean = false
    ) : FailureSignal() {
        override val taskId: Long? = null
        override val sourceLabel: String = "Monitor:$sessionName"
        override val actionSignature: String = "monitor:$sessionId:$healthStateName"
    }

    data class StuckTaskFailure(
        override val taskId: Long,
        val idleMs: Long,
        val phase: String
    ) : FailureSignal() {
        override val sessionId: Long? = null
        override val sourceLabel: String = "Watchdog:$phase"
        override val actionSignature: String = "watchdog:$taskId:$phase"
        override val detail: String = "No task progress for ${idleMs / 1000L}s during $phase"
    }

    data class ProcessRecreationSignal(
        override val taskId: Long? = null,
        override val sessionId: Long? = null,
        override val sourceLabel: String,
        override val detail: String
    ) : FailureSignal() {
        override val actionSignature: String = "process_recreation:${taskId ?: sessionId ?: 0L}"
    }
}

data class RecoveryDecision(
    val failureType: FailureType,
    val strategy: RecoveryStrategy,
    val actionSignature: String,
    val actionFailureCount: Int,
    val waitMs: Long = 0L,
    val shouldPause: Boolean = false,
    val shouldFail: Boolean = false,
    val suspendForRateLimit: Boolean = false,
    val rateLimitResumeAtMs: Long? = null,
    val requiresUserAttention: Boolean = false,
    val userPrompt: String? = null,
    val modelGuidance: String? = null,
    val outcome: String
)
