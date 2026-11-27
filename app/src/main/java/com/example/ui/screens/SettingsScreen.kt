package com.example.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.settings.ProviderSettings
import com.example.ui.ConnectionTestState
import com.example.ui.components.AndroidServiceDisclaimerCard
import com.example.ui.components.NemoCard
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricVioletSoft
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    settings: ProviderSettings,
    connectionTestState: ConnectionTestState,
    onUpdateApiKey: (String) -> Unit,
    onUpdateBaseUrl: (String) -> Unit,
    onResetBaseUrl: () -> Unit,
    onSelectModel: (String) -> Unit,
    onTestConnection: () -> Unit,
    onUpdateBudgets: (maxReq: Int, maxTok: Int, maxDurSec: Int) -> Unit,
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
                Text("Settings", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                Text(
                    "NVIDIA OpenAI-Compatible Provider & Budgets",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            // Provider Card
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
                            Text("NVIDIA API Credentials", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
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

            // Default Budgets Card
            item {
                NemoCard {
                    Text("Default Task Budgets", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Tasks automatically pause and notify you when any budget limit is reached.",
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
                            label = { Text("Max Requests") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = tokDraft,
                            onValueChange = { tokDraft = it.filter(Char::isDigit) },
                            label = { Text("Max Tokens") },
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
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            onUpdateBudgets(
                                reqDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MAX_REQUESTS,
                                tokDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MAX_TOKENS,
                                durDraft.toIntOrNull() ?: ProviderSettings.DEFAULT_MAX_DURATION_SEC
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_budgets_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CharcoalElevated,
                            contentColor = NeonCyan
                        ),
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f))
                    ) {
                        Text("Save Default Budgets")
                    }
                }
            }

            item {
                AndroidServiceDisclaimerCard()
            }
        }
    }
}
