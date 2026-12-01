package com.example.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.recovery.FailureType
import com.example.recovery.RecoveryStrategy

enum class TaskStatus {
    CREATED,
    PLANNING,
    RUNNING,
    WAITING_FOR_USER,
    RETRYING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isActive: Boolean
        get() = this == CREATED || this == PLANNING || this == RUNNING || this == RETRYING

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED
}

enum class StepPhase {
    PLAN,
    EXECUTE,
    OBSERVE,
    VERIFY,
    SAVE
}

enum class StepStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED,
    SKIPPED,
    CANCELLED
}

enum class SessionStatus {
    IDLE,
    MONITORING,
    PAUSED,
    WAITING_FOR_USER,
    STOPPED,
    ERROR;

    val isActive: Boolean
        get() = this == MONITORING || this == WAITING_FOR_USER
}

enum class SessionHealthState {
    UNKNOWN,
    HEALTHY,
    NETWORK_UNAVAILABLE,
    PAGE_LOADING,
    PAGE_UNRESPONSIVE,
    HTTP_UNREACHABLE,
    LOGIN_REQUIRED,
    PAGE_CRASHED,
    USER_CLOSED,
    UNSAVED_WORK_BLOCKED
}

@Entity(tableName = "agent_tasks")
data class AgentTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val goal: String,
    val status: TaskStatus = TaskStatus.CREATED,
    val modelId: String,
    val currentPhase: StepPhase = StepPhase.PLAN,
    val planJson: String? = null,
    val currentStepIndex: Int = 0,
    val totalSteps: Int = 0,
    val maxRequests: Int = 20,
    val maxTokens: Int = 32_000,
    val maxDurationMs: Long = 300_000L,
    val usedRequests: Int = 0,
    val usedTokens: Int = 0,
    val elapsedDurationMs: Long = 0L,
    @ColumnInfo(defaultValue = "0") val usedRetries: Int = 0,
    @ColumnInfo(defaultValue = "6") val maxRetries: Int = 6,
    @ColumnInfo(defaultValue = "0") val replanCount: Int = 0,
    @ColumnInfo(defaultValue = "2") val maxReplans: Int = 2,
    @ColumnInfo(defaultValue = "25") val maxIterations: Int = 25,
    @ColumnInfo(defaultValue = "0") val planApprovalPending: Boolean = false,
    val budgetPauseReason: String? = null,
    val rateLimitResumeAtMs: Long? = null,
    val pendingConfirmationPrompt: String? = null,
    val pendingConfirmationAction: String? = null,
    val pendingConfirmationRisk: String? = null,
    val pendingConfirmationToolCallId: String? = null,
    val pendingConfirmationActionKey: String? = null,
    @ColumnInfo(defaultValue = "'[]'") val approvedActionsJson: String = "[]",
    val confirmationDecision: String? = null,
    val conversationJson: String = "[]",
    val resultSummary: String? = null,
    val verificationNotes: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isBudgetExhausted: Boolean
        get() = usedRequests >= maxRequests ||
            usedTokens >= maxTokens ||
            elapsedDurationMs >= maxDurationMs ||
            usedRetries >= maxRetries
}

@Entity(
    tableName = "task_steps",
    foreignKeys = [
        ForeignKey(
            entity = AgentTask::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("taskId")]
)
data class TaskStep(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long,
    val stepIndex: Int,
    val phase: StepPhase,
    val title: String,
    val description: String,
    val status: StepStatus = StepStatus.PENDING,
    val toolName: String? = null,
    val toolInputJson: String? = null,
    val toolOutput: String? = null,
    @ColumnInfo(defaultValue = "'NONE'") val outcomeState: String = "NONE",
    @ColumnInfo(defaultValue = "''") val redactedArgs: String = "",
    val startedAt: Long? = null,
    val completedAt: Long? = null
)

@Entity(
    tableName = "task_checkpoints",
    foreignKeys = [
        ForeignKey(
            entity = AgentTask::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("taskId")]
)
data class TaskCheckpoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long,
    val stepIndex: Int,
    val phase: StepPhase,
    val summary: String,
    val conversationJson: String,
    val stateJson: String = "{}",
    val usedRequests: Int,
    val usedTokens: Int,
    val elapsedDurationMs: Long,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "task_events",
    foreignKeys = [
        ForeignKey(
            entity = AgentTask::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("taskId")]
)
data class TaskEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long,
    val eventType: String,
    val title: String,
    val detail: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "browser_sessions")
data class BrowserSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val url: String,
    val monitoringIntervalMs: Long = 30_000L,
    val maxReconnectAttempts: Int = 5,
    val retryDelayMs: Long = 2_000L,
    val maxDurationMs: Long = 1_800_000L,
    val notifyOnDisconnect: Boolean = true,
    val autoReconnect: Boolean = true,
    val preservePage: Boolean = true,
    val status: SessionStatus = SessionStatus.IDLE,
    val healthState: SessionHealthState = SessionHealthState.UNKNOWN,
    val networkAvailable: Boolean = true,
    val pageLoaded: Boolean = false,
    val pageResponsive: Boolean = false,
    val httpReachable: Boolean = false,
    val loginRequired: Boolean = false,
    val pageCrashed: Boolean = false,
    val userClosed: Boolean = false,
    val hasUnsavedWork: Boolean = false,
    val unsavedWorkReason: String? = null,
    val pendingReloadPrompt: Boolean = false,
    val reconnectAttempts: Int = 0,
    val startedAt: Long? = null,
    val lastCheckedAt: Long? = null,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "recovery_events",
    indices = [Index("taskId"), Index("timestamp")]
)
data class RecoveryEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long? = null,
    val sessionId: Long? = null,
    val sourceLabel: String,
    val failureType: FailureType,
    val strategyUsed: RecoveryStrategy,
    val actionSignature: String,
    val outcome: String,
    val details: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "usage_records",
    indices = [Index("taskId"), Index("timestamp")]
)
data class UsageRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long? = null,
    val taskGoalSnapshot: String,
    val modelId: String,
    val requests: Int,
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "paired_devices",
    indices = [Index("expiresAt"), Index("isRevoked")]
)
data class PairedDevice(
    @PrimaryKey val id: String,
    val name: String,
    val origin: String,
    val publicKeySpki: String,
    val scopesJson: String,
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long,
    val lastSeenAt: Long = System.currentTimeMillis(),
    val isRevoked: Boolean = false
)

@Entity(
    tableName = "spoken_events",
    indices = [Index("spokenAtMs")]
)
data class SpokenEvent(
    @PrimaryKey val eventId: String,
    val textHash: String = "",
    val spokenAtMs: Long = System.currentTimeMillis()
)

