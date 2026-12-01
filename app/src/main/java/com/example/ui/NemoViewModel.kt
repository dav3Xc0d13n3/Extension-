package com.example.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.BuildConfig
import com.example.accessibility.AccessibilityController
import com.example.agent.AgentEngine
import com.example.agent.StreamingAgentState
import com.example.ai.ApiHealthState
import com.example.ai.GlobalRateLimitCoordinator
import com.example.ai.LlmClient
import com.example.browser.BrowserController
import com.example.browser.BrowserLiveState
import com.example.companion.CompanionGateway
import com.example.companion.CompanionScope
import com.example.companion.CompanionServerStatus
import com.example.companion.PageContextPayload
import com.example.companion.PairingChallenge
import com.example.data.AgentTask
import com.example.data.BrowserSession
import com.example.data.DailyUsageSummary
import com.example.data.PairedDevice
import com.example.data.PairedDeviceRepository
import com.example.data.RecoveryEvent
import com.example.data.RecoveryRepository
import com.example.data.SessionRepository
import com.example.data.TaskCheckpoint
import com.example.data.TaskEvent
import com.example.data.TaskRepository
import com.example.data.TaskStatus
import com.example.data.TaskStep
import com.example.data.TaskUsageSummary
import com.example.data.UsageRecord
import com.example.data.UsageRepository
import com.example.settings.BrowserLinkPreference
import com.example.settings.CrashHandler
import com.example.settings.LogEntry
import com.example.settings.ProviderSettings
import com.example.settings.SafeLogger
import com.example.settings.SettingsStore
import com.example.settings.VoiceNarrationMode
import com.example.tasks.SessionMonitorManager
import com.example.tasks.TaskCoordinator
import com.example.voice.VoiceInputController
import com.example.voice.VoiceInputState
import com.example.voice.VoiceOutputController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed class ConnectionTestState {
    data object Idle : ConnectionTestState()
    data object Testing : ConnectionTestState()
    data class Success(val modelCount: Int, val message: String) : ConnectionTestState()
    data class Error(val message: String) : ConnectionTestState()
}

