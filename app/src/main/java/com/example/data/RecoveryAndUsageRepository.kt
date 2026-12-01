package com.example.data

import com.example.recovery.FailureType
import com.example.recovery.RecoveryStrategy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class DailyUsageSummary(
    val dayKey: String,
    val requests: Int,
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int
)

data class TaskUsageSummary(
    val taskId: Long?,
    val goalSnapshot: String,
    val modelId: String,
    val requests: Int,
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int,
    val lastTimestamp: Long
)

class RecoveryRepository(
    private val recoveryEventDao: RecoveryEventDao
) {
    val recentEvents: Flow<List<RecoveryEvent>> = recoveryEventDao.observeRecent(100)

    fun observeEventsForTask(taskId: Long): Flow<List<RecoveryEvent>> =
        recoveryEventDao.observeForTask(taskId)

    suspend fun getEventsForTask(taskId: Long): List<RecoveryEvent> =
        recoveryEventDao.getForTask(taskId)

    suspend fun getRecentEvents(limit: Int = 50): List<RecoveryEvent> =
        recoveryEventDao.getRecent(limit)

    suspend fun recordEvent(
        taskId: Long?,
        sessionId: Long?,
        sourceLabel: String,
        failureType: FailureType,
        strategyUsed: RecoveryStrategy,
        actionSignature: String,
        outcome: String,
        details: String,
        timestamp: Long = System.currentTimeMillis()
    ): Long {
        return recoveryEventDao.insert(
            RecoveryEvent(
                taskId = taskId,
                sessionId = sessionId,
                sourceLabel = sourceLabel,
                failureType = failureType,
                strategyUsed = strategyUsed,
                actionSignature = actionSignature,
                outcome = outcome,
                details = details.take(600),
                timestamp = timestamp
            )
        )
    }

    suspend fun clearAll() = recoveryEventDao.deleteAll()
}

class UsageRepository(
    private val usageRecordDao: UsageRecordDao
) {
    val allRecords: Flow<List<UsageRecord>> = usageRecordDao.observeAll()

    val dailySummaries: Flow<List<DailyUsageSummary>> = allRecords.map { records ->
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        records.groupBy { fmt.format(Date(it.timestamp)) }
            .entries
            .sortedByDescending { it.key }
            .map { (day, list) ->
                DailyUsageSummary(
                    dayKey = day,
                    requests = list.sumOf { it.requests },
                    promptTokens = list.sumOf { it.promptTokens },
                    completionTokens = list.sumOf { it.completionTokens },
                    totalTokens = list.sumOf { it.totalTokens }
                )
            }
    }

    val taskSummaries: Flow<List<TaskUsageSummary>> = allRecords.map { records ->
        records.groupBy { it.taskId to it.taskGoalSnapshot }
            .values
            .map { list ->
                val first = list.first()
                TaskUsageSummary(
                    taskId = first.taskId,
                    goalSnapshot = first.taskGoalSnapshot,
                    modelId = first.modelId,
                    requests = list.sumOf { it.requests },
                    promptTokens = list.sumOf { it.promptTokens },
                    completionTokens = list.sumOf { it.completionTokens },
                    totalTokens = list.sumOf { it.totalTokens },
                    lastTimestamp = list.maxOf { it.timestamp }
                )
            }
            .sortedByDescending { it.lastTimestamp }
    }

    suspend fun recordUsage(
        taskId: Long?,
        taskGoalSnapshot: String,
        modelId: String,
        requests: Int = 1,
        promptTokens: Int,
        completionTokens: Int,
        totalTokens: Int,
        timestamp: Long = System.currentTimeMillis()
    ): Long {
        return usageRecordDao.insert(
            UsageRecord(
                taskId = taskId,
                taskGoalSnapshot = taskGoalSnapshot.take(120),
                modelId = modelId,
                requests = requests,
                promptTokens = promptTokens,
                completionTokens = completionTokens,
                totalTokens = totalTokens,
                timestamp = timestamp
            )
        )
    }

    suspend fun getTodayTotals(nowMs: Long = System.currentTimeMillis()): DailyUsageSummary {
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val dayStart = cal.timeInMillis
        val records = usageRecordDao.getSince(dayStart)
        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))
        return DailyUsageSummary(
            dayKey = dayKey,
            requests = records.sumOf { it.requests },
            promptTokens = records.sumOf { it.promptTokens },
            completionTokens = records.sumOf { it.completionTokens },
            totalTokens = records.sumOf { it.totalTokens }
        )
    }

    suspend fun clearAll() = usageRecordDao.deleteAll()
}
