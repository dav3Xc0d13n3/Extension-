package com.example.recovery

import com.example.data.RecoveryEvent
import com.example.data.RecoveryRepository
import com.example.settings.SafeLogger
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow

class RecoveryEngine(
    private val recoveryRepository: RecoveryRepository? = null,
    private val logger: SafeLogger = SafeLogger(),
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private val actionFailureCounts = ConcurrentHashMap<String, Int>()

    fun observeTaskRecoveries(taskId: Long): Flow<List<RecoveryEvent>>? =
        recoveryRepository?.observeEventsForTask(taskId)

    fun observeRecentRecoveries(): Flow<List<RecoveryEvent>>? =
        recoveryRepository?.recentEvents

    fun recordActionSuccess(taskId: Long, actionSignature: String? = null) {
        if (actionSignature != null) {
            actionFailureCounts.remove(counterKey(taskId, actionSignature))
        }
    }

    fun clearTaskCounters(taskId: Long) {
        val prefix = "$taskId:"
        actionFailureCounts.keys.filter { it.startsWith(prefix) }.forEach {
            actionFailureCounts.remove(it)
        }
    }

    fun getActionFailureCount(taskOrSessionId: Long, actionSignature: String): Int =
        actionFailureCounts[counterKey(taskOrSessionId, actionSignature)] ?: 0

    fun classifyFailure(signal: FailureSignal): FailureType {
        return when (signal) {
            is FailureSignal.StuckTaskFailure -> FailureType.STUCK_TASK
            is FailureSignal.ProcessRecreationSignal -> FailureType.PROCESS_RECREATION
            is FailureSignal.MonitorFailure -> when {
                signal.isBrowserCrash -> FailureType.BROWSER_CRASH
                signal.isNetworkUnavailable -> FailureType.NETWORK
                signal.isLoginRequired -> FailureType.UNEXPECTED_NAVIGATION
                signal.isUnsavedWorkBlocked -> FailureType.UNEXPECTED_NAVIGATION
                else -> {
                    val lower = signal.healthStateName.lowercase() + " " + signal.detail.lowercase()
                    when {
                        lower.contains("crash") -> FailureType.BROWSER_CRASH
                        lower.contains("network") || lower.contains("unreachable") || lower.contains("timeout") -> FailureType.NETWORK
                        lower.contains("login") -> FailureType.UNEXPECTED_NAVIGATION
                        else -> FailureType.NETWORK
                    }
                }
            }
            is FailureSignal.ApiFailure -> when {
                signal.isRateLimit || signal.statusCode == 429 -> FailureType.RATE_LIMIT
                signal.isUnauthorized || signal.statusCode == 401 || signal.statusCode == 403 -> FailureType.PERMISSION_MISSING
                signal.isNetworkOrTimeout ||
                    signal.throwable is UnknownHostException ||
                    signal.throwable is SocketTimeoutException -> FailureType.NETWORK
                else -> FailureType.API_ERROR
            }
            is FailureSignal.ToolFailure -> when {
                signal.isParseOrValidationError -> FailureType.INVALID_TOOL_CALL
                signal.isPermissionMissing -> FailureType.PERMISSION_MISSING
                signal.isBrowserCrash -> FailureType.BROWSER_CRASH
                signal.isNotFound -> FailureType.ELEMENT_NOT_FOUND
                signal.isUnexpectedNavigation -> FailureType.UNEXPECTED_NAVIGATION
                signal.isNetworkError -> FailureType.NETWORK
                else -> classifyToolOutputText(signal.output)
            }
        }
    }

    private fun classifyToolOutputText(output: String): FailureType {
        val lower = output.lowercase()
        return when {
            lower.contains("parse error") || lower.contains("validation error") || lower.contains("not registered") ->
                FailureType.INVALID_TOOL_CALL
            lower.contains("permission") || lower.contains("accessibility") && lower.contains("disabled") ->
                FailureType.PERMISSION_MISSING
            lower.contains("render process") || lower.contains("page crashed") || lower.contains("crashed") ->
                FailureType.BROWSER_CRASH
            lower.contains("not accessible") || lower.contains("not found") || lower.contains("no element") ||
                lower.contains("no matching") || lower.contains("timed out waiting for") ->
                FailureType.ELEMENT_NOT_FOUND
            lower.contains("login") || lower.contains("captcha") || lower.contains("unexpected navigation") ||
                lower.contains("redirect") ->
                FailureType.UNEXPECTED_NAVIGATION
            lower.contains("network") || lower.contains("offline") || lower.contains("timeout") ||
                lower.contains("timed out") ->
                FailureType.NETWORK
            else -> FailureType.INVALID_TOOL_CALL
        }
    }

    suspend fun evaluateAndRecord(
        signal: FailureSignal,
        replanCount: Int = 0,
        maxReplans: Int = 2,
        hasCheckpoint: Boolean = false,
        canReloadSafely: Boolean = false,
        globalRateLimitCooldownMs: Long? = null
    ): RecoveryDecision {
        val failureType = classifyFailure(signal)
        val scopeId = signal.taskId ?: signal.sessionId ?: 0L
        val key = counterKey(scopeId, signal.actionSignature)
        val failCount = actionFailureCounts.compute(key) { _, prev -> (prev ?: 0) + 1 } ?: 1

        val decision = selectStrategy(
            failureType = failureType,
            signal = signal,
            failCount = failCount,
            replanCount = replanCount,
            maxReplans = maxReplans,
            hasCheckpoint = hasCheckpoint,
            canReloadSafely = canReloadSafely,
            globalRateLimitCooldownMs = globalRateLimitCooldownMs
        )

        logger.w(
            TAG,
            "Recovery [${signal.sourceLabel}] type=${decision.failureType} count=$failCount " +
                "strategy=${decision.strategy} -> ${decision.outcome}"
        )

        recoveryRepository?.recordEvent(
            taskId = signal.taskId,
            sessionId = signal.sessionId,
            sourceLabel = signal.sourceLabel,
            failureType = decision.failureType,
            strategyUsed = decision.strategy,
            actionSignature = signal.actionSignature,
            outcome = decision.outcome,
            details = logger.redact(signal.detail),
            timestamp = nowMs()
        )

        return decision
    }

    private fun selectStrategy(
        failureType: FailureType,
        signal: FailureSignal,
        failCount: Int,
        replanCount: Int,
        maxReplans: Int,
        hasCheckpoint: Boolean,
        canReloadSafely: Boolean,
        globalRateLimitCooldownMs: Long?
    ): RecoveryDecision {
        val replansRemaining = replanCount < maxReplans

        // Immediate terminal/user-gated conditions regardless of count
        if (failureType == FailureType.PERMISSION_MISSING) {
            return RecoveryDecision(
                failureType = failureType,
                strategy = RecoveryStrategy.ASK_USER,
                actionSignature = signal.actionSignature,
                actionFailureCount = failCount,
                shouldPause = true,
                requiresUserAttention = true,
                userPrompt = "Missing required permission or credential (${logger.redact(signal.detail)}). Resolve and resume.",
                outcome = "Paused and requested user action for missing permission/credential"
            )
        }

        if (failureType == FailureType.RATE_LIMIT) {
            val cooldownMs = (globalRateLimitCooldownMs ?: (signal as? FailureSignal.ApiFailure)?.retryAfterMs ?: 30_000L)
                .coerceIn(5_000L, 300_000L)
            return RecoveryDecision(
                failureType = failureType,
                strategy = RecoveryStrategy.PAUSE_SAFELY,
                actionSignature = signal.actionSignature,
                actionFailureCount = failCount,
                waitMs = cooldownMs,
                shouldPause = true,
                suspendForRateLimit = true,
                rateLimitResumeAtMs = nowMs() + cooldownMs,
                requiresUserAttention = false,
                userPrompt = "Rate limited (HTTP 429). Task suspended for ${cooldownMs / 1000L}s cooldown.",
                outcome = "Suspended task with ${cooldownMs / 1000L}s global rate-limit cooldown"
            )
        }

        if (failureType == FailureType.PROCESS_RECREATION) {
            return RecoveryDecision(
                failureType = failureType,
                strategy = RecoveryStrategy.RESTORE_CHECKPOINT,
                actionSignature = signal.actionSignature,
                actionFailureCount = failCount,
                outcome = "Restored execution state from Room checkpoint after process recreation"
            )
        }

        // Strict 3-strike same-action escalation rule: never repeat RETRY on the 3rd failure of the same action
        if (failCount >= SAME_ACTION_ESCALATION_THRESHOLD) {
            return when {
                failCount == SAME_ACTION_ESCALATION_THRESHOLD && replansRemaining && signal is FailureSignal.ToolFailure -> {
                    RecoveryDecision(
                        failureType = failureType,
                        strategy = RecoveryStrategy.REPLAN,
                        actionSignature = signal.actionSignature,
                        actionFailureCount = failCount,
                        modelGuidance = "Action '${signal.actionSignature}' failed $failCount times ($failureType). " +
                            "Do NOT repeat the same action. Replan an alternative approach using registered tools.",
                        outcome = "Same action failed ${failCount}x — escalated to REPLAN"
                    )
                }
                failCount == SAME_ACTION_ESCALATION_THRESHOLD && hasCheckpoint && signal !is FailureSignal.MonitorFailure -> {
                    if (replansRemaining) {
                        RecoveryDecision(
                            failureType = failureType,
                            strategy = RecoveryStrategy.REPLAN,
                            actionSignature = signal.actionSignature,
                            actionFailureCount = failCount,
                            modelGuidance = "Repeated failure ($failureType). Replan remaining steps safely.",
                            outcome = "Same action failed ${failCount}x — escalated to REPLAN"
                        )
                    } else {
                        RecoveryDecision(
                            failureType = failureType,
                            strategy = RecoveryStrategy.ASK_USER,
                            actionSignature = signal.actionSignature,
                            actionFailureCount = failCount,
                            shouldPause = true,
                            requiresUserAttention = true,
                            userPrompt = "Action failed ${failCount}x and replan limit ($maxReplans) reached. Please intervene or adjust task.",
                            outcome = "Replan limit ($maxReplans) reached — escalated to ASK_USER"
                        )
                    }
                }
                else -> {
                    val prompt = if (replansRemaining) {
                        "Action '${signal.actionSignature}' failed $failCount times ($failureType). Paused safely for user guidance."
                    } else {
                        "Replan cap ($maxReplans/$maxReplans) reached after repeated $failureType failures. Paused safely for user input."
                    }
                    RecoveryDecision(
                        failureType = failureType,
                        strategy = if (failCount == SAME_ACTION_ESCALATION_THRESHOLD) RecoveryStrategy.ASK_USER else RecoveryStrategy.PAUSE_SAFELY,
                        actionSignature = signal.actionSignature,
                        actionFailureCount = failCount,
                        shouldPause = true,
                        requiresUserAttention = true,
                        userPrompt = prompt,
                        outcome = if (replansRemaining) {
                            "Escalated after ${failCount}x repeated failures — paused safely"
                        } else {
                            "Replan cap ($maxReplans) reached — paused safely and asked user"
                        }
                    )
                }
            }
        }

        // Strategy ladder for attempts 1 and 2
        return when (failureType) {
            FailureType.NETWORK -> when (failCount) {
                1 -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.WAIT,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    waitMs = 2_000L,
                    modelGuidance = "Transient network failure observed. Wait briefly and retry if safe.",
                    outcome = "Waiting 2000ms for network stabilization"
                )
                else -> if (hasCheckpoint) {
                    RecoveryDecision(
                        failureType = failureType,
                        strategy = RecoveryStrategy.RESTORE_CHECKPOINT,
                        actionSignature = signal.actionSignature,
                        actionFailureCount = failCount,
                        shouldPause = signal is FailureSignal.ApiFailure,
                        requiresUserAttention = signal is FailureSignal.ApiFailure,
                        userPrompt = if (signal is FailureSignal.ApiFailure) {
                            "Network/API unavailable after retry. Resume when connectivity is restored."
                        } else null,
                        outcome = "Restored checkpoint after repeated network failure"
                    )
                } else {
                    RecoveryDecision(
                        failureType = failureType,
                        strategy = RecoveryStrategy.PAUSE_SAFELY,
                        actionSignature = signal.actionSignature,
                        actionFailureCount = failCount,
                        shouldPause = true,
                        requiresUserAttention = true,
                        userPrompt = "Network unavailable. Paused safely until connectivity returns.",
                        outcome = "Paused safely due to network unavailability"
                    )
                }
            }

            FailureType.API_ERROR -> when (failCount) {
                1 -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.RETRY,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    waitMs = 1_500L,
                    modelGuidance = "API call error encountered. Retrying once.",
                    outcome = "Retrying after transient API error"
                )
                else -> if (replansRemaining) {
                    RecoveryDecision(
                        failureType = failureType,
                        strategy = RecoveryStrategy.REPLAN,
                        actionSignature = signal.actionSignature,
                        actionFailureCount = failCount,
                        modelGuidance = "API error persisted (${logger.redact(signal.detail)}). Simplify or adjust approach.",
                        outcome = "Escalated API error to REPLAN"
                    )
                } else {
                    RecoveryDecision(
                        failureType = failureType,
                        strategy = RecoveryStrategy.PAUSE_SAFELY,
                        actionSignature = signal.actionSignature,
                        actionFailureCount = failCount,
                        shouldPause = true,
                        requiresUserAttention = true,
                        userPrompt = "API error persisted (${logger.redact(signal.detail)}). Paused safely.",
                        outcome = "Paused safely after repeated API error"
                    )
                }
            }

            FailureType.ELEMENT_NOT_FOUND -> when (failCount) {
                1 -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.REINSPECT,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    modelGuidance = "Target element was not found. Call inspect_current_screen or inspect_webpage first before retrying.",
                    outcome = "Requested UI/page reinspection (REINSPECT)"
                )
                else -> if (canReloadSafely) {
                    RecoveryDecision(
                        failureType = failureType,
                        strategy = RecoveryStrategy.RELOAD_IF_SAFE,
                        actionSignature = signal.actionSignature,
                        actionFailureCount = failCount,
                        modelGuidance = "Element still missing; check if safe reload is permitted before trying another selector.",
                        outcome = "Escalated missing element to RELOAD_IF_SAFE"
                    )
                } else if (replansRemaining) {
                    RecoveryDecision(
                        failureType = failureType,
                        strategy = RecoveryStrategy.REPLAN,
                        actionSignature = signal.actionSignature,
                        actionFailureCount = failCount,
                        modelGuidance = "Element still not found after reinspect. Replan using alternative elements or ask user.",
                        outcome = "Escalated missing element to REPLAN"
                    )
                } else {
                    RecoveryDecision(
                        failureType = failureType,
                        strategy = RecoveryStrategy.ASK_USER,
                        actionSignature = signal.actionSignature,
                        actionFailureCount = failCount,
                        shouldPause = true,
                        requiresUserAttention = true,
                        userPrompt = "Element not found and replan limit ($maxReplans) reached. User assistance required.",
                        outcome = "Paused and asked user for missing element"
                    )
                }
            }

            FailureType.UNEXPECTED_NAVIGATION -> when (failCount) {
                1 -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.REINSPECT,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    modelGuidance = "Unexpected screen or navigation detected. Reinspect current state and verify whether manual login/CAPTCHA is required.",
                    outcome = "Reinspecting unexpected navigation state"
                )
                else -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.ASK_USER,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    shouldPause = true,
                    requiresUserAttention = true,
                    userPrompt = "Unexpected navigation or auth wall (${logger.redact(signal.detail)}). Please check screen and confirm.",
                    outcome = "Paused and requested user review for unexpected navigation"
                )
            }

            FailureType.BROWSER_CRASH -> when {
                canReloadSafely && failCount == 1 -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.RELOAD_IF_SAFE,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    modelGuidance = "Browser render process crashed. Safely reload/reopen tab and verify page state.",
                    outcome = "Triggered safe browser reload after render crash"
                )
                hasCheckpoint -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.RESTORE_CHECKPOINT,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    modelGuidance = "Browser crash persisted. Restoring state from checkpoint.",
                    outcome = "Restored checkpoint after browser crash"
                )
                else -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.PAUSE_SAFELY,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    shouldPause = true,
                    requiresUserAttention = true,
                    userPrompt = "Browser crashed repeatedly. Paused safely.",
                    outcome = "Paused safely after repeated browser crash"
                )
            }

            FailureType.INVALID_TOOL_CALL -> when (failCount) {
                1 -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.RETRY,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    modelGuidance = "Tool call validation failed: ${logger.redact(signal.detail)}. Correct parameters using the registered JSON schema.",
                    outcome = "Retrying tool call with corrected schema guidance"
                )
                else -> if (replansRemaining) {
                    RecoveryDecision(
                        failureType = failureType,
                        strategy = RecoveryStrategy.REPLAN,
                        actionSignature = signal.actionSignature,
                        actionFailureCount = failCount,
                        modelGuidance = "Tool call failed twice (${logger.redact(signal.detail)}). Replan using valid registered tools.",
                        outcome = "Escalated repeated invalid tool call to REPLAN"
                    )
                } else {
                    RecoveryDecision(
                        failureType = failureType,
                        strategy = RecoveryStrategy.ASK_USER,
                        actionSignature = signal.actionSignature,
                        actionFailureCount = failCount,
                        shouldPause = true,
                        requiresUserAttention = true,
                        userPrompt = "Invalid tool calls persisted and replan limit reached. Please review task instructions.",
                        outcome = "Asked user after replan cap on invalid tool calls"
                    )
                }
            }

            FailureType.STUCK_TASK -> when {
                failCount == 1 && hasCheckpoint -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.RESTORE_CHECKPOINT,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    shouldPause = true,
                    requiresUserAttention = true,
                    userPrompt = "Task made no progress within watchdog timeout. Restored checkpoint and paused safely.",
                    outcome = "Watchdog interrupted stuck task -> RESTORE_CHECKPOINT"
                )
                replansRemaining -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.REPLAN,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    modelGuidance = "Task appeared stuck. Replan next concrete step or finish_task.",
                    outcome = "Watchdog escalated stuck task -> REPLAN"
                )
                else -> RecoveryDecision(
                    failureType = failureType,
                    strategy = RecoveryStrategy.PAUSE_SAFELY,
                    actionSignature = signal.actionSignature,
                    actionFailureCount = failCount,
                    shouldPause = true,
                    requiresUserAttention = true,
                    userPrompt = "Task made no progress and replan cap reached. Paused safely.",
                    outcome = "Watchdog paused stuck task safely"
                )
            }

            FailureType.PERMISSION_MISSING,
            FailureType.RATE_LIMIT,
            FailureType.PROCESS_RECREATION -> RecoveryDecision(
                failureType = failureType,
                strategy = RecoveryStrategy.PAUSE_SAFELY,
                actionSignature = signal.actionSignature,
                actionFailureCount = failCount,
                shouldPause = true,
                outcome = "Paused safely"
            )
        }
    }

    private fun counterKey(scopeId: Long, actionSignature: String): String =
        "$scopeId:$actionSignature"

    companion object {
        private const val TAG = "RecoveryEngine"
        const val SAME_ACTION_ESCALATION_THRESHOLD = 3
    }
}
