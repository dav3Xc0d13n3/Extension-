package com.example.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.data.SpokenEvent
import com.example.data.SpokenEventDao
import com.example.settings.ProviderSettings
import com.example.settings.SafeLogger
import com.example.settings.VoiceNarrationMode
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object VoiceNarrationGate {
    fun buildProgressUtterance(
        hasActiveTask: Boolean,
        stepVerified: Boolean,
        stepTitle: String,
        settings: ProviderSettings,
        isAppInForeground: Boolean = true
    ): String? {
        if (!settings.voiceEnabled) return null
        if (settings.voiceFinalReportOnly) return null
        if (!settings.voiceProgressEnabled) return null
        if (settings.voiceNarrationMode != VoiceNarrationMode.PROGRESS_AND_COMPLETION) return null
        if (!hasActiveTask) return null
        if (!isAppInForeground && !settings.voiceSpeakInBackground) return null
        if (!stepVerified) return null
        val cleanTitle = stepTitle.trim()
        if (cleanTitle.isBlank()) return null
        return "Step verified: $cleanTitle"
    }

    fun buildCompletionUtterance(
        taskVerified: Boolean,
        summary: String,
        settings: ProviderSettings,
        hasActiveTask: Boolean = true,
        isAppInForeground: Boolean = true
    ): String? {
        if (!settings.voiceEnabled) return null
        if (settings.voiceNarrationMode == VoiceNarrationMode.OFF) return null
        if (!hasActiveTask) return null
        if (!isAppInForeground && !settings.voiceSpeakInBackground) return null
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
    fun narrateVerifiedStep(
        stepTitle: String,
        stepVerified: Boolean,
        settings: ProviderSettings,
        eventId: String? = null
    )
    fun narrateTaskCompletion(
        summary: String,
        taskVerified: Boolean,
        settings: ProviderSettings,
        eventId: String? = null
    )
    fun stopSpeaking()
    fun shutdown()
}

class AndroidVoiceOutputController(
    context: Context,
    private val logger: SafeLogger,
    private val spokenEventDao: SpokenEventDao? = null,
    private val isAppInForeground: () -> Boolean = { true },
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val enableEngine: Boolean = true,
    private val testSpeakSink: ((text: String, queueMode: Int, speechRate: Float) -> Unit)? = null
) : VoiceOutputController {

    private data class QueuedUtterance(
        val eventId: String?,
        val text: String,
        val queueMode: Int,
        val speechRate: Float,
        val done: CompletableDeferred<Unit> = CompletableDeferred()
    )

    private val appContext = context.applicationContext
    private val utteranceCounter = AtomicLong(0L)
    private val dedupeLock = Any()
    private val inMemorySpokenIds = LinkedHashSet<String>()
    private val recentTextsByTime = LinkedHashMap<String, Long>()
    private val processingMutex = Mutex()
    private val inFlightCompletions = ConcurrentLinkedQueue<CompletableDeferred<Unit>>()

    private val queueDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nemo-tts-queue").apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val queueScope = CoroutineScope(SupervisorJob() + queueDispatcher)
    private val queueChannel = Channel<QueuedUtterance>(Channel.UNLIMITED)

    @Volatile
    private var hasActiveTaskFlag = false

    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isReady = MutableStateFlow(!enableEngine && testSpeakSink != null)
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

        queueScope.launch {
            for (item in queueChannel) {
                processQueuedUtterance(item)
            }
        }
    }

    override fun setHasActiveTask(hasActiveTask: Boolean) {
        hasActiveTaskFlag = hasActiveTask
    }

    override fun narrateVerifiedStep(
        stepTitle: String,
        stepVerified: Boolean,
        settings: ProviderSettings,
        eventId: String?
    ) {
        val text = VoiceNarrationGate.buildProgressUtterance(
            hasActiveTask = hasActiveTaskFlag,
            stepVerified = stepVerified,
            stepTitle = stepTitle,
            settings = settings,
            isAppInForeground = isAppInForeground()
        ) ?: return
        enqueueWithDedupe(
            eventId = eventId,
            text = text,
            queueMode = TextToSpeech.QUEUE_ADD,
            speechRate = settings.voiceSpeechRate
        )
    }

    override fun narrateTaskCompletion(
        summary: String,
        taskVerified: Boolean,
        settings: ProviderSettings,
        eventId: String?
    ) {
        val text = VoiceNarrationGate.buildCompletionUtterance(
            taskVerified = taskVerified,
            summary = summary,
            settings = settings,
            hasActiveTask = hasActiveTaskFlag,
            isAppInForeground = isAppInForeground()
        ) ?: return
        enqueueWithDedupe(
            eventId = eventId,
            text = text,
            queueMode = TextToSpeech.QUEUE_FLUSH,
            speechRate = settings.voiceSpeechRate
        )
    }

    override fun stopSpeaking() {
        while (true) {
            val drained = queueChannel.tryReceive().getOrNull() ?: break
            drained.done.complete(Unit)
            inFlightCompletions.remove(drained.done)
        }
        runCatching { tts?.stop() }
        _isSpeaking.value = false
    }

    override fun shutdown() {
        stopSpeaking()
        inFlightCompletions.forEach { it.complete(Unit) }
        inFlightCompletions.clear()
        queueChannel.close()
        queueScope.cancel()
        runCatching { queueDispatcher.close() }
        runCatching { tts?.shutdown() }
        tts = null
        _isReady.value = false
    }

    /**
     * Synchronous deduplication + Room persistence helper (also useful in tests).
     */
    suspend fun processForTesting() {
        while (true) {
            val next = queueChannel.tryReceive().getOrNull() ?: break
            processQueuedUtterance(next)
        }
        while (true) {
            val pending = inFlightCompletions.toList()
            if (pending.isEmpty()) break
            pending.forEach { it.await() }
        }
    }

    private fun enqueueWithDedupe(
        eventId: String?,
        text: String,
        queueMode: Int,
        speechRate: Float
    ) {
        val normalized = text.trim()
        if (normalized.isEmpty()) return
        val now = nowMs()
        synchronized(dedupeLock) {
            if (eventId != null && inMemorySpokenIds.contains(eventId)) {
                return
            }
            val lastTextAt = recentTextsByTime[normalized]
            if (lastTextAt != null && (now - lastTextAt) < TEXT_DEDUPE_WINDOW_MS) {
                return
            }
            recentTextsByTime[normalized] = now
            // Prune stale entries
            val iter = recentTextsByTime.entries.iterator()
            while (iter.hasNext()) {
                if (now - iter.next().value > TEXT_DEDUPE_WINDOW_MS * 2) iter.remove()
            }
            if (eventId != null) {
                inMemorySpokenIds.add(eventId)
                if (inMemorySpokenIds.size > 500) {
                    inMemorySpokenIds.firstOrNull()?.let { inMemorySpokenIds.remove(it) }
                }
            }
        }
        val utterance = QueuedUtterance(
            eventId = eventId,
            text = normalized,
            queueMode = queueMode,
            speechRate = speechRate.coerceIn(0.5f, 2.0f)
        )
        inFlightCompletions.add(utterance.done)
        val sent = queueChannel.trySend(utterance)
        if (!sent.isSuccess) {
            utterance.done.complete(Unit)
            inFlightCompletions.remove(utterance.done)
        }
    }

    private suspend fun processQueuedUtterance(item: QueuedUtterance) {
        processingMutex.withLock {
            try {
                val eid = item.eventId
                val dao = spokenEventDao
                if (eid != null && dao != null) {
                    val alreadyInDb = runCatching { dao.exists(eid) }.getOrDefault(false)
                    if (alreadyInDb) {
                        return
                    }
                    runCatching {
                        dao.insert(
                            SpokenEvent(
                                eventId = eid,
                                textHash = sha256Short(item.text),
                                spokenAtMs = nowMs()
                            )
                        )
                    }
                }

                testSpeakSink?.let { sink ->
                    _isSpeaking.value = true
                    sink(item.text, item.queueMode, item.speechRate)
                    _isSpeaking.value = false
                    return
                }

                val engine = tts ?: return
                if (!_isReady.value) return
                val id = "nemo_tts_${utteranceCounter.incrementAndGet()}"
                val params = Bundle()
                _isSpeaking.value = true
                runCatching { engine.setSpeechRate(item.speechRate) }
                val res = runCatching { engine.speak(item.text, item.queueMode, params, id) }
                    .getOrDefault(TextToSpeech.ERROR)
                if (res != TextToSpeech.SUCCESS) {
                    _isSpeaking.value = false
                }
            } finally {
                item.done.complete(Unit)
                inFlightCompletions.remove(item.done)
            }
        }
    }

    private fun sha256Short(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "VoiceOutputController"
        const val TEXT_DEDUPE_WINDOW_MS = 10_000L
    }
}
