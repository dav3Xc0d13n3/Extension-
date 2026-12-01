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
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.ai.ApiHealthState
import com.example.data.AgentTask
import com.example.data.BrowserSession
import com.example.settings.ProviderSettings
import com.example.ui.components.AndroidServiceDisclaimerCard
import com.example.ui.components.BudgetProgressRow
import com.example.ui.components.EmergencyStopButton
import com.example.ui.components.NemoCard
import com.example.ui.components.OfflineApiBanner
import com.example.ui.components.SessionHealthBadge
import com.example.ui.components.SessionStatusBadge
import com.example.ui.components.StatusPill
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

@Composable
fun HomeScreen(
    settings: ProviderSettings,
    openTasks: List<AgentTask>,
    activeSessions: List<BrowserSession>,
    isAccessibilityEnabled: Boolean,
    isNetworkAvailable: Boolean,
    apiHealthState: ApiHealthState,
    hasAnyActiveWork: Boolean,
    feedbackMessage: String?,
    voiceInputState: VoiceInputState,
    isTtsSpeaking: Boolean,
    onLaunchTask: (goal: String, maxReq: Int?, maxTok: Int?, maxDurSec: Int?) -> Unit,
    onStartVoiceInput: ((String) -> Unit) -> Unit,
    onStopVoiceInput: () -> Unit,
    onStopSpeaking: () -> Unit,
    onClearVoiceError: () -> Unit,
    onClearCooldown: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAgent: (Long) -> Unit,
    onOpenTasks: () -> Unit,
    onOpenSessions: () -> Unit,
    onOpenAccessibilitySetup: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onEmergencyStopAll: () -> Unit,
    pendingCrashRecoveryNotice: Boolean = false,
    onViewCrashReport: () -> Unit = {},
    onDismissCrashRecoveryNotice: () -> Unit = {},
    onPauseAllTasks: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var goalInput by rememberSaveable { mutableStateOf("") }
    var showBudgetOverrides by rememberSaveable { mutableStateOf(false) }
    var maxReqInput by remember(settings.defaultMaxRequests) { mutableStateOf(settings.defaultMaxRequests.toString()) }
    var maxTokInput by remember(settings.defaultMaxTokens) { mutableStateOf(settings.defaultMaxTokens.toString()) }
    var maxDurInput by remember(settings.defaultMaxDurationSec) { mutableStateOf(settings.defaultMaxDurationSec.toString()) }

    val primaryTask = openTasks.firstOrNull()
    val primarySession = activeSessions.firstOrNull()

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
                .widthIn(max = 720.dp),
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
                            text = "Autonomous Android Agent",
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
                            val pillColor = when {
                                apiHealthState is ApiHealthState.Unavailable || !isNetworkAvailable -> StatusError
                                apiHealthState is ApiHealthState.RateLimited -> StatusWarning
                                settings.isConfigured -> StatusSuccess
                                else -> StatusWarning
                            }
                            val pillText = when {
                                !isNetworkAvailable -> "OFFLINE"
                                apiHealthState is ApiHealthState.Unavailable -> "API DOWN"
                                apiHealthState is ApiHealthState.RateLimited -> "COOLDOWN"
                                settings.isConfigured -> "NVIDIA READY"
                                else -> "SETUP API"
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(pillColor)
                            )
                            Text(
                                text = pillText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (settings.isConfigured && apiHealthState == ApiHealthState.Available) NeonCyan else pillColor
                            )
                        }
                    }
                }
            }

            if (pendingCrashRecoveryNotice) {
                item {
                    NemoCard(glowAccent = true) {
                        Text(
                            text = "Recovered From Previous Crash",
                            style = MaterialTheme.typography.titleMedium,
                            color = StatusWarning
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Previously running tasks were safely paused at their last checkpoint. Review the redacted crash report in Diagnostics or tap Resume on a task.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onViewCrashReport,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("crash_banner_view_button"),
                                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f))
                            ) {
                                Text("View Report", color = NeonCyan)
                            }
                            TextButton(
                                onClick = onDismissCrashRecoveryNotice,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Dismiss", color = TextSecondary)
                            }
                        }
                    }
                }
            }

            if (hasAnyActiveWork) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        EmergencyStopButton(onEmergencyStop = onEmergencyStopAll)
                        OutlinedButton(
                            onClick = onPauseAllTasks,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("home_pause_all_button"),
                            border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.7f))
                        ) {
                            Text("Pause Everything (Save Checkpoints)", color = StatusWarning, fontWeight = FontWeight.SemiBold)
                        }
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

            // Status Cards Grid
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

                    // Card 2: Accessibility Engine Status
                    NemoCard(
                        modifier = Modifier
                            .clickable(onClick = onOpenAccessibilitySetup)
                            .testTag("status_card_accessibility"),
                        glowAccent = !isAccessibilityEnabled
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
                                    imageVector = Icons.Rounded.AccessibilityNew,
                                    contentDescription = "Accessibility status",
                                    tint = if (isAccessibilityEnabled) StatusSuccess else StatusWarning
                                )
                                Text(
                                    text = "Accessibility Engine",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                            }
                            StatusPill(
                                label = if (isAccessibilityEnabled) "ENABLED" else "DISABLED",
                                bg = if (isAccessibilityEnabled) CyanContainer else CharcoalElevated,
                                fg = if (isAccessibilityEnabled) StatusSuccess else StatusWarning
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (isAccessibilityEnabled) {
                                "Screen inspection & safe UI interaction active (passwords masked)."
                            } else {
                                "Tap to open Accessibility Setup and enable NEMO AI Screen Assistant in Android Settings."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }

                    // Card 3: Active Browser Session Status
                    NemoCard(
                        modifier = Modifier
                            .clickable(onClick = onOpenSessions)
                            .testTag("status_card_browser_session"),
                        glowAccent = primarySession != null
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
                                    imageVector = Icons.Rounded.Language,
                                    contentDescription = "Browser session status",
                                    tint = if (primarySession != null) NeonCyan else TextSecondary
                                )
                                Text(
                                    text = "Active Browser Session",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                            }
                            if (primarySession != null) {
                                SessionStatusBadge(primarySession.status)
                            } else {
                                StatusPill(
                                    label = if (isNetworkAvailable) "ONLINE" else "OFFLINE",
                                    bg = CharcoalElevated,
                                    fg = if (isNetworkAvailable) TextSecondary else StatusWarning
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        if (primarySession == null) {
                            Text(
                                text = "No active website session monitor. Works locally even when AI API is offline.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        } else {
                            Text(
                                text = "${primarySession.name} • ${primarySession.url}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SessionHealthBadge(primarySession.healthState)
                                Text(
                                    text = "Reconnects: ${primarySession.reconnectAttempts}/${primarySession.maxReconnectAttempts}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                    }

                    // Card 4: Active Task & Progress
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
                                text = "No active task running. Describe or speak a goal below to launch NEMO AI.",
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

            // Quick Links Row (History, Usage, Diagnostics, Battery)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenHistory,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("home_history_button"),
                            border = BorderStroke(1.dp, CharcoalBorder)
                        ) {
                            Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp), tint = ElectricVioletSoft)
                            Spacer(Modifier.width(6.dp))
                            Text("History", color = TextPrimary)
                        }
                        OutlinedButton(
                            onClick = onOpenUsage,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("home_usage_button"),
                            border = BorderStroke(1.dp, CharcoalBorder)
                        ) {
                            Icon(Icons.Rounded.Analytics, contentDescription = null, modifier = Modifier.size(18.dp), tint = NeonCyan)
                            Spacer(Modifier.width(6.dp))
                            Text("Usage", color = TextPrimary)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenDiagnostics,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("home_diagnostics_button"),
                            border = BorderStroke(1.dp, CharcoalBorder)
                        ) {
                            Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp), tint = ElectricVioletSoft)
                            Spacer(Modifier.width(6.dp))
                            Text("Diagnostics", color = TextPrimary)
                        }
                        OutlinedButton(
                            onClick = onOpenBatterySettings,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("home_battery_button"),
                            border = BorderStroke(1.dp, CharcoalBorder)
                        ) {
                            Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp), tint = NeonCyan)
                            Spacer(Modifier.width(6.dp))
                            Text("Battery", color = TextPrimary)
                        }
                    }
                }
            }

            // Task Input Field Card + Voice Mic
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
                        label = { Text("Describe or speak what NEMO AI should accomplish") },
                        placeholder = { Text("e.g., Open https://example.com in browser tab, inspect page, and notify me") },
                        minLines = 3,
                        maxLines = 5,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeonCyan,
                            unfocusedBorderColor = CharcoalBorder,
                            focusedLabelColor = NeonCyan,
                            cursorColor = NeonCyan
                        )
                    )

                    Spacer(Modifier.height(8.dp))
                    VoiceControlsRow(
                        voiceInputState = voiceInputState,
                        isTtsSpeaking = isTtsSpeaking,
                        voiceEnabled = settings.voiceEnabled,
                        onMicClick = {
                            onStartVoiceInput { transcript ->
                                goalInput = if (goalInput.isBlank()) transcript else "$goalInput $transcript"
                            }
                        },
                        onStopListening = onStopVoiceInput,
                        onStopSpeaking = onStopSpeaking,
                        onClearVoiceError = onClearVoiceError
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
                            text = "PLAN -> EXEC -> OBS -> VERIFY -> SAVE",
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
