package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ai.ApiHealthState
import com.example.data.AgentTask
import com.example.data.TaskStatus
import com.example.ui.components.AndroidServiceDisclaimerCard
import com.example.ui.components.BudgetProgressRow
import com.example.ui.components.ConfirmationBanner
import com.example.ui.components.EmergencyStopButton
import com.example.ui.components.NemoCard
import com.example.ui.components.OfflineApiBanner
import com.example.ui.components.RaiseBudgetDialog
import com.example.ui.components.TaskStatusBadge
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricVioletSoft
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun TasksScreen(
    openTasks: List<AgentTask>,
    apiHealthState: ApiHealthState,
    isNetworkAvailable: Boolean,
    onInspectTask: (Long) -> Unit,
    onPauseTask: (Long) -> Unit,
    onResumeTask: (Long) -> Unit,
    onRaiseBudgetAndResume: (Long, Int, Int, Int, Int) -> Unit,
    onStopTask: (Long) -> Unit,
    onDeleteTask: (Long) -> Unit,
    onConfirm: (Long, Boolean) -> Unit,
    onClearCooldown: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit = {},
    onEmergencyStopAll: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var raiseBudgetTask by remember { mutableStateOf<AgentTask?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DeepObsidian),
        contentAlignment = Alignment.TopCenter
    ) {
        if (openTasks.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (apiHealthState != ApiHealthState.Available || !isNetworkAvailable) {
                    OfflineApiBanner(
                        apiHealthState = apiHealthState,
                        isNetworkAvailable = isNetworkAvailable,
                        onClearCooldown = onClearCooldown,
                        onOpenSettings = onOpenSettings
                    )
                    Spacer(Modifier.height(16.dp))
                }
                Icon(
                    imageVector = Icons.Rounded.Checklist,
                    contentDescription = "No active tasks",
                    tint = NeonCyan,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text("No Active or Paused Tasks", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Start a task on the Home screen to monitor live progress, pause, resume, or stop execution.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onOpenHistory,
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("View Task History")
                }
                Spacer(Modifier.height(20.dp))
                AndroidServiceDisclaimerCard()
            }
            return@Box
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Active & Paused Tasks (${openTasks.size})", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    OutlinedButton(onClick = onOpenHistory, modifier = Modifier.height(48.dp)) {
                        Text("History")
                    }
                }
            }

            if (apiHealthState != ApiHealthState.Available || !isNetworkAvailable) {
                item {
                    OfflineApiBanner(
                        apiHealthState = apiHealthState,
                        isNetworkAvailable = isNetworkAvailable,
                        onClearCooldown = onClearCooldown,
                        onOpenSettings = onOpenSettings
                    )
                }
            }

            item {
                EmergencyStopButton(onEmergencyStop = onEmergencyStopAll)
            }

            items(openTasks, key = { it.id }) { task ->
                val budgetExhausted = task.isBudgetExhausted || !task.budgetPauseReason.isNullOrBlank()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NemoCard(
                        glowAccent = task.status.isActive,
                        modifier = Modifier
                            .clickable { onInspectTask(task.id) }
                            .testTag("task_card_${task.id}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TaskStatusBadge(task.status)
                            Text(
                                text = "Task #${task.id} • ${task.currentPhase.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(task.goal, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (task.totalSteps > 0) {
                                "Step ${task.currentStepIndex + 1} of ${task.totalSteps} • ${task.modelId}"
                            } else {
                                "Initializing plan • ${task.modelId}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricVioletSoft
                        )
                        Spacer(Modifier.height(8.dp))
                        val progress = if (task.totalSteps > 0) {
                            ((task.currentStepIndex + 1).toFloat() / task.totalSteps).coerceIn(0f, 1f)
                        } else {
                            0.12f
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = NeonCyan,
                            trackColor = CharcoalElevated
                        )
                        Spacer(Modifier.height(10.dp))
                        BudgetProgressRow(task)

                        task.rateLimitResumeAtMs?.let { resumeAt ->
                            val remSec = ((resumeAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Suspended for rate-limit cooldown (${remSec}s remaining)",
                                style = MaterialTheme.typography.labelMedium,
                                color = StatusWarning
                            )
                        }

                        (task.budgetPauseReason ?: task.errorMessage)?.let { msg ->
                            Spacer(Modifier.height(8.dp))
                            Text(msg, style = MaterialTheme.typography.bodyMedium, color = StatusWarning)
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (task.status.isActive) {
                                OutlinedButton(
                                    onClick = { onPauseTask(task.id) },
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("pause_task_${task.id}"),
                                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.7f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusWarning)
                                ) {
                                    Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Pause")
                                }
                            } else if (task.status == TaskStatus.PAUSED) {
                                Button(
                                    onClick = {
                                        if (budgetExhausted) {
                                            raiseBudgetTask = task
                                        } else {
                                            onResumeTask(task.id)
                                        }
                                    },
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("resume_task_${task.id}"),
                                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                                ) {
                                    Icon(
                                        imageVector = if (budgetExhausted) Icons.Rounded.TrendingUp else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (budgetExhausted) "Raise Budget" else "Resume")
                                }
                            }

                            OutlinedButton(
                                onClick = { onStopTask(task.id) },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("stop_task_${task.id}"),
                                border = BorderStroke(1.dp, StatusError.copy(alpha = 0.7f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusError)
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stop")
                            }

                            IconButton(
                                onClick = { onInspectTask(task.id) },
                                modifier = Modifier.size(48.dp).testTag("inspect_task_${task.id}")
                            ) {
                                Icon(Icons.Rounded.Terminal, contentDescription = "Inspect agent stream", tint = NeonCyan)
                            }

                            IconButton(
                                onClick = { onDeleteTask(task.id) },
                                modifier = Modifier.size(48.dp).testTag("delete_task_${task.id}")
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete task", tint = TextSecondary)
                            }
                        }
                    }

                    if (task.status == TaskStatus.WAITING_FOR_USER) {
                        ConfirmationBanner(
                            task = task,
                            onApprove = { onConfirm(task.id, true) },
                            onDeny = { onConfirm(task.id, false) }
                        )
                    }
                }
            }

            item {
                AndroidServiceDisclaimerCard()
            }
        }
    }

    raiseBudgetTask?.let { task ->
        RaiseBudgetDialog(
            task = task,
            onDismiss = { raiseBudgetTask = null },
            onConfirmRaise = { req, tok, durSec, retries ->
                onRaiseBudgetAndResume(task.id, req, tok, durSec, retries)
            }
        )
    }
}
