package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.StepPhase
import com.example.data.TaskStatus
import com.example.settings.ProviderSettings

fun interface AgentNotificationSink {
    fun showAlertNotification(taskId: Long, title: String, message: String)

    fun showAttentionNotification(
        taskId: Long,
        title: String,
        message: String,
        withApproveDenyActions: Boolean
    ) {
        showAlertNotification(taskId, title, message)
    }

    fun showResultNotification(
        taskId: Long,
        title: String,
        message: String,
        isSuccess: Boolean
    ) {
        showAlertNotification(taskId, title, message)
    }

    fun showMonitoringNotification(
        sessionId: Long,
        title: String,
        message: String
    ) {
        showAlertNotification(sessionId, title, message)
    }
}

class AgentNotificationHelper(
    private val context: Context,
    private val settingsProvider: (() -> ProviderSettings)? = null
) : AgentNotificationSink {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun currentSettings(): ProviderSettings? = settingsProvider?.invoke()

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val activeChannel = NotificationChannel(
                CHANNEL_ACTIVE,
                context.getString(R.string.notification_channel_active_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notification_channel_active_desc)
                setShowBadge(false)
            }

            val attentionChannel = NotificationChannel(
                CHANNEL_ATTENTION,
                context.getString(R.string.notification_channel_attention_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notification_channel_attention_desc)
            }

            val resultsChannel = NotificationChannel(
                CHANNEL_RESULTS,
                context.getString(R.string.notification_channel_results_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_results_desc)
            }

            val monitoringChannel = NotificationChannel(
                CHANNEL_MONITORING,
                context.getString(R.string.notification_channel_monitoring_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_monitoring_desc)
            }

            notificationManager.createNotificationChannel(activeChannel)
            notificationManager.createNotificationChannel(attentionChannel)
            notificationManager.createNotificationChannel(resultsChannel)
            notificationManager.createNotificationChannel(monitoringChannel)
        }
    }

    fun buildActiveTaskNotification(
        taskId: Long,
        goal: String,
        status: TaskStatus,
        phase: StepPhase,
        currentStep: Int,
        totalSteps: Int,
        detail: String
    ): Notification {
        ensureChannels()

        val openPendingIntent = buildOpenTaskPendingIntent(taskId, requestCode = taskId.toInt())

        val pauseOrResumeAction = if (status == TaskStatus.PAUSED) {
            val resumeIntent = Intent(context, AgentForegroundService::class.java).apply {
                action = AgentForegroundService.ACTION_RESUME_TASK
                putExtra(AgentForegroundService.EXTRA_TASK_ID, taskId)
            }
            val resumePendingIntent = PendingIntent.getService(
                context,
                (taskId.toInt() * 10) + 1,
                resumeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            NotificationCompat.Action.Builder(
                android.R.drawable.ic_media_play,
                context.getString(R.string.action_resume),
                resumePendingIntent
            ).build()
        } else {
            val pauseIntent = Intent(context, AgentForegroundService::class.java).apply {
                action = AgentForegroundService.ACTION_PAUSE_TASK
                putExtra(AgentForegroundService.EXTRA_TASK_ID, taskId)
            }
            val pausePendingIntent = PendingIntent.getService(
                context,
                (taskId.toInt() * 10) + 1,
                pauseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            NotificationCompat.Action.Builder(
                android.R.drawable.ic_media_pause,
                context.getString(R.string.action_pause),
                pausePendingIntent
            ).build()
        }

        val stopIntent = Intent(context, AgentForegroundService::class.java).apply {
            action = AgentForegroundService.ACTION_STOP_TASK
            putExtra(AgentForegroundService.EXTRA_TASK_ID, taskId)
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            (taskId.toInt() * 10) + 2,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val emergencyIntent = Intent(context, AgentForegroundService::class.java).apply {
            action = AgentForegroundService.ACTION_EMERGENCY_STOP_ALL
        }
        val emergencyPendingIntent = PendingIntent.getService(
            context,
            9999,
            emergencyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stepText = if (totalSteps > 0) "Step ${currentStep + 1}/$totalSteps • " else ""
        val contentTitle = "NEMO AI • ${phase.name} (${status.name})"
        val contentText = "$stepText${detail.ifBlank { goal.take(80) }}"

        val builder = NotificationCompat.Builder(context, CHANNEL_ACTIVE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$goal\n$stepText$detail"))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPendingIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(pauseOrResumeAction)
            .addAction(
                android.R.drawable.ic_delete,
                context.getString(R.string.action_stop),
                stopPendingIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.action_emergency_stop),
                emergencyPendingIntent
            )

        if (totalSteps > 0) {
            builder.setProgress(totalSteps, (currentStep + 1).coerceAtMost(totalSteps), false)
        } else {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
    }

    fun buildCompanionAliveNotification(statusLabel: String, port: Int): Notification {
        ensureChannels()
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            9901,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val emergencyIntent = Intent(context, AgentForegroundService::class.java).apply {
            action = AgentForegroundService.ACTION_EMERGENCY_STOP_ALL
        }
        val emergencyPending = PendingIntent.getService(
            context,
            9999,
            emergencyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_ACTIVE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("NEMO AI Companion Active")
            .setContentText("$statusLabel • 127.0.0.1:$port")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.action_emergency_stop),
                emergencyPending
            )
            .build()
    }

    fun updateActiveNotification(
        taskId: Long,
        goal: String,
        status: TaskStatus,
        phase: StepPhase,
        currentStep: Int,
        totalSteps: Int,
        detail: String
    ) {
        if (!canPostNotifications()) return
        val notification = buildActiveTaskNotification(
            taskId = taskId,
            goal = goal,
            status = status,
            phase = phase,
            currentStep = currentStep,
            totalSteps = totalSteps,
            detail = detail
        )
        NotificationManagerCompat.from(context).notify(FOREGROUND_NOTIFICATION_ID, notification)
    }

    override fun showAttentionNotification(
        taskId: Long,
        title: String,
        message: String,
        withApproveDenyActions: Boolean
    ) {
        val prefs = currentSettings()
        if (prefs != null && (!prefs.notificationsEnabled || !prefs.notifyAttentionAlerts)) return
        ensureChannels()
        if (!canPostNotifications()) return

        val openPending = buildOpenTaskPendingIntent(taskId, (taskId.toInt() * 100) + 11)
        val builder = NotificationCompat.Builder(context, CHANNEL_ATTENTION)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(
                android.R.drawable.ic_menu_view,
                context.getString(R.string.action_open_task),
                openPending
            )

        if (withApproveDenyActions && taskId > 0L) {
            val approveIntent = Intent(context, AgentForegroundService::class.java).apply {
                action = AgentForegroundService.ACTION_APPROVE_CONFIRMATION
                putExtra(AgentForegroundService.EXTRA_TASK_ID, taskId)
            }
            val approvePending = PendingIntent.getService(
                context,
                (taskId.toInt() * 100) + 12,
                approveIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val denyIntent = Intent(context, AgentForegroundService::class.java).apply {
                action = AgentForegroundService.ACTION_DENY_CONFIRMATION
                putExtra(AgentForegroundService.EXTRA_TASK_ID, taskId)
            }
            val denyPending = PendingIntent.getService(
                context,
                (taskId.toInt() * 100) + 13,
                denyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_input_add, context.getString(R.string.action_approve), approvePending)
            builder.addAction(android.R.drawable.ic_delete, context.getString(R.string.action_deny), denyPending)
        } else if (taskId > 0L) {
            val stopIntent = Intent(context, AgentForegroundService::class.java).apply {
                action = AgentForegroundService.ACTION_STOP_TASK
                putExtra(AgentForegroundService.EXTRA_TASK_ID, taskId)
            }
            val stopPending = PendingIntent.getService(
                context,
                (taskId.toInt() * 100) + 14,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_delete, context.getString(R.string.action_stop), stopPending)
        }

        val notifId = ATTENTION_NOTIFICATION_BASE_ID + (taskId.toInt() % 500)
        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    override fun showResultNotification(
        taskId: Long,
        title: String,
        message: String,
        isSuccess: Boolean
    ) {
        val prefs = currentSettings()
        if (prefs != null && (!prefs.notificationsEnabled || !prefs.notifyCompletionAlerts)) return
        ensureChannels()
        if (!canPostNotifications()) return

        val openPending = buildOpenTaskPendingIntent(taskId, (taskId.toInt() * 100) + 21)
        val notification = NotificationCompat.Builder(context, CHANNEL_RESULTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(
                android.R.drawable.ic_menu_view,
                context.getString(R.string.action_open_task),
                openPending
            )
            .build()

        val notifId = RESULT_NOTIFICATION_BASE_ID + (taskId.toInt() % 500)
        NotificationManagerCompat.from(context).notify(notifId, notification)
    }

    override fun showMonitoringNotification(
        sessionId: Long,
        title: String,
        message: String
    ) {
        val prefs = currentSettings()
        if (prefs != null && (!prefs.notificationsEnabled || !prefs.notifyMonitoringAlerts)) return
        ensureChannels()
        if (!canPostNotifications()) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_SESSIONS, true)
        }
        val openPending = PendingIntent.getActivity(
            context,
            (sessionId.toInt() * 100) + 31,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopSessionIntent = Intent(context, AgentForegroundService::class.java).apply {
            action = AgentForegroundService.ACTION_STOP_SESSION
            putExtra(AgentForegroundService.EXTRA_SESSION_ID, sessionId)
        }
        val stopPending = PendingIntent.getService(
            context,
            (sessionId.toInt() * 100) + 32,
            stopSessionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_MONITORING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_delete, context.getString(R.string.action_stop), stopPending)
            .build()

        val notifId = MONITORING_NOTIFICATION_BASE_ID + (sessionId.toInt() % 500)
        NotificationManagerCompat.from(context).notify(notifId, notification)
    }

    override fun showAlertNotification(taskId: Long, title: String, message: String) {
        val lower = title.lowercase()
        when {
            lower.contains("confirm") || lower.contains("permission") || lower.contains("login") || lower.contains("attention") ->
                showAttentionNotification(taskId, title, message, withApproveDenyActions = lower.contains("confirm"))
            lower.contains("completed") || lower.contains("failed") || lower.contains("budget") ->
                showResultNotification(taskId, title, message, isSuccess = lower.contains("completed"))
            lower.contains("session") || lower.contains("reconnect") || lower.contains("unsaved") ->
                showMonitoringNotification(taskId, title, message)
            else ->
                showAttentionNotification(taskId, title, message, withApproveDenyActions = false)
        }
    }

    private fun buildOpenTaskPendingIntent(taskId: Long, requestCode: Int): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TASK_ID, taskId)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    companion object {
        const val CHANNEL_ACTIVE = "nemo_agent_active"
        const val CHANNEL_ATTENTION = "nemo_agent_attention"
        const val CHANNEL_RESULTS = "nemo_agent_results"
        const val CHANNEL_MONITORING = "nemo_agent_monitoring"
        const val FOREGROUND_NOTIFICATION_ID = 1001
        private const val ATTENTION_NOTIFICATION_BASE_ID = 2000
        private const val RESULT_NOTIFICATION_BASE_ID = 3000
        private const val MONITORING_NOTIFICATION_BASE_ID = 4000
        const val EXTRA_OPEN_TASK_ID = "extra_open_task_id"
        const val EXTRA_OPEN_SESSIONS = "extra_open_sessions"
    }
}
