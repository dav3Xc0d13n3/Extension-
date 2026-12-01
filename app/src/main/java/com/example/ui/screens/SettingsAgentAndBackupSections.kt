package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.settings.BrowserLinkPreference
import com.example.settings.ProviderSettings
import com.example.ui.components.NemoCard
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricVioletSoft
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LaunchableAppEntry(
    val label: String,
    val packageName: String
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsAgentSafetyCard(
    settings: ProviderSettings,
    onSaveAgentSafety: (
        maxIterationsPerTask: Int,
        openLinksIn: BrowserLinkPreference,
        askBeforeRunningPlans: Boolean,
        companionAllowWebViewFallback: Boolean
    ) -> Unit,
    onUpdateDailyCaps: (dailyReqCap: Int, dailyTokCap: Int) -> Unit,
    onOpenAllowlistPicker: () -> Unit
) {
    var maxIterDraft by remember(settings.maxIterationsPerTask) { mutableStateOf(settings.maxIterationsPerTask.toString()) }
    var openLinksDraft by remember(settings.openLinksIn) { mutableStateOf(settings.openLinksIn) }
    var askPlansDraft by remember(settings.askBeforeRunningPlans) { mutableStateOf(settings.askBeforeRunningPlans) }
    var webViewFallbackDraft by remember(settings.companionAllowWebViewFallback) { mutableStateOf(settings.companionAllowWebViewFallback) }
    var dailyReqCapDraft by remember(settings.dailyRequestCap) { mutableStateOf(settings.dailyRequestCap.toString()) }
    var dailyTokCapDraft by remember(settings.dailyTokenCap) { mutableStateOf(settings.dailyTokenCap.toString()) }

    NemoCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = NeonCyan)
            Text("2b. Agent Safety, Plans & Browser Routing", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Controls single-browser link opening (no silent fallback), plan preview approval, daily caps, and app accessibility scope.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))

        Text("Open links in", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BrowserLinkPreference.entries.forEach { pref ->
                FilterChip(
                    selected = openLinksDraft == pref,
                    onClick = { openLinksDraft = pref },
                    label = { Text(pref.label) },
                    modifier = Modifier.testTag("link_pref_${pref.name.lowercase()}"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyanContainer,
                        selectedLabelColor = NeonCyan
                    )
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = maxIterDraft,
                onValueChange = { maxIterDraft = it.filter(Char::isDigit) },
                label = { Text("Max Iterations") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f).testTag("settings_max_iterations_input")
            )
            OutlinedTextField(
                value = dailyReqCapDraft,
                onValueChange = { dailyReqCapDraft = it.filter(Char::isDigit) },
                label = { Text("Daily Req Cap") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f).testTag("settings_daily_req_cap_input")
            )
            OutlinedTextField(
                value = dailyTokCapDraft,
                onValueChange = { dailyTokCapDraft = it.filter(Char::isDigit) },
                label = { Text("Daily Tok Cap") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f).testTag("settings_daily_tok_cap_input")
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Ask before running plans (Plan Preview)",
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = askPlansDraft,
                onCheckedChange = { askPlansDraft = it },
                modifier = Modifier.testTag("switch_ask_before_plans")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Allow WebView fallback when Companion disconnects",
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = webViewFallbackDraft,
                onCheckedChange = { webViewFallbackDraft = it },
                modifier = Modifier.testTag("switch_companion_webview_fallback")
            )
        }

        HorizontalDivider(color = CharcoalBorder, modifier = Modifier.padding(vertical = 8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenAllowlistPicker)
                .padding(vertical = 6.dp)
                .testTag("settings_accessibility_allowlist_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Rounded.Apps, contentDescription = null, tint = NeonCyan)
            Column(modifier = Modifier.weight(1f)) {
                Text("Accessibility App Allowlist", style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                Text(
                    if (settings.accessibilityAllowlistPackages.isEmpty()) {
                        "All non-sensitive apps allowed (password fields & sensitive packages always blocked)"
                    } else {
                        "Restricted to ${settings.accessibilityAllowlistPackages.size} selected package(s)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            Text("Edit", style = MaterialTheme.typography.labelLarge, color = NeonCyan)
        }

        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                onSaveAgentSafety(
                    maxIterDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MAX_ITERATIONS,
                    openLinksDraft,
                    askPlansDraft,
                    webViewFallbackDraft
                )
                onUpdateDailyCaps(
                    dailyReqCapDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_DAILY_REQUEST_CAP,
                    dailyTokCapDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_DAILY_TOKEN_CAP
                )
            },
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_agent_safety_button"),
            colors = ButtonDefaults.buttonColors(containerColor = CharcoalElevated, contentColor = NeonCyan),
            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f))
        ) {
            Text("Save Agent Safety & Daily Caps")
        }
    }
}

