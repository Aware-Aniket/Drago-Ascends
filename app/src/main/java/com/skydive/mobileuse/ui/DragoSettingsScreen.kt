package com.skydive.mobileuse.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.ui.res.painterResource
import com.skydive.mobileuse.R
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydive.mobileuse.audio.ContinuousEngineMode
import com.skydive.mobileuse.audio.ContinuousMidTaskMode
import com.skydive.mobileuse.core.model.BrainProviderMode
import com.skydive.mobileuse.core.model.CloudApiPreset
import com.skydive.mobileuse.core.model.GesturePacing
import com.skydive.mobileuse.ui.theme.AstralCyan
import com.skydive.mobileuse.ui.theme.DragoTextMuted
import com.skydive.mobileuse.ui.theme.DragoTextPrimary
import com.skydive.mobileuse.ui.theme.DragoTextSecondary
import com.skydive.mobileuse.ui.theme.EmeraldAct
import com.skydive.mobileuse.ui.theme.GlassElevated
import com.skydive.mobileuse.ui.theme.GlassSurface
import com.skydive.mobileuse.ui.theme.HairlineRim
import com.skydive.mobileuse.ui.theme.MoltenAmber
import com.skydive.mobileuse.ui.theme.ObsidianVoid

/**
 * Apple/Linear-grade Drago Settings screen matching `911865559_1798251675173556.png`.
 * Houses Brain, Voice Engine, Safety & Pacing, System, and the collapsible Developer Diagnostics slot
 * containing all Phase 1–7 lab cards so zero debug capabilities are lost.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DragoSettingsScreen(
    uiState: DashboardUiState,
    statusLabel: String,
    statusColor: Color,
    qsTileStatus: String?,
    onBack: () -> Unit,
    onProviderModeSelected: (BrainProviderMode) -> Unit,
    onCloudBaseUrlChanged: (String) -> Unit,
    onCloudModelIdChanged: (String) -> Unit,
    onApplyCloudPreset: (CloudApiPreset) -> Unit,
    onSaveCloudApiKey: (String) -> Unit,
    onClearCloudApiKey: () -> Unit,
    onTestCloudApi: (String) -> Unit,
    onContinuousEngineModeSelected: (ContinuousEngineMode) -> Unit,
    onOrchestratorSpeakToggled: (Boolean) -> Unit,
    onSoundEffectsToggled: (Boolean) -> Unit = {},
    onContinuousMidTaskModeSelected: (ContinuousMidTaskMode) -> Unit,
    onPacingSelected: (GesturePacing) -> Unit,
    onAddQuickSettingsTile: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onReplayOnboarding: () -> Unit,
    developerDiagnosticsContent: @Composable () -> Unit,
) {
    val voice = uiState.voiceLoopback.voice
    var diagnosticsExpanded by rememberSaveable { mutableStateOf(false) }
    var showProviderSheet by rememberSaveable { mutableStateOf(false) }
    var showApiKeySheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState.expandDiagnosticsNonce) {
        if (uiState.expandDiagnosticsNonce > 0) {
            diagnosticsExpanded = true
        }
    }

    val activePresetName = CloudApiPreset.PRESETS.firstOrNull {
        uiState.cloudBaseUrl.contains(it.baseUrl.removePrefix("https://").substringBefore('/'), ignoreCase = true)
    }?.label ?: "Custom"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Header: back chevron < + eyebrow DRAGO ASCENDS + bold Settings + live status pill.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.ic_drago_chevron_left),
                    contentDescription = "Back to Home",
                    tint = DragoTextPrimary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "DRAGO ASCENDS",
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 1.6.sp,
                        fontSize = 11.sp,
                    ),
                    color = DragoTextSecondary,
                )
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 23.sp),
                    color = DragoTextPrimary,
                )
            }
            DragoStatusPill(label = statusLabel, accentColor = statusColor)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // --- BRAIN ---
            SettingsSection(title = "BRAIN") {
                DragoSegmentedToggle(
                    options = listOf(
                        BrainProviderMode.LOCAL_OLLAMA to "Local Ollama",
                        BrainProviderMode.CLOUD_API to "Cloud API",
                    ),
                    selected = uiState.providerMode,
                    accentColor = MoltenAmber,
                    onSelect = onProviderModeSelected,
                )
                Spacer(modifier = Modifier.height(10.dp))
                DragoGlassCard {
                    SettingsNavRow(
                        title = "Provider",
                        valueText = if (uiState.providerMode == BrainProviderMode.CLOUD_API) {
                            "$activePresetName · ${uiState.cloudModelId}"
                        } else {
                            "Ollama · ${uiState.modelId}"
                        },
                        onClick = { showProviderSheet = true },
                    )
                    HorizontalDivider(thickness = 1.dp, color = HairlineRim)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showApiKeySheet = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "API Key",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                            color = DragoTextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (uiState.hasApiKey) EmeraldAct.copy(alpha = 0.14f) else MoltenAmber.copy(alpha = 0.14f),
                            border = BorderStroke(
                                1.dp,
                                if (uiState.hasApiKey) EmeraldAct.copy(alpha = 0.45f) else MoltenAmber.copy(alpha = 0.45f),
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (uiState.hasApiKey) EmeraldAct else MoltenAmber),
                                )
                                Text(
                                    text = if (uiState.hasApiKey) "Keystore Encrypted" else "Add key",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (uiState.hasApiKey) EmeraldAct else MoltenAmber,
                                )
                            }
                        }
                        Icon(
                            painter = painterResource(R.drawable.ic_drago_chevron_right),
                            contentDescription = null,
                            tint = DragoTextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                uiState.apiKeyPromptNotice?.let { notice ->
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.labelSmall,
                        color = MoltenAmber,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                    )
                }
            }

            // --- VOICE ENGINE ---
            SettingsSection(title = "VOICE ENGINE") {
                DragoSegmentedToggle(
                    options = listOf(
                        ContinuousEngineMode.VOSK_STREAMING to "Local Vosk",
                        ContinuousEngineMode.CLOUD_STT_API to "API Voice",
                        ContinuousEngineMode.ANDROID_STT to "Android",
                    ),
                    selected = voice.continuousEngineMode,
                    accentColor = AstralCyan,
                    onSelect = onContinuousEngineModeSelected,
                )
                Spacer(modifier = Modifier.height(10.dp))
                DragoGlassCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Speak replies (TTS)",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                            color = DragoTextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        DragoSwitch(
                            checked = uiState.orchestrator.speakReplies,
                            onCheckedChange = onOrchestratorSpeakToggled,
                            accentColor = AstralCyan,
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = HairlineRim)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Sound effects",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                            color = DragoTextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        DragoSwitch(
                            checked = uiState.soundEffectsEnabled,
                            onCheckedChange = onSoundEffectsToggled,
                            accentColor = MoltenAmber,
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = HairlineRim)
                    SettingsNavRow(
                        title = "Mid-task behavior",
                        valueText = voice.continuousMidTaskMode.label,
                        onClick = {
                            val next = if (voice.continuousMidTaskMode == ContinuousMidTaskMode.QUEUE) {
                                ContinuousMidTaskMode.STEER
                            } else {
                                ContinuousMidTaskMode.QUEUE
                            }
                            onContinuousMidTaskModeSelected(next)
                        },
                    )
                }
            }

            // --- SAFETY & PACING ---
            SettingsSection(title = "SAFETY & PACING") {
                DragoSegmentedToggle(
                    options = listOf(
                        GesturePacing.FAST to "Fast 150ms",
                        GesturePacing.SUPERVISED to "Supervised 1200ms",
                    ),
                    selected = uiState.pacing,
                    accentColor = MoltenAmber,
                    onSelect = onPacingSelected,
                )
                Spacer(modifier = Modifier.height(10.dp))
                DragoGlassCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Hardware kill switch",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                            color = DragoTextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = GlassElevated,
                            border = BorderStroke(1.dp, HairlineRim),
                        ) {
                            Text(
                                text = "Vol-Down ×2",
                                style = MaterialTheme.typography.labelMedium,
                                color = DragoTextSecondary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // --- SYSTEM ---
            SettingsSection(title = "SYSTEM") {
                DragoGlassCard {
                    SettingsNavRow(
                        title = "Quick Settings Tile",
                        valueText = qsTileStatus ?: "Add tile",
                        onClick = onAddQuickSettingsTile,
                    )
                    HorizontalDivider(thickness = 1.dp, color = HairlineRim)
                    val a11yReady = uiState.accessibilityEnabled && uiState.diagnostic.serviceBound
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenAccessibilitySettings)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Accessibility Service",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                            color = DragoTextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (a11yReady) EmeraldAct else MoltenAmber),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = if (a11yReady) "Active" else "Off",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                            color = if (a11yReady) EmeraldAct else MoltenAmber,
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_drago_chevron_right),
                            contentDescription = null,
                            tint = DragoTextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (!a11yReady) {
                        Text(
                            text = "After an app update on HyperOS, toggle Accessibility OFF → ON if it doesn't respond.",
                            style = MaterialTheme.typography.labelSmall,
                            color = DragoTextSecondary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        )
                    }
                }
            }

            // --- DEVELOPER DIAGNOSTICS ---
            DragoGlassCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { diagnosticsExpanded = !diagnosticsExpanded }
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Developer Diagnostics",
                            style = MaterialTheme.typography.titleMedium,
                            color = DragoTextPrimary,
                        )
                        Text(
                            text = "Phase 1–7 labs, server ping, overlay & trace viewer",
                            style = MaterialTheme.typography.labelMedium,
                            color = DragoTextSecondary,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (diagnosticsExpanded) "Collapse" else "Expand",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                            color = MoltenAmber,
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_drago_chevron_right),
                            contentDescription = null,
                            tint = MoltenAmber,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = diagnosticsExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    OutlinedButton(
                        onClick = onReplayOnboarding,
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, HairlineRim),
                    ) {
                        Text("Replay Onboarding Screen", color = DragoTextSecondary)
                    }
                    developerDiagnosticsContent()
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showProviderSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showProviderSheet = false },
            sheetState = sheetState,
            containerColor = GlassSurface,
        ) {
            var draftKey by remember { mutableStateOf("") }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Cloud API Provider",
                    style = MaterialTheme.typography.titleLarge,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CloudApiPreset.PRESETS.forEach { preset ->
                        val selected = uiState.cloudBaseUrl.contains(
                            preset.baseUrl.removePrefix("https://").substringBefore('/'),
                            ignoreCase = true,
                        )
                        FilterChip(
                            selected = selected,
                            onClick = { onApplyCloudPreset(preset) },
                            label = { Text(preset.label) },
                        )
                    }
                }
                Text(
                    text = "Screen text/images are sent to the selected cloud provider.",
                    style = MaterialTheme.typography.labelSmall,
                    color = DragoTextSecondary,
                )
                OutlinedTextField(
                    value = uiState.cloudBaseUrl,
                    onValueChange = onCloudBaseUrlChanged,
                    label = { Text("API Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = uiState.cloudModelId,
                    onValueChange = onCloudModelIdChanged,
                    label = { Text("API Model ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { showProviderSheet = false }) {
                        Text("Close", color = DragoTextSecondary)
                    }
                    Button(
                        onClick = { onTestCloudApi(draftKey) },
                        colors = ButtonDefaults.buttonColors(containerColor = MoltenAmber, contentColor = ObsidianVoid),
                    ) {
                        Text("Test API")
                    }
                }
                when (val testState = uiState.apiTestState) {
                    is ApiTestUiState.Testing -> Text("Testing connection…", style = MaterialTheme.typography.labelMedium, color = AstralCyan)
                    is ApiTestUiState.Success -> Text(testState.message, style = MaterialTheme.typography.labelMedium, color = EmeraldAct)
                    is ApiTestUiState.Failure -> Text(testState.message, style = MaterialTheme.typography.labelMedium, color = Color(0xFFF87171))
                    ApiTestUiState.Idle -> Unit
                }
            }
        }
    }

    if (showApiKeySheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var draftKey by remember { mutableStateOf("") }
        var showKey by remember { mutableStateOf(false) }
        ModalBottomSheet(
            onDismissRequest = { showApiKeySheet = false },
            sheetState = sheetState,
            containerColor = GlassSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Android Keystore API Key",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = "Encrypted with hardware-backed AES-256-GCM. Never logged or written to trace files.",
                    style = MaterialTheme.typography.labelMedium,
                    color = DragoTextSecondary,
                )
                OutlinedTextField(
                    value = draftKey,
                    onValueChange = { draftKey = it },
                    label = { Text(if (uiState.hasApiKey) "Replace API key" else "Enter API key") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        TextButton(onClick = { showKey = !showKey }) {
                            Text(if (showKey) "Hide" else "Show", color = AstralCyan)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            onClearCloudApiKey()
                            draftKey = ""
                        },
                        enabled = uiState.hasApiKey,
                    ) {
                        Text("Clear Key", color = Color(0xFFF87171))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { showApiKeySheet = false }) {
                            Text("Cancel", color = DragoTextSecondary)
                        }
                        Button(
                            onClick = {
                                onSaveCloudApiKey(draftKey)
                                draftKey = ""
                                showApiKeySheet = false
                            },
                            enabled = draftKey.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = MoltenAmber, contentColor = ObsidianVoid),
                        ) {
                            Text("Save Key")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 1.4.sp,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = DragoTextSecondary,
            modifier = Modifier.padding(start = 4.dp),
        )
        content()
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    valueText: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
            color = DragoTextPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.bodyMedium,
            color = DragoTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            painter = painterResource(R.drawable.ic_drago_chevron_right),
            contentDescription = null,
            tint = DragoTextMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}
