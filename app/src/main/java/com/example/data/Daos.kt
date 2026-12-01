package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentTaskDao {
    @Query("SELECT * FROM agent_tasks ORDER BY updatedAt DESC")
    fun observeAllTasks(): Flow<List<AgentTask>>

    @Query("SELECT * FROM agent_tasks WHERE id = :taskId")
    fun observeTask(taskId: Long): Flow<AgentTask?>

    @Query("SELECT * FROM agent_tasks WHERE id = :taskId")
    suspend fun getTaskById(taskId: Long): AgentTask?

    @Query("SELECT * FROM agent_tasks WHERE status IN ('CREATED', 'PLANNING', 'RUNNING', 'RETRYING') ORDER BY updatedAt DESC")
    suspend fun getActiveTasks(): List<AgentTask>

    @Query("SELECT * FROM agent_tasks WHERE rateLimitResumeAtMs IS NOT NULL AND status IN ('PAUSED', 'RETRYING') ORDER BY rateLimitResumeAtMs ASC")
    suspend fun getRateLimitedTasks(): List<AgentTask>

    @Query("SELECT * FROM agent_tasks WHERE status IN ('CREATED', 'PLANNING', 'RUNNING', 'WAITING_FOR_USER', 'RETRYING', 'PAUSED') ORDER BY updatedAt DESC")
    fun observeOpenTasks(): Flow<List<AgentTask>>

    @Query("SELECT * FROM agent_tasks WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED') ORDER BY updatedAt DESC")
    fun observeHistoryTasks(): Flow<List<AgentTask>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: AgentTask): Long

    @Update
    suspend fun updateTask(task: AgentTask)

    @Query("DELETE FROM agent_tasks WHERE id = :taskId")
    suspend fun deleteTaskById(taskId: Long)

    @Query("UPDATE agent_tasks SET status = 'PAUSED', errorMessage = :reason, updatedAt = :updatedAt WHERE status IN ('CREATED', 'PLANNING', 'RUNNING', 'RETRYING')")
    suspend fun pauseAllActive(reason: String, updatedAt: Long): Int

    @Query("DELETE FROM agent_tasks WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED')")
    suspend fun deleteAllHistoryTasks()
}

@Dao
interface TaskStepDao {
    @Query("SELECT * FROM task_steps WHERE taskId = :taskId ORDER BY stepIndex ASC, id ASC")
    fun observeStepsForTask(taskId: Long): Flow<List<TaskStep>>

    @Query("SELECT * FROM task_steps WHERE taskId = :taskId ORDER BY stepIndex ASC, id ASC")
    suspend fun getStepsForTask(taskId: Long): List<TaskStep>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSteps(steps: List<TaskStep>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStep(step: TaskStep): Long

    @Update
    suspend fun updateStep(step: TaskStep)

    @Query("DELETE FROM task_steps WHERE taskId = :taskId")
    suspend fun deleteStepsForTask(taskId: Long)
}

@Dao
interface TaskCheckpointDao {
    @Query("SELECT * FROM task_checkpoints WHERE taskId = :taskId ORDER BY id DESC LIMIT 1")
    suspend fun getLatestCheckpoint(taskId: Long): TaskCheckpoint?

    @Query("SELECT * FROM task_checkpoints WHERE taskId = :taskId ORDER BY id DESC")
    fun observeCheckpoints(taskId: Long): Flow<List<TaskCheckpoint>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCheckpoint(checkpoint: TaskCheckpoint): Long
}

@Dao
interface TaskEventDao {
    @Query("SELECT * FROM task_events WHERE taskId = :taskId ORDER BY timestamp ASC, id ASC")
    fun observeEventsForTask(taskId: Long): Flow<List<TaskEvent>>

    @Query("SELECT * FROM task_events WHERE taskId = :taskId ORDER BY timestamp ASC, id ASC")
    suspend fun getEventsForTask(taskId: Long): List<TaskEvent>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: TaskEvent): Long
}

@Dao
interface BrowserSessionDao {
    @Query("SELECT * FROM browser_sessions ORDER BY updatedAt DESC")
    fun observeAllSessions(): Flow<List<BrowserSession>>