@Composable
fun SettingsVoiceDetailsControls(
    settings: ProviderSettings,
    isTtsSpeaking: Boolean,
    onUpdateVoicePreferences: (
        voiceEnabled: Boolean,
        progressEnabled: Boolean,
        finalReportOnly: Boolean,
        speechRate: Float,
        speakInBackground: Boolean
    ) -> Unit,
    onStopSpeaking: () -> Unit
) {
    var rateDraft by remember(settings.voiceSpeechRate) { mutableFloatStateOf(settings.voiceSpeechRate) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Speak verified step progress", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(
                checked = settings.voiceProgressEnabled && !settings.voiceFinalReportOnly,
                enabled = settings.voiceEnabled,
                onCheckedChange = { prog ->
                    onUpdateVoicePreferences(
                        settings.voiceEnabled,
                        prog,
                        !prog,
                        rateDraft,
                        settings.voiceSpeakInBackground
                    )
                },
                modifier = Modifier.testTag("switch_voice_progress")
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Final report only", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(
                checked = settings.voiceFinalReportOnly,
                enabled = settings.voiceEnabled,
                onCheckedChange = { finalOnly ->
                    onUpdateVoicePreferences(
                        settings.voiceEnabled,
                        !finalOnly,
                        finalOnly,
                        rateDraft,
                        settings.voiceSpeakInBackground
                    )
                },
                modifier = Modifier.testTag("switch_voice_final_only")
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Speak while app in background", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(
                checked = settings.voiceSpeakInBackground,
                enabled = settings.voiceEnabled,
                onCheckedChange = { bg ->
                    onUpdateVoicePreferences(
                        settings.voiceEnabled,
                        settings.voiceProgressEnabled,
                        settings.voiceFinalReportOnly,
                        rateDraft,
                        bg
                    )
                },
                modifier = Modifier.testTag("switch_voice_background")
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Speech rate: ${((rateDraft * 10f).roundToInt() / 10f)}x",
            style = MaterialTheme.typography.labelMedium,
            color = ElectricVioletSoft
        )
        Slider(
            value = rateDraft,
            onValueChange = { rateDraft = it },
            onValueChangeFinished = {
                onUpdateVoicePreferences(
                    settings.voiceEnabled,
                    settings.voiceProgressEnabled,
                    settings.voiceFinalReportOnly,
                    rateDraft,
                    settings.voiceSpeakInBackground
                )
            },
            enabled = settings.voiceEnabled,
            valueRange = 0.7f..1.8f,
            colors = SliderDefaults.colors(thumbColor = NeonCyan, activeTrackColor = NeonCyan),
            modifier = Modifier.testTag("voice_speech_rate_slider")
        )
        if (isTtsSpeaking) {
            OutlinedButton(
                onClick = onStopSpeaking,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_stop_speaking_button"),
                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.7f))
            ) {
                Icon(Icons.Rounded.VolumeOff, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Stop Speaking", color = StatusWarning)
            }
        }
    }
}

