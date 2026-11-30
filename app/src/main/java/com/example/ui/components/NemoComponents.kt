package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Dangerous
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.ApiHealthState
import com.example.data.AgentTask
import com.example.data.SessionHealthState
import com.example.data.SessionStatus
import com.example.data.StepPhase
import com.example.data.TaskStatus
import com.example.voice.VoiceInputState
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElectricVioletSoft
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletContainer

@Composable
fun NemoCard(
    modifier: Modifier = Modifier,
    glowAccent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val borderBrush = if (glowAccent) {
        Brush.linearGradient(listOf(NeonCyan.copy(alpha = 0.6f), ElectricViolet.copy(alpha = 0.6f)))
    } else {
        Brush.linearGradient(listOf(CharcoalBorder, CharcoalBorder))
    }
    val bgBrush = if (glowAccent) {
        Brush.linearGradient(listOf(CharcoalSurface, CharcoalElevated.copy(alpha = 0.9f)))
    } else {
        Brush.linearGradient(listOf(CharcoalSurface, CharcoalSurface))
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(bgBrush)
            .border(width = 1.dp, brush = borderBrush, shape = MaterialTheme.shapes.medium)
            .padding(16.dp),
        content = content
    )
}

@Composable
fun TaskStatusBadge(status: TaskStatus, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        TaskStatus.RUNNING, TaskStatus.PLANNING -> CyanContainer to NeonCyan
        TaskStatus.RETRYING -> VioletContainer to ElectricVioletSoft
        TaskStatus.WAITING_FOR_USER -> Color(0xFF332308) to StatusWarning
        TaskStatus.PAUSED -> Color(0xFF2B220B) to StatusWarning
        TaskStatus.COMPLETED -> Color(0xFF0A2E23) to StatusSuccess
        TaskStatus.FAILED -> Color(0xFF351014) to StatusError
        TaskStatus.CANCELLED -> CharcoalElevated to TextSecondary
        TaskStatus.CREATED -> CharcoalElevated to TextPrimary
    }
    StatusPill(label = status.name.replace('_', ' '), bg = bg, fg = fg, modifier = modifier)
}

@Composable
fun SessionStatusBadge(status: SessionStatus, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        SessionStatus.MONITORING -> CyanContainer to NeonCyan
        SessionStatus.WAITING_FOR_USER -> Color(0xFF332308) to StatusWarning
        SessionStatus.PAUSED -> Color(0xFF2B220B) to StatusWarning
        SessionStatus.ERROR -> Color(0xFF351014) to StatusError
        SessionStatus.STOPPED, SessionStatus.IDLE -> CharcoalElevated to TextSecondary
    }
    StatusPill(label = status.name.replace('_', ' '), bg = bg, fg = fg, modifier = modifier)
}

@Composable
fun SessionHealthBadge(health: SessionHealthState, modifier: Modifier = Modifier) {
    val (bg, fg) = when (health) {
        SessionHealthState.HEALTHY -> Color(0xFF0A2E23) to StatusSuccess
        SessionHealthState.PAGE_LOADING -> CyanContainer to NeonCyan
        SessionHealthState.LOGIN_REQUIRED, SessionHealthState.UNSAVED_WORK_BLOCKED -> Color(0xFF332308) to StatusWarning
        SessionHealthState.NETWORK_UNAVAILABLE,
        SessionHealthState.PAGE_UNRESPONSIVE,
        SessionHealthState.HTTP_UNREACHABLE,
        SessionHealthState.PAGE_CRASHED -> Color(0xFF351014) to StatusError
        SessionHealthState.USER_CLOSED, SessionHealthState.UNKNOWN -> CharcoalElevated to TextSecondary
    }
    StatusPill(label = health.name.replace('_', ' '), bg = bg, fg = fg, modifier = modifier)
}