    @Query("SELECT * FROM browser_sessions WHERE status IN ('MONITORING', 'WAITING_FOR_USER') ORDER BY updatedAt DESC")
    fun observeActiveSessions(): Flow<List<BrowserSession>>

    @Query("SELECT * FROM browser_sessions WHERE status IN ('MONITORING', 'WAITING_FOR_USER') ORDER BY updatedAt DESC")
    suspend fun getActiveSessions(): List<BrowserSession>

    @Query("SELECT * FROM browser_sessions WHERE id = :sessionId")
    fun observeSession(sessionId: Long): Flow<BrowserSession?>

    @Query("SELECT * FROM browser_sessions WHERE id = :sessionId")
    suspend fun getSessionById(sessionId: Long): BrowserSession?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: BrowserSession): Long

    @Update
    suspend fun updateSession(session: BrowserSession)

    @Query("DELETE FROM browser_sessions WHERE id = :sessionId")
    suspend fun deleteSessionById(sessionId: Long)
}

@Dao
interface RecoveryEventDao {
    @Query("SELECT * FROM recovery_events WHERE taskId = :taskId ORDER BY timestamp DESC, id DESC LIMIT 30")
    fun observeForTask(taskId: Long): Flow<List<RecoveryEvent>>

    @Query("SELECT * FROM recovery_events WHERE taskId = :taskId ORDER BY timestamp DESC, id DESC")
    suspend fun getForTask(taskId: Long): List<RecoveryEvent>

    @Query("SELECT * FROM recovery_events ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<RecoveryEvent>>

    @Query("SELECT * FROM recovery_events ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 50): List<RecoveryEvent>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: RecoveryEvent): Long

    @Query("DELETE FROM recovery_events")
    suspend fun deleteAll()
}

@Dao
interface UsageRecordDao {
    @Query("SELECT * FROM usage_records ORDER BY timestamp DESC, id DESC")
    fun observeAll(): Flow<List<UsageRecord>>

    @Query("SELECT * FROM usage_records WHERE taskId = :taskId ORDER BY timestamp DESC")
    fun observeForTask(taskId: Long): Flow<List<UsageRecord>>

    @Query("SELECT * FROM usage_records ORDER BY timestamp DESC, id DESC")
    suspend fun getAll(): List<UsageRecord>

    @Query("SELECT * FROM usage_records WHERE timestamp >= :sinceMs ORDER BY timestamp DESC")
    suspend fun getSince(sinceMs: Long): List<UsageRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: UsageRecord): Long

    @Query("DELETE FROM usage_records")
    suspend fun deleteAll()
}

@Dao
interface PairedDeviceDao {
    @Query("SELECT * FROM paired_devices ORDER BY lastSeenAt DESC")
    fun observeAll(): Flow<List<PairedDevice>>

    @Query("SELECT * FROM paired_devices WHERE isRevoked = 0 ORDER BY lastSeenAt DESC")
    suspend fun getActive(): List<PairedDevice>

    @Query("SELECT * FROM paired_devices WHERE id = :deviceId")
    suspend fun getById(deviceId: String): PairedDevice?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: PairedDevice)

    @Query("UPDATE paired_devices SET scopesJson = :scopesJson WHERE id = :deviceId")
    suspend fun updateScopes(deviceId: String, scopesJson: String)

    @Query("UPDATE paired_devices SET lastSeenAt = :lastSeenAt WHERE id = :deviceId")
    suspend fun updateActivity(deviceId: String, lastSeenAt: Long)

    @Query("UPDATE paired_devices SET isRevoked = 1 WHERE id = :deviceId")
    suspend fun revoke(deviceId: String)

    @Query("DELETE FROM paired_devices WHERE id = :deviceId")
    suspend fun deleteById(deviceId: String)

    @Query("DELETE FROM paired_devices")
    suspend fun deleteAll()
}

@Dao
interface SpokenEventDao {
    @Query("SELECT EXISTS(SELECT 1 FROM spoken_events WHERE eventId = :eventId)")
    suspend fun exists(eventId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(event: SpokenEvent)

    @Query("DELETE FROM spoken_events WHERE spokenAtMs < :cutoffMs")
    suspend fun pruneBefore(cutoffMs: Long)
}

