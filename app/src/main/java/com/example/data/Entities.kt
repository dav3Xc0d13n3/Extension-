package com.example.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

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
    val pendingConfirmationPrompt: String? = null,
    val pendingConfirmationAction: String? = null,
    val pendingConfirmationRisk: String? = null,
    val pendingConfirmationToolCallId: String? = null,
    val confirmationDecision: String? = null,
    val conversationJson: String = "[]",
    val resultSummary: String? = null,
    val verificationNotes: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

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
