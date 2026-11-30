package com.example.ui.screens

import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.browser.BrowserController
import com.example.browser.BrowserLiveState
import com.example.data.BrowserSession
import com.example.data.SessionStatus
import com.example.settings.ProviderSettings
import com.example.ui.components.EmergencyStopButton
import com.example.ui.components.NemoCard
import com.example.ui.components.SessionHealthBadge
import com.example.ui.components.SessionMonitoringDisclaimerCard
import com.example.ui.components.SessionStatusBadge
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionsScreen(
    sessions: List<BrowserSession>,
    defaultSettings: ProviderSettings,
    isNetworkAvailable: Boolean,
    browserLiveState: BrowserLiveState,
    browserController: BrowserController,
    hasAnyActiveWork: Boolean,
    onSaveSession: (
        editingId: Long?,
        name: String,
        url: String,
        intervalSec: Int,
        maxAttempts: Int,
        retryDelaySec: Int,
        maxDurationMin: Int,
        notifyOnDisconnect: Boolean,
        autoReconnect: Boolean,
        preservePage: Boolean
    ) -> Unit,
    onStartSession: (Long) -> Unit,
    onStopSession: (Long) -> Unit,
    onDeleteSession: (Long) -> Unit,
    onRequestSafeReload: (Long) -> Unit,
    onConfirmUnsafeReload: (Long, Boolean) -> Unit,
    onOpenControlledUrl: (String) -> Unit,
    onEmergencyStopAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showEditorDialog by remember { mutableStateOf(false) }
    var editingSession by remember { mutableStateOf<BrowserSession?>(null) }
    var showWebViewPreview by remember { mutableStateOf(false) }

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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Website Sessions",
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = if (isNetworkAvailable) "Network Online • Controlled WebView" else "Network Offline • Waiting for connectivity",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isNetworkAvailable) NeonCyan else StatusWarning
                        )
                    }
                    Button(
                        onClick = {
                            editingSession = null
                            showEditorDialog = true
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("add_session_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Create session")
                        Spacer(Modifier.width(4.dp))
                        Text("New", fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (hasAnyActiveWork) {
                item {
                    EmergencyStopButton(onEmergencyStop = onEmergencyStopAll)
                }
            }

            // Controlled WebView Live Inspector Card
            item {
                NemoCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Controlled WebView", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                text = if (browserLiveState.isTabOpen) {
                                    browserLiveState.currentUrl.ifBlank { "Loading..." }
                                } else {
                                    "Persistent cookies & DOM storage ready"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (browserLiveState.renderProcessCrashed) StatusError else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { showWebViewPreview = !showWebViewPreview },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("toggle_webview_preview_button"),
                            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                imageVector = if (showWebViewPreview) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = null,
                                tint = NeonCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (showWebViewPreview) "Hide Browser" else "Show Browser", color = NeonCyan)
                        }
                    }

                    AnimatedVisibility(visible = showWebViewPreview) {
                        Column(modifier = Modifier.padding(top = 12.dp)) {
                            ControlledWebViewContainer(
                                browserController = browserController,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(340.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        }
                    }
                }
            }

            if (sessions.isEmpty()) {
                item {
                    NemoCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = "No browser sessions",
                                tint = NeonCyan,
                                modifier = Modifier.size(44.dp)
                            )
                            Text("No Monitored Website Sessions", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                text = "Create a session to monitor page health locally, protect unsaved form work before reloads, and auto-reconnect with bounded retries.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else {
                items(sessions, key = { it.id }) { session ->
                    NemoCard(
                        glowAccent = session.status == SessionStatus.MONITORING,
                        modifier = Modifier.testTag("session_card_${session.id}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SessionStatusBadge(session.status)
                            SessionHealthBadge(session.healthState)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(session.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text(
                            text = session.url,
                            style = MaterialTheme.typography.bodyMedium,
                            color = NeonCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Interval: ${session.monitoringIntervalMs / 1000L}s • Reconnects: ${session.reconnectAttempts}/${session.maxReconnectAttempts} • Max Dur: ${session.maxDurationMs / 60_000L}m",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        Spacer(Modifier.height(8.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            HealthCheckChip("Network", session.networkAvailable)
                            HealthCheckChip("Loaded", session.pageLoaded)
                            HealthCheckChip("JS Ping", session.pageResponsive)
                            HealthCheckChip("HTTP OK", session.httpReachable)
                            HealthCheckChip("No Login Wall", !session.loginRequired)
                            HealthCheckChip("Render OK", !session.pageCrashed)
                        }

                        session.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                            Spacer(Modifier.height(8.dp))
                            Text(err, style = MaterialTheme.typography.bodyMedium, color = StatusWarning)
                        }

                        if (session.pendingReloadPrompt) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = CharcoalElevated,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.7f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(18.dp))
                                        Text(
                                            text = "Reload Blocked — Unsaved Work Protected",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = StatusWarning
                                        )
                                    }
                                    Text(
                                        text = session.unsavedWorkReason ?: "Unsaved form input or active transfer detected.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { onConfirmUnsafeReload(session.id, false) },
                                            modifier = Modifier.weight(1f).height(48.dp)
                                        ) {
                                            Text("Keep Page")
                                        }
                                        Button(
                                            onClick = { onConfirmUnsafeReload(session.id, true) },
                                            modifier = Modifier.weight(1f).height(48.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = StatusWarning, contentColor = DeepObsidian)
                                        ) {
                                            Text("Reload Anyway", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (session.status == SessionStatus.MONITORING || session.status == SessionStatus.WAITING_FOR_USER) {
                                OutlinedButton(
                                    onClick = { onStopSession(session.id) },
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("stop_session_${session.id}"),
                                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.7f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusError)
                                ) {
                                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Stop")
                                }
                            } else {
                                Button(
                                    onClick = { onStartSession(session.id) },
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("start_session_${session.id}"),
                                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Start", fontWeight = FontWeight.Bold)
                                }
                            }

                            IconButton(
                                onClick = {
                                    onOpenControlledUrl(session.url)
                                    showWebViewPreview = true
                                    onRequestSafeReload(session.id)
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Safe reload in WebView", tint = NeonCyan)
                            }

                            IconButton(
                                onClick = {
                                    editingSession = session
                                    showEditorDialog = true
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit session", tint = ElectricVioletSoft)
                            }

                            IconButton(
                                onClick = { onDeleteSession(session.id) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete session", tint = TextSecondary)
                            }
                        }
                    }
                }
            }

            item {
                SessionMonitoringDisclaimerCard()
            }
        }
    }

    if (showEditorDialog) {
        SessionEditorDialog(
            initial = editingSession,
            defaults = defaultSettings,
            onDismiss = { showEditorDialog = false },
            onSave = { name, url, intervalSec, maxAttempts, retrySec, maxDurMin, notify, autoReconnect, preserve ->
                onSaveSession(
                    editingSession?.id,
                    name,
                    url,
                    intervalSec,
                    maxAttempts,
                    retrySec,
                    maxDurMin,
                    notify,
                    autoReconnect,
                    preserve
                )
                showEditorDialog = false
            }
        )
    }
}

@Composable
private fun HealthCheckChip(label: String, ok: Boolean) {
    val bg = if (ok) CyanContainer.copy(alpha = 0.6f) else CharcoalElevated
    val fg = if (ok) StatusSuccess else StatusWarning
    StatusPill(label = label, bg = bg, fg = fg)
}

@Composable
private fun ControlledWebViewContainer(
    browserController: BrowserController,
    modifier: Modifier = Modifier
) {
    var containerRef by remember { mutableStateOf<FrameLayout?>(null) }

    DisposableEffect(browserController) {
        onDispose {
            containerRef?.let { browserController.detachFromContainer(it) }
        }
    }

    AndroidView(
        factory = { ctx ->
            FrameLayout(ctx).also { frame ->
                containerRef = frame
                browserController.attachToContainer(frame)
            }
        },
        modifier = modifier
    )
}

@Composable
private fun SessionEditorDialog(
    initial: BrowserSession?,
    defaults: ProviderSettings,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        url: String,
        intervalSec: Int,
        maxAttempts: Int,
        retrySec: Int,
        maxDurMin: Int,
        notifyOnDisconnect: Boolean,
        autoReconnect: Boolean,
        preservePage: Boolean
    ) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: "https://") }
    var intervalSec by remember {
        mutableStateOf(((initial?.monitoringIntervalMs ?: (defaults.defaultMonitorIntervalSec * 1000L)) / 1000L).toString())
    }
    var maxAttempts by remember {
        mutableStateOf((initial?.maxReconnectAttempts ?: defaults.defaultMonitorMaxReconnects).toString())
    }
    var retrySec by remember {
        mutableStateOf(((initial?.retryDelayMs ?: (defaults.defaultMonitorRetryDelaySec * 1000L)) / 1000L).toString())
    }
    var maxDurMin by remember {
        mutableStateOf(((initial?.maxDurationMs ?: (defaults.defaultMonitorMaxDurationMin * 60_000L)) / 60_000L).toString())
    }
    var notify by remember { mutableStateOf(initial?.notifyOnDisconnect ?: defaults.defaultMonitorNotifyOnDisconnect) }
    var autoReconnect by remember { mutableStateOf(initial?.autoReconnect ?: defaults.defaultMonitorAutoReconnect) }
    var preservePage by remember { mutableStateOf(initial?.preservePage ?: defaults.defaultMonitorPreservePage) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalSurface,
        title = {
            Text(
                text = if (initial == null) "New Browser Session" else "Edit Browser Session",
                color = TextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Session Name") },
                    placeholder = { Text("Dashboard Monitor") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("session_name_input")
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Website URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("session_url_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = intervalSec,
                        onValueChange = { intervalSec = it.filter(Char::isDigit) },
                        label = { Text("Interval (s)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxAttempts,
                        onValueChange = { maxAttempts = it.filter(Char::isDigit) },
                        label = { Text("Max Retries") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = retrySec,
                        onValueChange = { retrySec = it.filter(Char::isDigit) },
                        label = { Text("Retry Delay (s)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxDurMin,
                        onValueChange = { maxDurMin = it.filter(Char::isDigit) },
                        label = { Text("Max Dur (min)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                ToggleRow("Auto-reconnect with backoff", autoReconnect) { autoReconnect = it }
                ToggleRow("Notify on disconnect", notify) { notify = it }
                ToggleRow("Preserve page / check unsaved work", preservePage) { preservePage = it }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        name,
                        url,
                        intervalSec.toIntOrNull() ?: 30,
                        maxAttempts.toIntOrNull() ?: 5,
                        retrySec.toIntOrNull() ?: 2,
                        maxDurMin.toIntOrNull() ?: 30,
                        notify,
                        autoReconnect,
                        preservePage
                    )
                },
                modifier = Modifier.testTag("save_session_button"),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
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

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
