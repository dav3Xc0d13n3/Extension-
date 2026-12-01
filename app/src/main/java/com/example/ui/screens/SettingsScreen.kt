package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ai.ApiHealthState
import com.example.companion.CompanionServerState
import com.example.companion.CompanionServerStatus
import com.example.settings.BrowserLinkPreference
import com.example.settings.ProviderSettings
import com.example.settings.VoiceNarrationMode
import com.example.ui.ConnectionTestState
import com.example.ui.components.AndroidServiceDisclaimerCard
import com.example.ui.components.NemoCard
import com.example.ui.components.OfflineApiBanner
import com.example.ui.components.StatusPill
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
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

private enum class ConfirmSecurityAction {
    CLEAR_API_KEY,
    CLEAR_HISTORY,
    CLEAR_BROWSER_DATA
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: ProviderSettings,
    connectionTestState: ConnectionTestState,
    apiHealthState: ApiHealthState,
    isNetworkAvailable: Boolean,
    isAccessibilityEnabled: Boolean,
    securityFeedback: String?,
    onClearSecurityFeedback: () -> Unit,
    onUpdateApiKey: (String) -> Unit,
    onUpdateBaseUrl: (String) -> Unit,
    onResetBaseUrl: () -> Unit,
    onSelectModel: (String) -> Unit,
    onTestConnection: () -> Unit,
    onClearCooldown: () -> Unit,
    onUpdateBudgets: (maxReq: Int, maxTok: Int, maxDurSec: Int) -> Unit,
    onUpdateRecoveryAndEfficiency: (
        maxRetries: Int,
        maxReplans: Int,
        stuckTimeoutSec: Int,
        contextThresholdTokens: Int,
        usageWarningThresholdTokens: Int,
        autoResumeRateLimited: Boolean
    ) -> Unit,
    onUpdateMonitoringDefaults: (
        intervalSec: Int,
        maxReconnects: Int,
        retryDelaySec: Int,
        maxDurationMin: Int,
        notifyOnDisconnect: Boolean,
        autoReconnect: Boolean,
        preservePage: Boolean
    ) -> Unit,
    onUpdateVoiceSettings: (Boolean, VoiceNarrationMode) -> Unit,
    onUpdateVoicePreferences: (Boolean, Boolean, Boolean, Float, Boolean) -> Unit = { _, _, _, _, _ -> },
    isTtsSpeaking: Boolean = false,
    onStopSpeaking: () -> Unit = {},
    onUpdateAgentSafetySettings: (Int, BrowserLinkPreference, Boolean, Boolean) -> Unit = { _, _, _, _ -> },
    onUpdateAccessibilityAllowlist: (Set<String>) -> Unit = {},
    onUpdateDailyUsageCaps: (Int, Int) -> Unit = { _, _ -> },
    onExportSettingsJson: () -> String = { "{}" },
    onImportSettingsJson: (String) -> Boolean = { false },
    onRerunOnboarding: () -> Unit = {},
    onUpdateNotificationSettings: (Boolean, Boolean, Boolean, Boolean) -> Unit,
    companionStatus: CompanionServerStatus = CompanionServerStatus(),
    pairedDeviceCount: Int = 0,
    onUpdateCompanionSettings: (enabled: Boolean, allowLan: Boolean, port: Int, sessionHours: Int) -> Unit = { _, _, _, _ -> },
    onOpenCompanion: () -> Unit = {},
    onClearApiKey: () -> Unit,
    onClearTaskHistory: () -> Unit,
    onClearBrowserData: () -> Unit,
    onOpenAccessibilitySetup: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenSessions: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier
) {
    var apiKeyDraft by remember(settings.apiKey) { mutableStateOf(settings.apiKey) }
    var baseUrlDraft by remember(settings.baseUrl) { mutableStateOf(settings.baseUrl) }
    var showKey by rememberSaveable { mutableStateOf(false) }
    var modelMenuExpanded by remember { mutableStateOf(false) }
    var modelFilter by remember { mutableStateOf("") }

    var reqDraft by remember(settings.defaultMaxRequests) { mutableStateOf(settings.defaultMaxRequests.toString()) }
    var tokDraft by remember(settings.defaultMaxTokens) { mutableStateOf(settings.defaultMaxTokens.toString()) }
    var durDraft by remember(settings.defaultMaxDurationSec) { mutableStateOf(settings.defaultMaxDurationSec.toString()) }

    var retriesDraft by remember(settings.defaultMaxRetries) { mutableStateOf(settings.defaultMaxRetries.toString()) }
    var replansDraft by remember(settings.maxReplansPerTask) { mutableStateOf(settings.maxReplansPerTask.toString()) }
    var stuckDraft by remember(settings.stuckTimeoutSec) { mutableStateOf(settings.stuckTimeoutSec.toString()) }
    var ctxThreshDraft by remember(settings.contextSummaryThresholdTokens) { mutableStateOf(settings.contextSummaryThresholdTokens.toString()) }
    var usageWarnDraft by remember(settings.usageWarningThresholdTokens) { mutableStateOf(settings.usageWarningThresholdTokens.toString()) }
    var autoResumeRateLimited by remember(settings.autoResumeRateLimited) { mutableStateOf(settings.autoResumeRateLimited) }

    var monIntervalDraft by remember(settings.defaultMonitorIntervalSec) { mutableStateOf(settings.defaultMonitorIntervalSec.toString()) }
    var monReconnectsDraft by remember(settings.defaultMonitorMaxReconnects) { mutableStateOf(settings.defaultMonitorMaxReconnects.toString()) }
    var monRetryDelayDraft by remember(settings.defaultMonitorRetryDelaySec) { mutableStateOf(settings.defaultMonitorRetryDelaySec.toString()) }
    var monDurationDraft by remember(settings.defaultMonitorMaxDurationMin) { mutableStateOf(settings.defaultMonitorMaxDurationMin.toString()) }
    var monNotify by remember(settings.defaultMonitorNotifyOnDisconnect) { mutableStateOf(settings.defaultMonitorNotifyOnDisconnect) }
    var monAutoReconnect by remember(settings.defaultMonitorAutoReconnect) { mutableStateOf(settings.defaultMonitorAutoReconnect) }
    var monPreservePage by remember(settings.defaultMonitorPreservePage) { mutableStateOf(settings.defaultMonitorPreservePage) }

    var compPortDraft by remember(settings.companionPort) { mutableStateOf(settings.companionPort.toString()) }
    var compHoursDraft by remember(settings.companionSessionHours) { mutableStateOf(settings.companionSessionHours.toString()) }
    var showCompanionLanWarning by remember { mutableStateOf(false) }
    var showAllowlistDialog by remember { mutableStateOf(false) }

    var pendingSecurityAction by remember { mutableStateOf<ConfirmSecurityAction?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DeepObsidian),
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
                Text("Settings", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                Text(
                    "AI Provider, Budgets & Recovery, Monitoring, Voice, Notifications & Security",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            if (apiHealthState != ApiHealthState.Available || !isNetworkAvailable) {
                item {
                    OfflineApiBanner(
                        apiHealthState = apiHealthState,
                        isNetworkAvailable = isNetworkAvailable,
                        onClearCooldown = onClearCooldown,
                        onOpenSettings = {}
                    )
                }
            }

            if (!securityFeedback.isNullOrBlank()) {
                item {
                    NemoCard(glowAccent = true) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = securityFeedback,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StatusSuccess,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onClearSecurityFeedback) {
                                Text("OK", color = NeonCyan)
                            }
                        }
                    }
                }
            }

            // 1. AI Provider Card
            item {
                NemoCard(glowAccent = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Key, contentDescription = null, tint = NeonCyan)
                            Text("1. AI Provider (NVIDIA)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = "Encrypted", tint = StatusSuccess, modifier = Modifier.size(14.dp))
                            Text("Keystore", style = MaterialTheme.typography.labelSmall, color = StatusSuccess)
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = {
                            apiKeyDraft = it
                            onUpdateApiKey(it)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("settings_api_key_input"),
                        label = { Text("NVIDIA API Key (stored encrypted, never logged)") },
                        placeholder = { Text("nvapi-...") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showKey) "Hide API key" else "Show API key"
                                )
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeonCyan,
                            unfocusedBorderColor = CharcoalBorder,
                            focusedLabelColor = NeonCyan
                        )
                    )

                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = baseUrlDraft,
                        onValueChange = {
                            baseUrlDraft = it
                            onUpdateBaseUrl(it)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("settings_base_url_input"),
                        label = { Text("Base URL") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeonCyan,
                            unfocusedBorderColor = CharcoalBorder,
                            focusedLabelColor = NeonCyan
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = {
                            baseUrlDraft = ProviderSettings.DEFAULT_BASE_URL
                            onResetBaseUrl()
                        }) {
                            Text("Reset to integrate.api.nvidia.com/v1")
                        }
                    }

                    Button(
                        onClick = onTestConnection,
                        enabled = connectionTestState !is ConnectionTestState.Testing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("test_connection_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (connectionTestState is ConnectionTestState.Testing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = DeepObsidian,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Testing GET /models...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Rounded.NetworkCheck, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Test Connection & Fetch Models", fontWeight = FontWeight.Bold)
                        }
                    }

                    when (connectionTestState) {
                        is ConnectionTestState.Success -> {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = connectionTestState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StatusSuccess,
                                modifier = Modifier.testTag("connection_success_text")
                            )
                        }
                        is ConnectionTestState.Error -> {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = connectionTestState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StatusError,
                                modifier = Modifier.testTag("connection_error_text")
                            )
                        }
                        else -> Unit
                    }

                    Spacer(Modifier.height(14.dp))
                    Text("Model Picker", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (settings.availableModels.isEmpty()) {
                            "No models loaded yet. Tap 'Test Connection' to populate models from GET /models."
                        } else {
                            "${settings.availableModels.size} models available from provider"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))

                    Box {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .clickable(enabled = settings.availableModels.isNotEmpty()) {
                                    modelMenuExpanded = true
                                }
                                .testTag("model_picker_button"),
                            color = CharcoalElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, CharcoalBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = settings.selectedModel.ifBlank { "Select a model after testing connection" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (settings.selectedModel.isNotBlank()) ElectricVioletSoft else TextMuted,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    Icons.Rounded.ArrowDropDown,
                                    contentDescription = "Choose model",
                                    tint = NeonCyan
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = modelMenuExpanded,
                            onDismissRequest = { modelMenuExpanded = false },
                            modifier = Modifier.background(CharcoalElevated)
                        ) {
                            if (settings.availableModels.size > 6) {
                                Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                    OutlinedTextField(
                                        value = modelFilter,
                                        onValueChange = { modelFilter = it },
                                        label = { Text("Filter models") },
                                        singleLine = true
                                    )
                                }
                            }
                            val filtered = settings.availableModels.filter {
                                modelFilter.isBlank() || it.contains(modelFilter, ignoreCase = true)
                            }
                            filtered.forEach { modelId ->
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (modelId == settings.selectedModel) {
                                                Icon(
                                                    Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = NeonCyan,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                            }
                                            Text(
                                                text = modelId,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = TextPrimary
                                            )
                                        }
                                    },
                                    onClick = {
                                        onSelectModel(modelId)
                                        modelMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 2. Budgets & Recovery
            item {
                NemoCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = NeonCyan)
                        Text("2. Budgets, Recovery & API Efficiency", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Tasks pause automatically on any budget limit and require raising the budget to continue.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = reqDraft,
                            onValueChange = { reqDraft = it.filter(Char::isDigit) },
                            label = { Text("Max Req") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = tokDraft,
                            onValueChange = { tokDraft = it.filter(Char::isDigit) },
                            label = { Text("Max Tok") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = durDraft,
                            onValueChange = { durDraft = it.filter(Char::isDigit) },
                            label = { Text("Max Sec") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = retriesDraft,
                            onValueChange = { retriesDraft = it.filter(Char::isDigit) },
                            label = { Text("Max Retries") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = replansDraft,
                            onValueChange = { replansDraft = it.filter(Char::isDigit) },
                            label = { Text("Max Replans") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = stuckDraft,
                            onValueChange = { stuckDraft = it.filter(Char::isDigit) },
                            label = { Text("Stuck (s)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = ctxThreshDraft,
                            onValueChange = { ctxThreshDraft = it.filter(Char::isDigit) },
                            label = { Text("Summary Tok") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = usageWarnDraft,
                            onValueChange = { usageWarnDraft = it.filter(Char::isDigit) },
                            label = { Text("Daily Warn Tok") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    SettingsToggleRow(
                        label = "Auto-resume rate-limited tasks via WorkManager after cooldown",
                        checked = autoResumeRateLimited,
                        onCheckedChange = { autoResumeRateLimited = it },
                        testTag = "switch_auto_resume_rate_limited"
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            onUpdateBudgets(
                                reqDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MAX_REQUESTS,
                                tokDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MAX_TOKENS,
                                durDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MAX_DURATION_SEC
                            )
                            onUpdateRecoveryAndEfficiency(
                                retriesDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MAX_RETRIES,
                                replansDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MAX_REPLANS,
                                stuckDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_STUCK_TIMEOUT_SEC,
                                ctxThreshDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_CONTEXT_SUMMARY_THRESHOLD_TOKENS,
                                usageWarnDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_USAGE_WARNING_THRESHOLD_TOKENS,
                                autoResumeRateLimited
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_budgets_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CharcoalElevated,
                            contentColor = NeonCyan
                        ),
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f))
                    ) {
                        Text("Save Budgets & Recovery Settings")
                    }
                }
            }

            // 2b. Agent Safety, Plans & Browser Routing
            item {
                SettingsAgentSafetyCard(
                    settings = settings,
                    onSaveAgentSafety = onUpdateAgentSafetySettings,
                    onUpdateDailyCaps = onUpdateDailyUsageCaps,
                    onOpenAllowlistPicker = { showAllowlistDialog = true }
                )
            }

            // 3. Monitoring Defaults
            item {
                NemoCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Language, contentDescription = null, tint = NeonCyan)
                        Text("3. Session Monitoring Defaults", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = monIntervalDraft,
                            onValueChange = { monIntervalDraft = it.filter(Char::isDigit) },
                            label = { Text("Interval (s)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = monReconnectsDraft,
                            onValueChange = { monReconnectsDraft = it.filter(Char::isDigit) },
                            label = { Text("Max Reconnects") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = monRetryDelayDraft,
                            onValueChange = { monRetryDelayDraft = it.filter(Char::isDigit) },
                            label = { Text("Retry Delay (s)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = monDurationDraft,
                            onValueChange = { monDurationDraft = it.filter(Char::isDigit) },
                            label = { Text("Max Dur (min)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    SettingsToggleRow("Notify on disconnect", monNotify, { monNotify = it })
                    SettingsToggleRow("Auto-reconnect with backoff", monAutoReconnect, { monAutoReconnect = it })
                    SettingsToggleRow("Preserve page / unsaved-work guard", monPreservePage, { monPreservePage = it })
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            onUpdateMonitoringDefaults(
                                monIntervalDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MONITOR_INTERVAL_SEC,
                                monReconnectsDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MONITOR_MAX_RECONNECTS,
                                monRetryDelayDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MONITOR_RETRY_DELAY_SEC,
                                monDurationDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MONITOR_MAX_DURATION_MIN,
                                monNotify,
                                monAutoReconnect,
                                monPreservePage
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_monitoring_defaults_button"),
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f))
                    ) {
                        Text("Save Monitoring Defaults", color = NeonCyan)
                    }
                }
            }

            // 4. Voice Settings
            item {
                NemoCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = NeonCyan)
                        Text("4. Voice Input & Narration", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "TTS only narrates verified task milestones while active, and stops immediately when muted or when you tap the mic.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    SettingsToggleRow(
                        label = "Enable Voice Controls & TTS Narration",
                        checked = settings.voiceEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateVoiceSettings(enabled, settings.voiceNarrationMode)
                        },
                        testTag = "switch_voice_enabled"
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VoiceNarrationMode.entries.forEach { mode ->
                            val label = when (mode) {
                                VoiceNarrationMode.OFF -> "Narration Off"
                                VoiceNarrationMode.PROGRESS_AND_COMPLETION -> "Narrate Progress + Completion"
                                VoiceNarrationMode.COMPLETION_ONLY -> "Completion Only"
                            }
                            FilterChip(
                                selected = settings.voiceNarrationMode == mode,
                                onClick = { onUpdateVoiceSettings(settings.voiceEnabled, mode) },
                                enabled = settings.voiceEnabled,
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CyanContainer,
                                    selectedLabelColor = NeonCyan
                                )
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    SettingsVoiceDetailsControls(
                        settings = settings,
                        isTtsSpeaking = isTtsSpeaking,
                        onUpdateVoicePreferences = onUpdateVoicePreferences,
                        onStopSpeaking = onStopSpeaking
                    )
                }
            }

            // 5. Notifications
            item {
                NemoCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Notifications, contentDescription = null, tint = NeonCyan)
                        Text("5. Notification Channels", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    Spacer(Modifier.height(6.dp))
                    SettingsToggleRow(
                        label = "Enable Notifications",
                        checked = settings.notificationsEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateNotificationSettings(
                                enabled,
                                settings.notifyAttentionAlerts,
                                settings.notifyCompletionAlerts,
                                settings.notifyMonitoringAlerts
                            )
                        },
                        testTag = "switch_notifications_master"
                    )
                    SettingsToggleRow(
                        label = "Needs Attention (Confirmations, Permissions, Logins)",
                        checked = settings.notifyAttentionAlerts,
                        onCheckedChange = { att ->
                            onUpdateNotificationSettings(
                                settings.notificationsEnabled,
                                att,
                                settings.notifyCompletionAlerts,
                                settings.notifyMonitoringAlerts
                            )
                        }
                    )
                    SettingsToggleRow(
                        label = "Completed / Failed / Budget Limits",
                        checked = settings.notifyCompletionAlerts,
                        onCheckedChange = { comp ->
                            onUpdateNotificationSettings(
                                settings.notificationsEnabled,
                                settings.notifyAttentionAlerts,
                                comp,
                                settings.notifyMonitoringAlerts
                            )
                        }
                    )
                    SettingsToggleRow(
                        label = "Website Monitoring Alerts",
                        checked = settings.notifyMonitoringAlerts,
                        onCheckedChange = { mon ->
                            onUpdateNotificationSettings(
                                settings.notificationsEnabled,
                                settings.notifyAttentionAlerts,
                                settings.notifyCompletionAlerts,
                                mon
                            )
                        }
                    )
                }
            }

            // 6. Battery, Accessibility & Sessions Navigation
            item {
                NemoCard {
                    Text("6. Battery, Accessibility & Sessions", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(8.dp))
                    SettingsNavRow(
                        icon = Icons.Rounded.AccessibilityNew,
                        title = "Accessibility Service Setup",
                        subtitle = "Required for screen inspection and UI interaction",
                        badgeLabel = if (isAccessibilityEnabled) "ENABLED" else "DISABLED",
                        badgeOk = isAccessibilityEnabled,
                        testTag = "settings_accessibility_row",
                        onClick = onOpenAccessibilitySetup
                    )
                    HorizontalDivider(color = CharcoalBorder, modifier = Modifier.padding(vertical = 6.dp))
                    SettingsNavRow(
                        icon = Icons.Rounded.BatteryChargingFull,
                        title = "Battery Optimization Explanation",
                        subtitle = "Unrestricted mode keeps foreground tasks and monitoring reliable",
                        badgeLabel = null,
                        badgeOk = true,
                        testTag = "settings_battery_row",
                        onClick = onOpenBatterySettings
                    )
                    HorizontalDivider(color = CharcoalBorder, modifier = Modifier.padding(vertical = 6.dp))
                    SettingsNavRow(
                        icon = Icons.Rounded.Language,
                        title = "Website Session Manager",
                        subtitle = "Manage monitored WebView sessions & unsaved-work guards",
                        badgeLabel = null,
                        badgeOk = true,
                        testTag = "settings_sessions_row",
                        onClick = onOpenSessions
                    )
                }
            }

            // 6b. Chrome/Kiwi Companion Server (OFF by default)
            item {
                NemoCard(glowAccent = settings.companionEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Extension, contentDescription = null, tint = NeonCyan)
                            Text("Companion Extension Server", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        val (compBadge, compOk) = when (companionStatus.state) {
                            CompanionServerState.OFF -> "OFF" to false
                            CompanionServerState.STARTING -> "STARTING" to true
                            CompanionServerState.LISTENING -> "${companionStatus.connectedDeviceCount} PAIRED" to true
                            CompanionServerState.ERROR -> "ERROR" to false
                        }
                        StatusPill(
                            label = compBadge,
                            fg = if (compOk) StatusSuccess else TextMuted,
                            bg = if (compOk) CyanContainer else CharcoalElevated
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = when (companionStatus.state) {
                            CompanionServerState.LISTENING -> "Listening on ${companionStatus.bindHost}:${companionStatus.port}. API key stays strictly on Android."
                            CompanionServerState.ERROR -> companionStatus.lastError ?: "Companion server error"
                            else -> "Optional local WebSocket bridge (OFF by default). Android app remains 100% standalone."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    SettingsToggleRow(
                        label = "Enable Companion WebSocket Server",
                        checked = settings.companionEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateCompanionSettings(
                                enabled,
                                settings.companionAllowLan,
                                compPortDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_COMPANION_PORT,
                                compHoursDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_COMPANION_SESSION_HOURS
                            )
                        },
                        testTag = "settings_companion_switch"
                    )
                    SettingsToggleRow(
                        label = "Allow LAN Binding 0.0.0.0 (warning: Wi-Fi exposed)",
                        checked = settings.companionAllowLan,
                        onCheckedChange = { allowLan ->
                            if (allowLan) {
                                showCompanionLanWarning = true
                            } else {
                                onUpdateCompanionSettings(
                                    settings.companionEnabled,
                                    false,
                                    compPortDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_COMPANION_PORT,
                                    compHoursDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_COMPANION_SESSION_HOURS
                                )
                            }
                        },
                        testTag = "settings_companion_lan_switch"
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = compPortDraft,
                            onValueChange = { compPortDraft = it.filter(Char::isDigit) },
                            label = { Text("Port (127.0.0.1)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = compHoursDraft,
                            onValueChange = { compHoursDraft = it.filter(Char::isDigit) },
                            label = { Text("Expiry (hrs)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            onUpdateCompanionSettings(
                                settings.companionEnabled,
                                settings.companionAllowLan,
                                compPortDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_COMPANION_PORT,
                                compHoursDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_COMPANION_SESSION_HOURS
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("Apply Companion Port & Expiry", color = NeonCyan)
                    }
                    HorizontalDivider(color = CharcoalBorder, modifier = Modifier.padding(vertical = 8.dp))
                    SettingsNavRow(
                        icon = Icons.Rounded.QrCode2CompatPlaceholder(),
                        title = "Pairing Code & Paired Devices",
                        subtitle = "Generate 1-time 8-digit pairing code, edit scopes, disconnect or revoke",
                        badgeLabel = if (pairedDeviceCount > 0) "$pairedDeviceCount DEVICES" else null,
                        badgeOk = pairedDeviceCount > 0,
                        testTag = "settings_companion_manage_row",
                        onClick = onOpenCompanion
                    )
                }
            }

            // 7. Security & Privacy Wipe Controls
            item {
                NemoCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = StatusError)
                        Text("7. Security & Data Controls", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Keys are encrypted via Android Keystore and redacted alongside cookies in all logs.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { pendingSecurityAction = ConfirmSecurityAction.CLEAR_API_KEY },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("clear_api_key_button"),
                        border = BorderStroke(1.dp, StatusError.copy(alpha = 0.6f))
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = StatusError, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Encrypted API Key", color = StatusError)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { pendingSecurityAction = ConfirmSecurityAction.CLEAR_HISTORY },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("clear_history_button"),
                        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.6f))
                    ) {
                        Text("Clear Task History, Recovery & Usage Logs", color = StatusWarning)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { pendingSecurityAction = ConfirmSecurityAction.CLEAR_BROWSER_DATA },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("clear_browser_data_button"),
                        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.6f))
                    ) {
                        Text("Clear Controlled Browser Cookies & Storage", color = StatusWarning)
                    }
                }
            }

            // 7b. Settings Export / Import (No Secrets) & Onboarding
            item {
                SettingsBackupTransferCard(
                    onExportSettingsJson = onExportSettingsJson,
                    onImportSettingsJson = onImportSettingsJson,
                    onRerunOnboarding = onRerunOnboarding
                )
            }

            // 8. Usage, About & Diagnostics
            item {
                NemoCard {
                    Text("8. Usage, About & Diagnostics", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(8.dp))
                    SettingsNavRow(
                        icon = Icons.Rounded.Analytics,
                        title = "API & Token Usage",
                        subtitle = "Totals per day, per task, daily caps, and warning thresholds",
                        badgeLabel = null,
                        badgeOk = true,
                        testTag = "settings_usage_row",
                        onClick = onOpenUsage
                    )
                    HorizontalDivider(color = CharcoalBorder, modifier = Modifier.padding(vertical = 6.dp))
                    SettingsNavRow(
                        icon = Icons.Rounded.BugReport,
                        title = "About & Redacted Diagnostics",
                        subtitle = "Export redacted logs (no API keys or cookies), crash reports & recovery events",
                        badgeLabel = "v${BuildConfig.VERSION_NAME}",
                        badgeOk = true,
                        testTag = "settings_diagnostics_row",
                        onClick = onOpenDiagnostics
                    )
                }
            }

            item {
                AndroidServiceDisclaimerCard()
            }
        }
    }

    pendingSecurityAction?.let { action ->
        val (title, body) = when (action) {
            ConfirmSecurityAction.CLEAR_API_KEY ->
                "Clear Encrypted API Key?" to "Removes your saved NVIDIA API key from Keystore storage."
            ConfirmSecurityAction.CLEAR_HISTORY ->
                "Clear Task History & Usage Logs?" to "Deletes finished tasks, recovery events, and usage statistics from Room."
            ConfirmSecurityAction.CLEAR_BROWSER_DATA ->
                "Clear Controlled Browser Data?" to "Removes persistent cookies, DOM storage, and WebView cache."
        }
        AlertDialog(
            onDismissRequest = { pendingSecurityAction = null },
            containerColor = CharcoalSurface,
            title = { Text(title, color = TextPrimary) },
            text = { Text(body, color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        when (action) {
                            ConfirmSecurityAction.CLEAR_API_KEY -> {
                                apiKeyDraft = ""
                                onClearApiKey()
                            }
                            ConfirmSecurityAction.CLEAR_HISTORY -> onClearTaskHistory()
                            ConfirmSecurityAction.CLEAR_BROWSER_DATA -> onClearBrowserData()
                        }
                        pendingSecurityAction = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusError, contentColor = TextPrimary)
                ) {
                    Text("Confirm")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingSecurityAction = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showCompanionLanWarning) {
        AlertDialog(
            onDismissRequest = { showCompanionLanWarning = false },
            containerColor = CharcoalSurface,
            title = { Text("Allow LAN Binding (0.0.0.0)?", color = StatusWarning) },
            text = {
                Text(
                    "Default loopback (127.0.0.1) keeps connections inside this device (e.g., Kiwi Browser). Enabling 0.0.0.0 allows browsers on the same Wi-Fi LAN to attempt WebSocket pairing. Use only on trusted private networks.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCompanionLanWarning = false
                        onUpdateCompanionSettings(
                            settings.companionEnabled,
                            true,
                            compPortDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_COMPANION_PORT,
                            compHoursDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_COMPANION_SESSION_HOURS
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusWarning, contentColor = DeepObsidian)
                ) {
                    Text("Enable LAN")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCompanionLanWarning = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAllowlistDialog) {
        AccessibilityAllowlistDialog(
            currentSelection = settings.accessibilityAllowlistPackages,
            onDismiss = { showAllowlistDialog = false },
            onSave = { selected ->
                onUpdateAccessibilityAllowlist(selected)
                showAllowlistDialog = false
            }
        )
    }
}

@Composable
private fun Icons.Rounded.QrCode2CompatPlaceholder(): ImageVector = this.Extension

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeLabel: String?,
    badgeOk: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = title, tint = NeonCyan)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        if (badgeLabel != null) {
            StatusPill(
                label = badgeLabel,
                bg = if (badgeOk) CyanContainer else CharcoalElevated,
                fg = if (badgeOk) StatusSuccess else StatusWarning
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = TextMuted)
    }
}
