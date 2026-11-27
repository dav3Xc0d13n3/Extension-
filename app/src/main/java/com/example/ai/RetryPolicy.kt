package com.example.ai

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.coroutines.delay

fun interface DelaySleeper {
    suspend fun sleep(millis: Long)
}

fun interface JitterProvider {
    fun nextDouble(): Double
}

class RetryPolicy(
    val maxRetries: Int = DEFAULT_MAX_RETRIES,
    val baseDelayMs: Long = DEFAULT_BASE_DELAY_MS,
    val maxDelayMs: Long = DEFAULT_MAX_DELAY_MS,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val jitterProvider: JitterProvider = JitterProvider { Random.nextDouble() },
    private val sleeper: DelaySleeper = DelaySleeper { millis -> delay(millis) }
) {
    /**
     * Computes delay in ms for a 429 retry attempt (0-indexed: 0, 1, 2).
     * Respects Retry-After header when present, otherwise exponential backoff with jitter.
     */
    fun computeDelayMs(attempt: Int, retryAfterHeader: String?): Long {
        val parsedRetryAfter = parseRetryAfterMs(retryAfterHeader)
        if (parsedRetryAfter != null) {
            return parsedRetryAfter.coerceIn(MIN_DELAY_MS, maxDelayMs)
        }
        val expFactor = 2.0.pow(attempt.coerceAtLeast(0).toDouble())
        val rawDelay = (baseDelayMs * expFactor).toLong()
        val jitterMultiplier = 0.75 + (jitterProvider.nextDouble().coerceIn(0.0, 1.0) * 0.5)
        val withJitter = (rawDelay * jitterMultiplier).toLong()
        return min(withJitter, maxDelayMs).coerceAtLeast(MIN_DELAY_MS)
    }

    fun parseRetryAfterMs(headerValue: String?): Long? {
        val raw = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        raw.toLongOrNull()?.let { seconds ->
            return (seconds * 1000L).coerceAtLeast(0L)
        }
        return runCatching {
            val targetTime = ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME)
            val diff = targetTime.toInstant().toEpochMilli() - nowMs()
            diff.coerceAtLeast(0L)
        }.getOrNull()
    }

    suspend fun waitForRetry(attempt: Int, retryAfterHeader: String?): Long {
        val delayMs = computeDelayMs(attempt, retryAfterHeader)
        sleeper.sleep(delayMs)
        return delayMs
    }

    companion object {
        const val DEFAULT_MAX_RETRIES = 3
        const val DEFAULT_BASE_DELAY_MS = 1000L
        const val DEFAULT_MAX_DELAY_MS = 30_000L
        const val MIN_DELAY_MS = 250L
    }
}
