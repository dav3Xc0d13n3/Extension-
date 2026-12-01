package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.settings.BrowserLinkPreference
import com.example.settings.ProviderSettings
import com.example.ui.ConnectionTestState
import com.example.ui.components.NemoCard
import com.example.ui.components.StatusPill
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
import kotlin.math.roundToInt

private const val TOTAL_ONBOARDING_STEPS = 6

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    settings: ProviderSettings,
    connectionTestState: ConnectionTestState,
    isAccessibilityEnabled: Boolean,
    onUpdateApiKey: (String) -> Unit,
    onTestConnection: () -> Unit,
    onSelectModel: (String) -> Unit,
    onRefreshAccessibilityStatus: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onUpdateAccessibilityAllowlist: (Set<String>) -> Unit,
    onUpdateAgentSafetySettings: (Int, BrowserLinkPreference, Boolean, Boolean) -> Unit,
    onUpdateVoicePreferences: (Boolean, Boolean, Boolean, Float, Boolean) -> Unit,
    onUpdateOnboardingState: (completed: Boolean, step: Int) -> Unit,
    onCompleteOrSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var step by remember(settings.onboardingStep) {
        mutableIntStateOf(settings.onboardingStep.coerceIn(0, TOTAL_ONBOARDING_STEPS - 1))
    }
    var apiKeyDraft by remember(settings.apiKey) { mutableStateOf(settings.apiKey) }
    var showKey by rememberSaveable { mutableStateOf(false) }
    var showAllowlistDialog by remember { mutableStateOf(false) }

    var speechRateDraft by remember(settings.voiceSpeechRate) { mutableFloatStateOf(settings.voiceSpeechRate) }

    var notificationGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationGranted = granted
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshAccessibilityStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    BackHandler {
        if (step > 0) {
            step -= 1
            onUpdateOnboardingState(false, step)
        } else {
            onUpdateOnboardingState(true, step)
            onCompleteOrSkip()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DeepObsidian),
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text("NEMO AI Setup", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                        Text(
                            "Step ${step + 1} of $TOTAL_ONBOARDING_STEPS • Resumable & optional",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    TextButton(
                        onClick = {
                            onUpdateOnboardingState(true, step)
                            onCompleteOrSkip()
                        },
                        modifier = Modifier.testTag("onboarding_skip_button")
                    ) {
                        Text("Skip Setup", color = NeonCyan)
                    }
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (step + 1).toFloat() / TOTAL_ONBOARDING_STEPS.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = NeonCyan,
                    trackColor = CharcoalElevated
                )
            }

            item {
                when (step) {
                    0 -> NemoCard(glowAccent = true) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Key, contentDescription = null, tint = NeonCyan)
                            Text("1. NVIDIA API Key & Model", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Your key is encrypted in Android Keystore and never logged, backed up, or sent to any companion browser.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = apiKeyDraft,
                            onValueChange = {
                                apiKeyDraft = it
                                onUpdateApiKey(it)
                            },
                            label = { Text("NVIDIA API Key") },
                            placeholder = { Text("nvapi-...") },
                            singleLine = true,
                            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showKey = !showKey }) {
                                    Icon(
                                        imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (showKey) "Hide key" else "Show key"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("onboarding_api_key_input")
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = onTestConnection,
                            enabled = connectionTestState !is ConnectionTestState.Testing,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("onboarding_test_connection_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                        ) {
                            if (connectionTestState is ConnectionTestState.Testing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = DeepObsidian, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Testing...")
                            } else {
                                Text("Test Connection & Load Models", fontWeight = FontWeight.Bold)
                            }
                        }
                        when (connectionTestState) {
                            is ConnectionTestState.Success -> {
                                Spacer(Modifier.height(8.dp))
                                Text(connectionTestState.message, style = MaterialTheme.typography.bodySmall, color = StatusSuccess)
                            }
                            is ConnectionTestState.Error -> {
                                Spacer(Modifier.height(8.dp))
                                Text(connectionTestState.message, style = MaterialTheme.typography.bodySmall, color = StatusError)
                            }
                            else -> Unit
                        }
                        if (settings.availableModels.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text("Select Model (${settings.availableModels.size} loaded)", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                settings.availableModels.take(12).forEach { modelId ->
                                    FilterChip(
                                        selected = settings.selectedModel == modelId,
                                        onClick = { onSelectModel(modelId) },
                                        label = { Text(modelId) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = CyanContainer,
                                            selectedLabelColor = NeonCyan
                                        )
                                    )
                                }
                            }
                        }
                    }

                    1 -> NemoCard(glowAccent = true) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Notifications, contentDescription = null, tint = NeonCyan)
                            Text("2. Notifications & Foreground Execution", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "NEMO AI runs autonomous tasks inside a visible foreground notification and alerts you when confirmations, plan previews, or completions happen.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        StatusPill(
                            label = if (notificationGranted) "NOTIFICATIONS GRANTED" else "PERMISSION NEEDED",
                            bg = if (notificationGranted) CyanContainer else CharcoalElevated,
                            fg = if (notificationGranted) StatusSuccess else StatusWarning
                        )
                        if (!notificationGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("onboarding_notif_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                            ) {
                                Text("Grant Notification Permission", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    2 -> NemoCard(glowAccent = true) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.AccessibilityNew, contentDescription = null, tint = NeonCyan)
                                Text("3. Accessibility & App Allowlist", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            }
                            StatusPill(
                                label = if (isAccessibilityEnabled) "ENABLED" else "DISABLED",
                                bg = if (isAccessibilityEnabled) CyanContainer else CharcoalElevated,
                                fg = if (isAccessibilityEnabled) StatusSuccess else StatusWarning
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Optional for web-only tasks, required to read/tap other Android apps. Passwords are always masked, and you can restrict which apps NEMO may inspect.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onOpenAccessibilitySettings,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("onboarding_accessibility_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                        ) {
                            Text("Open Android Accessibility Settings", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { showAllowlistDialog = true },
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("onboarding_allowlist_button"),
                            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f))
                        ) {
                            Text(
                                if (settings.accessibilityAllowlistPackages.isEmpty()) {
                                    "Configure Allowed Apps (Currently All Non-Sensitive)"
                                } else {
                                    "Allowed Apps (${settings.accessibilityAllowlistPackages.size} selected)"
                                },
                                color = NeonCyan
                            )
                        }
                    }

                    3 -> NemoCard(glowAccent = true) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, tint = NeonCyan)
                            Text("4. Battery & Background Reliability", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Android OEM battery savers can freeze background tasks or companion browsers like Kiwi. Setting NEMO AI and your browser to Unrestricted battery mode prevents dropped connections.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("onboarding_battery_button"),
                            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f))
                        ) {
                            Text("Open App Battery Settings", color = NeonCyan)
                        }
                    }

                    4 -> NemoCard(glowAccent = true) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Language, contentDescription = null, tint = NeonCyan)
                            Text("5. Link Opening & Plan Preview", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Choose which single browser handles open_url calls (no silent fallback to another browser).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            BrowserLinkPreference.entries.forEach { pref ->
                                FilterChip(
                                    selected = settings.openLinksIn == pref,
                                    onClick = {
                                        onUpdateAgentSafetySettings(
                                            settings.maxIterationsPerTask,
                                            pref,
                                            settings.askBeforeRunningPlans,
                                            settings.companionAllowWebViewFallback
                                        )
                                    },
                                    label = { Text(pref.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CyanContainer,
                                        selectedLabelColor = NeonCyan
                                    )
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Ask before running plans", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                Text(
                                    "Preview and edit generated steps before execution.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Switch(
                                checked = settings.askBeforeRunningPlans,
                                onCheckedChange = { ask ->
                                    onUpdateAgentSafetySettings(
                                        settings.maxIterationsPerTask,
                                        settings.openLinksIn,
                                        ask,
                                        settings.companionAllowWebViewFallback
                                    )
                                }
                            )
                        }
                    }

                    else -> NemoCard(glowAccent = true) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = NeonCyan)
                            Text("6. Voice Controls & Narration", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Configure hands-free mic input and verified-only TTS narration.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Enable Voice Controls & TTS", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            Switch(
                                checked = settings.voiceEnabled,
                                onCheckedChange = { enabled ->
                                    onUpdateVoicePreferences(
                                        enabled,
                                        settings.voiceProgressEnabled,
                                        settings.voiceFinalReportOnly,
                                        speechRateDraft,
                                        settings.voiceSpeakInBackground
                                    )
                                }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Final report only (skip step speech)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            Switch(
                                checked = settings.voiceFinalReportOnly,
                                enabled = settings.voiceEnabled,
                                onCheckedChange = { finalOnly ->
                                    onUpdateVoicePreferences(
                                        settings.voiceEnabled,
                                        !finalOnly,
                                        finalOnly,
                                        speechRateDraft,
                                        settings.voiceSpeakInBackground
                                    )
                                }
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Speech rate: ${((speechRateDraft * 10f).roundToInt() / 10f)}x",
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricVioletSoft
                        )
                        Slider(
                            value = speechRateDraft,
                            onValueChange = { speechRateDraft = it },
                            onValueChangeFinished = {
                                onUpdateVoicePreferences(
                                    settings.voiceEnabled,
                                    settings.voiceProgressEnabled,
                                    settings.voiceFinalReportOnly,
                                    speechRateDraft,
                                    settings.voiceSpeakInBackground
                                )
                            },
                            valueRange = 0.7f..1.8f,
                            colors = SliderDefaults.colors(thumbColor = NeonCyan, activeTrackColor = NeonCyan)
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (step > 0) {
                        OutlinedButton(
                            onClick = {
                                step -= 1
                                onUpdateOnboardingState(false, step)
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("onboarding_back_button"),
                            border = BorderStroke(1.dp, CharcoalBorder)
                        ) {
                            Text("Back", color = TextPrimary)
                        }
                    }
                    if (step < TOTAL_ONBOARDING_STEPS - 1) {
                        Button(
                            onClick = {
                                step += 1
                                onUpdateOnboardingState(false, step)
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("onboarding_next_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                        ) {
                            Text("Next Step", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = {
                                onUpdateOnboardingState(true, step)
                                onCompleteOrSkip()
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("onboarding_finish_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = StatusSuccess, contentColor = DeepObsidian)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Finish Setup", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "You can return to Settings anytime to adjust keys, allowlists, or re-run this wizard.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        }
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
