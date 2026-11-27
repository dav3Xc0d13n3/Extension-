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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AgentTask
import com.example.data.StepPhase
import com.example.data.TaskStatus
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
                text = status.name.replace('_', ' '),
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
                text = "Active tasks run in an Android Foreground Service with Pause/Stop controls. Android's OS battery optimizer or memory pressure may still kill the service in the background; NEMO AI persists checkpoints in Room so tasks resume from their last checkpoint.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
    }
}
