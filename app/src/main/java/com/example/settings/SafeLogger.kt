package com.example.settings

import android.util.Log
import java.util.concurrent.CopyOnWriteArraySet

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
        return sanitized
    }

    fun i(tag: String, message: String) {
        sink.write("I", tag, redact(message))
    }

    fun d(tag: String, message: String) {
        sink.write("D", tag, redact(message))
    }

    fun w(tag: String, message: String) {
        sink.write("W", tag, redact(message))
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        val detail = if (throwable != null) {
            val tMsg = throwable.message ?: throwable::class.java.simpleName
            "$message: $tMsg"
        } else {
            message
        }
        sink.write("E", tag, redact(detail))
    }

    companion object {
        private val BEARER_REGEX = Regex("Bearer\\s+[A-Za-z0-9._\\-]{6,}", RegexOption.IGNORE_CASE)
        private val NVAPI_REGEX = Regex("nvapi-[A-Za-z0-9_\\-]{8,}")
    }
}
