package com.example.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class VoiceNarrationMode {
    OFF,
    PROGRESS_AND_COMPLETION,
    COMPLETION_ONLY
}

enum class BrowserLinkPreference(val label: String, val packageName: String?) {
    IN_APP_WEBVIEW("In-app browser (Default)", null),
    QUETTA("Quetta Browser", "net.quetta.browser"),
    CHROME("Google Chrome", "com.android.chrome"),
    ASK_EACH_TIME("Ask each time", null)
}

@Serializable
data class ExportedSettingsPayload(
    val schemaVersion: Int = 1,
    val baseUrl: String = ProviderSettings.DEFAULT_BASE_URL,
    val selectedModel: String = "",
    val defaultMaxRequests: Int = ProviderSettings.DEFAULT_MAX_REQUESTS,
    val defaultMaxTokens: Int = ProviderSettings.DEFAULT_MAX_TOKENS,
    val defaultMaxDurationSec: Int = ProviderSettings.DEFAULT_MAX_DURATION_SEC,
    val defaultMaxRetries: Int = ProviderSettings.DEFAULT_MAX_RETRIES,
    val maxReplansPerTask: Int = ProviderSettings.DEFAULT_MAX_REPLANS,
    val maxIterationsPerTask: Int = ProviderSettings.DEFAULT_MAX_ITERATIONS,
    val stuckTimeoutSec: Int = ProviderSettings.DEFAULT_STUCK_TIMEOUT_SEC,
    val contextSummaryThresholdTokens: Int = ProviderSettings.DEFAULT_CONTEXT_SUMMARY_THRESHOLD_TOKENS,
    val usageWarningThresholdTokens: Int = ProviderSettings.DEFAULT_USAGE_WARNING_THRESHOLD_TOKENS,
    val dailyRequestCap: Int = ProviderSettings.DEFAULT_DAILY_REQUEST_CAP,
    val dailyTokenCap: Int = ProviderSettings.DEFAULT_DAILY_TOKEN_CAP,
    val autoResumeRateLimited: Boolean = true,
    val openLinksIn: String = BrowserLinkPreference.IN_APP_WEBVIEW.name,
    val askBeforeRunningPlans: Boolean = true,
    val companionAllowWebViewFallback: Boolean = false,
    val accessibilityAllowlistPackages: List<String> = emptyList(),
    val defaultMonitorIntervalSec: Int = ProviderSettings.DEFAULT_MONITOR_INTERVAL_SEC,
    val defaultMonitorMaxReconnects: Int = ProviderSettings.DEFAULT_MONITOR_MAX_RECONNECTS,
    val defaultMonitorRetryDelaySec: Int = ProviderSettings.DEFAULT_MONITOR_RETRY_DELAY_SEC,
    val defaultMonitorMaxDurationMin: Int = ProviderSettings.DEFAULT_MONITOR_MAX_DURATION_MIN,
    val defaultMonitorNotifyOnDisconnect: Boolean = true,
    val defaultMonitorAutoReconnect: Boolean = true,
    val defaultMonitorPreservePage: Boolean = true,
    val voiceEnabled: Boolean = true,
    val voiceProgressEnabled: Boolean = true,
    val voiceFinalReportOnly: Boolean = false,
    val voiceSpeechRate: Float = 1.0f,
    val voiceSpeakInBackground: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val notifyAttentionAlerts: Boolean = true,
    val notifyCompletionAlerts: Boolean = true,
    val notifyMonitoringAlerts: Boolean = true,
    val companionEnabled: Boolean = false,
    val companionAllowLan: Boolean = false,
    val companionPort: Int = ProviderSettings.DEFAULT_COMPANION_PORT,
    val companionSessionHours: Int = ProviderSettings.DEFAULT_COMPANION_SESSION_HOURS
)

