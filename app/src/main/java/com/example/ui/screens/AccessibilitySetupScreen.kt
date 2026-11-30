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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.components.NemoCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun AccessibilitySetupScreen(
    isServiceEnabled: Boolean,
    onRefreshStatus: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp).testTag("accessibility_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                    Column {
                        Text("Accessibility Engine", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                        Text("Manual Opt-In via Android Settings", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                }
            }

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
                            Icon(
                                imageVector = Icons.Rounded.AccessibilityNew,
                                contentDescription = "Accessibility status",
                                tint = if (isServiceEnabled) StatusSuccess else StatusWarning
                            )
                            Text("Service Status", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        StatusPill(
                            label = if (isServiceEnabled) "ENABLED" else "DISABLED",
                            bg = if (isServiceEnabled) CyanContainer else CharcoalElevated,
                            fg = if (isServiceEnabled) StatusSuccess else StatusWarning,
                            modifier = Modifier.testTag("accessibility_live_status_badge")
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (isServiceEnabled) {
                            "NEMO AI Screen Assistant is active. The agent can inspect compact UI hierarchies and perform user-confirmed UI interactions."
                        } else {
                            "NEMO AI Screen Assistant is currently disabled. Enable it in Android Accessibility Settings to let the agent inspect screens and interact with Android apps."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )

                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = onOpenAccessibilitySettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("open_accessibility_settings_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Open Android Accessibility Settings", fontWeight = FontWeight.Bold)
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onRefreshStatus,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("refresh_accessibility_status_button"),
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = NeonCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Refresh Live Status", color = NeonCyan)
                    }
                }
            }

            item {
                NemoCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = NeonCyan)
                        Text("Why NEMO AI Uses Accessibility", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "• Read compact visible UI snapshots across apps using official Android AccessibilityService APIs.\n" +
                            "• Click, enter text, scroll, press back, and wait for screen transitions when you assign UI tasks.\n" +
                            "• Never requires root access or private APIs.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }

            item {
                NemoCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = StatusSuccess)
                        Text("Privacy & Safety Guarantees", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "• Password fields are always masked ([REDACTED PASSWORD]) and never read or sent to the AI model.\n" +
                            "• Full view trees are never uploaded; only compact, size-capped visible node snapshots are used.\n" +
                            "• Clicking or typing on send, submit, delete, buy, or pay controls is blocked in code until you approve via the confirmation sheet.\n" +
                            "• If an app hides its UI nodes, NEMO AI reports 'not accessible' and asks you to act instead of guessing.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}
