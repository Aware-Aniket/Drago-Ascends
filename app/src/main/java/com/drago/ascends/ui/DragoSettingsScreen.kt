package com.drago.ascends.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drago.ascends.R
import com.drago.ascends.audio.ContinuousEngineMode
import com.drago.ascends.audio.ContinuousMidTaskMode
import com.drago.ascends.audio.VoskModelStatus
import com.drago.ascends.core.model.BrainProviderMode
import com.drago.ascends.core.model.GesturePacing
import com.drago.ascends.ui.theme.DragoTextPrimary
import com.drago.ascends.ui.theme.DragoTextSecondary
import com.drago.ascends.ui.theme.EmeraldAct
import com.drago.ascends.ui.theme.HairlineRim
import com.drago.ascends.ui.theme.MoltenAmber
import com.drago.ascends.ui.theme.ObsidianVoid

@Composable
fun DragoSettingsScreen(
    uiState: DashboardUiState,
    statusLabel: String,
    statusColor: Color,
    qsTileStatus: String?,
    onBack: () -> Unit,
    onProviderModeSelected: (BrainProviderMode) -> Unit,
    onBaseUrlChanged: (String) -> Unit,
    onModelIdChanged: (String) -> Unit,
    onPingOllama: (String, String) -> Unit,
    onCloudBaseUrlChanged: (String) -> Unit,
    onCloudModelIdChanged: (String) -> Unit,
    onSaveCloudApiKey: (String, String) -> Boolean,
    onClearCloudApiKey: (String) -> Unit,
    onTestCloudApi: (String, String, String) -> Unit,
    onContinuousEngineModeSelected: (ContinuousEngineMode) -> Unit,
    onOrchestratorSpeakToggled: (Boolean) -> Unit,
    onSoundEffectsToggled: (Boolean) -> Unit = {},
    onContinuousMidTaskModeSelected: (ContinuousMidTaskMode) -> Unit,
    onPacingSelected: (GesturePacing) -> Unit,
    onAddQuickSettingsTile: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onReplayOnboarding: () -> Unit,
    initiallyOpenProvider: Boolean = false,
    initiallyGeminiVoice: Boolean = false,
    developerDiagnosticsContent: @Composable () -> Unit,
) {
    val voice = uiState.voiceLoopback.voice
    var diagnosticsExpanded by rememberSaveable { mutableStateOf(false) }
    var showConnection by rememberSaveable { mutableStateOf(initiallyOpenProvider) }
    val needsGemini = voice.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API &&
        !voice.cloudSttHasApiKey
    var setupGeminiVoice by rememberSaveable {
        mutableStateOf(initiallyGeminiVoice && needsGemini)
    }
    var lastPrompt by rememberSaveable { mutableIntStateOf(uiState.expandDiagnosticsNonce) }
    LaunchedEffect(uiState.expandDiagnosticsNonce) {
        if (uiState.expandDiagnosticsNonce > lastPrompt) {
            setupGeminiVoice = needsGemini
            showConnection = true
        }
        lastPrompt = uiState.expandDiagnosticsNonce
    }
    val cloud = uiState.providerMode == BrainProviderMode.CLOUD_API
    val connectionLabel = remember(cloud, uiState.cloudBaseUrl, uiState.cloudModelId, uiState.modelId) {
        if (cloud) {
            val provider = presetForUrl(uiState.cloudBaseUrl)?.label ?: "Custom API"
            "$provider · ${uiState.cloudModelId}"
        } else {
            "Local Ollama · ${uiState.modelId}"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .padding(start = 6.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painterResource(R.drawable.ic_drago_chevron_left),
                    contentDescription = "Back to Home",
                    tint = DragoTextPrimary,
                )
            }
            Text(
                "Settings",
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
            DragoStatusPill(statusLabel, statusColor, modifier = Modifier.widthIn(max = 124.dp))
        }
        HorizontalDivider(color = HairlineRim)
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            DragoGlassCard(borderColor = MoltenAmber.copy(alpha = 0.35f)) {
                SettingsLink(
                    title = "AI connection",
                    detail = connectionLabel,
                    icon = R.drawable.ic_drago_lock,
                    accent = MoltenAmber,
                    onClick = {
                        setupGeminiVoice = false
                        showConnection = true
                    },
                )
                DividerInset()
                Text(
                    when {
                        !cloud -> "Use your own server or switch to a cloud provider with an API key."
                        uiState.hasApiKey -> "API key encrypted with Android Keystore"
                        else -> "Add an API key to start using this provider."
                    },
                    color = when {
                        !cloud -> DragoTextSecondary
                        uiState.hasApiKey -> EmeraldAct
                        else -> MoltenAmber
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }

            SettingsGroup("Device access") {
                val active = uiState.accessibilityEnabled && uiState.diagnostic.serviceBound
                SettingsLink(
                    title = "Accessibility",
                    detail = when {
                        active -> "Connected · Screen controls available"
                        uiState.accessibilityEnabled -> "Waiting for Android to connect the service"
                        else -> "Enable Drago Ascends to read and control other apps."
                    },
                    icon = R.drawable.ic_drago_shield,
                    accent = if (active) EmeraldAct else MoltenAmber,
                    onClick = onOpenAccessibilitySettings,
                )
                DividerInset()
                SettingsLink(
                    title = "Quick Settings tile",
                    detail = qsTileStatus ?: "Add a shortcut to start and stop voice commands.",
                    icon = R.drawable.ic_tile_voice,
                    onClick = onAddQuickSettingsTile,
                )
            }

            SettingsGroup("Voice and sound") {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
                    DragoSegmentedToggle(
                        options = listOf(
                            ContinuousEngineMode.VOSK_STREAMING to "Local Vosk",
                            ContinuousEngineMode.CLOUD_STT_API to "API Voice",
                            ContinuousEngineMode.ANDROID_STT to "Android",
                        ),
                        selected = voice.continuousEngineMode,
                        accentColor = MoltenAmber,
                        onSelect = onContinuousEngineModeSelected,
                    )
                    Text(
                        text = when (voice.continuousEngineMode) {
                            ContinuousEngineMode.VOSK_STREAMING -> when (voice.voskModelStatus) {
                                VoskModelStatus.READY -> "Speech recognition runs on your phone."
                                VoskModelStatus.DOWNLOADING -> "Downloading voice model · ${voice.voskDownloadProgress}%"
                                VoskModelStatus.UNPACKING -> "Preparing the voice model…"
                                VoskModelStatus.ERROR -> "Download failed. Start voice again to retry."
                                VoskModelStatus.MISSING -> "Offline recognition after a one-time download of about 40 MB."
                            }
                            ContinuousEngineMode.CLOUD_STT_API -> if (needsGemini) {
                                "Voice commands go to Gemini. Save a Gemini key to use this option."
                            } else {
                                "Voice commands go to Gemini for transcription."
                            }
                            ContinuousEngineMode.ANDROID_STT -> if (voice.sttAvailable) {
                                "Uses Android speech recognition. Your system may send audio online."
                            } else {
                                "Speech recognition is unavailable on this device. Try Local Vosk."
                            }
                        },
                        color = if (needsGemini) MoltenAmber else DragoTextSecondary,
                        modifier = Modifier.padding(start = 2.dp, top = 10.dp, end = 2.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (needsGemini) {
                        TextButton(onClick = {
                            setupGeminiVoice = true
                            showConnection = true
                        }) { Text("Add Gemini key") }
                    }
                }
                DividerInset()
                SettingsSwitch(
                    title = "Speak replies",
                    checked = uiState.orchestrator.speakReplies,
                    onCheckedChange = onOrchestratorSpeakToggled,
                )
                DividerInset()
                SettingsSwitch(
                    title = "Sound effects",
                    checked = uiState.soundEffectsEnabled,
                    onCheckedChange = onSoundEffectsToggled,
                )
                DividerInset()
                SettingsSwitch(
                    title = "Steer immediately",
                    detail = if (voice.continuousMidTaskMode == ContinuousMidTaskMode.STEER) {
                        "New voice commands redirect the current task."
                    } else {
                        "New voice commands wait for the current task to finish."
                    },
                    checked = voice.continuousMidTaskMode == ContinuousMidTaskMode.STEER,
                    onCheckedChange = {
                        onContinuousMidTaskModeSelected(
                            if (it) ContinuousMidTaskMode.STEER else ContinuousMidTaskMode.QUEUE,
                        )
                    },
                )
            }

            SettingsGroup("Gesture pacing") {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DragoSegmentedToggle(
                        options = listOf(GesturePacing.SUPERVISED to "Supervised", GesturePacing.FAST to "Fast"),
                        selected = uiState.pacing,
                        accentColor = MoltenAmber,
                        onSelect = onPacingSelected,
                    )
                    Text(
                        if (uiState.pacing == GesturePacing.SUPERVISED) {
                            "A 1.2-second pause gives you time to review each step."
                        } else {
                            "Gestures run 150 ms apart. Watch for unexpected actions."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                DividerInset()
                SettingsLabel(
                    title = "Emergency stop",
                    detail = "Tap Stop on the floating controls or press Volume Down twice quickly.",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }

            SettingsGroup("Help and tools") {
                SettingsLink(
                    title = "Replay onboarding",
                    detail = "Review permissions and setup.",
                    icon = R.drawable.ic_drago_arrow_forward,
                    onClick = onReplayOnboarding,
                )
                DividerInset()
                SettingsLink(
                    title = "Developer diagnostics",
                    detail = if (diagnosticsExpanded) {
                        "Hide diagnostics"
                    } else {
                        "Inspect activity, check safety rules and test device controls."
                    },
                    icon = R.drawable.ic_drago_gear,
                    onClick = { diagnosticsExpanded = !diagnosticsExpanded },
                    expanded = diagnosticsExpanded,
                )
            }
            if (diagnosticsExpanded) {
                developerDiagnosticsContent()
            }
        }
    }

    if (showConnection) {
        AiConnectionSheet(
            uiState = uiState,
            geminiVoiceOnly = setupGeminiVoice,
            onDismiss = { showConnection = false },
            onSaveProvider = { mode, baseUrl, modelId ->
                if (mode == BrainProviderMode.CLOUD_API) {
                    onCloudBaseUrlChanged(baseUrl)
                    onCloudModelIdChanged(modelId)
                } else {
                    onBaseUrlChanged(baseUrl)
                    onModelIdChanged(modelId)
                }
                onProviderModeSelected(mode)
            },
            onSaveCloudApiKey = onSaveCloudApiKey,
            onClearCloudApiKey = onClearCloudApiKey,
            onTestCloudApi = onTestCloudApi,
            onPingOllama = onPingOllama,
        )
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            color = DragoTextSecondary,
            modifier = Modifier.padding(start = 4.dp).semantics { heading() },
        )
        DragoGlassCard(content = content)
    }
}

@Composable
private fun DividerInset() {
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = HairlineRim)
}

@Composable
private fun SettingsLink(
    title: String,
    detail: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    accent: Color = DragoTextSecondary,
    expanded: Boolean = false,
) {
    val rotation by animateFloatAsState(if (expanded) 90f else 0f, label = "Settings disclosure")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = accent,
            modifier = Modifier
                .size(36.dp)
                .background(accent.copy(alpha = 0.1f), RoundedCornerShape(11.dp))
                .padding(8.dp),
        )
        SettingsLabel(title, detail, Modifier.weight(1f))
        Icon(
            painterResource(R.drawable.ic_drago_chevron_right),
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(20.dp).rotate(rotation),
        )
    }
}

@Composable
private fun SettingsSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    detail: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsLabel(title, detail, Modifier.weight(1f))
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingsLabel(title: String, detail: String?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = DragoTextPrimary)
        if (!detail.isNullOrBlank()) {
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = DragoTextSecondary)
        }
    }
}