@Composable
fun StatusPill(
    label: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
fun PhaseStepper(currentPhase: StepPhase, isActive: Boolean, modifier: Modifier = Modifier) {
    val phases = StepPhase.entries
    val currentIndex = phases.indexOf(currentPhase)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        phases.forEachIndexed { idx, phase ->
            val reached = idx <= currentIndex
            val activeNow = idx == currentIndex && isActive
            val bg = when {
                activeNow -> CyanContainer
                reached -> VioletContainer.copy(alpha = 0.7f)
                else -> CharcoalElevated.copy(alpha = 0.5f)
            }
            val fg = when {
                activeNow -> NeonCyan
                reached -> ElectricVioletSoft
                else -> TextMuted
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .border(
                        1.dp,
                        if (activeNow) NeonCyan.copy(alpha = 0.7f) else CharcoalBorder,
                        RoundedCornerShape(8.dp)
                    )
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = phase.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun BudgetProgressRow(task: AgentTask, modifier: Modifier = Modifier) {
    val reqFraction = (task.usedRequests.toFloat() / task.maxRequests.coerceAtLeast(1)).coerceIn(0f, 1f)
    val tokFraction = (task.usedTokens.toFloat() / task.maxTokens.coerceAtLeast(1)).coerceIn(0f, 1f)
    val durSec = task.elapsedDurationMs / 1000L
    val maxDurSec = (task.maxDurationMs / 1000L).coerceAtLeast(1L)
    val durFraction = (durSec.toFloat() / maxDurSec).coerceIn(0f, 1f)
    val retryFraction = (task.usedRetries.toFloat() / task.maxRetries.coerceAtLeast(1)).coerceIn(0f, 1f)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BudgetMeter("REQ", "${task.usedRequests}/${task.maxRequests}", reqFraction, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            BudgetMeter("TOK", "${task.usedTokens}/${task.maxTokens}", tokFraction, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            BudgetMeter("TIME", "${durSec}s/${maxDurSec}s", durFraction, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            BudgetMeter("RETRY", "${task.usedRetries}/${task.maxRetries}", retryFraction, Modifier.weight(1f))
        }
    }
}

@Composable
private fun BudgetMeter(
    label: String,
    valueText: String,
    fraction: Float,
    modifier: Modifier = Modifier
) {
    val barColor = when {
        fraction >= 0.9f -> StatusWarning
        fraction >= 0.7f -> ElectricVioletSoft
        else -> NeonCyan
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            Text(
                valueText,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = barColor,
            trackColor = CharcoalElevated
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfirmationModalBottomSheet(
    task: AgentTask,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CharcoalSurface,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("confirmation_modal_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = "Confirmation required",
                    tint = StatusWarning
                )
                Text(
                    text = "ACTION CONFIRMATION (${task.pendingConfirmationRisk ?: "HIGH"} RISK)",
                    style = MaterialTheme.typography.labelLarge,
                    color = StatusWarning
                )
            }

            Text(
                text = task.pendingConfirmationPrompt ?: "Approve this agent action?",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )

            Surface(
                color = CharcoalElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CharcoalBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Planned Action Target",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCyan
                    )
                    Text(
                        text = task.pendingConfirmationAction ?: task.pendingConfirmationPrompt.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "Task #${task.id}: ${task.goal}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDeny,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("sheet_deny_confirmation_button"),
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusError)
                ) {
                    Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Deny", fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = onApprove,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("sheet_approve_confirmation_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Approve", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun ConfirmationBanner(
    task: AgentTask,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    modifier: Modifier = Modifier
) {
    NemoCard(modifier = modifier, glowAccent = true) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = "Confirmation required",
                tint = StatusWarning
            )
            Text(
                text = "USER CONFIRMATION REQUIRED (${task.pendingConfirmationRisk ?: "HIGH"})",
                style = MaterialTheme.typography.labelMedium,
                color = StatusWarning
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = task.pendingConfirmationPrompt ?: "Approve agent action?",
            style = MaterialTheme.typography.bodyLarge,
            color = TextPrimary
        )
        task.pendingConfirmationAction?.takeIf { it != task.pendingConfirmationPrompt }?.let { action ->
            Spacer(Modifier.height(4.dp))
            Text(
                text = action,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onDeny,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("deny_confirmation_button"),
                border = BorderStroke(1.dp, StatusError.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusError)
            ) {
                Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Deny", fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = onApprove,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("approve_confirmation_button"),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Approve", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun EmergencyStopButton(
    onEmergencyStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onEmergencyStop,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("emergency_stop_button"),
        colors = ButtonDefaults.buttonColors(
            containerColor = StatusError,
            contentColor = Color.White
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Icon(Icons.Rounded.Dangerous, contentDescription = "Emergency Stop")
        Spacer(Modifier.width(8.dp))
        Text("EMERGENCY STOP ALL TASKS & SESSIONS", fontWeight = FontWeight.Bold)
    }
}

@Composable
fun AndroidServiceDisclaimerCard(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = CharcoalSurface.copy(alpha = 0.85f),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, CharcoalBorder)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = "Foreground service reliability notice",
                tint = NeonCyan,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Active tasks and sessions run in an Android Foreground Service with WorkManager restore hooks. Android's OS battery optimizer or memory pressure may still kill the service in the background; NEMO AI persists checkpoints in Room so work can resume.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
    }
}

@Composable
fun SessionMonitoringDisclaimerCard(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = CharcoalSurface.copy(alpha = 0.85f),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, CharcoalBorder)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = "Session monitoring scope notice",
                tint = ElectricVioletSoft,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Session monitoring checks your local WebView session health without AI calls and reconnects (with capped retries) when dropped. It cannot keep a remote server online or bypass logins/CAPTCHAs.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
    }
}

@Composable
fun OfflineApiBanner(
    apiHealthState: ApiHealthState,
    isNetworkAvailable: Boolean,
    onClearCooldown: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (title, body) = when {
        !isNetworkAvailable -> "Network Offline — Local Mode Active" to
            "Internet connectivity is offline. Local website monitoring, history, usage logs, and diagnostics remain usable; AI execution will pause safely."
        apiHealthState is ApiHealthState.RateLimited -> "AI Rate Limit Cooldown Active" to
            "${apiHealthState.reason}. Local session monitoring and diagnostics remain usable."
        apiHealthState is ApiHealthState.Unavailable -> "AI API Unavailable" to
            "${apiHealthState.reason}. Local session monitoring and offline screens remain fully usable."
        else -> return
    }

    NemoCard(
        modifier = modifier.testTag("offline_api_banner"),
        glowAccent = false
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = "AI API status",
                tint = StatusWarning
            )
            Text(title, style = MaterialTheme.typography.titleMedium, color = StatusWarning)
        }
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (apiHealthState is ApiHealthState.RateLimited) {
                OutlinedButton(
                    onClick = onClearCooldown,
                    modifier = Modifier.height(48.dp).testTag("clear_cooldown_button"),
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.7f))
                ) {
                    Text("Reset Cooldown", color = StatusWarning)
                }
            }
            OutlinedButton(
                onClick = onOpenSettings,
                modifier = Modifier.height(48.dp),
                border = BorderStroke(1.dp, CharcoalBorder)
            ) {
                Text("Provider Settings", color = NeonCyan)
            }
        }
    }
}

