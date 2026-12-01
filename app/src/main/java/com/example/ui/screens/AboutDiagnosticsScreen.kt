package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ai.ApiHealthState
import com.example.data.RecoveryEvent
import com.example.settings.LogEntry
import com.example.settings.ProviderSettings
import com.example.ui.components.NemoCard
import com.example.ui.components.OfflineApiBanner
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AboutDiagnosticsScreen(
    settings: ProviderSettings,
    apiHealthState: ApiHealthState,
    isNetworkAvailable: Boolean,
    isAccessibilityEnabled: Boolean,
    recentRecoveryEvents: List<RecoveryEvent>,
    recentLogs: List<LogEntry>,
    onExportRedactedLogs: () -> String,
    onClearBufferedLogs: () -> Unit,
    onClearCooldown: () -> Unit,
    onOpenSettings: () -> Unit,
    lastCrashReport: String? = null,
    onClearCrashReport: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (onBack != null) {
        BackHandler(onBack = onBack)
    }

    val context = LocalContext.current
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    var showLicenses by remember { mutableStateOf(false) }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.size(48.dp).testTag("diagnostics_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                        }
                    }
                    Column {
                        Text("About & Diagnostics", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                        Text("Redacted logs, API health, recovery events & build info", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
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

            // About Card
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
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = NeonCyan)
                            Text("NEMO AI", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        StatusPill(
                            label = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            bg = CyanContainer,
                            fg = NeonCyan
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Android-first autonomous AI agent with RecoveryEngine, WorkManager rate-limit resume, ContextManager, SpeechRecognizer/TTS voice control, local WebView session monitoring, and encrypted Companion extension bridge.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Model: ${settings.selectedModel.ifBlank { "(not selected)" }} • Accessibility: ${if (isAccessibilityEnabled) "ENABLED" else "DISABLED"} • API Key: ${if (settings.hasApiKey) "Stored in Keystore" else "Not Set"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Privacy Summary", style = MaterialTheme.typography.labelLarge, color = NeonCyan)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "• API key & companion pairing secrets remain in Android Keystore/EncryptedSharedPreferences and are never backed up to cloud or sent to extensions.\n" +
                            "• Password fields and sensitive packages are masked/blocked; untrusted web content is delimited.\n" +
                            "• Exported logs and crash reports redact Bearer tokens, API keys, and Cookie headers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showLicenses = !showLicenses },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("toggle_licenses_button"),
                        border = BorderStroke(1.dp, CharcoalBorder)
                    ) {
                        Text(
                            if (showLicenses) "Hide Open-Source Licenses" else "Open-Source Licenses",
                            color = NeonCyan
                        )
                    }
                    if (showLicenses) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "• Jetpack Compose, Material 3, Room, Navigation, WorkManager, Security Crypto (Apache-2.0)\n" +
                                "• OkHttp & MockWebServer (Apache-2.0)\n" +
                                "• Kotlin Coroutines & Kotlinx Serialization (Apache-2.0)\n" +
                                "• Companion Extension: React (MIT), Vite (MIT), Vitest (MIT)",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            if (!lastCrashReport.isNullOrBlank()) {
                item {
                    NemoCard(glowAccent = true) {
                        Text("Last Redacted Crash Report", style = MaterialTheme.typography.titleMedium, color = StatusWarning)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = lastCrashReport.take(1500),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            modifier = Modifier.testTag("last_crash_report_text")
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("NEMO AI Crash Report", lastCrashReport))
                                    actionFeedback = "Copied redacted crash report."
                                },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("copy_crash_report_button"),
                                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f))
                            ) {
                                Text("Copy", color = NeonCyan)
                            }
                            OutlinedButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "NEMO AI Redacted Crash Report")
                                        putExtra(Intent.EXTRA_TEXT, lastCrashReport)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, "Share Crash Report"))
                                    }
                                },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("share_crash_report_button"),
                                border = BorderStroke(1.dp, CharcoalBorder)
                            ) {
                                Text("Share", color = TextPrimary)
                            }
                            OutlinedButton(
                                onClick = onClearCrashReport,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("clear_crash_report_button"),
                                border = BorderStroke(1.dp, StatusError.copy(alpha = 0.6f))
                            ) {
                                Text("Clear", color = StatusError)
                            }
                        }
                    }
                }
            }

            // Redacted Log Export Card
            item {
                NemoCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.BugReport, contentDescription = null, tint = ElectricVioletSoft)
                        Text("Diagnostics Log Export (${recentLogs.size} buffered)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "All exported logs automatically redact API keys, Bearer tokens, and session cookies (Cookie, Set-Cookie, session/sid tokens).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val exported = onExportRedactedLogs()
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "NEMO AI Redacted Diagnostics")
                                    putExtra(Intent.EXTRA_TEXT, exported)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(shareIntent, "Share Redacted Diagnostics"))
                                    actionFeedback = "Opened Android Share sheet with redacted logs."
                                }.onFailure {
                                    actionFeedback = "No share target available."
                                }
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("export_logs_share_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share Logs", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                val exported = onExportRedactedLogs()
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("NEMO AI Redacted Logs", exported))
                                actionFeedback = "Copied ${exported.lines().size} redacted log lines to clipboard."
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("export_logs_copy_button"),
                            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f))
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp), tint = NeonCyan)
                            Spacer(Modifier.width(6.dp))
                            Text("Copy", color = NeonCyan)
                        }
                        IconButton(
                            onClick = {
                                onClearBufferedLogs()
                                actionFeedback = "Diagnostic buffer cleared."
                            },
                            modifier = Modifier.size(48.dp).testTag("clear_logs_button")
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear log buffer", tint = TextSecondary)
                        }
                    }
                    actionFeedback?.let { msg ->
                        Spacer(Modifier.height(8.dp))
                        Text(msg, style = MaterialTheme.typography.bodyMedium, color = StatusSuccess)
                    }
                }
            }

            // Recent Recovery Events
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Recent Recovery Events (${recentRecoveryEvents.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                }
            }

            if (recentRecoveryEvents.isEmpty()) {
                item {
                    NemoCard {
                        Text(
                            text = "No recovery events recorded yet. Failure classifications, 3-strike escalations, and checkpoint restores appear here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                items(recentRecoveryEvents.take(20), key = { "rec_${it.id}" }) { ev ->
                    Surface(
                        color = CharcoalElevated.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CharcoalBorder),
                        modifier = Modifier.fillMaxWidth().testTag("diagnostics_recovery_item")
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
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
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${ev.sourceLabel} • ${ev.outcome}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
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

            // Recent Redacted Logs
            item {
                Text(
                    text = "Redacted System Logs (${recentLogs.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            if (recentLogs.isEmpty()) {
                item {
                    NemoCard {
                        Text(
                            text = "No diagnostic log entries recorded in this session yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                items(recentLogs.asReversed().take(50)) { entry ->
                    val levelColor = when (entry.level) {
                        "E" -> StatusError
                        "W" -> StatusWarning
                        else -> NeonCyan
                    }
                    Surface(
                        color = CharcoalElevated.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, CharcoalBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("[${entry.level}/${entry.tag}]", style = MaterialTheme.typography.labelSmall, color = levelColor)
                                Text(timeFmt.format(Date(entry.timestampMs)), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(entry.message, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                    }
                }
            }
        }
    }
}