@OptIn(ExperimentalCoroutinesApi::class)
class NemoViewModel(
    private val taskRepository: TaskRepository,
    private val taskCoordinator: TaskCoordinator,
    private val sessionRepository: SessionRepository,
    private val sessionMonitorManager: SessionMonitorManager,
    private val recoveryRepository: RecoveryRepository,
    private val usageRepository: UsageRepository,
    private val accessibilityController: AccessibilityController,
    val browserController: BrowserController,
    private val settingsStore: SettingsStore,
    private val llmClient: LlmClient,
    private val agentEngine: AgentEngine,
    private val rateLimitCoordinator: GlobalRateLimitCoordinator,
    private val voiceInputController: VoiceInputController,
    private val voiceOutputController: VoiceOutputController,
    private val pairedDeviceRepository: PairedDeviceRepository,
    private val companionGateway: CompanionGateway,
    private val safeLogger: SafeLogger
) : ViewModel() {

    val settings: StateFlow<ProviderSettings> = settingsStore.settings
    val streamingState: StateFlow<StreamingAgentState> = agentEngine.streamingState
    val isAccessibilityEnabled: StateFlow<Boolean> = accessibilityController.isServiceEnabled
    val isNetworkAvailable: StateFlow<Boolean> = sessionMonitorManager.isNetworkAvailable
    val browserLiveState: StateFlow<BrowserLiveState> = browserController.liveState
    val apiHealthState: StateFlow<ApiHealthState> = rateLimitCoordinator.apiHealthState
    val voiceInputState: StateFlow<VoiceInputState> = voiceInputController.state
    val isTtsSpeaking: StateFlow<Boolean> = voiceOutputController.isSpeaking
    val recentLogs: StateFlow<List<LogEntry>> = safeLogger.recentLogs
    val companionStatus: StateFlow<CompanionServerStatus> = companionGateway.serverStatus
    val activePairingChallenge: StateFlow<PairingChallenge?> = companionGateway.activePairingChallenge
    val latestCompanionPageContext: StateFlow<PageContextPayload?> = companionGateway.latestPageContext

    val pairedDevices: StateFlow<List<PairedDevice>> = pairedDeviceRepository.allDevices
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTasks: StateFlow<List<AgentTask>> = taskRepository.allTasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val openTasks: StateFlow<List<AgentTask>> = taskRepository.openTasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val historyTasks: StateFlow<List<AgentTask>> = taskRepository.historyTasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingConfirmationTask: StateFlow<AgentTask?> = openTasks
        .map { tasks -> tasks.firstOrNull { it.status == TaskStatus.WAITING_FOR_USER } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allSessions: StateFlow<List<BrowserSession>> = sessionRepository.allSessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeSessions: StateFlow<List<BrowserSession>> = sessionRepository.activeSessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentRecoveryEvents: StateFlow<List<RecoveryEvent>> = recoveryRepository.recentEvents
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val usageRecords: StateFlow<List<UsageRecord>> = usageRepository.allRecords
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dailyUsageSummaries: StateFlow<List<DailyUsageSummary>> = usageRepository.dailySummaries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val taskUsageSummaries: StateFlow<List<TaskUsageSummary>> = usageRepository.taskSummaries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hasAnyActiveWork: StateFlow<Boolean> = combine(openTasks, activeSessions) { tasks, sessions ->
        tasks.any { it.status.isActive || it.status == TaskStatus.WAITING_FOR_USER } ||
            sessions.any { it.status.isActive }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _selectedTaskId = MutableStateFlow<Long?>(null)

    val effectiveSelectedTaskId: StateFlow<Long?> = combine(
        _selectedTaskId,
        openTasks,
        allTasks
    ) { explicitId, open, all ->
        when {
            explicitId != null && all.any { it.id == explicitId } -> explicitId
            open.isNotEmpty() -> open.first().id
            all.isNotEmpty() -> all.first().id
            else -> null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val selectedTask: StateFlow<AgentTask?> = effectiveSelectedTaskId
        .flatMapLatest { id ->
            if (id == null) flowOf(null) else taskRepository.observeTask(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val selectedSteps: StateFlow<List<TaskStep>> = effectiveSelectedTaskId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else taskRepository.observeSteps(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedEvents: StateFlow<List<TaskEvent>> = effectiveSelectedTaskId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else taskRepository.observeEvents(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedCheckpoints: StateFlow<List<TaskCheckpoint>> = effectiveSelectedTaskId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else taskRepository.observeCheckpoints(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedRecoveryEvents: StateFlow<List<RecoveryEvent>> = effectiveSelectedTaskId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else recoveryRepository.observeEventsForTask(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _connectionTestState = MutableStateFlow<ConnectionTestState>(ConnectionTestState.Idle)
    val connectionTestState: StateFlow<ConnectionTestState> = _connectionTestState.asStateFlow()

    private val _homeFeedback = MutableStateFlow<String?>(null)
    val homeFeedback: StateFlow<String?> = _homeFeedback.asStateFlow()

    private val _securityFeedback = MutableStateFlow<String?>(null)
    val securityFeedback: StateFlow<String?> = _securityFeedback.asStateFlow()

    private val _pendingCrashRecoveryNotice = MutableStateFlow(false)
    val pendingCrashRecoveryNotice: StateFlow<Boolean> = _pendingCrashRecoveryNotice.asStateFlow()

    fun selectTask(taskId: Long) {
        _selectedTaskId.value = taskId
    }

    fun clearHomeFeedback() {
        _homeFeedback.value = null
    }

    fun clearSecurityFeedback() {
        _securityFeedback.value = null
    }

    fun checkCrashRecoveryFlag(context: Context) {
        if (CrashHandler.consumeCrashFlag(context)) {
            _pendingCrashRecoveryNotice.value = true
        }
    }

    fun dismissCrashRecoveryNotice() {
        _pendingCrashRecoveryNotice.value = false
    }

    fun readLastCrashReport(context: Context): String? = CrashHandler.readLastCrashReport(context)

    fun clearLastCrashReport(context: Context) {
        CrashHandler.clearCrashReport(context)
        _pendingCrashRecoveryNotice.value = false
        _securityFeedback.value = "Crash report cleared."
    }

    fun refreshAccessibilityStatus() {
        accessibilityController.refreshEnabledState()
    }

    fun openAccessibilitySettings(): Boolean {
        return accessibilityController.openAccessibilitySettings()
    }

    fun launchTask(
        goal: String,
        maxRequests: Int? = null,
        maxTokens: Int? = null,
        maxDurationSec: Int? = null,
        onTaskCreated: (Long) -> Unit = {}
    ) {
        val trimmed = goal.trim()
        if (trimmed.isBlank()) {
            _homeFeedback.value = "Enter a task objective first."
            return
        }
        val currentSettings = settings.value
        if (!currentSettings.hasApiKey) {
            _homeFeedback.value = "Configure your NVIDIA API key in Settings first."
            return
        }
        if (currentSettings.selectedModel.isBlank()) {
            _homeFeedback.value = "Run 'Test connection' in Settings and pick a model first."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val taskId = taskCoordinator.createAndStartTask(
                goal = trimmed,
                maxRequests = maxRequests,
                maxTokens = maxTokens,
                maxDurationSec = maxDurationSec
            )
            _selectedTaskId.value = taskId
            _homeFeedback.value = null
            viewModelScope.launch(Dispatchers.Main) {
                onTaskCreated(taskId)
            }
        }
    }

    fun pauseTask(taskId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.pauseTask(taskId)
        }
    }

    fun resumeTask(taskId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val resumed = taskCoordinator.resumeTask(taskId)
            if (!resumed) {
                _homeFeedback.value = "Raise the task budget before resuming this paused task."
            }
        }
    }

    fun raiseBudgetAndResume(
        taskId: Long,
        newMaxRequests: Int,
        newMaxTokens: Int,
        newMaxDurationSec: Int,
        newMaxRetries: Int
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.raiseBudgetAndResume(
                taskId = taskId,
                newMaxRequests = newMaxRequests,
                newMaxTokens = newMaxTokens,
                newMaxDurationSec = newMaxDurationSec,
                newMaxRetries = newMaxRetries
            )
        }
    }

    fun stopTask(taskId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.stopTask(taskId)
        }
    }

    fun deleteTask(taskId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            if (_selectedTaskId.value == taskId) {
                _selectedTaskId.value = null
            }
            taskCoordinator.deleteTask(taskId)
        }
    }

    fun submitConfirmation(taskId: Long, approved: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.submitConfirmation(taskId, approved)
        }
    }

    fun approvePlan(taskId: Long, editedSteps: List<Pair<String, String>>? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.approvePlan(taskId, editedSteps)
        }
    }

    fun cancelPlan(taskId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.cancelPlan(taskId)
        }
    }

    fun pauseAllTasks() {
        voiceOutputController.stopSpeaking()
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.pauseAllTasks("Paused everything by user")
        }
    }

    fun emergencyStopAll() {
        voiceOutputController.stopSpeaking()
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.stopAllTasks("Emergency Stop triggered by user")
            sessionMonitorManager.stopAllSessions("Emergency Stop triggered by user")
        }
    }

    fun saveSession(
        editingId: Long?,
        name: String,
        url: String,
        monitoringIntervalSec: Int,
        maxReconnectAttempts: Int,
        retryDelaySec: Int,
        maxDurationMin: Int,
        notifyOnDisconnect: Boolean,
        autoReconnect: Boolean,
        preservePage: Boolean
    ) {
        val cleanName = name.trim().ifBlank { "Web Session" }
        val cleanUrl = url.trim().let {
            if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "https://$it"
        }
        val intervalMs = monitoringIntervalSec.coerceIn(5, 600) * 1000L
        val attempts = maxReconnectAttempts.coerceIn(0, 25)
        val retryMs = retryDelaySec.coerceIn(1, 120) * 1000L
        val maxDurMs = maxDurationMin.coerceIn(1, 1440) * 60_000L

        viewModelScope.launch(Dispatchers.IO) {
            if (editingId == null) {
                sessionRepository.createSession(
                    name = cleanName,
                    url = cleanUrl,
                    monitoringIntervalMs = intervalMs,
                    maxReconnectAttempts = attempts,
                    retryDelayMs = retryMs,
                    maxDurationMs = maxDurMs,
                    notifyOnDisconnect = notifyOnDisconnect,
                    autoReconnect = autoReconnect,
                    preservePage = preservePage
                )
            } else {
                val existing = sessionRepository.getSession(editingId) ?: return@launch
                sessionRepository.updateSession(
                    existing.copy(
                        name = cleanName,
                        url = cleanUrl,
                        monitoringIntervalMs = intervalMs,
                        maxReconnectAttempts = attempts,
                        retryDelayMs = retryMs,
                        maxDurationMs = maxDurMs,
                        notifyOnDisconnect = notifyOnDisconnect,
                        autoReconnect = autoReconnect,
                        preservePage = preservePage
                    )
                )
            }
        }
    }

    fun startSession(sessionId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            sessionMonitorManager.startSession(sessionId)
        }
    }

    fun stopSession(sessionId: Long, byUserClose: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            sessionMonitorManager.stopSession(sessionId, byUserClose = byUserClose)
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            sessionMonitorManager.stopSession(sessionId)
            sessionRepository.deleteSession(sessionId)
        }
    }

    fun requestSafeReload(sessionId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            sessionMonitorManager.requestSafeReload(sessionId)
        }
    }

    fun confirmUnsafeReload(sessionId: Long, allowReload: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            sessionMonitorManager.confirmUnsafeReload(sessionId, allowReload)
        }
    }

    fun openControlledBrowserUrl(url: String) {
        viewModelScope.launch(Dispatchers.IO) {
            browserController.openUrl(url)
        }
    }

    fun updateApiKey(apiKey: String) {
        settingsStore.updateApiKey(apiKey)
        _connectionTestState.value = ConnectionTestState.Idle
    }

    fun updateBaseUrl(baseUrl: String) {
        settingsStore.updateBaseUrl(baseUrl)
        _connectionTestState.value = ConnectionTestState.Idle
    }

    fun resetBaseUrl() {
        settingsStore.resetBaseUrl()
        _connectionTestState.value = ConnectionTestState.Idle
    }

    fun selectModel(modelId: String) {
        settingsStore.updateSelectedModel(modelId)
    }

    fun updateBudgets(maxRequests: Int, maxTokens: Int, maxDurationSec: Int) {
        settingsStore.updateBudgets(maxRequests, maxTokens, maxDurationSec)
        _securityFeedback.value = "Default budgets saved."
    }

    fun updateRecoveryAndEfficiencySettings(
        maxRetries: Int,
        maxReplans: Int,
        stuckTimeoutSec: Int,
        contextThresholdTokens: Int,
        usageWarningThresholdTokens: Int,
        autoResumeRateLimited: Boolean
    ) {
        settingsStore.updateRecoveryAndEfficiencySettings(
            maxRetries = maxRetries,
            maxReplans = maxReplans,
            stuckTimeoutSec = stuckTimeoutSec,
            contextThresholdTokens = contextThresholdTokens,
            usageWarningThresholdTokens = usageWarningThresholdTokens,
            autoResumeRateLimited = autoResumeRateLimited
        )
        _securityFeedback.value = "Recovery and efficiency settings saved."
    }

    fun updateMonitoringDefaults(
        intervalSec: Int,
        maxReconnects: Int,
        retryDelaySec: Int,
        maxDurationMin: Int,
        notifyOnDisconnect: Boolean,
        autoReconnect: Boolean,
        preservePage: Boolean
    ) {
        settingsStore.updateMonitoringDefaults(
            intervalSec = intervalSec,
            maxReconnects = maxReconnects,
            retryDelaySec = retryDelaySec,
            maxDurationMin = maxDurationMin,
            notifyOnDisconnect = notifyOnDisconnect,
            autoReconnect = autoReconnect,
            preservePage = preservePage
        )
        _securityFeedback.value = "Monitoring defaults saved."
    }

    fun updateVoiceSettings(voiceEnabled: Boolean, narrationMode: VoiceNarrationMode) {
        settingsStore.updateVoiceSettings(voiceEnabled, narrationMode)
        if (!voiceEnabled || narrationMode == VoiceNarrationMode.OFF) {
            voiceOutputController.stopSpeaking()
        }
    }

    fun updateVoicePreferences(
        voiceEnabled: Boolean,
        progressEnabled: Boolean,
        finalReportOnly: Boolean,
        speechRate: Float,
        speakInBackground: Boolean
    ) {
        settingsStore.updateVoicePreferences(
            voiceEnabled = voiceEnabled,
            progressEnabled = progressEnabled,
            finalReportOnly = finalReportOnly,
            speechRate = speechRate,
            speakInBackground = speakInBackground
        )
        if (!voiceEnabled) {
            voiceOutputController.stopSpeaking()
        }
        _securityFeedback.value = "Voice preferences saved."
    }

    fun updateAgentSafetySettings(
        maxIterationsPerTask: Int,
        openLinksIn: BrowserLinkPreference,
        askBeforeRunningPlans: Boolean,
        companionAllowWebViewFallback: Boolean
    ) {
        settingsStore.updateAgentSafetySettings(
            maxIterationsPerTask = maxIterationsPerTask,
            openLinksIn = openLinksIn,
            askBeforeRunningPlans = askBeforeRunningPlans,
            companionAllowWebViewFallback = companionAllowWebViewFallback
        )
        _securityFeedback.value = "Agent & browser safety settings saved."
    }

    fun updateAccessibilityAllowlist(packages: Set<String>) {
        settingsStore.updateAccessibilityAllowlist(packages)
        _securityFeedback.value = if (packages.isEmpty()) {
            "Accessibility allowlist cleared (all non-sensitive apps allowed)."
        } else {
            "Accessibility allowlist saved (${packages.size} app(s))."
        }
    }

    fun updateDailyUsageCaps(dailyRequestCap: Int, dailyTokenCap: Int) {
        settingsStore.updateDailyUsageCaps(dailyRequestCap, dailyTokenCap)
        _securityFeedback.value = "Daily usage caps saved."
    }

    fun updateOnboardingState(completed: Boolean, step: Int) {
        settingsStore.updateOnboardingState(completed, step)
    }

    fun exportSettingsJsonWithoutSecrets(): String = settingsStore.exportSettingsJsonWithoutSecrets()

    fun importSettingsJson(rawJson: String): Boolean {
        val result = settingsStore.importSettingsJson(rawJson)
        return result.fold(
            onSuccess = {
                val updated = settingsStore.settings.value
                viewModelScope.launch(Dispatchers.IO) {
                    if (updated.companionEnabled) {
                        companionGateway.startServer(updated.companionPort, updated.companionAllowLan)
                    } else {
                        companionGateway.stopServer()
                    }
                }
                _securityFeedback.value = "Settings imported (API key & pairing secrets preserved locally)."
                true
            },
            onFailure = { err ->
                _securityFeedback.value = "Import failed: ${err.message ?: "invalid JSON"}"
                false
            }
        )
    }

    fun updateNotificationSettings(
        notificationsEnabled: Boolean,
        notifyAttention: Boolean,
        notifyCompletion: Boolean,
        notifyMonitoring: Boolean
    ) {
        settingsStore.updateNotificationSettings(
            notificationsEnabled = notificationsEnabled,
            notifyAttention = notifyAttention,
            notifyCompletion = notifyCompletion,
            notifyMonitoring = notifyMonitoring
        )
    }

    fun clearRateLimitCooldown() {
        rateLimitCoordinator.clearCooldown()
    }

    fun clearApiKey() {
        settingsStore.clearApiKey()
        _connectionTestState.value = ConnectionTestState.Idle
        _securityFeedback.value = "Encrypted API key cleared."
    }

    fun clearTaskHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.clearHistory()
            recoveryRepository.clearAll()
            usageRepository.clearAll()
            _securityFeedback.value = "Task history, recovery logs, and usage records cleared."
        }
    }

    fun clearBrowserData() {
        viewModelScope.launch(Dispatchers.IO) {
            browserController.clearBrowserData()
            _securityFeedback.value = "Browser cookies, storage, and cache cleared."
        }
    }

    fun exportTaskTrace(task: AgentTask, steps: List<TaskStep>, events: List<TaskEvent>): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val raw = buildString {
            appendLine("NEMO AI Execution Trace — Task #${task.id}")
            appendLine("Status: ${task.status} • Phase: ${task.currentPhase}")
            appendLine("Model: ${task.modelId} • Req: ${task.usedRequests}/${task.maxRequests} • Tok: ${task.usedTokens}/${task.maxTokens}")
            appendLine("Goal: ${task.goal}")
            appendLine()
            appendLine("=== Steps (${steps.size}) ===")
            steps.forEach { step ->
                val doneAt = step.completedAt?.let { fmt.format(Date(it)) } ?: "-"
                appendLine("#${step.stepIndex + 1} [${step.status}/${step.outcomeState}] ${step.title} (at $doneAt)")
                if (!step.toolName.isNullOrBlank()) {
                    appendLine("  tool: ${step.toolName} args=${step.redactedArgs.ifBlank { "{}" }}")
                }
                if (!step.toolOutput.isNullOrBlank()) {
                    appendLine("  output: ${step.toolOutput.take(500)}")
                }
            }
            appendLine()
            appendLine("=== Events (${events.size}) ===")
            events.forEach { ev ->
                appendLine("${fmt.format(Date(ev.timestamp))} [${ev.eventType}] ${ev.title}: ${ev.detail}")
            }
        }
        return safeLogger.redact(raw)
    }

    fun exportRedactedLogs(): String {
        val current = settings.value
        val health = when (val state = apiHealthState.value) {
            ApiHealthState.Available -> "Available"
            is ApiHealthState.RateLimited -> "RateLimited (${state.reason})"
            is ApiHealthState.Unavailable -> "Unavailable (${state.reason})"
        }
        return safeLogger.exportRedactedLogs(
            headerLines = listOf(
                "NEMO AI Diagnostics Export",
                "App Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                "Base URL: ${current.baseUrl}",
                "Model: ${current.selectedModel.ifBlank { "(none)" }}",
                "API Health: $health",
                "Accessibility Enabled: ${isAccessibilityEnabled.value}"
            )
        )
    }

    fun clearBufferedLogs() {
        safeLogger.clearBufferedLogs()
        _securityFeedback.value = "Diagnostic log buffer cleared."
    }

    fun updateCompanionSettings(
        enabled: Boolean,
        allowLan: Boolean,
        port: Int,
        sessionHours: Int
    ) {
        settingsStore.updateCompanionSettings(enabled, allowLan, port, sessionHours)
        viewModelScope.launch(Dispatchers.IO) {
            if (enabled) {
                companionGateway.startServer(port = port, allowLan = allowLan)
                _securityFeedback.value = "Companion server listening on ${if (allowLan) "0.0.0.0" else "127.0.0.1"}:$port"
            } else {
                companionGateway.stopServer()
                _securityFeedback.value = "Companion server stopped."
            }
        }
    }

    fun generateCompanionPairingCode() {
        viewModelScope.launch(Dispatchers.IO) {
            if (!settings.value.companionEnabled) {
                val cur = settings.value
                settingsStore.updateCompanionSettings(true, cur.companionAllowLan, cur.companionPort, cur.companionSessionHours)
                companionGateway.startServer(cur.companionPort, cur.companionAllowLan)
            }
            companionGateway.generatePairingChallenge()
        }
    }

    fun updatePairedDeviceScopes(deviceId: String, scopes: Set<CompanionScope>) {
        viewModelScope.launch(Dispatchers.IO) {
            companionGateway.updateDeviceScopes(deviceId, scopes)
        }
    }

    fun disconnectPairedDevice(deviceId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            companionGateway.disconnectDevice(deviceId)
        }
    }

    fun revokePairedDevice(deviceId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            companionGateway.revokeDevice(deviceId)
            _securityFeedback.value = "Companion device revoked and disconnected immediately."
        }
    }

    fun deletePairedDevice(deviceId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            companionGateway.revokeDevice(deviceId)
            pairedDeviceRepository.deleteDevice(deviceId)
        }
    }

    fun hasRecordAudioPermission(): Boolean = voiceInputController.hasRecordPermission()

    fun startVoiceInput(onTranscript: (String) -> Unit) {
        voiceOutputController.stopSpeaking()
        voiceInputController.startListening(onTranscript)
    }

    fun stopVoiceInput() {
        voiceInputController.stopListening()
    }

    fun onMicPermissionDenied() {
        voiceInputController.onPermissionDenied()
    }

    fun clearVoiceError() {
        voiceInputController.clearError()
    }

    fun stopSpeaking() {
        voiceOutputController.stopSpeaking()
    }

    fun testConnection() {
        val current = settings.value
        if (current.apiKey.isBlank()) {
            _connectionTestState.value = ConnectionTestState.Error(
                "Enter your NVIDIA API key before testing."
            )
            return
        }
        _connectionTestState.value = ConnectionTestState.Testing
        viewModelScope.launch(Dispatchers.IO) {
            val result = llmClient.fetchModels(current.baseUrl, current.apiKey)
            result.fold(
                onSuccess = { models ->
                    val ids = models.map { it.id }
                    settingsStore.updateAvailableModels(ids)
                    _connectionTestState.value = if (ids.isEmpty()) {
                        ConnectionTestState.Error("Connected, but /models returned 0 models.")
                    } else {
                        ConnectionTestState.Success(
                            modelCount = ids.size,
                            message = "Connected! Loaded ${ids.size} models from ${current.baseUrl}."
                        )
                    }
                },
                onFailure = { error ->
                    _connectionTestState.value = ConnectionTestState.Error(
                        error.message ?: "Failed to connect to provider."
                    )
                }
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceInputController.destroy()
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return NemoViewModel(
                taskRepository = container.taskRepository,
                taskCoordinator = container.taskCoordinator,
                sessionRepository = container.sessionRepository,
                sessionMonitorManager = container.sessionMonitorManager,
                recoveryRepository = container.recoveryRepository,
                usageRepository = container.usageRepository,
                accessibilityController = container.accessibilityController,
                browserController = container.browserController,
                settingsStore = container.settingsStore,
                llmClient = container.llmClient,
                agentEngine = container.agentEngine,
                rateLimitCoordinator = container.rateLimitCoordinator,
                voiceInputController = container.voiceInputController,
                voiceOutputController = container.voiceOutputController,
                pairedDeviceRepository = container.pairedDeviceRepository,
                companionGateway = container.companionGateway,
                safeLogger = container.safeLogger
            ) as T
        }
    }
}
