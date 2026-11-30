package com.example.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.example.settings.SafeLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VoiceInputErrorType {
    NONE,
    PERMISSION_DENIED,
    NO_RECOGNIZER,
    NO_SPEECH,
    AUDIO_ERROR,
    NETWORK_ERROR,
    BUSY,
    UNKNOWN
}

data class VoiceInputState(
    val isListening: Boolean = false,
    val partialText: String = "",
    val errorType: VoiceInputErrorType = VoiceInputErrorType.NONE,
    val errorMessage: String? = null
)

interface VoiceInputController {
    val state: StateFlow<VoiceInputState>
    fun hasRecordPermission(): Boolean
    fun isRecognizerAvailable(): Boolean
    fun startListening(onResult: (String) -> Unit)
    fun stopListening()
    fun clearError()
    fun onPermissionDenied()
    fun destroy()
}

class AndroidSpeechInputController(
    context: Context,
    private val logger: SafeLogger
) : VoiceInputController {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var pendingCallback: ((String) -> Unit)? = null

    private val _state = MutableStateFlow(VoiceInputState())
    override val state: StateFlow<VoiceInputState> = _state.asStateFlow()

    override fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun isRecognizerAvailable(): Boolean {
        return runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)
    }

    override fun startListening(onResult: (String) -> Unit) {
        if (!hasRecordPermission()) {
            onPermissionDenied()
            return
        }
        if (!isRecognizerAvailable()) {
            _state.value = VoiceInputState(
                isListening = false,
                errorType = VoiceInputErrorType.NO_RECOGNIZER,
                errorMessage = "No speech recognizer is available on this device."
            )
            return
        }

        mainHandler.post {
            pendingCallback = onResult
            runCatching {
                if (recognizer == null) {
                    recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
                        setRecognitionListener(createListener())
                    }
                }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                _state.value = VoiceInputState(isListening = true, partialText = "")
                recognizer?.startListening(intent)
            }.onFailure { err ->
                logger.e(TAG, "Failed to start SpeechRecognizer", err)
                _state.value = VoiceInputState(
                    isListening = false,
                    errorType = VoiceInputErrorType.NO_RECOGNIZER,
                    errorMessage = "Unable to start speech recognizer: ${err.message ?: "unavailable"}"
                )
            }
        }
    }

    override fun stopListening() {
        mainHandler.post {
            runCatching { recognizer?.stopListening() }
            _state.value = _state.value.copy(isListening = false)
        }
    }

    override fun clearError() {
        _state.value = _state.value.copy(
            errorType = VoiceInputErrorType.NONE,
            errorMessage = null
        )
    }

    override fun onPermissionDenied() {
        _state.value = VoiceInputState(
            isListening = false,
            errorType = VoiceInputErrorType.PERMISSION_DENIED,
            errorMessage = "Microphone permission is required for voice input."
        )
    }

    override fun destroy() {
        mainHandler.post {
            runCatching { recognizer?.destroy() }
            recognizer = null
        }
    }

    private fun createListener(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.value = _state.value.copy(
                isListening = true,
                errorType = VoiceInputErrorType.NONE,
                errorMessage = null
            )
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            _state.value = _state.value.copy(isListening = false)
        }

        override fun onError(error: Int) {
            val (type, message) = mapSpeechError(error)
            logger.w(TAG, "SpeechRecognizer error ($error): $message")
            _state.value = VoiceInputState(
                isListening = false,
                partialText = _state.value.partialText,
                errorType = type,
                errorMessage = message
            )
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val transcript = matches?.firstOrNull()?.trim().orEmpty()
            if (transcript.isBlank()) {
                _state.value = VoiceInputState(
                    isListening = false,
                    errorType = VoiceInputErrorType.NO_SPEECH,
                    errorMessage = "No speech recognized. Please try speaking clearly again."
                )
            } else {
                _state.value = VoiceInputState(isListening = false, partialText = transcript)
                pendingCallback?.invoke(transcript)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val partial = matches?.firstOrNull()?.trim().orEmpty()
            if (partial.isNotBlank()) {
                _state.value = _state.value.copy(partialText = partial)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    companion object {
        private const val TAG = "VoiceInputController"

        fun mapSpeechError(errorCode: Int): Pair<VoiceInputErrorType, String> {
            return when (errorCode) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    VoiceInputErrorType.PERMISSION_DENIED to "Microphone permission denied."
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    VoiceInputErrorType.NO_SPEECH to "No speech detected. Tap mic and try again."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    VoiceInputErrorType.BUSY to "Speech recognizer is busy. Wait a moment and retry."
                SpeechRecognizer.ERROR_AUDIO ->
                    VoiceInputErrorType.AUDIO_ERROR to "Microphone audio capture failed."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    VoiceInputErrorType.NETWORK_ERROR to "Speech service network unavailable."
                else ->
                    VoiceInputErrorType.UNKNOWN to "Speech recognition failed (code $errorCode)."
            }
        }
    }
}
