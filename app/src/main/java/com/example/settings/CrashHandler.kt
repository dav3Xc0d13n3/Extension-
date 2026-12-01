package com.example.settings

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object CrashHandler {
    private const val CRASH_FILE_NAME = "last_crash_report.txt"
    private const val CRASH_FLAG_NAME = "crash_recovery_pending.flag"
    private val installed = AtomicBoolean(false)

    fun install(context: Context, safeLogger: SafeLogger) {
        if (!installed.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val report = buildRedactedCrashReport(safeLogger, thread, throwable)
                File(appContext.filesDir, CRASH_FILE_NAME).writeText(report)
                File(appContext.filesDir, CRASH_FLAG_NAME).writeText(System.currentTimeMillis().toString())
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun buildRedactedCrashReport(
        safeLogger: SafeLogger,
        thread: Thread,
        throwable: Throwable
    ): String {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
        val raw = buildString {
            appendLine("NEMO AI Redacted Crash Report")
            appendLine("Timestamp: $ts")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android API: ${Build.VERSION.SDK_INT}")
            appendLine("Thread: ${thread.name}")
            appendLine("Exception: ${throwable::class.java.name}: ${throwable.message.orEmpty()}")
            appendLine("--- Stacktrace ---")
            append(throwable.stackTraceToString().take(8_000))
        }
        return safeLogger.redact(raw)
    }

    fun readLastCrashReport(context: Context): String? {
        val file = File(context.applicationContext.filesDir, CRASH_FILE_NAME)
        if (!file.exists()) return null
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun clearCrashReport(context: Context) {
        runCatching { File(context.applicationContext.filesDir, CRASH_FILE_NAME).delete() }
        runCatching { File(context.applicationContext.filesDir, CRASH_FLAG_NAME).delete() }
    }

    fun consumeCrashFlag(context: Context): Boolean {
        val flag = File(context.applicationContext.filesDir, CRASH_FLAG_NAME)
        val existed = flag.exists()
        if (existed) runCatching { flag.delete() }
        return existed
    }
}