data class ProviderSettings(
    val apiKey: String = "",
    val baseUrl: String = DEFAULT_BASE_URL,
    val selectedModel: String = "",
    val availableModels: List<String> = emptyList(),
    // Budgets & Recovery
    val defaultMaxRequests: Int = DEFAULT_MAX_REQUESTS,
    val defaultMaxTokens: Int = DEFAULT_MAX_TOKENS,
    val defaultMaxDurationSec: Int = DEFAULT_MAX_DURATION_SEC,
    val defaultMaxRetries: Int = DEFAULT_MAX_RETRIES,
    val maxReplansPerTask: Int = DEFAULT_MAX_REPLANS,
    val maxIterationsPerTask: Int = DEFAULT_MAX_ITERATIONS,
    val stuckTimeoutSec: Int = DEFAULT_STUCK_TIMEOUT_SEC,
    val contextSummaryThresholdTokens: Int = DEFAULT_CONTEXT_SUMMARY_THRESHOLD_TOKENS,
    val usageWarningThresholdTokens: Int = DEFAULT_USAGE_WARNING_THRESHOLD_TOKENS,
    val dailyRequestCap: Int = DEFAULT_DAILY_REQUEST_CAP,
    val dailyTokenCap: Int = DEFAULT_DAILY_TOKEN_CAP,
    val autoResumeRateLimited: Boolean = true,
    // Browser & Plan safety
    val openLinksIn: BrowserLinkPreference = BrowserLinkPreference.IN_APP_WEBVIEW,
    val askBeforeRunningPlans: Boolean = true,
    val companionAllowWebViewFallback: Boolean = false,
    val accessibilityAllowlistPackages: Set<String> = emptySet(),
    // Monitoring defaults
    val defaultMonitorIntervalSec: Int = DEFAULT_MONITOR_INTERVAL_SEC,
    val defaultMonitorMaxReconnects: Int = DEFAULT_MONITOR_MAX_RECONNECTS,
    val defaultMonitorRetryDelaySec: Int = DEFAULT_MONITOR_RETRY_DELAY_SEC,
    val defaultMonitorMaxDurationMin: Int = DEFAULT_MONITOR_MAX_DURATION_MIN,
    val defaultMonitorNotifyOnDisconnect: Boolean = true,
    val defaultMonitorAutoReconnect: Boolean = true,
    val defaultMonitorPreservePage: Boolean = true,
    // Voice
    val voiceEnabled: Boolean = true,
    val voiceNarrationMode: VoiceNarrationMode = VoiceNarrationMode.PROGRESS_AND_COMPLETION,
    val voiceProgressEnabled: Boolean = true,
    val voiceFinalReportOnly: Boolean = false,
    val voiceSpeechRate: Float = 1.0f,
    val voiceSpeakInBackground: Boolean = false,
    // Notifications
    val notificationsEnabled: Boolean = true,
    val notifyAttentionAlerts: Boolean = true,
    val notifyCompletionAlerts: Boolean = true,
    val notifyMonitoringAlerts: Boolean = true,
    // Companion Server (OFF by default; 127.0.0.1 only unless explicitly toggled)
    val companionEnabled: Boolean = false,
    val companionAllowLan: Boolean = false,
    val companionPort: Int = DEFAULT_COMPANION_PORT,
    val companionSessionHours: Int = DEFAULT_COMPANION_SESSION_HOURS,
    // Onboarding
    val onboardingCompleted: Boolean = false,
    val onboardingStep: Int = 0
) {
    val hasApiKey: Boolean get() = apiKey.isNotBlank()
    val isConfigured: Boolean get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && selectedModel.isNotBlank()

    companion object {
        const val DEFAULT_BASE_URL = "https://integrate.api.nvidia.com/v1"
        const val DEFAULT_MAX_REQUESTS = 20
        const val DEFAULT_MAX_TOKENS = 32_000
        const val DEFAULT_MAX_DURATION_SEC = 300
        const val DEFAULT_MAX_RETRIES = 6
        const val DEFAULT_MAX_REPLANS = 2
        const val DEFAULT_MAX_ITERATIONS = 25
        const val DEFAULT_STUCK_TIMEOUT_SEC = 90
        const val DEFAULT_CONTEXT_SUMMARY_THRESHOLD_TOKENS = 6_000
        const val DEFAULT_USAGE_WARNING_THRESHOLD_TOKENS = 100_000
        const val DEFAULT_DAILY_REQUEST_CAP = 200
        const val DEFAULT_DAILY_TOKEN_CAP = 500_000
        const val DEFAULT_MONITOR_INTERVAL_SEC = 30
        const val DEFAULT_MONITOR_MAX_RECONNECTS = 5
        const val DEFAULT_MONITOR_RETRY_DELAY_SEC = 2
        const val DEFAULT_MONITOR_MAX_DURATION_MIN = 30
        const val DEFAULT_COMPANION_PORT = 18790
        const val DEFAULT_COMPANION_SESSION_HOURS = 24
    }
}

interface SettingsStore {
    val settings: StateFlow<ProviderSettings>
    fun updateApiKey(apiKey: String)
    fun updateBaseUrl(baseUrl: String)
    fun updateSelectedModel(modelId: String)
    fun updateAvailableModels(models: List<String>)
    fun updateBudgets(maxRequests: Int, maxTokens: Int, maxDurationSec: Int)
    fun resetBaseUrl()

    fun clearApiKey() {}
    fun updateRecoveryAndEfficiencySettings(
        maxRetries: Int,
        maxReplans: Int,
        stuckTimeoutSec: Int,
        contextThresholdTokens: Int,
        usageWarningThresholdTokens: Int,
        autoResumeRateLimited: Boolean
    ) {}
    fun updateMonitoringDefaults(
        intervalSec: Int,
        maxReconnects: Int,
        retryDelaySec: Int,
        maxDurationMin: Int,
        notifyOnDisconnect: Boolean,
        autoReconnect: Boolean,
        preservePage: Boolean
    ) {}
    fun updateVoiceSettings(voiceEnabled: Boolean, narrationMode: VoiceNarrationMode) {}
    fun updateVoicePreferences(
        voiceEnabled: Boolean,
        progressEnabled: Boolean,
        finalReportOnly: Boolean,
        speechRate: Float,
        speakInBackground: Boolean
    ) {}
    fun updateNotificationSettings(
        notificationsEnabled: Boolean,
        notifyAttention: Boolean,
        notifyCompletion: Boolean,
        notifyMonitoring: Boolean
    ) {}

