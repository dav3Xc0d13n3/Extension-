package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.ApiHealthState
import com.example.data.DailyUsageSummary
import com.example.data.TaskUsageSummary
import com.example.settings.ProviderSettings
import com.example.ui.components.NemoCard
import com.example.ui.components.OfflineApiBanner
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricVioletSoft
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun UsageScreen(
    settings: ProviderSettings,
    dailySummaries: List<DailyUsageSummary>,
    taskSummaries: List<TaskUsageSummary>,
    apiHealthState: ApiHealthState,
    isNetworkAvailable: Boolean,
    onOpenSettings: () -> Unit,
    onClearCooldown: () -> Unit,
    onInspectTask: (Long) -> Unit,
    onPauseAllTasks: () -> Unit = {},
    hasActiveTasks: Boolean = false,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (onBack != null) {
        BackHandler(onBack = onBack)
    }

    val totalRequests = dailySummaries.sumOf { it.requests }
    val totalTokens = dailySummaries.sumOf { it.totalTokens }
    val todaySummary = dailySummaries.firstOrNull()
    val todayRequests = todaySummary?.requests ?: 0
    val todayTokens = todaySummary?.totalTokens ?: 0
    val threshold = settings.usageWarningThresholdTokens.coerceAtLeast(1000)
    val dailyReqCap = settings.dailyRequestCap.coerceAtLeast(1)
    val dailyTokCap = settings.dailyTokenCap.coerceAtLeast(1000)
    val warningFraction = (todayTokens.toFloat() / threshold.toFloat()).coerceIn(0f, 1f)
    val reqCapFraction = (todayRequests.toFloat() / dailyReqCap.toFloat()).coerceIn(0f, 1f)
    val tokCapFraction = (todayTokens.toFloat() / dailyTokCap.toFloat()).coerceIn(0f, 1f)
    val isOverThreshold = todayTokens >= threshold
    val isOverDailyCap = todayRequests >= dailyReqCap || todayTokens >= dailyTokCap

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DeepObsidian),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onBack != null) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.size(48.dp).testTag("usage_back_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                            }
                        }
                        Column {
                            Text("Token & API Usage", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                            Text(
                                "Per-day and per-task tracking with warning threshold",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.height(48.dp).testTag("usage_settings_button"),
                        border = BorderStroke(1.dp, CharcoalBorder)
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp), tint = NeonCyan)
                        Spacer(Modifier.width(6.dp))
                        Text("Thresholds", color = TextPrimary)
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

            // Threshold Warning Card
            item {
                NemoCard(glowAccent = isOverThreshold) {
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
                                imageVector = if (isOverThreshold) Icons.Rounded.Warning else Icons.Rounded.DataUsage,
                                contentDescription = "Usage threshold indicator",
                                tint = if (isOverThreshold) StatusWarning else NeonCyan
                            )
                            Text("Usage Summary & Warning Threshold", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        UsageMetricBox(
                            label = "ALL-TIME REQ",
                            value = "$totalRequests",
                            modifier = Modifier.weight(1f)
                        )
                        UsageMetricBox(
                            label = "ALL-TIME TOKENS",
                            value = "$totalTokens",
                            modifier = Modifier.weight(1f)
                        )
                        UsageMetricBox(
                            label = "WARN LIMIT",
                            value = "$threshold",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (todaySummary != null) {
                                "Latest Day (${todaySummary.dayKey}): ${todaySummary.totalTokens} tokens"
                            } else {
                                "Latest Day: 0 tokens"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isOverThreshold) StatusWarning else TextSecondary
                        )
                        Text(
                            text = "${(warningFraction * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isOverThreshold) StatusWarning else NeonCyan
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { warningFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = if (isOverThreshold) StatusWarning else NeonCyan,
                        trackColor = CharcoalElevated
                    )
                    if (isOverThreshold) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Warning: Daily token usage reached or exceeded your configured threshold ($threshold tokens).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusWarning,
                            modifier = Modifier.testTag("usage_threshold_warning_text")
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Daily Hard Caps (Req: $todayRequests/$dailyReqCap • Tok: $todayTokens/$dailyTokCap)",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isOverDailyCap) StatusWarning else TextSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { maxOf(reqCapFraction, tokCapFraction) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = if (isOverDailyCap) StatusWarning else ElectricVioletSoft,
                        trackColor = CharcoalElevated
                    )
                    if (hasActiveTasks) {
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onPauseAllTasks,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("usage_pause_everything_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = StatusWarning, contentColor = DeepObsidian)
                        ) {
                            Icon(Icons.Rounded.PauseCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Pause Everything (Keep Checkpoints)", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (dailySummaries.isEmpty() && taskSummaries.isEmpty()) {
                item {
                    NemoCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Analytics,
                                contentDescription = "No usage records",
                                tint = NeonCyan,
                                modifier = Modifier.size(44.dp)
                            )
                            Text("No API Usage Recorded Yet", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                text = "Token and request usage from autonomous tasks and context compactions will appear here by day and by task.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else {
                item {
                    Text(
                        text = "Daily Totals (${dailySummaries.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                }

                items(dailySummaries, key = { "day_${it.dayKey}" }) { day ->
                    val dayOver = day.totalTokens >= threshold
                    NemoCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(day.dayKey, style = MaterialTheme.typography.titleMedium, color = NeonCyan)
                            Text(
                                text = "${day.totalTokens} tokens",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (dayOver) StatusWarning else StatusSuccess
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${day.requests} requests • Prompt: ${day.promptTokens} • Completion: ${day.completionTokens}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }

                item {
                    Text(
                        text = "Usage Per Task (${taskSummaries.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }

                items(taskSummaries, key = { "task_${it.taskId}_${it.goalSnapshot}" }) { summary ->
                    NemoCard(
                        modifier = Modifier.testTag("usage_task_card_${summary.taskId ?: 0}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (summary.taskId != null) "Task #${summary.taskId}" else "General API",
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricVioletSoft
                            )
                            Text(
                                text = "${summary.totalTokens} tok",
                                style = MaterialTheme.typography.labelLarge,
                                color = NeonCyan
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = summary.goalSnapshot,
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${summary.requests} req • P:${summary.promptTokens} / C:${summary.completionTokens} • ${summary.modelId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        if (summary.taskId != null) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { onInspectTask(summary.taskId) },
                                modifier = Modifier.height(48.dp),
                                border = BorderStroke(1.dp, CharcoalBorder)
                            ) {
                                Text("Open Task", color = NeonCyan)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageMetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = CharcoalElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, CharcoalBorder)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, color = NeonCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
