package com.example.recovery

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Local timer-based watchdog that detects tasks making no progress within [timeoutMs]
 * without making any AI API calls.
 */
class StuckTaskWatchdog(
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val sleeper: suspend (Long) -> Unit = { delay(it) }
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lastProgressAt = ConcurrentHashMap<Long, Long>()
    private val activeWatches = ConcurrentHashMap<Long, Job>()

    fun markProgress(taskId: Long) {
        lastProgressAt[taskId] = nowMs()
    }

    fun startWatching(
        taskId: Long,
        timeoutMs: Long,
        checkIntervalMs: Long = (timeoutMs / 3L).coerceIn(50L, 5_000L),
        onStuck: suspend (taskId: Long, idleMs: Long) -> Unit
    ) {
        stopWatching(taskId)
        val safeTimeout = timeoutMs.coerceAtLeast(50L)
        lastProgressAt[taskId] = nowMs()
        val job = scope.launch {
            while (isActive) {
                sleeper(checkIntervalMs.coerceAtLeast(10L))
                val last = lastProgressAt[taskId] ?: break
                val idleMs = nowMs() - last
                if (idleMs >= safeTimeout) {
                    onStuck(taskId, idleMs)
                    break
                }
            }
        }
        activeWatches[taskId] = job
    }

    fun stopWatching(taskId: Long) {
        activeWatches.remove(taskId)?.cancel()
        lastProgressAt.remove(taskId)
    }

    fun stopAll() {
        activeWatches.values.forEach { it.cancel() }
        activeWatches.clear()
        lastProgressAt.clear()
    }
}
