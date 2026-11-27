package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.agent.StreamingAgentState
import com.example.data.AgentTask
import com.example.data.StepStatus
import com.example.data.TaskEvent
import com.example.data.TaskStatus
import com.example.data.TaskStep
import com.example.ui.components.BudgetProgressRow
import com.example.ui.components.ConfirmationBanner
import com.example.ui.components.NemoCard
import com.example.ui.components.PhaseStepper
import com.example.ui.components.TaskStatusBadge
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricVioletSoft
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AgentScreen(
    allTasks: List<AgentTask>,
    selectedTask: AgentTask?,
    steps: List<TaskStep>,
    events: List<TaskEvent>,
    streamingState: StreamingAgentState,
    onSelectTask: (Long) -> Unit,
    onPauseTask: (Long) -> Unit,
    onResumeTask: (Long) -> Unit,
    onStopTask: (Long) -> Unit,
    onConfirm: (Long, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DeepObsidian),
        contentAlignment = Alignment.TopCenter
    ) {
        if (selectedTask == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = "No agent task selected",
                    tint = NeonCyan,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text("No Agent Execution Yet", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Launch a task from Home to inspect live streaming output, plan steps, and tool calls.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
            return@Box
        }

        val isStreamingThisTask = streamingState.isStreaming && streamingState.activeTaskId == selectedTask.id
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (allTasks.size > 1) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(allTasks.take(8), key = { it.id }) { task ->
                            FilterChip(
                                selected = task.id == selectedTask.id,
                                onClick = { onSelectTask(task.id) },
                                label = {
                                    Text(
                                        "#${task.id}: ${task.goal.take(22)}",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CyanContainer,
                                    selectedLabelColor = NeonCyan
                                )
                            )
                        }
                    }
                }
            }

            // Header + Controls + Phase Stepper
            item {
                NemoCard(glowAccent = selectedTask.status.isActive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TaskStatusBadge(selectedTask.status)
                        Row {
                            if (selectedTask.status.isActive) {
                                IconButton(
                                    onClick = { onPauseTask(selectedTask.id) },
                                    modifier = Modifier.testTag("agent_pause_button")
                                ) {
                                    Icon(Icons.Rounded.Pause, contentDescription = "Pause task", tint = StatusWarning)
                                }
                            } else if (selectedTask.status == TaskStatus.PAUSED) {
                                IconButton(
                                    onClick = { onResumeTask(selectedTask.id) },
                                    modifier = Modifier.testTag("agent_resume_button")
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume task", tint = NeonCyan)
                                }
                            }
                            if (!selectedTask.status.isTerminal) {
                                IconButton(
                                    onClick = { onStopTask(selectedTask.id) },
                                    modifier = Modifier.testTag("agent_stop_button")
                                ) {
                                    Icon(Icons.Rounded.Stop, contentDescription = "Stop task", tint = StatusError)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(selectedTask.goal, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Model: ${selectedTask.modelId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(10.dp))
                    PhaseStepper(
                        currentPhase = if (isStreamingThisTask) streamingState.phase else selectedTask.currentPhase,
                        isActive = selectedTask.status.isActive
                    )
                    Spacer(Modifier.height(10.dp))
                    BudgetProgressRow(selectedTask)
                }
            }

            if (selectedTask.status == TaskStatus.WAITING_FOR_USER) {
                item {
                    ConfirmationBanner(
                        task = selectedTask,
                        onApprove = { onConfirm(selectedTask.id, true) },
                        onDeny = { onConfirm(selectedTask.id, false) }
                    )
                }
            }

            // Streaming Output Card
            if (isStreamingThisTask || !selectedTask.errorMessage.isNullOrBlank() || !selectedTask.resultSummary.isNullOrBlank()) {
                item {
                    NemoCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Code, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                            Text(
                                text = when {
                                    isStreamingThisTask -> "Streaming (${streamingState.phase.name})"
                                    selectedTask.status == TaskStatus.COMPLETED -> "Verified Output"
                                    else -> "Agent Status"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                        }
                        if (isStreamingThisTask) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(3.dp),
                                color = NeonCyan,
                                trackColor = CharcoalElevated
                            )
                            streamingState.activeToolName?.let { tool ->
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Calling tool: $tool",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ElectricVioletSoft
                                )
                            }
                            streamingState.statusBanner?.let { banner ->
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = banner,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = StatusWarning
                                )
                            }
                            if (streamingState.streamingText.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = streamingState.streamingText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    modifier = Modifier.testTag("streaming_chat_text")
                                )
                            }
                        }
                        selectedTask.resultSummary?.let { summary ->
                            Spacer(Modifier.height(8.dp))
                            Text(summary, style = MaterialTheme.typography.bodyLarge, color = StatusSuccess)
                            selectedTask.verificationNotes?.let { notes ->
                                Spacer(Modifier.height(4.dp))
                                Text("Verified: $notes", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                            }
                        }
                        selectedTask.errorMessage?.takeIf { selectedTask.status == TaskStatus.FAILED || selectedTask.status == TaskStatus.PAUSED }?.let { err ->
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (selectedTask.status == TaskStatus.FAILED) StatusError else StatusWarning
                            )
                        }
                    }
                }
            }

            // Up-front Plan Steps
            if (steps.isNotEmpty()) {
                item {
                    NemoCard {
                        Text("Execution Plan", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        steps.forEach { step ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val iconTint = when (step.status) {
                                    StepStatus.COMPLETED -> StatusSuccess
                                    StepStatus.RUNNING -> NeonCyan
                                    StepStatus.FAILED -> StatusError
                                    else -> TextMuted
                                }
                                Icon(
                                    imageVector = if (step.status == StepStatus.COMPLETED) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.RadioButtonUnchecked
                                    },
                                    contentDescription = step.status.name,
                                    tint = iconTint,
                                    modifier = Modifier.size(16.dp).padding(top = 2.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${step.stepIndex + 1}. ${step.title}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary
                                    )
                                    if (step.toolName != null) {
                                        Text(
                                            text = "tool: ${step.toolName} • ${step.status.name}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ElectricVioletSoft
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Tool-Call & Event Log
            item {
                Text(
                    text = "Tool-Call & Event Log (${events.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            items(events, key = { it.id }) { event ->
                val accent: Color = when (event.eventType) {
                    "TOOL_CALL" -> NeonCyan
                    "TOOL_RESULT" -> ElectricVioletSoft
                    "VERIFY" -> StatusSuccess
                    "CHECKPOINT", "RESUME", "RECOVERY" -> ElectricVioletSoft
                    "BUDGET", "RETRY", "CONFIRMATION" -> StatusWarning
                    "ERROR" -> StatusError
                    else -> TextSecondary
                }
                Surface(
                    color = CharcoalElevated.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CharcoalBorder),
                    modifier = Modifier.fillMaxWidth().testTag("event_log_item")
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "[${event.eventType}] ${event.title}",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = timeFmt.format(Date(event.timestamp)),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        if (event.detail.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = event.detail,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}