@Composable
fun SettingsBackupTransferCard(
    onExportSettingsJson: () -> String,
    onImportSettingsJson: (String) -> Boolean,
    onRerunOnboarding: () -> Unit
) {
    val context = LocalContext.current
    var showImportDialog by remember { mutableStateOf(false) }
    var importDraft by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf<String?>(null) }

    NemoCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Backup, contentDescription = null, tint = NeonCyan)
            Text("Settings Export / Import (No Secrets)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Transfers model, budgets, safety rules, allowlist, monitoring, and voice preferences as JSON. Your API key and companion pairing secrets are never exported.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val payload = onExportSettingsJson()
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("NEMO AI Settings", payload))
                    statusText = "Exported settings JSON to clipboard (secrets omitted)."
                },
                modifier = Modifier.weight(1f).height(48.dp).testTag("export_settings_copy_button"),
                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f))
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp), tint = NeonCyan)
                Spacer(Modifier.width(6.dp))
                Text("Copy JSON", color = NeonCyan)
            }
            OutlinedButton(
                onClick = {
                    val payload = onExportSettingsJson()
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_SUBJECT, "NEMO AI Settings Backup (No Secrets)")
                        putExtra(Intent.EXTRA_TEXT, payload)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(shareIntent, "Share NEMO AI Settings"))
                    }
                },
                modifier = Modifier.weight(1f).height(48.dp).testTag("export_settings_share_button"),
                border = BorderStroke(1.dp, CharcoalBorder)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = ElectricVioletSoft)
                Spacer(Modifier.width(6.dp))
                Text("Share", color = TextPrimary)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    importDraft = ""
                    showImportDialog = true
                },
                modifier = Modifier.weight(1f).height(48.dp).testTag("import_settings_button"),
                border = BorderStroke(1.dp, CharcoalBorder)
            ) {
                Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(16.dp), tint = NeonCyan)
                Spacer(Modifier.width(6.dp))
                Text("Import JSON", color = TextPrimary)
            }
            OutlinedButton(
                onClick = onRerunOnboarding,
                modifier = Modifier.weight(1f).height(48.dp).testTag("rerun_onboarding_button"),
                border = BorderStroke(1.dp, CharcoalBorder)
            ) {
                Icon(Icons.Rounded.PlayCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = ElectricVioletSoft)
                Spacer(Modifier.width(6.dp))
                Text("Setup Wizard", color = TextPrimary)
            }
        }
        statusText?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.labelMedium, color = NeonCyan)
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = CharcoalSurface,
            title = { Text("Import Settings JSON", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Paste an exported NEMO AI settings JSON payload below. Existing API keys remain untouched.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = importDraft,
                        onValueChange = { importDraft = it },
                        label = { Text("Settings JSON") },
                        minLines = 5,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth().testTag("import_settings_json_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ok = onImportSettingsJson(importDraft)
                        if (ok) {
                            showImportDialog = false
                            statusText = "Settings imported."
                        } else {
                            statusText = "Invalid settings JSON."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian),
                    modifier = Modifier.testTag("confirm_import_settings_button")
                ) {
                    Text("Import", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun AccessibilityAllowlistDialog(
    currentSelection: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<LaunchableAppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var selected by remember(currentSelection) { mutableStateOf(currentSelection) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                    .mapNotNull { info ->
                        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                        val label = info.loadLabel(pm)?.toString().orEmpty().ifBlank { pkg }
                        LaunchableAppEntry(label = label, packageName = pkg)
                    }
                    .distinctBy { it.packageName }
                    .sortedBy { it.label.lowercase() }
            }.getOrDefault(emptyList())
        }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalSurface,
        title = { Text("Accessibility App Allowlist", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "When empty, NEMO AI can inspect any non-sensitive app. Select specific packages to restrict accessibility inspection solely to those apps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Filter apps") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (selected.isEmpty()) "Mode: All non-sensitive apps" else "${selected.size} app(s) allowed",
                        style = MaterialTheme.typography.labelMedium,
                        color = NeonCyan
                    )
                    if (selected.isNotEmpty()) {
                        TextButton(onClick = { selected = emptySet() }) {
                            Text("Allow All", color = StatusError)
                        }
                    }
                }
                if (loading) {
                    Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = NeonCyan, modifier = Modifier.size(28.dp))
                    }
                } else {
                    val filtered = apps.filter {
                        searchQuery.isBlank() ||
                            it.label.contains(searchQuery, ignoreCase = true) ||
                            it.packageName.contains(searchQuery, ignoreCase = true)
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            val isChecked = selected.contains(app.packageName)
                            Surface(
                                color = CharcoalElevated,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (isChecked) NeonCyan.copy(alpha = 0.6f) else CharcoalBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selected = if (isChecked) selected - app.packageName else selected + app.packageName
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            selected = if (checked) selected + app.packageName else selected - app.packageName
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(app.label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(selected) },
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian),
                modifier = Modifier.testTag("save_allowlist_button")
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
