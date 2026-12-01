package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.companion.CompanionScope
import com.example.companion.CompanionServerState
import com.example.companion.CompanionServerStatus
import com.example.companion.PageContextPayload
import com.example.companion.PairingChallenge
import com.example.data.PairedDevice
import com.example.settings.ProviderSettings
import com.example.ui.components.NemoCard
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
import com.example.ui.theme.VioletContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompanionScreen(
    settings: ProviderSettings,
    companionStatus: CompanionServerStatus,
    pairingChallenge: PairingChallenge?,
    pairedDevices: List<PairedDevice>,
    latestPageContext: PageContextPayload?,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleAllowLan: (Boolean) -> Unit,
    onGeneratePairingCode: () -> Unit,
    onUpdateDeviceScopes: (String, Set<CompanionScope>) -> Unit,
    onDisconnectDevice: (String) -> Unit,
    onRevokeDevice: (String) -> Unit,
    onDeleteDevice: (String) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showLanWarningDialog by remember { mutableStateOf(false) }
    var copyFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pairingChallenge?.pairingId) {
        while (pairingChallenge != null) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val jsonParser = remember { Json { ignoreUnknownKeys = true } }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DeepObsidian),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 800.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onBack != null) {
                            IconButton(onClick = onBack, modifier = Modifier.testTag("companion_back_button")) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                            }
                        }
                        Icon(Icons.Rounded.Extension, contentDescription = null, tint = NeonCyan)
                        Column {
                            Text("Browser Companion", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                            Text("Encrypted ECDH + AES-GCM bridge", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                    val (statusLabel, statusFg, statusBg) = when {
                        companionStatus.state == CompanionServerState.OFF -> Triple("OFF", TextMuted, CharcoalElevated)
                        companionStatus.state == CompanionServerState.STARTING -> Triple("STARTING", StatusWarning, CharcoalElevated)
                        companionStatus.state == CompanionServerState.ERROR -> Triple("ERROR", StatusError, CharcoalElevated)
                        companionStatus.connectedDeviceCount > 0 -> Triple(
                            companionStatus.statusLabel.ifBlank { "${companionStatus.connectedDeviceCount} CONNECTED" },
                            StatusSuccess,
                            CyanContainer
                        )
                        companionStatus.statusLabel.contains("re-pair", ignoreCase = true) -> Triple(
                            "NEEDS RE-PAIRING",
                            StatusWarning,
                            CharcoalElevated
                        )
                        else -> Triple(
                            companionStatus.statusLabel.ifBlank { "WAITING" },
                            NeonCyan,
                            CyanContainer
                        )
                    }
                    StatusPill(label = statusLabel, fg = statusFg, bg = statusBg)
                }
            }

            // Server Control & Security Boundary
            item {
                NemoCard(glowAccent = settings.companionEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Local Companion WebSocket Server", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                text = when (companionStatus.state) {
                                    CompanionServerState.LISTENING ->
                                        "${companionStatus.statusLabel} • ws://${companionStatus.bindHost}:${companionStatus.port}"
                                    CompanionServerState.ERROR -> companionStatus.lastError ?: "Server error"
                                    else -> "Disabled by default (app works standalone)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = settings.companionEnabled,
                            onCheckedChange = onToggleEnabled,
                            modifier = Modifier.testTag("companion_master_switch")
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Allow LAN Binding (0.0.0.0)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            Text(
                                "Default is 127.0.0.1 loopback only. Enable LAN only for trusted desktop Chrome on the same Wi-Fi.",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (settings.companionAllowLan) StatusWarning else TextSecondary
                            )
                        }
                        Switch(
                            checked = settings.companionAllowLan,
                            onCheckedChange = { enableLan ->
                                if (enableLan) {
                                    showLanWarningDialog = true
                                } else {
                                    onToggleAllowLan(false)
                                }
                            },
                            modifier = Modifier.testTag("companion_lan_switch")
                        )
                    }

                    if (settings.companionAllowLan) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            color = CharcoalElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.6f))
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(18.dp))
                                Text(
                                    "LAN binding active (0.0.0.0). Only chrome-extension:// origins with a valid one-time pairing code can connect.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusWarning
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = StatusSuccess, modifier = Modifier.size(16.dp))
                        Text(
                            "Your NVIDIA API key never leaves this Android device.",
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusSuccess
                        )
                    }
                }
            }

            // One-Time 8-Digit Pairing Code Card
            item {
                NemoCard(glowAccent = pairingChallenge != null && !pairingChallenge.isExpired(nowMs)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = ElectricVioletSoft)
                        Text("Pair New Extension", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Generates a single-use 8-digit pairing code valid for 2 minutes (ECDH P-256 + HKDF + AES-GCM).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(12.dp))

                    Button(
                        onClick = {
                            if (!settings.companionEnabled) {
                                onToggleEnabled(true)
                            }
                            onGeneratePairingCode()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("generate_pairing_code_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Generate 8-Digit Pairing Code", fontWeight = FontWeight.Bold)
                    }

                    if (pairingChallenge != null) {
                        val remainingSec = ((pairingChallenge.expiresAt - nowMs) / 1000L).coerceAtLeast(0L)
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = CharcoalElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (remainingSec > 0) NeonCyan.copy(alpha = 0.6f) else StatusError)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = if (remainingSec > 0) pairingChallenge.code else "EXPIRED",
                                    fontSize = 30.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    letterSpacing = 4.sp,
                                    color = if (remainingSec > 0) NeonCyan else StatusError,
                                    modifier = Modifier.testTag("pairing_code_value")
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = if (remainingSec > 0) "Expires in ${remainingSec}s (single use)" else "Generate a new code to pair",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (remainingSec > 0) TextSecondary else StatusError
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = pairingChallenge.qrPayload,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = ElectricVioletSoft
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            copyToClipboard(context, "NEMO Pairing Code", pairingChallenge.code)
                                            copyFeedback = "Copied 8-digit code"
                                        }
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Copy Code")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            copyToClipboard(context, "NEMO QR Payload", pairingChallenge.qrPayload)
                                            copyFeedback = "Copied QR payload"
                                        }
                                    ) {
                                        Text("Copy QR Text")
                                    }
                                }
                                if (!copyFeedback.isNullOrBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(copyFeedback!!, style = MaterialTheme.typography.labelSmall, color = StatusSuccess)
                                }
                            }
                        }
                    }
                }
            }

            // Latest Untrusted Page Context from Companion
            if (latestPageContext != null) {
                item {
                    NemoCard {
                        Text("Last Received Extension Page Context (Untrusted Data)", style = MaterialTheme.typography.titleSmall, color = ElectricVioletSoft)
                        Spacer(Modifier.height(4.dp))
                        Text(latestPageContext.title.ifBlank { latestPageContext.url }, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Text(latestPageContext.url, style = MaterialTheme.typography.bodySmall, color = NeonCyan)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            latestPageContext.visibleTextSummary.take(220),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Paired Devices Header
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Devices, contentDescription = null, tint = NeonCyan)
                    Text("Paired Devices (${pairedDevices.size})", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }
            }

            if (pairedDevices.isEmpty()) {
                item {
                    NemoCard {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Devices, contentDescription = null, tint = TextMuted)
                            Text("No paired extensions yet", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                "Enable the server above, generate a 1-time 8-digit code, and enter it inside the Chrome or Kiwi Browser NEMO AI side panel.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else {
                items(pairedDevices, key = { it.id }) { device ->
                    PairedDeviceCard(
                        device = device,
                        isConnected = companionStatus.connectedDeviceIds.contains(device.id),
                        parsedScopes = runCatching {
                            jsonParser.decodeFromString<List<String>>(device.scopesJson)
                                .mapNotNull { CompanionScope.fromWireName(it) }
                                .toSet()
                        }.getOrDefault(emptySet()),
                        onToggleScope = { scope, checked ->
                            val current = runCatching {
                                jsonParser.decodeFromString<List<String>>(device.scopesJson)
                                    .mapNotNull { CompanionScope.fromWireName(it) }
                                    .toMutableSet()
                            }.getOrDefault(mutableSetOf())
                            if (checked) current.add(scope) else current.remove(scope)
                            onUpdateDeviceScopes(device.id, current)
                        },
                        onDisconnect = { onDisconnectDevice(device.id) },
                        onRevoke = { onRevokeDevice(device.id) },
                        onDelete = { onDeleteDevice(device.id) }
                    )
                }
            }

            // Browser Compatibility & Android Background Browsers Help Card
            item {
                NemoCard {
                    Text("Android Background Browsers (Important)", style = MaterialTheme.typography.titleSmall, color = NeonCyan)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "• Android pauses or freezes browser extension service workers when Chrome/Kiwi moves into the background.\n" +
                            "• Set both NEMO AI and your extension browser (e.g., Kiwi Browser) to Unrestricted battery usage in Android App Info.\n" +
                            "• For long multi-step browser tasks on a phone, keep the browser visible in Android Split-Screen or switch back to the browser tab so the extension auto-resumes over 127.0.0.1.\n" +
                            "• Standard Chrome for Android does not load extensions; use an extension-capable Chromium Android browser or desktop Chrome via LAN/ADB.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }
    }

    if (showLanWarningDialog) {
        AlertDialog(
            onDismissRequest = { showLanWarningDialog = false },
            containerColor = CharcoalSurface,
            title = { Text("Enable LAN Binding (0.0.0.0)?", color = StatusWarning) },
            text = {
                Text(
                    "Binding to 0.0.0.0 allows browsers on your local Wi-Fi network (such as Desktop Chrome) to reach the companion WebSocket port. Never use this on untrusted public Wi-Fi.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLanWarningDialog = false
                        onToggleAllowLan(true)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusWarning, contentColor = DeepObsidian)
                ) {
                    Text("Enable LAN Binding")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLanWarningDialog = false }) {
                    Text("Keep 127.0.0.1 Only")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PairedDeviceCard(
    device: PairedDevice,
    isConnected: Boolean,
    parsedScopes: Set<CompanionScope>,
    onToggleScope: (CompanionScope, Boolean) -> Unit,
    onDisconnect: () -> Unit,
    onRevoke: () -> Unit,
    onDelete: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }
    val expired = System.currentTimeMillis() > device.expiresAt

    NemoCard(glowAccent = isConnected && !device.isRevoked) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(device.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(device.origin, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            when {
                device.isRevoked -> StatusPill("REVOKED", StatusError, CharcoalElevated)
                expired -> StatusPill("EXPIRED", StatusWarning, CharcoalElevated)
                isConnected -> StatusPill("CONNECTED", StatusSuccess, CyanContainer)
                else -> StatusPill("PAIRED", ElectricVioletSoft, VioletContainer)
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            "Last seen: ${fmt.format(Date(device.lastSeenAt))}  •  Expires: ${fmt.format(Date(device.expiresAt))}",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )

        Spacer(Modifier.height(10.dp))
        Text("Granted Scopes", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompanionScope.entries.forEach { scopeItem ->
                val enabled = parsedScopes.contains(scopeItem)
                FilterChip(
                    selected = enabled,
                    enabled = !device.isRevoked,
                    onClick = { onToggleScope(scopeItem, !enabled) },
                    label = { Text(scopeItem.wireName) },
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
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isConnected) {
                OutlinedButton(
                    onClick = onDisconnect,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Disconnect")
                }
            }
            if (!device.isRevoked) {
                OutlinedButton(
                    onClick = onRevoke,
                    modifier = Modifier.weight(1f).height(48.dp),
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.6f))
                ) {
                    Icon(Icons.Rounded.Block, contentDescription = null, tint = StatusError, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Revoke", color = StatusError)
                }
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.Rounded.Delete, contentDescription = "Remove device record", tint = TextMuted)
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}
