package com.example.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.NemoApplication
import com.example.data.TaskStatus
import java.util.concurrent.TimeUnit

fun interface RateLimitResumeScheduler {
    fun scheduleResume(taskId: Long, delayMs: Long)
}

class RateLimitResumeWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NemoApplication ?: return Result.success()
        val container = app.container
        val settings = container.settingsStore.settings.value
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        if (!settings.autoResumeRateLimited) {
            return Result.success()
        }

        val now = System.currentTimeMillis()
        if (container.rateLimitCoordinator.isInCooldown()) {
            val rem = container.rateLimitCoordinator.remainingCooldownMs()
            container.rateLimitResumeScheduler.scheduleResume(taskId, rem.coerceAtLeast(5_000L))
            return Result.success()
        }

        val candidates = if (taskId > 0L) {
            listOfNotNull(container.taskRepository.getTask(taskId))
        } else {
            container.taskRepository.getRateLimitedTasks()
        }

        candidates.forEach { task ->
            val resumeAt = task.rateLimitResumeAtMs ?: 0L
            if ((task.status == TaskStatus.PAUSED || task.status == TaskStatus.RETRYING) &&
                !task.isBudgetExhausted &&
                now >= resumeAt
            ) {
                container.taskCoordinator.resumeFromRateLimitCooldown(task.id)
            }
        }
        return Result.success()
    }

    companion object {
        const val KEY_TASK_ID = "key_task_id"
        fun workName(taskId: Long) = "nemo_rate_limit_resume_$taskId"
    }
}

class AndroidRateLimitResumeScheduler(
    private val context: Context
) : RateLimitResumeScheduler {

    override fun scheduleResume(taskId: Long, delayMs: Long) {
        val wm = runCatching { WorkManager.getInstance(context.applicationContext) }.getOrNull() ?: return
        val safeDelay = delayMs.coerceAtLeast(1_000L)
        val input = Data.Builder()
            .putLong(RateLimitResumeWorker.KEY_TASK_ID, taskId)
            .build()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = OneTimeWorkRequestBuilder<RateLimitResumeWorker>()
            .setInitialDelay(safeDelay, TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .setInputData(input)
            .build()
        wm.enqueueUniqueWork(
            RateLimitResumeWorker.workName(taskId),
            ExistingWorkPolicy.REPLACE,
            req
        )
    }
}
