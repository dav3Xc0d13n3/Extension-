package com.example.tasks

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.browser.BrowserController
import com.example.data.BrowserSession
import com.example.data.SessionHealthState
import com.example.data.SessionRepository
import com.example.data.SessionStatus
import com.example.recovery.FailureSignal
import com.example.service.AgentNotificationSink
import com.example.settings.SafeLogger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class HttpReachabilityResult(
    val reachable: Boolean,
    val statusCode: Int? = null,
    val error: String? = null
)

fun interface HttpReachabilityChecker {
    suspend fun check(url: String): HttpReachabilityResult
}

class OkHttpReachabilityChecker(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) : HttpReachabilityChecker {
    override suspend fun check(url: String): HttpReachabilityResult = withContext(Dispatchers.IO) {
        runCatching {
            val headReq = Request.Builder().url(url).head().build()
            client.newCall(headReq).execute().use { resp ->
                if (resp.code == 405 || resp.code == 501) {
                    val getReq = Request.Builder().url(url).get().build()
                    client.newCall(getReq).execute().use { getResp ->
                        HttpReachabilityResult(
                            reachable = getResp.code in 200..399,
                            statusCode = getResp.code,
                            error = if (getResp.code >= 400) "HTTP ${getResp.code}" else null
                        )
                    }
                } else {
                    HttpReachabilityResult(
                        reachable = resp.code in 200..399,
                        statusCode = resp.code,
                        error = if (resp.code >= 400) "HTTP ${resp.code}" else null
                    )
                }
            }
        }.getOrElse { e ->
            HttpReachabilityResult(reachable = false, error = e.message ?: "Connection failed")
        }
    }
}

fun interface SessionWorkScheduler {
    fun syncMonitoringSchedule(hasActiveSessions: Boolean)
}

