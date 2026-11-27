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

fun interface AgentNotificationSink {
    fun showAlertNotification(taskId: Long, title: String, message: String)
}

class AgentNotificationHelper(
    private val context: Context
) : AgentNotificationSink {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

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

            val alertsChannel = NotificationChannel(
                CHANNEL_ALERTS,
                context.getString(R.string.notification_channel_alerts_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_alerts_desc)
            }

            notificationManager.createNotificationChannel(activeChannel)
            notificationManager.createNotificationChannel(alertsChannel)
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

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TASK_ID, taskId)
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            taskId.toInt(),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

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
            .addAction(
                android.R.drawable.ic_media_pause,
                context.getString(R.string.action_pause),
                pausePendingIntent
            )
            .addAction(
                android.R.drawable.ic_delete,
                context.getString(R.string.action_stop),
                stopPendingIntent
            )

        if (totalSteps > 0) {
            builder.setProgress(totalSteps, (currentStep + 1).coerceAtMost(totalSteps), false)
        } else {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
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

    override fun showAlertNotification(taskId: Long, title: String, message: String) {
        ensureChannels()
        if (!canPostNotifications()) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TASK_ID, taskId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            (taskId.toInt() * 100) + 7,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val alertId = ALERT_NOTIFICATION_BASE_ID + (taskId.toInt() % 500)
        NotificationManagerCompat.from(context).notify(alertId, notification)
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
        const val CHANNEL_ALERTS = "nemo_agent_alerts"
        const val FOREGROUND_NOTIFICATION_ID = 1001
        private const val ALERT_NOTIFICATION_BASE_ID = 2000
        const val EXTRA_OPEN_TASK_ID = "extra_open_task_id"
    }
}