@Composable
fun VoiceControlsRow(
    voiceInputState: VoiceInputState,
    isTtsSpeaking: Boolean,
    voiceEnabled: Boolean,
    onMicClick: () -> Unit,
    onStopListening: () -> Unit,
    onStopSpeaking: () -> Unit,
    onClearVoiceError: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    if (voiceInputState.isListening) onStopListening() else onMicClick()
                },
                enabled = voiceEnabled,
                modifier = Modifier.height(48.dp).testTag("voice_mic_button"),
                border = BorderStroke(
                    1.dp,
                    if (voiceInputState.isListening) StatusError else NeonCyan.copy(alpha = 0.6f)
                )
            ) {
                Icon(
                    imageVector = if (voiceInputState.isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = if (voiceInputState.isListening) "Stop voice input" else "Start voice input",
                    tint = if (voiceInputState.isListening) StatusError else NeonCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (voiceInputState.isListening) "Listening... Stop" else "Speak Goal",
                    color = if (voiceInputState.isListening) StatusError else NeonCyan
                )
            }

            if (isTtsSpeaking) {
                OutlinedButton(
                    onClick = onStopSpeaking,
                    modifier = Modifier.height(48.dp).testTag("voice_stop_speaking_button"),
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.7f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VolumeOff,
                        contentDescription = "Stop voice narration",
                        tint = StatusWarning,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Stop Speaking", color = StatusWarning)
                }
            }
        }

        if (voiceInputState.partialText.isNotBlank() && voiceInputState.isListening) {
            Text(
                text = "Heard: ${voiceInputState.partialText}",
                style = MaterialTheme.typography.labelSmall,
                color = NeonCyan
            )
        }

        voiceInputState.errorMessage?.let { err ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusError,
                    modifier = Modifier.weight(1f).testTag("voice_error_text")
                )
                TextButton(onClick = onClearVoiceError) {
                    Text("Dismiss", color = TextSecondary)
                }
            }
        }
    }
}

