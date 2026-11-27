package com.example.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class ProviderSettings(
    val apiKey: String = "",
    val baseUrl: String = DEFAULT_BASE_URL,
    val selectedModel: String = "",
    val availableModels: List<String> = emptyList(),
    val defaultMaxRequests: Int = DEFAULT_MAX_REQUESTS,
    val defaultMaxTokens: Int = DEFAULT_MAX_TOKENS,
    val defaultMaxDurationSec: Int = DEFAULT_MAX_DURATION_SEC
) {
    val hasApiKey: Boolean get() = apiKey.isNotBlank()
    val isConfigured: Boolean get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && selectedModel.isNotBlank()

    companion object {
        const val DEFAULT_BASE_URL = "https://integrate.api.nvidia.com/v1"
        const val DEFAULT_MAX_REQUESTS = 20
        const val DEFAULT_MAX_TOKENS = 32_000
        const val DEFAULT_MAX_DURATION_SEC = 300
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
}

class EncryptedSettingsStore(
    context: Context,
    private val safeLogger: SafeLogger,
    private val json: Json = Json { ignoreUnknownKeys = true }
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
        val maxRequests = prefs.getInt(KEY_MAX_REQUESTS, ProviderSettings.DEFAULT_MAX_REQUESTS)
        val maxTokens = prefs.getInt(KEY_MAX_TOKENS, ProviderSettings.DEFAULT_MAX_TOKENS)
        val maxDurationSec = prefs.getInt(KEY_MAX_DURATION_SEC, ProviderSettings.DEFAULT_MAX_DURATION_SEC)
        return ProviderSettings(
            apiKey = apiKey,
            baseUrl = baseUrl,
            selectedModel = selectedModel,
            availableModels = availableModels,
            defaultMaxRequests = maxRequests,
            defaultMaxTokens = maxTokens,
            defaultMaxDurationSec = maxDurationSec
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

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            return if (trimmed.isBlank()) ProviderSettings.DEFAULT_BASE_URL else trimmed
        }
    }
}
