package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AgentTask
import com.example.settings.ProviderSettings
import com.example.ui.components.AndroidServiceDisclaimerCard
import com.example.ui.components.BudgetProgressRow
import com.example.ui.components.NemoCard
import com.example.ui.components.TaskStatusBadge
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalElevated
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

@Composable
fun HomeScreen(
    settings: ProviderSettings,
    openTasks: List<AgentTask>,
    feedbackMessage: String?,
    onLaunchTask: (goal: String, maxReq: Int?, maxTok: Int?, maxDurSec: Int?) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAgent: (Long) -> Unit,
    onOpenTasks: () -> Unit,
    modifier: Modifier = Modifier
) {
    var goalInput by rememberSaveable { mutableStateOf("") }
    var showBudgetOverrides by rememberSaveable { mutableStateOf(false) }
    var maxReqInput by remember(settings.defaultMaxRequests) { mutableStateOf(settings.defaultMaxRequests.toString()) }
    var maxTokInput by remember(settings.defaultMaxTokens) { mutableStateOf(settings.defaultMaxTokens.toString()) }
    var maxDurInput by remember(settings.defaultMaxDurationSec) { mutableStateOf(settings.defaultMaxDurationSec.toString()) }

    val primaryTask = openTasks.firstOrNull()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        DeepObsidian,
                        CyanContainer.copy(alpha = 0.16f),
                        DeepObsidian
                    )
                )
            ),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "NEMO AI",
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Autonomous Android Agent • Stage 1",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Surface(
                        color = if (settings.isConfigured) CyanContainer else CharcoalElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (settings.isConfigured) NeonCyan.copy(alpha = 0.6f) else CharcoalBorder
                        ),
                        modifier = Modifier
                            .clickable(onClick = onOpenSettings)
                            .testTag("home_api_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (settings.isConfigured) StatusSuccess else StatusWarning)
                            )
                            Text(
                                text = if (settings.isConfigured) "NVIDIA READY" else "SETUP API",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (settings.isConfigured) NeonCyan else StatusWarning
                            )
                        }
                    }
                }
            }

            // Status Cards Row / Grid
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Card 1: API Connected Status
                    NemoCard(
                        modifier = Modifier
                            .clickable(onClick = onOpenSettings)
                            .testTag("status_card_api"),
                        glowAccent = !settings.isConfigured
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = "Provider connection status",
                                    tint = if (settings.isConfigured) NeonCyan else StatusWarning
                                )
                                Text(
                                    text = "NVIDIA Provider",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Open settings",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = when {
                                !settings.hasApiKey -> "API key not set. Tap to add your encrypted key in Settings."
                                settings.selectedModel.isBlank() -> "Key saved. Tap to run Test Connection & pick a model."
                                else -> "Model: ${settings.selectedModel}"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (settings.isConfigured) TextPrimary else TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = settings.baseUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Card 2: Active Task & Progress
                    NemoCard(
                        modifier = Modifier
                            .clickable {
                                if (primaryTask != null) onOpenAgent(primaryTask.id) else onOpenTasks()
                            }
                            .testTag("status_card_active_task"),
                        glowAccent = primaryTask != null
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Active Task & Progress",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            if (primaryTask != null) {
                                TaskStatusBadge(primaryTask.status)
                            } else {
                                Text(
                                    text = "IDLE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (primaryTask == null) {
                            Text(
                                text = "No active task running. Describe a goal below to launch NEMO AI.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        } else {
                            Text(
                                text = primaryTask.goal,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(8.dp))
                            val stepTotal = primaryTask.totalSteps.coerceAtLeast(1)
                            val progress = ((primaryTask.currentStepIndex + 1).toFloat() / stepTotal).coerceIn(0f, 1f)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Phase: ${primaryTask.currentPhase.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NeonCyan
                                )
                                Text(
                                    text = if (primaryTask.totalSteps > 0) {
                                        "Step ${primaryTask.currentStepIndex + 1} / ${primaryTask.totalSteps}"
                                    } else {
                                        "Planning..."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricVioletSoft
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { if (primaryTask.totalSteps > 0) progress else 0.15f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = NeonCyan,
                                trackColor = CharcoalElevated
                            )
                            Spacer(Modifier.height(10.dp))
                            BudgetProgressRow(primaryTask)
                        }
                    }
                }
            }

            // Task Input Field Card
            item {
                NemoCard(glowAccent = true) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "New agent task",
                            tint = ElectricVioletSoft
                        )
                        Text(
                            text = "New Autonomous Task",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = goalInput,
                        onValueChange = { goalInput = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("task_goal_input"),
                        label = { Text("Describe what NEMO AI should accomplish") },
                        placeholder = { Text("e.g., Open https://developer.android.com, wait 2s, save checkpoint, notify me") },
                        minLines = 3,
                        maxLines = 5,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeonCyan,
                            unfocusedBorderColor = CharcoalBorder,
                            focusedLabelColor = NeonCyan,
                            cursorColor = NeonCyan
                        )
                    )

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { showBudgetOverrides = !showBudgetOverrides },
                            modifier = Modifier.testTag("toggle_budget_overrides")
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (showBudgetOverrides) "Hide budgets" else "Task budgets")
                        }
                        Text(
                            text = "PLAN → EXEC → OBS → VERIFY → SAVE",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }

                    AnimatedVisibility(visible = showBudgetOverrides) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = maxReqInput,
                                onValueChange = { maxReqInput = it.filter(Char::isDigit) },
                                label = { Text("Max Req") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = maxTokInput,
                                onValueChange = { maxTokInput = it.filter(Char::isDigit) },
                                label = { Text("Max Tok") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = maxDurInput,
                                onValueChange = { maxDurInput = it.filter(Char::isDigit) },
                                label = { Text("Max Sec") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (!feedbackMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = feedbackMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusError
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            onLaunchTask(
                                goalInput,
                                maxReqInput.toIntOrNull(),
                                maxTokInput.toIntOrNull(),
                                maxDurInput.toIntOrNull()
                            )
                            if (goalInput.isNotBlank() && settings.isConfigured) {
                                goalInput = ""
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("launch_task_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan,
                            contentColor = DeepObsidian
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Run Autonomous Task", fontWeight = FontWeight.Bold)
                    }
                }
            }

            item {
                AndroidServiceDisclaimerCard()
            }
        }
    }
}
