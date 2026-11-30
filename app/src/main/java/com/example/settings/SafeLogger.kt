package com.example.settings

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LogEntry(
    val timestampMs: Long,
    val level: String,
    val tag: String,
    val message: String
)

fun interface LogSink {
    fun write(level: String, tag: String, message: String)
}

object AndroidLogSink : LogSink {
    override fun write(level: String, tag: String, message: String) {
        when (level) {
            "E" -> Log.e(tag, message)
            "W" -> Log.w(tag, message)
            "D" -> Log.d(tag, message)
            else -> Log.i(tag, message)
        }
    }
}

class SafeLogger(
    private val sink: LogSink = AndroidLogSink
) {
    private val secrets = CopyOnWriteArraySet<String>()
    private val lock = Any()
    private val ringBuffer = ArrayDeque<LogEntry>(MAX_BUFFERED_LOGS)
    private val _recentLogs = MutableStateFlow<List<LogEntry>>(emptyList())
    val recentLogs: StateFlow<List<LogEntry>> = _recentLogs.asStateFlow()

    fun registerSecret(secret: String?) {
        if (!secret.isNullOrBlank() && secret.length >= 4) {
            secrets.add(secret)
        }
    }

    fun clearSecrets() {
        secrets.clear()
    }

    fun redact(input: String): String {
        var sanitized = input
        for (secret in secrets) {
            if (secret.isNotEmpty()) {
                sanitized = sanitized.replace(secret, "[REDACTED]")
            }
        }
        sanitized = BEARER_REGEX.replace(sanitized) { "Bearer [REDACTED]" }
        sanitized = NVAPI_REGEX.replace(sanitized) { "[REDACTED_KEY]" }
        sanitized = COOKIE_HEADER_REGEX.replace(sanitized) { match ->
            "${match.groupValues[1]}: [REDACTED_COOKIE]"
        }
        sanitized = COOKIE_PAIR_REGEX.replace(sanitized) { match ->
            "${match.groupValues[1]}=[REDACTED_COOKIE]"
        }
        return sanitized
    }

    private fun record(level: String, tag: String, rawMessage: String) {
        val redacted = redact(rawMessage)
        sink.write(level, tag, redacted)
        synchronized(lock) {
            if (ringBuffer.size >= MAX_BUFFERED_LOGS) {
                ringBuffer.removeFirst()
            }
            ringBuffer.addLast(
                LogEntry(
                    timestampMs = System.currentTimeMillis(),
                    level = level,
                    tag = tag,
                    message = redacted
                )
            )
            _recentLogs.value = ringBuffer.toList()
        }
    }

    fun exportRedactedLogs(headerLines: List<String> = emptyList()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val entries = synchronized(lock) { ringBuffer.toList() }
        return buildString {
            headerLines.forEach { appendLine(redact(it)) }
            if (headerLines.isNotEmpty()) appendLine("---")
            entries.forEach { entry ->
                appendLine("${fmt.format(Date(entry.timestampMs))} [${entry.level}/${entry.tag}] ${redact(entry.message)}")
            }
        }.trimEnd()
    }

    fun clearBufferedLogs() {
        synchronized(lock) {
            ringBuffer.clear()
            _recentLogs.value = emptyList()
        }
    }

    fun i(tag: String, message: String) {
        record("I", tag, message)
    }

    fun d(tag: String, message: String) {
        record("D", tag, message)
    }

    fun w(tag: String, message: String) {
        record("W", tag, message)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        val detail = if (throwable != null) {
            val tMsg = throwable.message ?: throwable::class.java.simpleName
            "$message: $tMsg"
        } else {
            message
        }
        record("E", tag, detail)
    }

    companion object {
        private const val MAX_BUFFERED_LOGS = 250
        private val BEARER_REGEX = Regex("Bearer\\s+[A-Za-z0-9._\\-]{6,}", RegexOption.IGNORE_CASE)
        private val NVAPI_REGEX = Regex("nvapi-[A-Za-z0-9_\\-]{8,}")
        private val COOKIE_HEADER_REGEX = Regex(
            "(Set-Cookie|Cookie|X-Auth-Token|Authorization)\\s*:\\s*[^\\r\\n]+",
            RegexOption.IGNORE_CASE
        )
        private val COOKIE_PAIR_REGEX = Regex(
            "\\b(JSESSIONID|PHPSESSID|csrftoken|session_id|sessionid|session|sid|auth_token|access_token|refresh_token)=([^;\\s&]+)",
            RegexOption.IGNORE_CASE
        )
    }
}
