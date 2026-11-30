package com.example.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.settings.ProviderSettings
import com.example.settings.SafeLogger
import com.example.settings.VoiceNarrationMode
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object VoiceNarrationGate {
    fun buildProgressUtterance(
        hasActiveTask: Boolean,
        stepVerified: Boolean,
        stepTitle: String,
        settings: ProviderSettings
    ): String? {
        if (!settings.voiceEnabled) return null
        if (settings.voiceNarrationMode != VoiceNarrationMode.PROGRESS_AND_COMPLETION) return null
        if (!hasActiveTask) return null
        if (!stepVerified) return null
        val cleanTitle = stepTitle.trim()
        if (cleanTitle.isBlank()) return null
        return "Step verified: $cleanTitle"
    }

    fun buildCompletionUtterance(
        taskVerified: Boolean,
        summary: String,
        settings: ProviderSettings
    ): String? {
        if (!settings.voiceEnabled) return null
        if (settings.voiceNarrationMode == VoiceNarrationMode.OFF) return null
        if (!taskVerified) return null
        val clean = summary.trim().take(240)
        if (clean.isBlank()) return "Task completed and verified."
        return "Task completed and verified. $clean"
    }
}

interface VoiceOutputController {
    val isSpeaking: StateFlow<Boolean>
    val isReady: StateFlow<Boolean>
    fun setHasActiveTask(hasActiveTask: Boolean)
    fun narrateVerifiedStep(stepTitle: String, stepVerified: Boolean, settings: ProviderSettings)
    fun narrateTaskCompletion(summary: String, taskVerified: Boolean, settings: ProviderSettings)
    fun stopSpeaking()
    fun shutdown()
}

class AndroidVoiceOutputController(
    context: Context,
    private val logger: SafeLogger,
    private val enableEngine: Boolean = true
) : VoiceOutputController {

    private val appContext = context.applicationContext
    private val utteranceCounter = AtomicLong(0L)

    @Volatile
    private var hasActiveTaskFlag = false

    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    override val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private var tts: TextToSpeech? = null

    init {
        if (enableEngine) {
            runCatching {
                tts = TextToSpeech(appContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        tts?.language = Locale.getDefault()
                        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                _isSpeaking.value = true
                            }

                            override fun onDone(utteranceId: String?) {
                                _isSpeaking.value = false
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                _isSpeaking.value = false
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                _isSpeaking.value = false
                            }
                        })
                        _isReady.value = true
                    } else {
                        _isReady.value = false
                        logger.w(TAG, "TextToSpeech initialization failed with status=$status")
                    }
                }
            }.onFailure { err ->
                logger.w(TAG, "TextToSpeech unavailable: ${err.message}")
            }
        }
    }

    override fun setHasActiveTask(hasActiveTask: Boolean) {
        hasActiveTaskFlag = hasActiveTask
    }

    override fun narrateVerifiedStep(
        stepTitle: String,
        stepVerified: Boolean,
        settings: ProviderSettings
    ) {
        val text = VoiceNarrationGate.buildProgressUtterance(
            hasActiveTask = hasActiveTaskFlag,
            stepVerified = stepVerified,
            stepTitle = stepTitle,
            settings = settings
        ) ?: return
        speakInternal(text, queueMode = TextToSpeech.QUEUE_ADD)
    }

    override fun narrateTaskCompletion(
        summary: String,
        taskVerified: Boolean,
        settings: ProviderSettings
    ) {
        val text = VoiceNarrationGate.buildCompletionUtterance(
            taskVerified = taskVerified,
            summary = summary,
            settings = settings
        ) ?: return
        speakInternal(text, queueMode = TextToSpeech.QUEUE_FLUSH)
    }

    override fun stopSpeaking() {
        runCatching { tts?.stop() }
        _isSpeaking.value = false
    }

    override fun shutdown() {
        stopSpeaking()
        runCatching { tts?.shutdown() }
        tts = null
        _isReady.value = false
    }

    private fun speakInternal(text: String, queueMode: Int) {
        val engine = tts ?: return
        if (!_isReady.value) return
        val id = "nemo_tts_${utteranceCounter.incrementAndGet()}"
        val params = Bundle()
        _isSpeaking.value = true
        val res = runCatching { engine.speak(text, queueMode, params, id) }.getOrDefault(TextToSpeech.ERROR)
        if (res != TextToSpeech.SUCCESS) {
            _isSpeaking.value = false
        }
    }

    companion object {
        private const val TAG = "VoiceOutputController"
    }
}
