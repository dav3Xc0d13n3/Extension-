package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.agent.StreamingAgentState
import com.example.ai.ApiHealthState
import com.example.data.AgentTask
import com.example.data.RecoveryEvent
import com.example.data.StepStatus
import com.example.data.TaskEvent
import com.example.data.TaskStatus
import com.example.data.TaskStep
import com.example.ui.components.BudgetProgressRow
import com.example.ui.components.ConfirmationBanner
import com.example.ui.components.NemoCard
import com.example.ui.components.OfflineApiBanner
import com.example.ui.components.PhaseStepper
import com.example.ui.components.RaiseBudgetDialog
import com.example.ui.components.TaskStatusBadge
import com.example.ui.components.VoiceControlsRow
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
import com.example.voice.VoiceInputState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AgentScreen(
    allTasks: List<AgentTask>,
    selectedTask: AgentTask?,
    steps: List<TaskStep>,
    events: List<TaskEvent>,
    recoveryEvents: List<RecoveryEvent>,
    streamingState: StreamingAgentState,
    apiHealthState: ApiHealthState,
    isNetworkAvailable: Boolean,
    voiceEnabled: Boolean,
    voiceInputState: VoiceInputState,
    isTtsSpeaking: Boolean,
    onSelectTask: (Long) -> Unit,
    onPauseTask: (Long) -> Unit,
    onResumeTask: (Long) -> Unit,
    onRaiseBudgetAndResume: (Long, Int, Int, Int, Int) -> Unit,
    onStopTask: (Long) -> Unit,
    onConfirm: (Long, Boolean) -> Unit,
    onLaunchVoiceGoal: (String) -> Unit,
    onStartVoiceInput: ((String) -> Unit) -> Unit,
    onStopVoiceInput: () -> Unit,
    onStopSpeaking: () -> Unit,
    onClearVoiceError: () -> Unit,
    onClearCooldown: () -> Unit,
    onOpenSettings: () -> Unit,
    onApprovePlan: (taskId: Long, editedSteps: List<Pair<String, String>>) -> Unit = { _, _ -> },
    onCancelPlan: (Long) -> Unit = {},
    onExportTrace: (AgentTask, List<TaskStep>, List<TaskEvent>) -> String = { _, _, _ -> "" },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showRaiseBudgetFor by remember { mutableStateOf<AgentTask?>(null) }
    var showTraceView by remember { mutableStateOf(false) }
    var traceCopyFeedback by remember { mutableStateOf<String?>(null) }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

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
                    .widthIn(max = 600.dp)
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
                    "Launch a task from Home or speak a command below to start executing.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(16.dp))
                VoiceControlsRow(
                    voiceInputState = voiceInputState,
                    isTtsSpeaking = isTtsSpeaking,
                    voiceEnabled = voiceEnabled,
                    onMicClick = { onStartVoiceInput { transcript -> onLaunchVoiceGoal(transcript) } },
                    onStopListening = onStopVoiceInput,
                    onStopSpeaking = onStopSpeaking,
                    onClearVoiceError = onClearVoiceError
                )
            }
            return@Box
        }

        val isStreamingThisTask = streamingState.isStreaming && streamingState.activeTaskId == selectedTask.id
        val budgetExhausted = selectedTask.isBudgetExhausted || !selectedTask.budgetPauseReason.isNullOrBlank()

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpanded = maxWidth >= 840.dp

            if (isExpanded) {
                // Two-column tablet / desktop canonical layout
                Row(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        taskSelectorItem(allTasks, selectedTask, onSelectTask)
                        offlineBannerItem(apiHealthState, isNetworkAvailable, onClearCooldown, onOpenSettings)
                        headerCardItem(
                            selectedTask = selectedTask,
                            streamingState = streamingState,
                            isStreamingThisTask = isStreamingThisTask,
                            budgetExhausted = budgetExhausted,
                            onPauseTask = onPauseTask,
                            onResumeOrRaise = {
                                if (budgetExhausted) showRaiseBudgetFor = selectedTask else onResumeTask(selectedTask.id)
                            },
                            onStopTask = onStopTask
                        )
                        voiceCardItem(
                            voiceEnabled = voiceEnabled,
                            voiceInputState = voiceInputState,
                            isTtsSpeaking = isTtsSpeaking,
                            onLaunchVoiceGoal = onLaunchVoiceGoal,
                            onStartVoiceInput = onStartVoiceInput,
                            onStopVoiceInput = onStopVoiceInput,
                            onStopSpeaking = onStopSpeaking,
                            onClearVoiceError = onClearVoiceError
                        )
                        if (selectedTask.status == TaskStatus.WAITING_FOR_USER) {
                            item {
                                if (selectedTask.planApprovalPending) {
                                    PlanPreviewCard(
                                        task = selectedTask,
                                        steps = steps,
                                        onApprovePlan = { edited -> onApprovePlan(selectedTask.id, edited) },
                                        onCancelPlan = { onCancelPlan(selectedTask.id) }
                                    )
                                } else {
                                    ConfirmationBanner(
                                        task = selectedTask,
                                        onApprove = { onConfirm(selectedTask.id, true) },
                                        onDeny = { onConfirm(selectedTask.id, false) }
                                    )
                                }
                            }
                        }
                        if (budgetExhausted && selectedTask.status == TaskStatus.PAUSED) {
                            item {
                                RaiseBudgetCard(
                                    task = selectedTask,
                                    onRaiseClick = { showRaiseBudgetFor = selectedTask }
                                )
                            }
                        }
                        streamingAndOutputItem(selectedTask, streamingState, isStreamingThisTask)
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        traceHeaderItem(
                            showTraceView = showTraceView,
                            traceCopyFeedback = traceCopyFeedback,
                            onSelectTraceMode = { showTraceView = it },
                            onCopyTrace = {
                                val trace = onExportTrace(selectedTask, steps, events)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("NEMO AI Trace #${selectedTask.id}", trace))
                                traceCopyFeedback = "Copied redacted execution trace to clipboard."
                            }
                        )
                        if (showTraceView) {
                            executionTraceItems(steps, timeFmt)
                        } else {
                            planStepsItem(steps)
                            recoveryEventsItems(recoveryEvents, timeFmt)
                            toolEventsItems(events, timeFmt)
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 720.dp)
                        .align(Alignment.TopCenter),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    taskSelectorItem(allTasks, selectedTask, onSelectTask)
                    offlineBannerItem(apiHealthState, isNetworkAvailable, onClearCooldown, onOpenSettings)
                    headerCardItem(
                        selectedTask = selectedTask,
                        streamingState = streamingState,
                        isStreamingThisTask = isStreamingThisTask,
                        budgetExhausted = budgetExhausted,
                        onPauseTask = onPauseTask,
                        onResumeOrRaise = {
                            if (budgetExhausted) showRaiseBudgetFor = selectedTask else onResumeTask(selectedTask.id)
                        },
                        onStopTask = onStopTask
                    )
                    voiceCardItem(
                        voiceEnabled = voiceEnabled,
                        voiceInputState = voiceInputState,
                        isTtsSpeaking = isTtsSpeaking,
                        onLaunchVoiceGoal = onLaunchVoiceGoal,
                        onStartVoiceInput = onStartVoiceInput,
                        onStopVoiceInput = onStopVoiceInput,
                        onStopSpeaking = onStopSpeaking,
                        onClearVoiceError = onClearVoiceError
                    )
                    if (selectedTask.status == TaskStatus.WAITING_FOR_USER) {
                        item {
                            if (selectedTask.planApprovalPending) {
                                PlanPreviewCard(
                                    task = selectedTask,
                                    steps = steps,
                                    onApprovePlan = { edited -> onApprovePlan(selectedTask.id, edited) },
                                    onCancelPlan = { onCancelPlan(selectedTask.id) }
                                )
                            } else {
                                ConfirmationBanner(
                                    task = selectedTask,
                                    onApprove = { onConfirm(selectedTask.id, true) },
                                    onDeny = { onConfirm(selectedTask.id, false) }
                                )
                            }
                        }
                    }
                    if (budgetExhausted && selectedTask.status == TaskStatus.PAUSED) {
                        item {
                            RaiseBudgetCard(
                                task = selectedTask,
                                onRaiseClick = { showRaiseBudgetFor = selectedTask }
                            )
                        }
                    }
                    streamingAndOutputItem(selectedTask, streamingState, isStreamingThisTask)
                    traceHeaderItem(
                        showTraceView = showTraceView,
                        traceCopyFeedback = traceCopyFeedback,
                        onSelectTraceMode = { showTraceView = it },
                        onCopyTrace = {
                            val trace = onExportTrace(selectedTask, steps, events)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("NEMO AI Trace #${selectedTask.id}", trace))
                            traceCopyFeedback = "Copied redacted execution trace to clipboard."
                        }
                    )
                    if (showTraceView) {
                        executionTraceItems(steps, timeFmt)
                    } else {
                        planStepsItem(steps)
                        recoveryEventsItems(recoveryEvents, timeFmt)
                        toolEventsItems(events, timeFmt)
                    }
                }
            }
        }
    }

    showRaiseBudgetFor?.let { task ->
        RaiseBudgetDialog(
            task = task,
            onDismiss = { showRaiseBudgetFor = null },
            onConfirmRaise = { req, tok, durSec, retries ->
                onRaiseBudgetAndResume(task.id, req, tok, durSec, retries)
            }
        )
    }
}

