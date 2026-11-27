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
