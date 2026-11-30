package com.example.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class ApiHealthState {
    data object Available : ApiHealthState()
    data class RateLimited(val cooldownUntilMs: Long, val reason: String) : ApiHealthState()
    data class Unavailable(val reason: String, val timestampMs: Long) : ApiHealthState()

    val isOfflineOrDown: Boolean
        get() = this is Unavailable
}

/**
 * Coordinates global cooldown after repeated HTTP 429 rate limits and exposes live AI API health
 * so the rest of the app (local session monitoring, history, diagnostics) remains responsive.
 */
class GlobalRateLimitCoordinator(
    private val baseCooldownMs: Long = DEFAULT_BASE_COOLDOWN_MS,
    private val maxCooldownMs: Long = DEFAULT_MAX_COOLDOWN_MS,
    private val triggerStreakThreshold: Int = 2,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _apiHealthState = MutableStateFlow<ApiHealthState>(ApiHealthState.Available)
    val apiHealthState: StateFlow<ApiHealthState> = _apiHealthState.asStateFlow()

    @Volatile
    private var consecutiveRateLimits = 0

    @Volatile
    private var cooldownUntilMs = 0L

    fun isInCooldown(): Boolean {
        val until = cooldownUntilMs
        return until > nowMs()
    }

    fun remainingCooldownMs(): Long {
        val rem = cooldownUntilMs - nowMs()
        return if (rem > 0L) rem else 0L
    }

    fun cooldownUntil(): Long = cooldownUntilMs

    fun recordRateLimitHit(retryAfterMs: Long? = null, forceCooldown: Boolean = false): Long {
        synchronized(this) {
            consecutiveRateLimits++
            if (forceCooldown || consecutiveRateLimits >= triggerStreakThreshold) {
                val backoff = baseCooldownMs * (1L shl (consecutiveRateLimits - triggerStreakThreshold).coerceIn(0, 4))
                val duration = (retryAfterMs?.coerceAtLeast(baseCooldownMs) ?: backoff)
                    .coerceIn(baseCooldownMs, maxCooldownMs)
                val target = nowMs() + duration
                if (target > cooldownUntilMs) {
                    cooldownUntilMs = target
                }
                _apiHealthState.value = ApiHealthState.RateLimited(
                    cooldownUntilMs = cooldownUntilMs,
                    reason = "Global cooldown (${duration / 1000L}s) after $consecutiveRateLimits rate-limit responses"
                )
                return remainingCooldownMs()
            }
            return 0L
        }
    }

    fun recordSuccess() {
        synchronized(this) {
            consecutiveRateLimits = 0
            cooldownUntilMs = 0L
            _apiHealthState.value = ApiHealthState.Available
        }
    }

    fun recordUnavailable(reason: String) {
        synchronized(this) {
            if (!isInCooldown()) {
                _apiHealthState.value = ApiHealthState.Unavailable(
                    reason = reason,
                    timestampMs = nowMs()
                )
            }
        }
    }

    fun clearCooldown() {
        synchronized(this) {
            consecutiveRateLimits = 0
            cooldownUntilMs = 0L
            _apiHealthState.value = ApiHealthState.Available
        }
    }

    companion object {
        const val DEFAULT_BASE_COOLDOWN_MS = 15_000L
        const val DEFAULT_MAX_COOLDOWN_MS = 300_000L
    }
}