@Composable
private fun RaiseBudgetCard(
    task: AgentTask,
    onRaiseClick: () -> Unit
) {
    NemoCard(glowAccent = true) {
        Text(
            text = "Budget Limit Reached",
            style = MaterialTheme.typography.titleMedium,
            color = StatusWarning
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = task.budgetPauseReason ?: "This task reached a budget limit and requires raising its budget to continue.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onRaiseClick,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("agent_raise_budget_button"),
            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
        ) {
            Icon(Icons.Rounded.TrendingUp, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Raise Budget & Resume", fontWeight = FontWeight.Bold)
        }
    }
}

private fun LazyListScope.taskSelectorItem(
    allTasks: List<AgentTask>,
    selectedTask: AgentTask,
    onSelectTask: (Long) -> Unit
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
}

private fun LazyListScope.offlineBannerItem(
    apiHealthState: ApiHealthState,
    isNetworkAvailable: Boolean,
    onClearCooldown: () -> Unit,
    onOpenSettings: () -> Unit
) {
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
}

private fun LazyListScope.headerCardItem(
    selectedTask: AgentTask,
    streamingState: StreamingAgentState,
    isStreamingThisTask: Boolean,
    budgetExhausted: Boolean,
    onPauseTask: (Long) -> Unit,
    onResumeOrRaise: () -> Unit,
    onStopTask: (Long) -> Unit
) {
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
                            modifier = Modifier.size(48.dp).testTag("agent_pause_button")
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = "Pause task", tint = StatusWarning)
                        }
                    } else if (selectedTask.status == TaskStatus.PAUSED) {
                        IconButton(
                            onClick = onResumeOrRaise,
                            modifier = Modifier.size(48.dp).testTag("agent_resume_button")
                        ) {
                            Icon(
                                imageVector = if (budgetExhausted) Icons.Rounded.TrendingUp else Icons.Rounded.PlayArrow,
                                contentDescription = if (budgetExhausted) "Raise budget and resume" else "Resume task",
                                tint = NeonCyan
                            )
                        }
                    }
                    if (!selectedTask.status.isTerminal) {
                        IconButton(
                            onClick = { onStopTask(selectedTask.id) },
                            modifier = Modifier.size(48.dp).testTag("agent_stop_button")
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
                "Model: ${selectedTask.modelId} • Replans: ${selectedTask.replanCount}/${selectedTask.maxReplans}",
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
}

private fun LazyListScope.voiceCardItem(
    voiceEnabled: Boolean,
    voiceInputState: VoiceInputState,
    isTtsSpeaking: Boolean,
    onLaunchVoiceGoal: (String) -> Unit,
    onStartVoiceInput: ((String) -> Unit) -> Unit,
    onStopVoiceInput: () -> Unit,
    onStopSpeaking: () -> Unit,
    onClearVoiceError: () -> Unit
) {
    item {
        NemoCard {
            Text("Voice Control", style = MaterialTheme.typography.labelLarge, color = NeonCyan)
            Spacer(Modifier.height(6.dp))
            VoiceControlsRow(
                voiceInputState = voiceInputState,
                isTtsSpeaking = isTtsSpeaking,
                voiceEnabled = voiceEnabled,
                onMicClick = { onStartVoiceInput { transcript -> onLaunchVoiceGoal(transcript) } },
                onStopListening = onStopVoiceInput,
                onStopSpeaking = onStopSpeaking,
                onClearVoiceError = onClearVoiceError
            )
        }
    }
}

private fun LazyListScope.streamingAndOutputItem(
    selectedTask: AgentTask,
    streamingState: StreamingAgentState,
    isStreamingThisTask: Boolean
) {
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
}

private fun LazyListScope.planStepsItem(steps: List<TaskStep>) {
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
}

private fun LazyListScope.recoveryEventsItems(
    recoveryEvents: List<RecoveryEvent>,
    timeFmt: SimpleDateFormat
) {
    if (recoveryEvents.isNotEmpty()) {
        item {
            NemoCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HealthAndSafety,
                        contentDescription = "Recovery events",
                        tint = StatusWarning,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Recent Recovery Events (${recoveryEvents.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                }
                Spacer(Modifier.height(8.dp))
                recoveryEvents.take(10).forEach { ev ->
                    Surface(
                        color = CharcoalElevated.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, CharcoalBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .testTag("agent_recovery_event_item")
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${ev.failureType.name} -> ${ev.strategyUsed.name}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StatusWarning
                                )
                                Text(
                                    text = timeFmt.format(Date(ev.timestamp)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(ev.outcome, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            if (ev.details.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = ev.details,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.toolEventsItems(
    events: List<TaskEvent>,
    timeFmt: SimpleDateFormat
) {
    item {
        Text(
            text = "Tool-Call & Event Log (${events.size})",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            modifier = Modifier.padding(top = 4.dp)
        )
    }

    if (events.isEmpty()) {
        item {
            NemoCard {
                Text(
                    text = "No events logged yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
    } else {
        items(events, key = { it.id }) { event ->
            val accent: Color = when (event.eventType) {
                "TOOL_CALL" -> NeonCyan
                "TOOL_RESULT" -> ElectricVioletSoft
                "VERIFY" -> StatusSuccess
                "CHECKPOINT", "RESUME", "RECOVERY", "CONTEXT" -> ElectricVioletSoft
                "BUDGET", "RETRY", "CONFIRMATION", "RATE_LIMIT", "WATCHDOG" -> StatusWarning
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

@Composable
private fun PlanPreviewCard(
    task: AgentTask,
    steps: List<TaskStep>,
    onApprovePlan: (List<Pair<String, String>>) -> Unit,
    onCancelPlan: () -> Unit
) {
    val editableSteps = remember(task.id, steps.size) {
        mutableStateListOf<Pair<String, String>>().apply {
            steps.forEach { add(it.title to it.description) }
        }
    }

    NemoCard(glowAccent = true) {
        Text(
            text = "Plan Preview — Approval Required",
            style = MaterialTheme.typography.titleMedium,
            color = StatusWarning
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Review or edit the planned steps before NEMO AI executes any tools.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        editableSteps.forEachIndexed { idx, pair ->
            OutlinedTextField(
                value = pair.first,
                onValueChange = { newTitle -> editableSteps[idx] = newTitle to pair.second },
                label = { Text("Step ${idx + 1}") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .testTag("plan_preview_step_input_$idx")
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onCancelPlan,
                modifier = Modifier.weight(1f).height(48.dp).testTag("cancel_plan_button"),
                border = BorderStroke(1.dp, StatusError.copy(alpha = 0.7f))
            ) {
                Text("Cancel", color = StatusError)
            }
            Button(
                onClick = { onApprovePlan(editableSteps.toList()) },
                modifier = Modifier.weight(1f).height(48.dp).testTag("approve_plan_button"),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
            ) {
                Text("Approve & Run", fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun LazyListScope.traceHeaderItem(
    showTraceView: Boolean,
    traceCopyFeedback: String?,
    onSelectTraceMode: (Boolean) -> Unit,
    onCopyTrace: () -> Unit
) {
    item {
        NemoCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showTraceView,
                        onClick = { onSelectTraceMode(false) },
                        label = { Text("Plan & Logs") },
                        modifier = Modifier.testTag("agent_mode_plan_chip"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanContainer,
                            selectedLabelColor = NeonCyan
                        )
                    )
                    FilterChip(
                        selected = showTraceView,
                        onClick = { onSelectTraceMode(true) },
                        label = { Text("Execution Trace") },
                        modifier = Modifier.testTag("agent_mode_trace_chip"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanContainer,
                            selectedLabelColor = NeonCyan
                        )
                    )
                }
                OutlinedButton(
                    onClick = onCopyTrace,
                    modifier = Modifier.height(40.dp).testTag("copy_trace_button"),
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp), tint = NeonCyan)
                    Spacer(Modifier.width(4.dp))
                    Text("Copy Trace", color = NeonCyan, style = MaterialTheme.typography.labelMedium)
                }
            }
            traceCopyFeedback?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, color = StatusSuccess)
            }
        }
    }
}

private fun LazyListScope.executionTraceItems(
    steps: List<TaskStep>,
    timeFmt: SimpleDateFormat
) {
    if (steps.isEmpty()) {
        item {
            NemoCard {
                Text("No executed steps in trace yet.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
        }
        return
    }
    items(steps, key = { "trace_${it.id}_${it.stepIndex}" }) { step ->
        val badgeColor = when (step.outcomeState) {
            "VERIFIED", "EXECUTED" -> StatusSuccess
            "LAUNCHED" -> ElectricVioletSoft
            "FAILED" -> StatusError
            else -> TextMuted
        }
        Surface(
            color = CharcoalElevated.copy(alpha = 0.7f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, CharcoalBorder),
            modifier = Modifier.fillMaxWidth().testTag("trace_step_item")
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "#${step.stepIndex + 1} ${step.title}",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = step.outcomeState,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor
                    )
                }
                if (!step.toolName.isNullOrBlank()) {
                    Text(
                        text = "tool: ${step.toolName} (${step.status.name})",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCyan
                    )
                }
                if (step.redactedArgs.isNotBlank()) {
                    Text(
                        text = "args: ${step.redactedArgs}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = TextSecondary
                    )
                }
                if (!step.toolOutput.isNullOrBlank()) {
                    Text(
                        text = "result: ${step.toolOutput.take(360)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                step.completedAt?.let { doneMs ->
                    Text(
                        text = "completed: ${timeFmt.format(Date(doneMs))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
        }
    }
}

