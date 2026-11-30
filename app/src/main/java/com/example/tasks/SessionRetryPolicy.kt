package com.example.tasks

import com.example.ai.DelaySleeper
import com.example.ai.JitterProvider
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.coroutines.delay

sealed class ReconnectDecision {
    data class Allow(val attemptNumber: Int, val delayMs: Long) : ReconnectDecision()
    data class Stop(val reason: String) : ReconnectDecision()
}

class SessionRetryPolicy(
    private val maxDelayCapMs: Long = 120_000L,
    private val jitterProvider: JitterProvider = JitterProvider { Random.nextDouble() },
    private val sleeper: DelaySleeper = DelaySleeper { millis -> delay(millis) },
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    fun computeDelayMs(attemptIndex: Int, baseDelayMs: Long): Long {
        val safeBase = baseDelayMs.coerceAtLeast(250L)
        val clampedAttempt = attemptIndex.coerceIn(0, 10)
        val exp = 2.0.pow(clampedAttempt.toDouble())
        val raw = (safeBase * exp).toLong()
        val jitterMultiplier = 0.75 + (jitterProvider.nextDouble().coerceIn(0.0, 1.0) * 0.5)
        val withJitter = (raw * jitterMultiplier).toLong()
        return min(withJitter, maxDelayCapMs).coerceAtLeast(250L)
    }

    fun evaluateReconnect(
        currentAttempts: Int,
        maxReconnectAttempts: Int,
        baseDelayMs: Long,
        startedAtMs: Long?,
        maxDurationMs: Long
    ): ReconnectDecision {
        val now = nowMs()
        if (startedAtMs != null && maxDurationMs > 0L && (now - startedAtMs) >= maxDurationMs) {
            return ReconnectDecision.Stop(
                "Session reached maximum monitoring duration (${maxDurationMs / 1000L}s)."
            )
        }
        if (maxReconnectAttempts <= 0 || currentAttempts >= maxReconnectAttempts) {
            return ReconnectDecision.Stop(
                "Reconnect attempt cap reached ($currentAttempts/$maxReconnectAttempts). Monitoring stopped."
            )
        }
        val delayMs = computeDelayMs(currentAttempts, baseDelayMs)
        return ReconnectDecision.Allow(attemptNumber = currentAttempts + 1, delayMs = delayMs)
    }

    suspend fun wait(delayMs: Long) {
        sleeper.sleep(delayMs)
    }
}