class SessionMonitorManager(
    context: Context,
    private val sessionRepository: SessionRepository,
    private val browserController: BrowserController,
    private val notificationSink: AgentNotificationSink,
    private val serviceController: AgentServiceController,
    private val workScheduler: SessionWorkScheduler,
    private val logger: SafeLogger,
    private val httpChecker: HttpReachabilityChecker = OkHttpReachabilityChecker(),
    private val retryPolicy: SessionRetryPolicy = SessionRetryPolicy(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val networkAvailabilityOverride: (() -> Boolean)? = null,
    private val recoveryEngine: com.example.recovery.RecoveryEngine? = null
) {
    private val appContext = context.applicationContext
    private val managerScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val monitorJobs = ConcurrentHashMap<Long, Job>()
    private val cancelSignals = ConcurrentHashMap.newKeySet<Long>()

    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _isNetworkAvailable = MutableStateFlow(true)
    val isNetworkAvailable: StateFlow<Boolean> = _isNetworkAvailable.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _isNetworkAvailable.value = true
        }

        override fun onLost(network: Network) {
            _isNetworkAvailable.value = checkCurrentNetworkAvailable()
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            _isNetworkAvailable.value =
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }

    init {
        _isNetworkAvailable.value = checkCurrentNetworkAvailable()
        if (networkAvailabilityOverride == null) {
            registerNetworkCallback()
        }
    }

    private fun registerNetworkCallback() {
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager?.registerNetworkCallback(req, networkCallback)
        }
    }

    private fun checkCurrentNetworkAvailable(): Boolean {
        networkAvailabilityOverride?.let { return it() }
        val cm = connectivityManager ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun startSession(sessionId: Long) {
        val existing = sessionRepository.getSession(sessionId) ?: return
        cancelSignals.remove(sessionId)
        val startedAt = nowMs()
        sessionRepository.updateSession(
            existing.copy(
                status = SessionStatus.MONITORING,
                healthState = SessionHealthState.PAGE_LOADING,
                userClosed = false,
                pageCrashed = false,
                hasUnsavedWork = false,
                unsavedWorkReason = null,
                pendingReloadPrompt = false,
                reconnectAttempts = 0,
                startedAt = startedAt,
                lastError = null
            )
        )
        workScheduler.syncMonitoringSchedule(true)
        serviceController.requestStartSessionMonitoring(sessionId)
    }

    suspend fun stopSession(sessionId: Long, byUserClose: Boolean = false) {
        cancelSignals.add(sessionId)
        monitorJobs[sessionId]?.cancel()
        monitorJobs.remove(sessionId)
        val existing = sessionRepository.getSession(sessionId)
        if (existing != null) {
            sessionRepository.updateSession(
                existing.copy(
                    status = SessionStatus.STOPPED,
                    healthState = if (byUserClose) SessionHealthState.USER_CLOSED else existing.healthState,
                    userClosed = byUserClose,
                    pendingReloadPrompt = false
                )
            )
        }
        if (byUserClose) {
            browserController.closeTabByUser()
        }
        val activeRemaining = sessionRepository.getActiveSessions()
        if (activeRemaining.isEmpty()) {
            workScheduler.syncMonitoringSchedule(false)
        }
        serviceController.requestStopIfNoActiveTasks()
    }

    suspend fun stopAllSessions(reason: String = "Stopped by Emergency Stop") {
        val sessions = sessionRepository.getActiveSessions()
        sessions.forEach { session ->
            cancelSignals.add(session.id)
            monitorJobs[session.id]?.cancel()
            monitorJobs.remove(session.id)
            sessionRepository.updateSession(
                session.copy(
                    status = SessionStatus.STOPPED,
                    pendingReloadPrompt = false,
                    lastError = reason
                )
            )
        }
        monitorJobs.values.forEach { it.cancel() }
        monitorJobs.clear()
        workScheduler.syncMonitoringSchedule(false)
        serviceController.requestStopIfNoActiveTasks()
    }

    suspend fun confirmUnsafeReload(sessionId: Long, allowReload: Boolean) {
        val session = sessionRepository.getSession(sessionId) ?: return
        if (!session.pendingReloadPrompt) return
        if (allowReload) {
            sessionRepository.updateSession(
                session.copy(
                    status = SessionStatus.MONITORING,
                    pendingReloadPrompt = false,
                    hasUnsavedWork = false,
                    unsavedWorkReason = null
                )
            )
            browserController.openUrl(session.url)
            serviceController.requestStartSessionMonitoring(sessionId)
        } else {
            sessionRepository.updateSession(
                session.copy(
                    status = SessionStatus.MONITORING,
                    healthState = SessionHealthState.UNSAVED_WORK_BLOCKED,
                    pendingReloadPrompt = false,
                    lastError = "Reload skipped by user to preserve unsaved form/work."
                )
            )
            serviceController.requestStartSessionMonitoring(sessionId)
        }
    }

    suspend fun requestSafeReload(sessionId: Long) {
        val session = sessionRepository.getSession(sessionId) ?: return
        val unsaved = browserController.checkUnsavedWork()
        if (unsaved.hasUnsavedWork) {
            val reason = unsaved.details.joinToString("; ")
            sessionRepository.updateSession(
                session.copy(
                    status = SessionStatus.WAITING_FOR_USER,
                    healthState = SessionHealthState.UNSAVED_WORK_BLOCKED,
                    hasUnsavedWork = true,
                    unsavedWorkReason = reason,
                    pendingReloadPrompt = true
                )
            )
            recoveryEngine?.evaluateAndRecord(
                FailureSignal.MonitorFailure(
                    sessionId = sessionId,
                    sessionName = session.name,
                    healthStateName = SessionHealthState.UNSAVED_WORK_BLOCKED.name,
                    detail = reason,
                    isUnsavedWorkBlocked = true
                )
            )
            notificationSink.showAttentionNotification(
                taskId = sessionId,
                title = "Unsaved Work Protected (${session.name})",
                message = "Reload paused: $reason",
                withApproveDenyActions = false
            )
            return
        }
        browserController.openUrl(session.url)
        evaluateSessionHealthOnce(sessionId)
    }

    fun launchSessionMonitoring(
        sessionId: Long,
        executionScope: CoroutineScope = managerScope,
        onStopped: (Long) -> Unit = {}
    ): Job {
        monitorJobs[sessionId]?.let { existing ->
            if (existing.isActive) return existing
        }
        val job = executionScope.launch(ioDispatcher) {
            try {
                val initial = sessionRepository.getSession(sessionId) ?: return@launch
                if (!browserController.liveState.value.isTabOpen &&
                    initial.status == SessionStatus.MONITORING &&
                    !initial.userClosed
                ) {
                    browserController.openUrl(initial.url)
                }

                while (isActive && !cancelSignals.contains(sessionId)) {
                    val current = sessionRepository.getSession(sessionId) ?: break
                    if (current.status != SessionStatus.MONITORING) break

                    val startedAt = current.startedAt ?: nowMs()
                    if ((nowMs() - startedAt) >= current.maxDurationMs) {
                        val done = current.copy(
                            status = SessionStatus.STOPPED,
                            lastError = "Maximum monitoring duration reached (${current.maxDurationMs / 1000L}s)."
                        )
                        sessionRepository.updateSession(done)
                        if (current.notifyOnDisconnect) {
                            notificationSink.showMonitoringNotification(
                                sessionId = sessionId,
                                title = "Session Ended (${current.name})",
                                message = done.lastError.orEmpty()
                            )
                        }
                        break
                    }

                    val updated = evaluateSessionHealthOnce(sessionId) ?: break
                    if (updated.status != SessionStatus.MONITORING) break

                    delay(updated.monitoringIntervalMs.coerceIn(5_000L, 600_000L))
                }
            } finally {
                monitorJobs.remove(sessionId)
                onStopped(sessionId)
            }
        }
        monitorJobs[sessionId] = job
        return job
    }

    /**
     * Runs one complete local-only health check + bounded reconnect/unsaved-work step.
     * Zero AI calls are performed here.
     */
    suspend fun evaluateSessionHealthOnce(sessionId: Long): BrowserSession? {
        val current = sessionRepository.getSession(sessionId) ?: return null
        if (cancelSignals.contains(sessionId) || current.status != SessionStatus.MONITORING) {
            return current
        }

        val live = browserController.liveState.value
        val netOk = if (networkAvailabilityOverride != null) {
            networkAvailabilityOverride.invoke()
        } else {
            _isNetworkAvailable.value && checkCurrentNetworkAvailable()
        }
        val userClosedNow = live.userClosed || current.userClosed
        if (userClosedNow) {
            val closed = current.copy(
                status = SessionStatus.STOPPED,
                healthState = SessionHealthState.USER_CLOSED,
                userClosed = true,
                networkAvailable = netOk,
                lastCheckedAt = nowMs()
            )
            sessionRepository.updateSession(closed)
            return closed
        }

        val httpRes = if (netOk) httpChecker.check(current.url) else HttpReachabilityResult(false, error = "No network")
        val crashed = live.renderProcessCrashed
        val pageLoaded = live.pageLoaded && !crashed
        val responsive = if (pageLoaded && !crashed) browserController.pingPageResponsive() else false
        val loginRequired = if (pageLoaded && !crashed) {
            browserController.detectLoginRequiredHeuristic() ||
                httpRes.statusCode == 401 || httpRes.statusCode == 403
        } else {
            httpRes.statusCode == 401 || httpRes.statusCode == 403
        }

        val computedHealth = when {
            !netOk -> SessionHealthState.NETWORK_UNAVAILABLE
            crashed -> SessionHealthState.PAGE_CRASHED
            !httpRes.reachable -> SessionHealthState.HTTP_UNREACHABLE
            loginRequired -> SessionHealthState.LOGIN_REQUIRED
            !pageLoaded -> SessionHealthState.PAGE_LOADING
            !responsive -> SessionHealthState.PAGE_UNRESPONSIVE
            else -> SessionHealthState.HEALTHY
        }

        var updated = current.copy(
            healthState = computedHealth,
            networkAvailable = netOk,
            pageLoaded = pageLoaded,
            pageResponsive = responsive,
            httpReachable = httpRes.reachable,
            loginRequired = loginRequired,
            pageCrashed = crashed,
            lastCheckedAt = nowMs(),
            lastError = if (computedHealth == SessionHealthState.HEALTHY) null else (httpRes.error ?: live.lastError)
        )

        if (computedHealth == SessionHealthState.HEALTHY) {
            recoveryEngine?.recordActionSuccess(sessionId)
            if (updated.reconnectAttempts > 0) {
                updated = updated.copy(reconnectAttempts = 0)
            }
            sessionRepository.updateSession(updated)
            return updated
        }

        if (computedHealth == SessionHealthState.LOGIN_REQUIRED) {
            sessionRepository.updateSession(updated)
            recoveryEngine?.evaluateAndRecord(
                FailureSignal.MonitorFailure(
                    sessionId = sessionId,
                    sessionName = current.name,
                    healthStateName = computedHealth.name,
                    detail = "Site requires manual sign-in",
                    isLoginRequired = true
                )
            )
            if (current.healthState != SessionHealthState.LOGIN_REQUIRED && current.notifyOnDisconnect) {
                notificationSink.showAttentionNotification(
                    taskId = sessionId,
                    title = "Login Required (${current.name})",
                    message = "Site requires manual sign-in. NEMO AI will not bypass authentication.",
                    withApproveDenyActions = false
                )
            }
            return updated
        }

        recoveryEngine?.evaluateAndRecord(
            FailureSignal.MonitorFailure(
                sessionId = sessionId,
                sessionName = current.name,
                healthStateName = computedHealth.name,
                detail = updated.lastError ?: computedHealth.name,
                isNetworkUnavailable = !netOk || computedHealth == SessionHealthState.HTTP_UNREACHABLE,
                isBrowserCrash = crashed
            ),
            canReloadSafely = updated.autoReconnect && netOk
        )

        // Unhealthy state: decide whether to auto-reconnect (if network is up & issue is recoverable)
        val shouldRecover = updated.autoReconnect && netOk && (
            computedHealth == SessionHealthState.PAGE_CRASHED ||
                computedHealth == SessionHealthState.PAGE_UNRESPONSIVE ||
                computedHealth == SessionHealthState.PAGE_LOADING
            )

        if (!shouldRecover) {
            sessionRepository.updateSession(updated)
            if (!netOk && current.networkAvailable && current.notifyOnDisconnect) {
                notificationSink.showMonitoringNotification(
                    sessionId = sessionId,
                    title = "Session Disconnected (${current.name})",
                    message = "Network connection lost. Waiting to reconnect."
                )
            }
            return updated
        }

        // Unsaved-work protection before ANY reload
        val unsaved = browserController.checkUnsavedWork()
        if (unsaved.hasUnsavedWork) {
            val reason = unsaved.details.joinToString("; ")
            val blocked = updated.copy(
                status = SessionStatus.WAITING_FOR_USER,
                healthState = SessionHealthState.UNSAVED_WORK_BLOCKED,
                hasUnsavedWork = true,
                unsavedWorkReason = reason,
                pendingReloadPrompt = true
            )
            sessionRepository.updateSession(blocked)
            recoveryEngine?.evaluateAndRecord(
                FailureSignal.MonitorFailure(
                    sessionId = sessionId,
                    sessionName = current.name,
                    healthStateName = SessionHealthState.UNSAVED_WORK_BLOCKED.name,
                    detail = reason,
                    isUnsavedWorkBlocked = true
                )
            )
            notificationSink.showAttentionNotification(
                taskId = sessionId,
                title = "Unsaved Work Detected (${current.name})",
                message = "Skipped automatic reload: $reason",
                withApproveDenyActions = false
            )
            return blocked
        }

        // Bounded reconnect with exponential backoff + jitter
        when (
            val decision = retryPolicy.evaluateReconnect(
                currentAttempts = updated.reconnectAttempts,
                maxReconnectAttempts = updated.maxReconnectAttempts,
                baseDelayMs = updated.retryDelayMs,
                startedAtMs = updated.startedAt,
                maxDurationMs = updated.maxDurationMs
            )
        ) {
            is ReconnectDecision.Stop -> {
                val errored = updated.copy(
                    status = SessionStatus.ERROR,
                    lastError = decision.reason
                )
                sessionRepository.updateSession(errored)
                if (updated.notifyOnDisconnect) {
                    notificationSink.showMonitoringNotification(
                        sessionId = sessionId,
                        title = "Session Stopped (${current.name})",
                        message = decision.reason
                    )
                }
                return errored
            }
            is ReconnectDecision.Allow -> {
                val retrying = updated.copy(reconnectAttempts = decision.attemptNumber)
                sessionRepository.updateSession(retrying)
                if (updated.notifyOnDisconnect && decision.attemptNumber == 1) {
                    notificationSink.showMonitoringNotification(
                        sessionId = sessionId,
                        title = "Reconnecting (${current.name})",
                        message = "Attempt ${decision.attemptNumber}/${updated.maxReconnectAttempts} in ${decision.delayMs}ms"
                    )
                }
                retryPolicy.wait(decision.delayMs)
                if (cancelSignals.contains(sessionId)) return retrying
                if (updated.preservePage && live.isTabOpen && !crashed) {
                    browserController.reloadIfSafe(force = false)
                } else {
                    browserController.openUrl(updated.url)
                }
                return retrying
            }
        }
    }

    suspend fun recoverActiveSessions(): List<Long> {
        val active = sessionRepository.getActiveSessions()
        if (active.isNotEmpty()) {
            workScheduler.syncMonitoringSchedule(true)
            active.forEach { session ->
                if (session.status == SessionStatus.MONITORING && monitorJobs[session.id]?.isActive != true) {
                    recoveryEngine?.evaluateAndRecord(
                        FailureSignal.ProcessRecreationSignal(
                            sessionId = session.id,
                            sourceLabel = "SessionRestore",
                            detail = "Restored session monitor '${session.name}' after process launch"
                        )
                    )
                    serviceController.requestStartSessionMonitoring(session.id)
                }
            }
        }
        return active.map { it.id }
    }

    fun cleanup() {
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
    }
}