    fun updateCompanionSettings(
        enabled: Boolean,
        allowLan: Boolean,
        port: Int,
        sessionHours: Int
    ) {}

    fun updateAgentSafetySettings(
        maxIterationsPerTask: Int,
        openLinksIn: BrowserLinkPreference,
        askBeforeRunningPlans: Boolean,
        companionAllowWebViewFallback: Boolean
    ) {}

    fun updateAccessibilityAllowlist(packages: Set<String>) {}

    fun updateDailyUsageCaps(dailyRequestCap: Int, dailyTokenCap: Int) {}

    fun updateOnboardingState(completed: Boolean, step: Int) {}

    fun exportSettingsJsonWithoutSecrets(): String = "{}"

    fun importSettingsJson(rawJson: String): Result<Unit> = Result.success(Unit)
}

class EncryptedSettingsStore(
    context: Context,
    private val safeLogger: SafeLogger,
    private val json: Json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
) : SettingsStore {

    private val prefs: SharedPreferences = createEncryptedPrefs(context)

    private val _settings = MutableStateFlow(loadSettings())
    override val settings: StateFlow<ProviderSettings> = _settings.asStateFlow()

    init {
        safeLogger.registerSecret(_settings.value.apiKey)
    }

    override fun updateApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        safeLogger.registerSecret(trimmed)
        prefs.edit().putString(KEY_API_KEY, trimmed).apply()
        _settings.value = _settings.value.copy(apiKey = trimmed)
    }

    override fun clearApiKey() {
        prefs.edit().remove(KEY_API_KEY).apply()
        safeLogger.clearSecrets()
        _settings.value = _settings.value.copy(apiKey = "")
    }

    override fun updateBaseUrl(baseUrl: String) {
        val normalized = normalizeBaseUrl(baseUrl)
        prefs.edit().putString(KEY_BASE_URL, normalized).apply()
        _settings.value = _settings.value.copy(baseUrl = normalized)
    }

    override fun resetBaseUrl() {
        updateBaseUrl(ProviderSettings.DEFAULT_BASE_URL)
    }

    override fun updateSelectedModel(modelId: String) {
        val trimmed = modelId.trim()
        prefs.edit().putString(KEY_SELECTED_MODEL, trimmed).apply()
        _settings.value = _settings.value.copy(selectedModel = trimmed)
    }

    override fun updateAvailableModels(models: List<String>) {
        val distinct = models.distinct().sorted()
        val encoded = json.encodeToString(distinct)
        val currentModel = _settings.value.selectedModel
        val nextModel = when {
            currentModel.isNotBlank() && distinct.contains(currentModel) -> currentModel
            distinct.isNotEmpty() && currentModel.isBlank() -> distinct.first()
            else -> currentModel
        }
        prefs.edit()
            .putString(KEY_AVAILABLE_MODELS, encoded)
            .putString(KEY_SELECTED_MODEL, nextModel)
            .apply()
        _settings.value = _settings.value.copy(
            availableModels = distinct,
            selectedModel = nextModel
        )
    }

    override fun updateBudgets(maxRequests: Int, maxTokens: Int, maxDurationSec: Int) {
        val req = maxRequests.coerceIn(1, 200)
        val tok = maxTokens.coerceIn(500, 1_000_000)
        val dur = maxDurationSec.coerceIn(15, 3600)
        prefs.edit()
            .putInt(KEY_MAX_REQUESTS, req)
            .putInt(KEY_MAX_TOKENS, tok)
            .putInt(KEY_MAX_DURATION_SEC, dur)
            .apply()
        _settings.value = _settings.value.copy(
            defaultMaxRequests = req,
            defaultMaxTokens = tok,
            defaultMaxDurationSec = dur
        )
    }

    override fun updateRecoveryAndEfficiencySettings(
        maxRetries: Int,
        maxReplans: Int,
        stuckTimeoutSec: Int,
        contextThresholdTokens: Int,
        usageWarningThresholdTokens: Int,
        autoResumeRateLimited: Boolean
    ) {
        val retries = maxRetries.coerceIn(1, 30)
        val replans = maxReplans.coerceIn(0, 10)
        val stuck = stuckTimeoutSec.coerceIn(15, 600)
        val ctxThresh = contextThresholdTokens.coerceIn(1000, 64_000)
        val usageWarn = usageWarningThresholdTokens.coerceIn(1000, 5_000_000)
        prefs.edit()
            .putInt(KEY_MAX_RETRIES, retries)
            .putInt(KEY_MAX_REPLANS, replans)
            .putInt(KEY_STUCK_TIMEOUT_SEC, stuck)
            .putInt(KEY_CONTEXT_SUMMARY_THRESHOLD, ctxThresh)
            .putInt(KEY_USAGE_WARNING_THRESHOLD, usageWarn)
            .putBoolean(KEY_AUTO_RESUME_RATE_LIMITED, autoResumeRateLimited)
            .apply()
        _settings.value = _settings.value.copy(
            defaultMaxRetries = retries,
            maxReplansPerTask = replans,
            stuckTimeoutSec = stuck,
            contextSummaryThresholdTokens = ctxThresh,
            usageWarningThresholdTokens = usageWarn,
            autoResumeRateLimited = autoResumeRateLimited
        )
    }

    override fun updateMonitoringDefaults(
        intervalSec: Int,
        maxReconnects: Int,
        retryDelaySec: Int,
        maxDurationMin: Int,
        notifyOnDisconnect: Boolean,
        autoReconnect: Boolean,
        preservePage: Boolean
    ) {
        val interval = intervalSec.coerceIn(5, 600)
        val reconnects = maxReconnects.coerceIn(0, 25)
        val delay = retryDelaySec.coerceIn(1, 120)
        val durMin = maxDurationMin.coerceIn(1, 1440)
        prefs.edit()
            .putInt(KEY_MON_INTERVAL_SEC, interval)
            .putInt(KEY_MON_MAX_RECONNECTS, reconnects)
            .putInt(KEY_MON_RETRY_DELAY_SEC, delay)
            .putInt(KEY_MON_MAX_DUR_MIN, durMin)
            .putBoolean(KEY_MON_NOTIFY, notifyOnDisconnect)
            .putBoolean(KEY_MON_AUTO_RECONNECT, autoReconnect)
            .putBoolean(KEY_MON_PRESERVE_PAGE, preservePage)
            .apply()
        _settings.value = _settings.value.copy(
            defaultMonitorIntervalSec = interval,
            defaultMonitorMaxReconnects = reconnects,
            defaultMonitorRetryDelaySec = delay,
            defaultMonitorMaxDurationMin = durMin,
            defaultMonitorNotifyOnDisconnect = notifyOnDisconnect,
            defaultMonitorAutoReconnect = autoReconnect,
            defaultMonitorPreservePage = preservePage
        )
    }

    override fun updateVoiceSettings(voiceEnabled: Boolean, narrationMode: VoiceNarrationMode) {
        val finalOnly = narrationMode == VoiceNarrationMode.COMPLETION_ONLY
        val progressEnabled = narrationMode == VoiceNarrationMode.PROGRESS_AND_COMPLETION
        val effectiveEnabled = voiceEnabled && narrationMode != VoiceNarrationMode.OFF
        updateVoicePreferences(
            voiceEnabled = effectiveEnabled,
            progressEnabled = progressEnabled,
            finalReportOnly = finalOnly,
            speechRate = _settings.value.voiceSpeechRate,
            speakInBackground = _settings.value.voiceSpeakInBackground
        )
    }

    override fun updateVoicePreferences(
        voiceEnabled: Boolean,
        progressEnabled: Boolean,
        finalReportOnly: Boolean,
        speechRate: Float,
        speakInBackground: Boolean
    ) {
        val clampedRate = speechRate.coerceIn(0.5f, 2.0f)
        val mode = when {
            !voiceEnabled -> VoiceNarrationMode.OFF
            finalReportOnly || !progressEnabled -> VoiceNarrationMode.COMPLETION_ONLY
            else -> VoiceNarrationMode.PROGRESS_AND_COMPLETION
        }
        prefs.edit()
            .putBoolean(KEY_VOICE_ENABLED, voiceEnabled)
            .putString(KEY_VOICE_NARRATION_MODE, mode.name)
            .putBoolean(KEY_VOICE_PROGRESS_ENABLED, progressEnabled)
            .putBoolean(KEY_VOICE_FINAL_REPORT_ONLY, finalReportOnly)
            .putFloat(KEY_VOICE_SPEECH_RATE, clampedRate)
            .putBoolean(KEY_VOICE_SPEAK_IN_BG, speakInBackground)
            .apply()
        _settings.value = _settings.value.copy(
            voiceEnabled = voiceEnabled,
            voiceNarrationMode = mode,
            voiceProgressEnabled = progressEnabled,
            voiceFinalReportOnly = finalReportOnly,
            voiceSpeechRate = clampedRate,
            voiceSpeakInBackground = speakInBackground
        )
    }

    override fun updateNotificationSettings(
        notificationsEnabled: Boolean,
        notifyAttention: Boolean,
        notifyCompletion: Boolean,
        notifyMonitoring: Boolean
    ) {
        prefs.edit()
            .putBoolean(KEY_NOTIF_ENABLED, notificationsEnabled)
            .putBoolean(KEY_NOTIF_ATTENTION, notifyAttention)
            .putBoolean(KEY_NOTIF_COMPLETION, notifyCompletion)
            .putBoolean(KEY_NOTIF_MONITORING, notifyMonitoring)
            .apply()
        _settings.value = _settings.value.copy(
            notificationsEnabled = notificationsEnabled,
            notifyAttentionAlerts = notifyAttention,
            notifyCompletionAlerts = notifyCompletion,
            notifyMonitoringAlerts = notifyMonitoring
        )
    }

    override fun updateCompanionSettings(
        enabled: Boolean,
        allowLan: Boolean,
        port: Int,
        sessionHours: Int
    ) {
        val safePort = port.coerceIn(1024, 65535)
        val safeHours = sessionHours.coerceIn(1, 168)
        prefs.edit()
            .putBoolean(KEY_COMPANION_ENABLED, enabled)
            .putBoolean(KEY_COMPANION_ALLOW_LAN, allowLan)
            .putInt(KEY_COMPANION_PORT, safePort)
            .putInt(KEY_COMPANION_SESSION_HOURS, safeHours)
            .apply()
        _settings.value = _settings.value.copy(
            companionEnabled = enabled,
            companionAllowLan = allowLan,
            companionPort = safePort,
            companionSessionHours = safeHours
        )
    }

    override fun updateAgentSafetySettings(
        maxIterationsPerTask: Int,
        openLinksIn: BrowserLinkPreference,
        askBeforeRunningPlans: Boolean,
        companionAllowWebViewFallback: Boolean
    ) {
        val maxIter = maxIterationsPerTask.coerceIn(1, 100)
        prefs.edit()
            .putInt(KEY_MAX_ITERATIONS_PER_TASK, maxIter)
            .putString(KEY_OPEN_LINKS_IN, openLinksIn.name)
            .putBoolean(KEY_ASK_BEFORE_PLANS, askBeforeRunningPlans)
            .putBoolean(KEY_COMPANION_ALLOW_WEBVIEW_FALLBACK, companionAllowWebViewFallback)
            .apply()
        _settings.value = _settings.value.copy(
            maxIterationsPerTask = maxIter,
            openLinksIn = openLinksIn,
            askBeforeRunningPlans = askBeforeRunningPlans,
            companionAllowWebViewFallback = companionAllowWebViewFallback
        )
    }

    override fun updateAccessibilityAllowlist(packages: Set<String>) {
        val cleaned = packages.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val encoded = json.encodeToString(cleaned.sorted())
        prefs.edit().putString(KEY_ACCESSIBILITY_ALLOWLIST, encoded).apply()
        _settings.value = _settings.value.copy(accessibilityAllowlistPackages = cleaned)
    }

    override fun updateDailyUsageCaps(dailyRequestCap: Int, dailyTokenCap: Int) {
        val reqCap = dailyRequestCap.coerceIn(10, 10_000)
        val tokCap = dailyTokenCap.coerceIn(5_000, 50_000_000)
        prefs.edit()
            .putInt(KEY_DAILY_REQUEST_CAP, reqCap)
            .putInt(KEY_DAILY_TOKEN_CAP, tokCap)
            .apply()
        _settings.value = _settings.value.copy(
            dailyRequestCap = reqCap,
            dailyTokenCap = tokCap
        )
    }

    override fun updateOnboardingState(completed: Boolean, step: Int) {
        val clampedStep = step.coerceAtLeast(0)
        prefs.edit()
            .putBoolean(KEY_ONBOARDING_COMPLETED, completed)
            .putInt(KEY_ONBOARDING_STEP, clampedStep)
            .apply()
        _settings.value = _settings.value.copy(
            onboardingCompleted = completed,
            onboardingStep = clampedStep
        )
    }

    override fun exportSettingsJsonWithoutSecrets(): String {
        val s = _settings.value
        val payload = ExportedSettingsPayload(
            baseUrl = s.baseUrl,
            selectedModel = s.selectedModel,
            defaultMaxRequests = s.defaultMaxRequests,
            defaultMaxTokens = s.defaultMaxTokens,
            defaultMaxDurationSec = s.defaultMaxDurationSec,
            defaultMaxRetries = s.defaultMaxRetries,
            maxReplansPerTask = s.maxReplansPerTask,
            maxIterationsPerTask = s.maxIterationsPerTask,
            stuckTimeoutSec = s.stuckTimeoutSec,
            contextSummaryThresholdTokens = s.contextSummaryThresholdTokens,
            usageWarningThresholdTokens = s.usageWarningThresholdTokens,
            dailyRequestCap = s.dailyRequestCap,
            dailyTokenCap = s.dailyTokenCap,
            autoResumeRateLimited = s.autoResumeRateLimited,
            openLinksIn = s.openLinksIn.name,
            askBeforeRunningPlans = s.askBeforeRunningPlans,
            companionAllowWebViewFallback = s.companionAllowWebViewFallback,
            accessibilityAllowlistPackages = s.accessibilityAllowlistPackages.sorted(),
            defaultMonitorIntervalSec = s.defaultMonitorIntervalSec,
            defaultMonitorMaxReconnects = s.defaultMonitorMaxReconnects,
            defaultMonitorRetryDelaySec = s.defaultMonitorRetryDelaySec,
            defaultMonitorMaxDurationMin = s.defaultMonitorMaxDurationMin,
            defaultMonitorNotifyOnDisconnect = s.defaultMonitorNotifyOnDisconnect,
            defaultMonitorAutoReconnect = s.defaultMonitorAutoReconnect,
            defaultMonitorPreservePage = s.defaultMonitorPreservePage,
            voiceEnabled = s.voiceEnabled,
            voiceProgressEnabled = s.voiceProgressEnabled,
            voiceFinalReportOnly = s.voiceFinalReportOnly,
            voiceSpeechRate = s.voiceSpeechRate,
            voiceSpeakInBackground = s.voiceSpeakInBackground,
            notificationsEnabled = s.notificationsEnabled,
            notifyAttentionAlerts = s.notifyAttentionAlerts,
            notifyCompletionAlerts = s.notifyCompletionAlerts,
            notifyMonitoringAlerts = s.notifyMonitoringAlerts,
            companionEnabled = s.companionEnabled,
            companionAllowLan = s.companionAllowLan,
            companionPort = s.companionPort,
            companionSessionHours = s.companionSessionHours
        )
        return json.encodeToString(payload)
    }

    override fun importSettingsJson(rawJson: String): Result<Unit> = runCatching {
        val payload = json.decodeFromString<ExportedSettingsPayload>(rawJson)
        updateBaseUrl(payload.baseUrl)
        if (payload.selectedModel.isNotBlank()) {
            updateSelectedModel(payload.selectedModel)
        }
        updateBudgets(
            payload.defaultMaxRequests,
            payload.defaultMaxTokens,
            payload.defaultMaxDurationSec
        )
        updateRecoveryAndEfficiencySettings(
            maxRetries = payload.defaultMaxRetries,
            maxReplans = payload.maxReplansPerTask,
            stuckTimeoutSec = payload.stuckTimeoutSec,
            contextThresholdTokens = payload.contextSummaryThresholdTokens,
            usageWarningThresholdTokens = payload.usageWarningThresholdTokens,
            autoResumeRateLimited = payload.autoResumeRateLimited
        )
        updateDailyUsageCaps(payload.dailyRequestCap, payload.dailyTokenCap)
        val linkPref = BrowserLinkPreference.entries.firstOrNull { it.name == payload.openLinksIn }
            ?: BrowserLinkPreference.IN_APP_WEBVIEW
        updateAgentSafetySettings(
            maxIterationsPerTask = payload.maxIterationsPerTask,
            openLinksIn = linkPref,
            askBeforeRunningPlans = payload.askBeforeRunningPlans,
            companionAllowWebViewFallback = payload.companionAllowWebViewFallback
        )
        updateAccessibilityAllowlist(payload.accessibilityAllowlistPackages.toSet())
        updateMonitoringDefaults(
            intervalSec = payload.defaultMonitorIntervalSec,
            maxReconnects = payload.defaultMonitorMaxReconnects,
            retryDelaySec = payload.defaultMonitorRetryDelaySec,
            maxDurationMin = payload.defaultMonitorMaxDurationMin,
            notifyOnDisconnect = payload.defaultMonitorNotifyOnDisconnect,
            autoReconnect = payload.defaultMonitorAutoReconnect,
            preservePage = payload.defaultMonitorPreservePage
        )
        updateVoicePreferences(
            voiceEnabled = payload.voiceEnabled,
            progressEnabled = payload.voiceProgressEnabled,
            finalReportOnly = payload.voiceFinalReportOnly,
            speechRate = payload.voiceSpeechRate,
            speakInBackground = payload.voiceSpeakInBackground
        )
        updateNotificationSettings(
            notificationsEnabled = payload.notificationsEnabled,
            notifyAttention = payload.notifyAttentionAlerts,
            notifyCompletion = payload.notifyCompletionAlerts,
            notifyMonitoring = payload.notifyMonitoringAlerts
        )
        updateCompanionSettings(
            enabled = payload.companionEnabled,
            allowLan = payload.companionAllowLan,
            port = payload.companionPort,
            sessionHours = payload.companionSessionHours
        )
    }

    private fun loadSettings(): ProviderSettings {
        val apiKey = prefs.getString(KEY_API_KEY, "").orEmpty()
        val baseUrl = normalizeBaseUrl(
            prefs.getString(KEY_BASE_URL, ProviderSettings.DEFAULT_BASE_URL)
                ?: ProviderSettings.DEFAULT_BASE_URL
        )
        val selectedModel = prefs.getString(KEY_SELECTED_MODEL, "").orEmpty()
        val rawModels = prefs.getString(KEY_AVAILABLE_MODELS, "[]").orEmpty()
        val availableModels = runCatching {
            json.decodeFromString<List<String>>(rawModels)
        }.getOrDefault(emptyList())

        val modeRaw = prefs.getString(
            KEY_VOICE_NARRATION_MODE,
            VoiceNarrationMode.PROGRESS_AND_COMPLETION.name
        ).orEmpty()
        val voiceMode = VoiceNarrationMode.entries.firstOrNull { it.name == modeRaw }
            ?: VoiceNarrationMode.PROGRESS_AND_COMPLETION

        val linkPrefRaw = prefs.getString(KEY_OPEN_LINKS_IN, BrowserLinkPreference.IN_APP_WEBVIEW.name).orEmpty()
        val linkPref = BrowserLinkPreference.entries.firstOrNull { it.name == linkPrefRaw }
            ?: BrowserLinkPreference.IN_APP_WEBVIEW

        val rawAllowlist = prefs.getString(KEY_ACCESSIBILITY_ALLOWLIST, "[]").orEmpty()
        val allowlist = runCatching {
            json.decodeFromString<List<String>>(rawAllowlist).toSet()
        }.getOrDefault(emptySet())

        val defaultProgress = voiceMode == VoiceNarrationMode.PROGRESS_AND_COMPLETION
        val defaultFinalOnly = voiceMode == VoiceNarrationMode.COMPLETION_ONLY

        return ProviderSettings(
            apiKey = apiKey,
            baseUrl = baseUrl,
            selectedModel = selectedModel,
            availableModels = availableModels,
            defaultMaxRequests = prefs.getInt(KEY_MAX_REQUESTS, ProviderSettings.DEFAULT_MAX_REQUESTS),
            defaultMaxTokens = prefs.getInt(KEY_MAX_TOKENS, ProviderSettings.DEFAULT_MAX_TOKENS),
            defaultMaxDurationSec = prefs.getInt(KEY_MAX_DURATION_SEC, ProviderSettings.DEFAULT_MAX_DURATION_SEC),
            defaultMaxRetries = prefs.getInt(KEY_MAX_RETRIES, ProviderSettings.DEFAULT_MAX_RETRIES),
            maxReplansPerTask = prefs.getInt(KEY_MAX_REPLANS, ProviderSettings.DEFAULT_MAX_REPLANS),
            maxIterationsPerTask = prefs.getInt(KEY_MAX_ITERATIONS_PER_TASK, ProviderSettings.DEFAULT_MAX_ITERATIONS),
            stuckTimeoutSec = prefs.getInt(KEY_STUCK_TIMEOUT_SEC, ProviderSettings.DEFAULT_STUCK_TIMEOUT_SEC),
            contextSummaryThresholdTokens = prefs.getInt(
                KEY_CONTEXT_SUMMARY_THRESHOLD,
                ProviderSettings.DEFAULT_CONTEXT_SUMMARY_THRESHOLD_TOKENS
            ),
            usageWarningThresholdTokens = prefs.getInt(
                KEY_USAGE_WARNING_THRESHOLD,
                ProviderSettings.DEFAULT_USAGE_WARNING_THRESHOLD_TOKENS
            ),
            dailyRequestCap = prefs.getInt(KEY_DAILY_REQUEST_CAP, ProviderSettings.DEFAULT_DAILY_REQUEST_CAP),
            dailyTokenCap = prefs.getInt(KEY_DAILY_TOKEN_CAP, ProviderSettings.DEFAULT_DAILY_TOKEN_CAP),
            autoResumeRateLimited = prefs.getBoolean(KEY_AUTO_RESUME_RATE_LIMITED, true),
            openLinksIn = linkPref,
            askBeforeRunningPlans = prefs.getBoolean(KEY_ASK_BEFORE_PLANS, true),
            companionAllowWebViewFallback = prefs.getBoolean(KEY_COMPANION_ALLOW_WEBVIEW_FALLBACK, false),
            accessibilityAllowlistPackages = allowlist,
            defaultMonitorIntervalSec = prefs.getInt(KEY_MON_INTERVAL_SEC, ProviderSettings.DEFAULT_MONITOR_INTERVAL_SEC),
            defaultMonitorMaxReconnects = prefs.getInt(KEY_MON_MAX_RECONNECTS, ProviderSettings.DEFAULT_MONITOR_MAX_RECONNECTS),
            defaultMonitorRetryDelaySec = prefs.getInt(KEY_MON_RETRY_DELAY_SEC, ProviderSettings.DEFAULT_MONITOR_RETRY_DELAY_SEC),
            defaultMonitorMaxDurationMin = prefs.getInt(KEY_MON_MAX_DUR_MIN, ProviderSettings.DEFAULT_MONITOR_MAX_DURATION_MIN),
            defaultMonitorNotifyOnDisconnect = prefs.getBoolean(KEY_MON_NOTIFY, true),
            defaultMonitorAutoReconnect = prefs.getBoolean(KEY_MON_AUTO_RECONNECT, true),
            defaultMonitorPreservePage = prefs.getBoolean(KEY_MON_PRESERVE_PAGE, true),
            voiceEnabled = prefs.getBoolean(KEY_VOICE_ENABLED, true),
            voiceNarrationMode = voiceMode,
            voiceProgressEnabled = prefs.getBoolean(KEY_VOICE_PROGRESS_ENABLED, defaultProgress),
            voiceFinalReportOnly = prefs.getBoolean(KEY_VOICE_FINAL_REPORT_ONLY, defaultFinalOnly),
            voiceSpeechRate = prefs.getFloat(KEY_VOICE_SPEECH_RATE, 1.0f).coerceIn(0.5f, 2.0f),
            voiceSpeakInBackground = prefs.getBoolean(KEY_VOICE_SPEAK_IN_BG, false),
            notificationsEnabled = prefs.getBoolean(KEY_NOTIF_ENABLED, true),
            notifyAttentionAlerts = prefs.getBoolean(KEY_NOTIF_ATTENTION, true),
            notifyCompletionAlerts = prefs.getBoolean(KEY_NOTIF_COMPLETION, true),
            notifyMonitoringAlerts = prefs.getBoolean(KEY_NOTIF_MONITORING, true),
            companionEnabled = prefs.getBoolean(KEY_COMPANION_ENABLED, false),
            companionAllowLan = prefs.getBoolean(KEY_COMPANION_ALLOW_LAN, false),
            companionPort = prefs.getInt(KEY_COMPANION_PORT, ProviderSettings.DEFAULT_COMPANION_PORT),
            companionSessionHours = prefs.getInt(
                KEY_COMPANION_SESSION_HOURS,
                ProviderSettings.DEFAULT_COMPANION_SESSION_HOURS
            ),
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false),
            onboardingStep = prefs.getInt(KEY_ONBOARDING_STEP, 0)
        )
    }

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                PREFS_NAME,
                masterKeyAlias,
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            safeLogger.e(TAG, "Keystore unavailable; falling back to private mode storage", e)
            context.getSharedPreferences(PREFS_FALLBACK_NAME, Context.MODE_PRIVATE)
        }
    }

    companion object {
        private const val TAG = "SettingsStore"
        private const val PREFS_NAME = "nemo_ai_secure_prefs"
        private const val PREFS_FALLBACK_NAME = "nemo_ai_prefs_fallback"
        private const val KEY_API_KEY = "nvidia_api_key"
        private const val KEY_BASE_URL = "nvidia_base_url"
        private const val KEY_SELECTED_MODEL = "nvidia_selected_model"
        private const val KEY_AVAILABLE_MODELS = "nvidia_available_models"
        private const val KEY_MAX_REQUESTS = "budget_max_requests"
        private const val KEY_MAX_TOKENS = "budget_max_tokens"
        private const val KEY_MAX_DURATION_SEC = "budget_max_duration_sec"
        private const val KEY_MAX_RETRIES = "budget_max_retries"
        private const val KEY_MAX_REPLANS = "recovery_max_replans"
        private const val KEY_MAX_ITERATIONS_PER_TASK = "agent_max_iterations"
        private const val KEY_STUCK_TIMEOUT_SEC = "recovery_stuck_timeout_sec"
        private const val KEY_CONTEXT_SUMMARY_THRESHOLD = "efficiency_context_threshold"
        private const val KEY_USAGE_WARNING_THRESHOLD = "efficiency_usage_warning_threshold"
        private const val KEY_DAILY_REQUEST_CAP = "daily_request_cap"
        private const val KEY_DAILY_TOKEN_CAP = "daily_token_cap"
        private const val KEY_AUTO_RESUME_RATE_LIMITED = "efficiency_auto_resume_rate_limited"
        private const val KEY_OPEN_LINKS_IN = "browser_open_links_in"
        private const val KEY_ASK_BEFORE_PLANS = "agent_ask_before_plans"
        private const val KEY_COMPANION_ALLOW_WEBVIEW_FALLBACK = "companion_allow_webview_fallback"
        private const val KEY_ACCESSIBILITY_ALLOWLIST = "accessibility_allowlist_packages"
        private const val KEY_MON_INTERVAL_SEC = "mon_interval_sec"
        private const val KEY_MON_MAX_RECONNECTS = "mon_max_reconnects"
        private const val KEY_MON_RETRY_DELAY_SEC = "mon_retry_delay_sec"
        private const val KEY_MON_MAX_DUR_MIN = "mon_max_dur_min"
        private const val KEY_MON_NOTIFY = "mon_notify"
        private const val KEY_MON_AUTO_RECONNECT = "mon_auto_reconnect"
        private const val KEY_MON_PRESERVE_PAGE = "mon_preserve_page"
        private const val KEY_VOICE_ENABLED = "voice_enabled"
        private const val KEY_VOICE_NARRATION_MODE = "voice_narration_mode"
        private const val KEY_VOICE_PROGRESS_ENABLED = "voice_progress_enabled"
        private const val KEY_VOICE_FINAL_REPORT_ONLY = "voice_final_report_only"
        private const val KEY_VOICE_SPEECH_RATE = "voice_speech_rate"
        private const val KEY_VOICE_SPEAK_IN_BG = "voice_speak_in_bg"
        private const val KEY_NOTIF_ENABLED = "notif_enabled"
        private const val KEY_NOTIF_ATTENTION = "notif_attention"
        private const val KEY_NOTIF_COMPLETION = "notif_completion"
        private const val KEY_NOTIF_MONITORING = "notif_monitoring"
        private const val KEY_COMPANION_ENABLED = "companion_enabled"
        private const val KEY_COMPANION_ALLOW_LAN = "companion_allow_lan"
        private const val KEY_COMPANION_PORT = "companion_port"
        private const val KEY_COMPANION_SESSION_HOURS = "companion_session_hours"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_ONBOARDING_STEP = "onboarding_step"

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            return if (trimmed.isBlank()) ProviderSettings.DEFAULT_BASE_URL else trimmed
        }
    }
}