@Composable
fun RaiseBudgetDialog(
    task: AgentTask,
    onDismiss: () -> Unit,
    onConfirmRaise: (newMaxReq: Int, newMaxTok: Int, newMaxDurSec: Int, newMaxRetries: Int) -> Unit
) {
    val suggestedReq = maxOf(task.maxRequests + 10, task.usedRequests + 10)
    val suggestedTok = maxOf(task.maxTokens + 16_000, task.usedTokens + 16_000)
    val suggestedDurSec = maxOf((task.maxDurationMs / 1000L).toInt() + 180, (task.elapsedDurationMs / 1000L).toInt() + 180)
    val suggestedRetries = maxOf(task.maxRetries + 4, task.usedRetries + 4)

    var reqText by remember(task.id) { mutableStateOf(suggestedReq.toString()) }
    var tokText by remember(task.id) { mutableStateOf(suggestedTok.toString()) }
    var durText by remember(task.id) { mutableStateOf(suggestedDurSec.toString()) }
    var retriesText by remember(task.id) { mutableStateOf(suggestedRetries.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalSurface,
        title = { Text("Raise Budget & Resume Task #${task.id}", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = task.budgetPauseReason ?: "Budget limit reached. Raise limits above current usage to resume.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StatusWarning
                )
                OutlinedTextField(
                    value = reqText,
                    onValueChange = { reqText = it.filter(Char::isDigit) },
                    label = { Text("Max Requests (used: ${task.usedRequests})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("raise_budget_req_input")
                )
                OutlinedTextField(
                    value = tokText,
                    onValueChange = { tokText = it.filter(Char::isDigit) },
                    label = { Text("Max Tokens (used: ${task.usedTokens})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("raise_budget_tok_input")
                )
                OutlinedTextField(
                    value = durText,
                    onValueChange = { durText = it.filter(Char::isDigit) },
                    label = { Text("Max Duration Sec (used: ${task.elapsedDurationMs / 1000L}s)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("raise_budget_dur_input")
                )
                OutlinedTextField(
                    value = retriesText,
                    onValueChange = { retriesText = it.filter(Char::isDigit) },
                    label = { Text("Max Retries (used: ${task.usedRetries})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("raise_budget_retry_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmRaise(
                        reqText.toIntOrNull() ?: suggestedReq,
                        tokText.toIntOrNull() ?: suggestedTok,
                        durText.toIntOrNull() ?: suggestedDurSec,
                        retriesText.toIntOrNull() ?: suggestedRetries
                    )
                    onDismiss()
                },
                modifier = Modifier.testTag("confirm_raise_budget_button"),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
            ) {
                Text("Raise & Resume", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

