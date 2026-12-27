package com.drago.ascends.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drago.ascends.R
import com.drago.ascends.audio.ContinuousEngineMode
import com.drago.ascends.audio.ContinuousMidTaskMode
import com.drago.ascends.audio.VadSensitivity
import com.drago.ascends.audio.VoicePhase
import com.drago.ascends.audio.VoiceState
import com.drago.ascends.audio.VoskModelStatus
import com.drago.ascends.capture.CaptureServiceState
import com.drago.ascends.capture.ScreenCaptureState
import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.BrainProviderMode
import com.drago.ascends.core.model.GesturePacing
import com.drago.ascends.core.model.SafetyDecision
import com.drago.ascends.core.model.ScreenObservation
import com.drago.ascends.core.model.UiNodeSnapshot
import com.drago.ascends.orchestrator.OrchestratorState
import com.drago.ascends.overlay.OverlayVisualState
import com.drago.ascends.safety.CredentialRedactor
import com.drago.ascends.safety.SafetyContext
import com.drago.ascends.safety.SafetyGateEngine
import com.drago.ascends.ui.theme.AmethystThink
import com.drago.ascends.ui.theme.AstralCyan
import com.drago.ascends.ui.theme.CrimsonSoft
import com.drago.ascends.ui.theme.CrimsonStop
import com.drago.ascends.ui.theme.DragoTextMuted
import com.drago.ascends.ui.theme.DragoTextPrimary
import com.drago.ascends.ui.theme.DragoTextSecondary
import com.drago.ascends.ui.theme.EmeraldAct
import com.drago.ascends.ui.theme.GlassElevated
import com.drago.ascends.ui.theme.GlassSurface
import com.drago.ascends.ui.theme.HairlineRim
import com.drago.ascends.ui.theme.LocalStatusPalette
import com.drago.ascends.ui.theme.MoltenAmber
import com.drago.ascends.ui.theme.ObsidianVoid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    qsTileStatus: String? = null,
    onAddQuickSettingsTile: () -> Unit = {},
    onBaseUrlChanged: (String) -> Unit,
    onModelIdChanged: (String) -> Unit,
    onPingOllama: (String, String) -> Unit,
    onProviderModeSelected: (BrainProviderMode) -> Unit,
    onCloudBaseUrlChanged: (String) -> Unit,
    onCloudModelIdChanged: (String) -> Unit,
    onSaveCloudApiKey: (String, String) -> Boolean,
    onClearCloudApiKey: (String) -> Unit,
    onTestCloudApi: (String, String, String) -> Unit,
    onPacingSelected: (GesturePacing) -> Unit,
    onDumpPrunedTree: () -> Unit,
    onSelfTapTargetClicked: () -> Unit,
    onTestSelfTap: () -> Unit,
    onResetStuckTouch: () -> Unit,
    onToggleOverlays: () -> Unit,
    onShowTestCircle: () -> Unit,
    onShowTestArrow: () -> Unit,
    onShowTestTapRipple: () -> Unit,
    onShowTestCaption: () -> Unit,
    onClearOverlayAnnotations: () -> Unit,
    onToggleOverlayMicMute: () -> Unit,
    onSetOverlayVisualState: (OverlayVisualState) -> Unit,
    onOpenTextCommandSheet: () -> Unit,
    onDismissTextCommandSheet: () -> Unit,
    onTextCommandDraftChanged: (String) -> Unit,
    onSubmitTextCommand: () -> Unit,
    onStartScreenCapture: () -> Unit,
    onStopScreenCapture: () -> Unit,
    onFlagSecureDemoToggled: (Boolean) -> Unit,
    onBenchmarkThinkToggled: (Boolean) -> Unit,
    onBenchmarkVisionToggled: (Boolean) -> Unit,
    onBenchmarkSparseToggled: (Boolean) -> Unit,
    onBenchmarkGoalChanged: (String) -> Unit,
    onRunBenchmark: () -> Unit,
    onCancelBenchmark: () -> Unit,
    onSpeakOrBargeIn: () -> Unit,
    onOrchestratorSpeakOrSteer: () -> Unit,
    onStopVoiceLoopback: () -> Unit,
    onTestSpokenReply: () -> Unit,
    onPreferOfflineSttToggled: (Boolean) -> Unit,
    onTtsMutedToggled: (Boolean) -> Unit,
    onTestSafetyAllow: () -> Unit,
    onTestSafetyBlockPassword: () -> Unit,
    onTestSafetyBlockUpi: () -> Unit,
    onTestSafetyAmberModal: () -> Unit,
    onTestPromptSanitizer: () -> Unit,
    onOrchestratorGoalChanged: (String) -> Unit,
    onOrchestratorThinkToggled: (Boolean) -> Unit,
    onOrchestratorVisionToggled: (Boolean) -> Unit,
    onOrchestratorSpeakToggled: (Boolean) -> Unit,
    onSilentActionNarrationToggled: (Boolean) -> Unit,
    onContinuousVoiceModeToggled: (Boolean) -> Unit,
    onContinuousEngineModeSelected: (ContinuousEngineMode) -> Unit,
    onCloudSttModelIdChanged: (String) -> Unit,
    onVadSensitivitySelected: (VadSensitivity) -> Unit,
    onVoskSpeechGateToggled: (Boolean) -> Unit,
    onContinuousMidTaskModeSelected: (ContinuousMidTaskMode) -> Unit,
    onOpenDiagnosticsForApiKey: () -> Unit,
    onDownloadVoskModel: () -> Unit,
    onClearOrchestratorQueue: () -> Unit,
    onStartOrchestratorTask: () -> Unit,
    onStopOrchestratorTask: () -> Unit,
    onViewLatestTrace: () -> Unit,
    onClearTraces: () -> Unit,
    onSubmitDirectCommand: (String) -> Unit = { _ -> },
    onCompleteOnboarding: () -> Unit = {},
    onReplayOnboarding: () -> Unit = {},
    onSoundEffectsToggled: (Boolean) -> Unit = {},
    onPlayChainBreakSfx: () -> Unit = {},
) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var openProvider by rememberSaveable { mutableStateOf(false) }
    var openGeminiVoice by rememberSaveable { mutableStateOf(false) }
    var handledPrompt by rememberSaveable { mutableStateOf(0) }
    var homeDraft by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current

    fun openSettings(provider: Boolean, geminiVoice: Boolean = false) {
        focus.clearFocus()
        openProvider = provider
        openGeminiVoice = geminiVoice
        showSettings = true
    }

    LaunchedEffect(uiState.expandDiagnosticsNonce) {
        val nonce = uiState.expandDiagnosticsNonce
        if (nonce > 0 && nonce != handledPrompt) openSettings(provider = true, geminiVoice = true)
        handledPrompt = nonce
    }

    if (!uiState.onboardingCompleted) {
        OnboardingScreen(
            uiState = uiState,
            onRequestAudioPermission = if (uiState.audioPermissionDeniedOnce) onOpenAppSettings else onRequestAudioPermission,
            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
            onConnect = {
                openSettings(provider = true)
                onCompleteOnboarding()
            },
            onSkip = {
                showSettings = false
                onCompleteOnboarding()
            },
        )
        return
    }

    BackHandler(enabled = showSettings) { showSettings = false }

    val snap = uiState.orchestrator.snapshot
    val voice = uiState.voiceLoopback.voice
    val voiceActive = voice.continuousMode || voice.voskAudioStreamOpen || voice.phase == VoicePhase.LISTENING
    val active = voiceActive || voice.phase == VoicePhase.SPEAKING || snap.isRunning ||
        snap.state == OrchestratorState.PAUSED_USER_OVERRIDE
    val bound = uiState.accessibilityEnabled && uiState.diagnostic.serviceBound
    val keyMissing = uiState.providerMode == BrainProviderMode.CLOUD_API && !uiState.hasApiKey
    val (statusLabel, statusColor) = when {
        snap.state == OrchestratorState.PAUSED_USER_OVERRIDE -> "Paused" to MoltenAmber
        snap.state == OrchestratorState.AWAITING_CONFIRMATION -> "Confirm" to MoltenAmber
        snap.state == OrchestratorState.EXECUTING -> "Acting" to EmeraldAct
        snap.isRunning -> "Thinking" to AmethystThink
        voice.phase == VoicePhase.SPEAKING -> "Speaking" to AstralCyan
        voice.cloudSttTranscribing -> "Transcribing" to AstralCyan
        voiceActive && voice.phase != VoicePhase.LISTENING && !voice.voskAudioStreamOpen -> "Starting" to AstralCyan
        voiceActive -> "Listening" to AstralCyan
        !bound || keyMissing -> "Setup" to MoltenAmber
        snap.state == OrchestratorState.ERROR || voice.phase == VoicePhase.ERROR -> "Stopped" to CrimsonSoft
        else -> "Idle" to EmeraldAct
    }

    // A missing prerequisite never discards a command or sends it on return from Settings.
    fun canRun(): Boolean {
        focus.clearFocus()
        when {
            !bound -> onOpenAccessibilitySettings()
            keyMissing -> openSettings(provider = true)
            else -> return true
        }
        return false
    }

    AnimatedContent(
        targetState = showSettings,
        transitionSpec = {
            if (targetState) {
                (slideInHorizontally(tween(220)) { it / 6 } + fadeIn(tween(220))) togetherWith fadeOut(tween(120))
            } else {
                fadeIn(tween(180)) togetherWith (slideOutHorizontally(tween(180)) { it / 6 } + fadeOut(tween(180)))
            }
        },
        label = "settingsNav",
    ) { inSettings ->
        if (inSettings) {
            DragoSettingsScreen(
                uiState = uiState,
                initiallyOpenProvider = openProvider,
                initiallyGeminiVoice = openGeminiVoice,
                onBaseUrlChanged = onBaseUrlChanged,
                onModelIdChanged = onModelIdChanged,
                onPingOllama = onPingOllama,
                statusLabel = statusLabel,
                statusColor = statusColor,
                qsTileStatus = qsTileStatus,
                onBack = { showSettings = false },
                onProviderModeSelected = onProviderModeSelected,
                onCloudBaseUrlChanged = onCloudBaseUrlChanged,
                onCloudModelIdChanged = onCloudModelIdChanged,
                onSaveCloudApiKey = onSaveCloudApiKey,
                onClearCloudApiKey = onClearCloudApiKey,
                onTestCloudApi = onTestCloudApi,
                onContinuousEngineModeSelected = onContinuousEngineModeSelected,
                onOrchestratorSpeakToggled = onOrchestratorSpeakToggled,
                onSoundEffectsToggled = onSoundEffectsToggled,
                onContinuousMidTaskModeSelected = onContinuousMidTaskModeSelected,
                onPacingSelected = onPacingSelected,
                onAddQuickSettingsTile = onAddQuickSettingsTile,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onReplayOnboarding = {
                    showSettings = false
                    onReplayOnboarding()
                },
                developerDiagnosticsContent = {
                    PermissionsStatusCard(
                        uiState = uiState,
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                        onRequestAudioPermission = onRequestAudioPermission,
                        onRequestNotificationsPermission = onRequestNotificationsPermission,
                        onOpenAppSettings = onOpenAppSettings,
                        qsTileStatus = qsTileStatus,
                        onAddQuickSettingsTile = onAddQuickSettingsTile,
                    )

                    Phase7OrchestratorCard(
                        state = uiState.orchestrator,
                        voiceState = uiState.voiceLoopback.voice,
                        continuousVoiceMode = uiState.voiceLoopback.voice.continuousMode,
                        sttSuppressedForTts = uiState.voiceLoopback.voice.suppressedForTts,
                        pacingMs = uiState.pacing.delayMs,
                        onGoalChanged = onOrchestratorGoalChanged,
                        onThinkToggled = onOrchestratorThinkToggled,
                        onVisionToggled = onOrchestratorVisionToggled,
                        onSpeakToggled = onOrchestratorSpeakToggled,
                        onSilentNarrationToggled = onSilentActionNarrationToggled,
                        onContinuousVoiceModeToggled = onContinuousVoiceModeToggled,
                        onContinuousEngineModeSelected = onContinuousEngineModeSelected,
                        onCloudSttModelIdChanged = onCloudSttModelIdChanged,
                        onVadSensitivitySelected = onVadSensitivitySelected,
                        onVoskSpeechGateToggled = onVoskSpeechGateToggled,
                        onContinuousMidTaskModeSelected = onContinuousMidTaskModeSelected,
                        onOpenDiagnosticsForApiKey = onOpenDiagnosticsForApiKey,
                        onDownloadVoskModel = onDownloadVoskModel,
                        onClearQueue = onClearOrchestratorQueue,
                        onStartTask = onStartOrchestratorTask,
                        onStopTask = onStopOrchestratorTask,
                        onSpeakOrSteer = onOrchestratorSpeakOrSteer,
                        onOpenTextCommandSheet = onOpenTextCommandSheet,
                        onViewLatestTrace = onViewLatestTrace,
                        onClearTraces = onClearTraces,
                    )

                    Phase6SafetyGateLabCard(
                        state = uiState.safetyLab,
                        onTestAllow = onTestSafetyAllow,
                        onTestBlockPassword = onTestSafetyBlockPassword,
                        onTestBlockUpi = onTestSafetyBlockUpi,
                        onTestAmberModal = onTestSafetyAmberModal,
                        onTestSanitizer = onTestPromptSanitizer,
                    )

                    Phase5VoiceLoopbackCard(
                        state = uiState.voiceLoopback,
                        onSpeakOrBargeIn = onSpeakOrBargeIn,
                        onStopVoiceLoopback = onStopVoiceLoopback,
                        onTestSpokenReply = onTestSpokenReply,
                        onOpenTextCommandSheet = onOpenTextCommandSheet,
                        onPreferOfflineSttToggled = onPreferOfflineSttToggled,
                        onTtsMutedToggled = onTtsMutedToggled,
                    )

                    Phase4BenchmarkCard(
                        state = uiState.benchmark,
                        baseUrl = uiState.baseUrl,
                        modelId = uiState.modelId,
                        onThinkToggled = onBenchmarkThinkToggled,
                        onVisionToggled = onBenchmarkVisionToggled,
                        onSparseToggled = onBenchmarkSparseToggled,
                        onGoalChanged = onBenchmarkGoalChanged,
                        onRun = onRunBenchmark,
                        onCancel = onCancelBenchmark,
                    )

                    Phase3VisionTestCard(
                        state = uiState.visionCapture,
                        flagSecureDemoEnabled = uiState.flagSecureDemoEnabled,
                        onStartCapture = onStartScreenCapture,
                        onStopCapture = onStopScreenCapture,
                        onFlagSecureDemoToggled = onFlagSecureDemoToggled,
                    )

                    Phase2OverlayLabCard(
                        state = uiState.overlayLab,
                        onToggleOverlays = onToggleOverlays,
                        onShowTestCircle = onShowTestCircle,
                        onShowTestArrow = onShowTestArrow,
                        onShowTestTapRipple = onShowTestTapRipple,
                        onShowTestCaption = onShowTestCaption,
                        onClearAnnotations = onClearOverlayAnnotations,
                        onToggleMicMute = onToggleOverlayMicMute,
                        onSetVisualState = onSetOverlayVisualState,
                        onOpenTextCommandSheet = onOpenTextCommandSheet,
                    )

                    Phase1DiagnosticCard(
                        state = uiState.diagnostic,
                        onDumpPrunedTree = onDumpPrunedTree,
                        onSelfTapTargetClicked = onSelfTapTargetClicked,
                        onTestSelfTap = onTestSelfTap,
                        onResetStuckTouch = onResetStuckTouch,
                    )
                },
            )
        } else {
            DragoHome(
                uiState = uiState,
                active = active,
                statusLabel = statusLabel,
                statusColor = statusColor,
                bound = bound,
                keyMissing = keyMissing,
                draft = homeDraft,
                onDraftChanged = { homeDraft = it },
                onSettings = { openSettings(provider = false) },
                onConnection = { openSettings(provider = true) },
                onSend = { command ->
                    if (command.isNotBlank() && canRun()) {
                        if (command == homeDraft) homeDraft = ""
                        onSubmitDirectCommand(command.trim())
                    }
                },
                onStop = onStopOrchestratorTask,
                onStopCapture = onStopScreenCapture,
                onStartVoice = {
                    if (canRun()) {
                        when {
                            voice.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API &&
                                !voice.cloudSttHasApiKey -> onOpenDiagnosticsForApiKey()
                            !uiState.audioPermissionGranted && uiState.audioPermissionDeniedOnce -> onOpenAppSettings()
                            !uiState.audioPermissionGranted -> onRequestAudioPermission()
                            else -> {
                                onContinuousVoiceModeToggled(true)
                                onPlayChainBreakSfx()
                            }
                        }
                    }
                },
            )
        }
    }

    if (uiState.overlayLab.showTextCommandSheet) {
        val draft = uiState.overlayLab.textCommandDraft
        fun submit() {
            if (draft.isBlank()) return
            if (canRun()) onSubmitTextCommand() else onDismissTextCommandSheet()
        }
        ModalBottomSheet(
            onDismissRequest = onDismissTextCommandSheet,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = GlassSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = if (snap.isRunning) "Update the task" else "New command",
                    style = MaterialTheme.typography.titleLarge,
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = onTextCommandDraftChanged,
                    label = { Text("Command") },
                    placeholder = { Text("Open Clock") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = {
                        onDismissTextCommandSheet()
                        if (canRun()) onOrchestratorSpeakOrSteer()
                    }) {
                        Icon(painterResource(R.drawable.ic_mic_on), contentDescription = "Speak", tint = AstralCyan)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismissTextCommandSheet) { Text("Cancel", color = DragoTextSecondary) }
                    Button(onClick = { submit() }, enabled = draft.isNotBlank()) { Text("Send") }
                }
            }
        }
    }
}

@Composable
private fun DragoHome(
    uiState: DashboardUiState,
    active: Boolean,
    statusLabel: String,
    statusColor: Color,
    bound: Boolean,
    keyMissing: Boolean,
    draft: String,
    onDraftChanged: (String) -> Unit,
    onSettings: () -> Unit,
    onConnection: () -> Unit,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onStopCapture: () -> Unit,
    onStartVoice: () -> Unit,
) {
    val snap = uiState.orchestrator.snapshot
    val voice = uiState.voiceLoopback.voice
    val focus = LocalFocusManager.current
    var showDemo by rememberSaveable { mutableStateOf(false) }
    val missingVoiceKey = voice.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API &&
        !voice.cloudSttHasApiKey
    val needsMic = !uiState.audioPermissionGranted
    val actionLabel = when {
        active -> "Stop session"
        !bound -> "Enable Accessibility"
        keyMissing -> "Connect AI"
        missingVoiceKey -> "Set up API Voice"
        needsMic -> "Enable voice"
        else -> "Tap to speak"
    }
    val message = when {
        snap.state == OrchestratorState.PAUSED_USER_OVERRIDE -> "You have control"
        snap.state == OrchestratorState.AWAITING_CONFIRMATION -> "Waiting for approval"
        snap.isRunning -> snap.activeGoal ?: statusLabel
        !active -> actionLabel
        voice.partialTranscript.isNotBlank() -> voice.partialTranscript
        voice.voskModelStatus == VoskModelStatus.DOWNLOADING -> "Downloading voice model"
        voice.voskModelStatus == VoskModelStatus.UNPACKING -> "Preparing voice model"
        voice.phase == VoicePhase.SPEAKING -> "Speaking"
        voice.cloudSttTranscribing -> "Transcribing…"
        voice.phase == VoicePhase.LISTENING || voice.voskAudioStreamOpen -> "Listening…"
        else -> "Starting voice…"
    }
    val helper = when {
        active -> "Tap Stop or press Volume Down twice."
        !bound && uiState.accessibilityEnabled -> "Service disconnected. Check Drago Ascends in Android settings."
        !bound -> "Let Drago Ascends read the screen and act on your commands."
        keyMissing -> "Add an API key or use a local Ollama server."
        missingVoiceKey -> "Voice needs a Gemini key. You can still type."
        needsMic -> "Tap the dragon to allow microphone access or type a command below."
        voice.continuousEngineMode == ContinuousEngineMode.VOSK_STREAMING &&
            voice.voskModelStatus == VoskModelStatus.MISSING -> "First use downloads a 40 MB voice model."
        voice.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API -> "Gemini will transcribe your voice."
        else -> "${voice.continuousEngineMode.shortLabel} · Tap again to stop listening"
    }
    val recent = uiState.orchestrator.recentActivity
    val error = snap.errorMessage ?: voice.lastError?.takeIf { voice.phase == VoicePhase.ERROR && !snap.isRunning }
    val openDemo: () -> Unit = {
        focus.clearFocus()
        showDemo = true
    }
    val progress = remember { Animatable(if (active) 1f else 0f) }
    LaunchedEffect(active) {
        if (active) progress.animateTo(1f, tween(780, easing = FastOutSlowInEasing))
        else progress.snapTo(0f)
    }
    val mode = when {
        !active -> DragoHeroMode.IDLE
        progress.value < 1f -> DragoHeroMode.AWAKENING
        else -> DragoHeroMode.ACTIVE
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        // Give the composer priority in landscape and when the keyboard is open.
        val compact = maxHeight < 450.dp
        val showHeader = maxHeight >= 220.dp
        val artSize = (maxHeight * if (active || error != null) 0.32f else 0.42f)
            .coerceIn(140.dp, 342.dp).coerceAtMost(maxWidth)
        Column(modifier = Modifier.widthIn(max = 620.dp).fillMaxSize()) {
            if (showHeader) {
                DragoHeaderBar(
                    title = "Drago Ascends",
                    statusLabel = statusLabel,
                    statusColor = statusColor,
                    onSettingsClick = onSettings,
                )
                if (uiState.visionCapture.running) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .background(CrimsonSoft.copy(alpha = 0.09f), RoundedCornerShape(14.dp))
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Screen capture · ${uiState.visionCapture.serviceState.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = CrimsonSoft,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onStopCapture) {
                            Text("Stop capture", color = CrimsonSoft)
                        }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                DragoRuneHero(
                    mode = mode,
                    accentColor = statusColor,
                    awakeningProgress = progress.value,
                    stageSize = artSize,
                    actionLabel = actionLabel,
                    onTap = if (active) onStop else onStartVoice,
                )
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = CredentialRedactor.redact(message),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = if (active) Modifier else Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button, onClick = onStartVoice)
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        color = DragoTextPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = helper,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = DragoTextSecondary,
                    )
                    if (voice.voskModelStatus == VoskModelStatus.DOWNLOADING) {
                        val percent = voice.voskDownloadProgress.coerceIn(0, 100)
                        Spacer(Modifier.height(14.dp))
                        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                        Text("$percent%", style = MaterialTheme.typography.labelMedium, color = MoltenAmber)
                    }
                    if (snap.isRunning || recent.isNotEmpty() || error != null) {
                        Spacer(Modifier.height(18.dp))
                        TaskProgress(uiState, error)
                    }
                    if (compact && !active) {
                        HomeShortcuts(uiState, onConnection, onSend, openDemo)
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!compact && !active) {
                    HomeShortcuts(uiState, onConnection, onSend, openDemo)
                }
                CommandBar(
                    draft = draft,
                    active = active,
                    steering = snap.isRunning,
                    onDraftChanged = onDraftChanged,
                    onSend = { onSend(draft) },
                    onStop = onStop,
                )
            }
        }
    }
    if (showDemo) {
        SafetyDemo(onDismiss = { showDemo = false })
    }
}

@Composable
private fun TaskProgress(uiState: DashboardUiState, error: String?) {
    val snap = uiState.orchestrator.snapshot
    val recent = uiState.orchestrator.recentActivity
    DragoGlassCard(borderColor = if (error != null) CrimsonSoft.copy(alpha = 0.42f) else HairlineRim) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                error != null -> {
                    Text(
                        if (snap.errorMessage == null) "Voice unavailable" else "Task stopped",
                        style = MaterialTheme.typography.labelLarge,
                        color = CrimsonSoft,
                    )
                    Text(CredentialRedactor.redact(error), style = MaterialTheme.typography.bodyMedium, color = DragoTextPrimary)
                }
                snap.isRunning -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DragoActiveStepRing()
                        Text(
                            text = "Step ${snap.stepIndex.coerceAtLeast(1)} of ${snap.maxSteps}",
                            style = MaterialTheme.typography.labelLarge,
                            color = AstralCyan,
                            modifier = Modifier.weight(1f),
                        )
                        if (snap.commandQueueCount > 0) {
                            Text(
                                text = "${snap.commandQueueCount} queued",
                                style = MaterialTheme.typography.labelMedium,
                                color = DragoTextSecondary,
                            )
                        }
                    }
                    Text(
                        text = CredentialRedactor.redact(snap.lastActionSummary ?: "Reading the screen…"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DragoTextPrimary,
                    )
                }
                else -> {
                    Text("Recent activity", style = MaterialTheme.typography.labelLarge, color = DragoTextSecondary)
                    recent.take(2).forEach { event ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier.size(6.dp).background(
                                    when (event.kind) {
                                        "ERROR" -> CrimsonSoft
                                        "USER" -> MoltenAmber
                                        "DONE" -> EmeraldAct
                                        else -> DragoTextMuted
                                    },
                                    CircleShape,
                                ),
                            )
                            Text(
                                text = CredentialRedactor.redact(if (event.kind == "USER") event.subtitle else event.title),
                                style = MaterialTheme.typography.bodyMedium,
                                color = DragoTextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                event.timestampLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = DragoTextMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeShortcuts(
    uiState: DashboardUiState,
    onConnection: () -> Unit,
    onSend: (String) -> Unit,
    onDemo: () -> Unit,
) {
    val cloud = uiState.providerMode == BrainProviderMode.CLOUD_API
    val model = if (cloud) uiState.cloudModelId else uiState.modelId
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = "Configure AI connection", onClick = onConnection)
            .heightIn(min = 48.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("AI connection", style = MaterialTheme.typography.labelLarge, color = DragoTextPrimary)
        Text(
            text = if (cloud && !uiState.hasApiKey) "Add API key" else "${uiState.providerMode.label} · $model",
            color = if (cloud && !uiState.hasApiKey) MoltenAmber else DragoTextSecondary,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painterResource(R.drawable.ic_drago_chevron_right),
            contentDescription = null,
            tint = MoltenAmber,
            modifier = Modifier.size(18.dp),
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuickPrompt("Open Clock", R.drawable.ic_drago_clock) { onSend("Open Clock") }
        QuickPrompt("Safety demo", R.drawable.ic_drago_shield, onDemo)
    }
}

@Composable
private fun QuickPrompt(label: String, icon: Int, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = GlassSurface,
        border = BorderStroke(1.dp, HairlineRim),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = MoltenAmber, modifier = Modifier.size(17.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = DragoTextPrimary)
        }
    }
}

@Composable
private fun CommandBar(
    draft: String,
    active: Boolean,
    steering: Boolean,
    onDraftChanged: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val hasCommand = draft.isNotBlank()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(22.dp))
                .background(GlassElevated)
                .border(1.dp, if (hasCommand) MoltenAmber else HairlineRim, RoundedCornerShape(22.dp))
                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicTextField(
                value = draft,
                onValueChange = onDraftChanged,
                modifier = Modifier.weight(1f).semantics { contentDescription = "Command" },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = DragoTextPrimary),
                cursorBrush = SolidColor(MoltenAmber),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                decorationBox = { field ->
                    Box(Modifier.heightIn(min = 48.dp).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        if (draft.isEmpty()) {
                            Text(
                                text = if (steering) "Update task" else "Type a command",
                                color = DragoTextSecondary,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        field()
                    }
                },
            )
            IconButton(
                onClick = onSend,
                enabled = hasCommand,
                modifier = Modifier.size(48.dp).background(if (hasCommand) MoltenAmber else HairlineRim, CircleShape),
            ) {
                Icon(
                    painterResource(R.drawable.ic_drago_arrow_forward),
                    contentDescription = "Send command",
                    tint = if (hasCommand) ObsidianVoid else DragoTextSecondary,
                )
            }
        }
        if (active) {
            Surface(
                onClick = onStop,
                shape = RoundedCornerShape(20.dp),
                color = CrimsonStop.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, CrimsonSoft),
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 58.dp).padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(11.dp).background(CrimsonSoft, RoundedCornerShape(2.dp)))
                    Text("Stop", style = MaterialTheme.typography.labelLarge, color = CrimsonSoft)
                }
            }
        }
    }
}

/**
 * Evaluate synthetic nodes through the same gate as the orchestrator. The demo never
 * invokes the action executor, an AI provider or any Android accessibility APIs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SafetyDemo(onDismiss: () -> Unit) {
    val samples = remember {
        listOf(
            UiNodeSnapshot(id = 1, text = "View details", isClickable = true),
            UiNodeSnapshot(id = 2, text = "Pay ₹500", isClickable = true),
            UiNodeSnapshot(id = 3, text = "Password", isPassword = true, isEditable = true),
        )
    }
    var selected by rememberSaveable { mutableStateOf(1) }
    val verdict = remember(selected) {
        val node = samples[selected]
        SafetyGateEngine.evaluate(
            action = AgentAction.TapNode(nodeId = node.id, label = node.text),
            context = SafetyContext(
                observation = ScreenObservation(
                    timestampMs = 0L,
                    packageName = "com.example.shop",
                    nodes = listOf(node),
                ),
            ),
        )
    }
    val (label, explanation, tint) = when (verdict) {
        is SafetyDecision.Allow -> Triple("Allow", "The selected control passed the safety checks.", EmeraldAct)
        is SafetyDecision.RequireConfirmation -> Triple(
            "Ask first",
            "Drago waits for your approval before a sensitive action. If you do nothing, it cancels.",
            MoltenAmber,
        )
        is SafetyDecision.Block -> Triple(
            "Block",
            "Drago refuses to interact with password fields, even if asked.",
            CrimsonSoft,
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = GlassSurface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Safety demo", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text(
                "Pick a simulated tap to see how Drago checks it. This runs on your phone and performs no actions.",
                style = MaterialTheme.typography.bodyLarge,
                color = DragoTextSecondary,
            )
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                samples.forEachIndexed { index, sample ->
                    val checked = index == selected
                    val shape = RoundedCornerShape(14.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(if (checked) GlassElevated else GlassSurface)
                            .border(1.dp, if (checked) MoltenAmber else HairlineRim, shape)
                            .selectable(selected = checked, role = Role.RadioButton) { selected = index }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = sample.text.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        if (checked) {
                            Icon(painterResource(R.drawable.ic_drago_check), contentDescription = null, tint = MoltenAmber)
                        }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tint.copy(alpha = 0.09f), RoundedCornerShape(16.dp))
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(label, color = tint, style = MaterialTheme.typography.titleLarge)
                Text(explanation, color = DragoTextPrimary, style = MaterialTheme.typography.bodyMedium)
            }
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                Text("Done")
            }
        }
    }
}

@Composable
private fun Phase7OrchestratorCard(
    state: Phase7OrchestratorUiState,
    voiceState: VoiceState,
    continuousVoiceMode: Boolean,
    sttSuppressedForTts: Boolean,
    pacingMs: Long,
    onGoalChanged: (String) -> Unit,
    onThinkToggled: (Boolean) -> Unit,
    onVisionToggled: (Boolean) -> Unit,
    onSpeakToggled: (Boolean) -> Unit,
    onSilentNarrationToggled: (Boolean) -> Unit,
    onContinuousVoiceModeToggled: (Boolean) -> Unit,
    onContinuousEngineModeSelected: (ContinuousEngineMode) -> Unit,
    onCloudSttModelIdChanged: (String) -> Unit,
    onVadSensitivitySelected: (VadSensitivity) -> Unit,
    onVoskSpeechGateToggled: (Boolean) -> Unit,
    onContinuousMidTaskModeSelected: (ContinuousMidTaskMode) -> Unit,
    onOpenDiagnosticsForApiKey: () -> Unit,
    onDownloadVoskModel: () -> Unit,
    onClearQueue: () -> Unit,
    onStartTask: () -> Unit,
    onStopTask: () -> Unit,
    onSpeakOrSteer: () -> Unit,
    onOpenTextCommandSheet: () -> Unit,
    onViewLatestTrace: () -> Unit,
    onClearTraces: () -> Unit,
) {
    val palette = LocalStatusPalette.current
    val snap = state.snapshot
    val (chipBg, chipFg, chipDot) = when (snap.state) {
        OrchestratorState.EXECUTING,
        OrchestratorState.LISTENING,
        -> Triple(palette.okContainer, palette.okContent, palette.okDot)
        OrchestratorState.OBSERVING,
        OrchestratorState.THINKING,
        OrchestratorState.AWAITING_CONFIRMATION,
        OrchestratorState.PAUSED_USER_OVERRIDE,
        -> Triple(palette.warnContainer, palette.warnContent, palette.warnDot)
        OrchestratorState.ERROR -> Triple(palette.errorContainer, palette.errorContent, palette.errorDot)
        OrchestratorState.IDLE -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.outline,
        )
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Task controls",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusChip(
                    label = snap.state.label,
                    containerColor = chipBg,
                    contentColor = chipFg,
                    dotColor = chipDot,
                )
            }

            Text(
                text = "Inspect active tasks, change voice behavior and review local traces.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = state.goalDraft,
                onValueChange = onGoalChanged,
                label = { Text("Task goal") },
                placeholder = { Text("e.g., Open Wi-Fi settings") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            BenchmarkToggleRow(
                title = "Think mode",
                subtitle = "Ask Ollama for extended reasoning. This can add latency.",
                checked = state.thinkEnabled,
                onCheckedChange = onThinkToggled,
            )
            BenchmarkToggleRow(
                title = "Vision mode",
                subtitle = "During capture, include a screenshot at every step. When off, Drago adds screenshots only for sparse screens.",
                checked = state.visionModeEnabled,
                onCheckedChange = onVisionToggled,
            )
            BenchmarkToggleRow(
                title = "Speak replies",
                subtitle = "Read replies and warnings using Android text-to-speech.",
                checked = state.speakReplies,
                onCheckedChange = onSpeakToggled,
            )
            if (state.speakReplies) {
                BenchmarkToggleRow(
                    title = "Quiet actions",
                    subtitle = "Skip narration of individual steps.",
                    checked = state.silentActionNarration,
                    onCheckedChange = onSilentNarrationToggled,
                )
            }
            BenchmarkToggleRow(
                title = "Continuous voice mode",
                subtitle = when {
                    voiceState.voskFramesGatedForTts ->
                        "Microphone open. Recognition paused during playback."
                    sttSuppressedForTts ->
                        "Listening resumes after the spoken reply."
                    voiceState.continuousEngineMode == ContinuousEngineMode.VOSK_STREAMING ->
                        "Vosk transcribes speech on your device."
                    voiceState.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API ->
                        "Gemini transcribes speech with ${voiceState.cloudSttModelId}."
                    else ->
                        "Use Android speech recognition for each command."
                },
                checked = continuousVoiceMode,
                onCheckedChange = onContinuousVoiceModeToggled,
            )

            Text(
                text = "Voice engine",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val modes = ContinuousEngineMode.entries
                modes.forEachIndexed { idx, mode ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                        selected = voiceState.continuousEngineMode == mode,
                        onClick = { onContinuousEngineModeSelected(mode) },
                        label = { Text(mode.shortLabel, textAlign = TextAlign.Center) },
                    )
                }
            }
            if (voiceState.continuousEngineMode == ContinuousEngineMode.VOSK_STREAMING) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val modelLabel = when (voiceState.voskModelStatus) {
                        VoskModelStatus.DOWNLOADING -> "Downloading ${voiceState.voskDownloadProgress}%"
                        else -> voiceState.voskModelStatus.label
                    }
                    Text(
                        text = "Model: $modelLabel · Stream: ${if (voiceState.voskAudioStreamOpen) "OPEN" else "CLOSED"} · TTS Gate: ${if (voiceState.voskFramesGatedForTts) "ON" else "OFF"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onDownloadVoskModel,
                        enabled = voiceState.voskModelStatus != VoskModelStatus.DOWNLOADING &&
                            voiceState.voskModelStatus != VoskModelStatus.UNPACKING,
                    ) {
                        Text(if (voiceState.voskModelStatus == VoskModelStatus.READY) "Verify" else "Download")
                    }
                }
                voiceState.voskModelError?.let { err ->
                    DiagnosticBanner(
                        text = "Vosk model error: $err",
                        containerColor = palette.errorContainer,
                        contentColor = palette.errorContent,
                    )
                }
            }
            if (voiceState.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API) {
                OutlinedTextField(
                    value = voiceState.cloudSttModelId,
                    onValueChange = onCloudSttModelIdChanged,
                    label = { Text("Gemini STT Model ID") },
                    placeholder = { Text(VoiceState.CLOUD_STT_LIVE_MODEL_ID) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        VoiceState.CLOUD_STT_LIVE_MODEL_ID,
                        "gemini-3.5-transcribe-live",
                        VoiceState.DEFAULT_REST_CLOUD_STT_MODEL_ID,
                    ).forEach { preset ->
                        FilterChip(
                            selected = voiceState.cloudSttModelId == preset,
                            onClick = { onCloudSttModelIdChanged(preset) },
                            label = { Text(preset) },
                        )
                    }
                }
                Text(
                    text = "Base voice threshold · adapts to room noise",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    VadSensitivity.entries.forEach { preset ->
                        FilterChip(
                            selected = voiceState.vadSensitivity == preset,
                            onClick = { onVadSensitivitySelected(preset) },
                            label = { Text(preset.label) },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = voiceState.voskSpeechGateEnabled,
                        onClick = { onVoskSpeechGateToggled(!voiceState.voskSpeechGateEnabled) },
                        label = {
                            Text(if (voiceState.voskSpeechGateEnabled) "Vosk speech gate: ON" else "Vosk speech gate: OFF")
                        },
                    )
                }
                Text(
                    text = "Turning this off may send background sounds to Gemini.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "RMS: ${"%.0f".format(voiceState.cloudSttLastRms)} · Peak: ${"%.0f".format(voiceState.cloudSttPeakRms)} · Base: ${"%.0f".format(voiceState.vadSensitivity.rmsThreshold)} · VAD: ${if (voiceState.cloudSttVadSpeaking) "SPEAKING" else "idle"}",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                )
                Text(
                    text = "Keystore: ${if (voiceState.cloudSttHasApiKey) "Ready" else "Missing"} · Stream: ${if (voiceState.voskAudioStreamOpen) "OPEN" else "CLOSED"} · Stop guard: ${if (voiceState.cloudSttStopGuardActive) "Vosk ON" else "Off"} · TTS Gate: ${if (voiceState.voskFramesGatedForTts) "ON" else "OFF"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!voiceState.cloudSttHasApiKey) {
                    DiagnosticBanner(
                        text = "Add a Gemini API key in AI connection or switch to Local Vosk.",
                        containerColor = palette.warnContainer,
                        contentColor = palette.warnContent,
                    )
                    TextButton(onClick = onOpenDiagnosticsForApiKey) {
                        Text("Set up Gemini")
                    }
                }
                voiceState.cloudSttStatusNotice?.takeIf { voiceState.cloudSttHasApiKey }?.let { note ->
                    DiagnosticBanner(
                        text = note,
                        containerColor = palette.warnContainer,
                        contentColor = palette.warnContent,
                    )
                }
            }

            Text(
                text = "Voice commands during a task",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val modes = ContinuousMidTaskMode.entries
                modes.forEachIndexed { idx, mode ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                        selected = voiceState.continuousMidTaskMode == mode,
                        onClick = { onContinuousMidTaskModeSelected(mode) },
                        label = { Text(mode.label, textAlign = TextAlign.Center) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (snap.isRunning) {
                    FilledTonalButton(
                        onClick = onStopTask,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Stop Task")
                    }
                } else {
                    Button(
                        onClick = onStartTask,
                        enabled = state.goalDraft.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Start Task")
                    }
                }
                OutlinedButton(onClick = onSpeakOrSteer) {
                    Text(if (snap.isRunning) "Steer (Mic)" else "Speak")
                }
                OutlinedButton(onClick = onOpenTextCommandSheet) {
                    Text("Text")
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "Step ${snap.stepIndex}/${snap.maxSteps} · Pacing: ${pacingMs}ms · Steers: ${snap.steeringCount} · Queue: ${snap.commandQueueCount}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (snap.commandQueuePreview.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Next: " + snap.commandQueuePreview.joinToString(" → "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onClearQueue) {
                                Text("Clear")
                            }
                        }
                    }
                    Text(
                        text = "Pkg: ${snap.lastPackage ?: "—"} · Safety: ${snap.lastSafetyVerdict ?: "—"}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    snap.lastActionSummary?.let { act ->
                        Text(
                            text = "Action: $act",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                    }
                    snap.lastTelemetry?.let { t ->
                        Text(
                            text = "TTFT ${t.ttftMs}ms · Total ${t.totalMs}ms · ${"%.1f".format(t.evalTokPerSec)} tok/s · img=${if (t.usedImage) "ON" else "OFF"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "Traces (${state.traceFileCount}/20 max): ${snap.traceFileName ?: "none"} (${snap.traceEventsWritten} events, metadata only)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onViewLatestTrace,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("View Latest Trace")
                }
                TextButton(onClick = onClearTraces) {
                    Text("Clear Traces")
                }
            }

            snap.errorMessage?.let { err ->
                DiagnosticBanner(
                    text = err,
                    containerColor = palette.errorContainer,
                    contentColor = palette.errorContent,
                )
            }

            state.tracePreviewText?.let { preview ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = preview,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Phase6SafetyGateLabCard(
    state: Phase6SafetyLabState,
    onTestAllow: () -> Unit,
    onTestBlockPassword: () -> Unit,
    onTestBlockUpi: () -> Unit,
    onTestAmberModal: () -> Unit,
    onTestSanitizer: () -> Unit,
) {
    val palette = LocalStatusPalette.current
    val (chipBg, chipFg, chipDot, chipText) = when (state.lastVerdictKind) {
        "ALLOW" -> Quad(palette.okContainer, palette.okContent, palette.okDot, "ALLOW")
        "CONFIRM" -> Quad(palette.warnContainer, palette.warnContent, palette.warnDot, "CONFIRM")
        "DENIED" -> Quad(palette.warnContainer, palette.warnContent, palette.warnDot, "DENIED")
        "BLOCK" -> Quad(palette.errorContainer, palette.errorContent, palette.errorDot, "BLOCK")
        else -> Quad(palette.okContainer, palette.okContent, palette.okDot, "Armed")
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Safety gate lab",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusChip(
                    label = chipText,
                    containerColor = chipBg,
                    contentColor = chipFg,
                    dotColor = chipDot,
                )
            }

            Text(
                text = "Press Volume Down twice to stop. Stops recorded · ${state.killSwitchTriggers}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onTestAllow,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Test Allow")
                }
                FilledTonalButton(
                    onClick = onTestBlockPassword,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Block Password")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onTestBlockUpi,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Block UPI")
                }
                Button(
                    onClick = onTestAmberModal,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Test approval")
                }
            }

            OutlinedButton(
                onClick = onTestSanitizer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Test prompt filtering")
            }

            state.sanitizerPreview?.let { preview ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = preview,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            if (state.auditLog.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 150.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "Audit Log (latest ${state.auditLog.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        state.auditLog.forEach { entry ->
                            Text(
                                text = "• $entry",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun Phase5VoiceLoopbackCard(
    state: Phase5VoiceLoopbackState,
    onSpeakOrBargeIn: () -> Unit,
    onStopVoiceLoopback: () -> Unit,
    onTestSpokenReply: () -> Unit,
    onOpenTextCommandSheet: () -> Unit,
    onPreferOfflineSttToggled: (Boolean) -> Unit,
    onTtsMutedToggled: (Boolean) -> Unit,
) {
    val palette = LocalStatusPalette.current
    val v = state.voice
    val (chipBg, chipFg, chipDot) = when (v.phase) {
        VoicePhase.LISTENING,
        VoicePhase.SPEAKING,
        -> Triple(palette.okContainer, palette.okContent, palette.okDot)
        VoicePhase.THINKING -> Triple(palette.warnContainer, palette.warnContent, palette.warnDot)
        VoicePhase.ERROR -> Triple(palette.errorContainer, palette.errorContent, palette.errorDot)
        VoicePhase.IDLE -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.outline,
        )
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Voice loopback",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusChip(
                    label = v.phase.label,
                    containerColor = chipBg,
                    contentColor = chipFg,
                    dotColor = chipDot,
                )
            }

            Text(
                text = "Voice loopback sends your command and a simulated Settings screen to Ollama. Try interrupting a spoken reply.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val sttDesc = when {
                v.offlineSttSupported && v.preferOffline -> "On-device"
                v.sttAvailable -> "Standard"
                else -> "Unavailable"
            }
            Text(
                text = "STT: $sttDesc · TTS: ${if (v.ttsReady) "Ready (VOICE_COMM)" else "Initializing"}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )

            BenchmarkToggleRow(
                title = "Prefer offline STT",
                subtitle = "Try on-device speech recognition first. If unavailable, Android may use its online service.",
                checked = v.preferOffline,
                onCheckedChange = onPreferOfflineSttToggled,
            )
            BenchmarkToggleRow(
                title = "Mute spoken reply",
                subtitle = "Suppresses TTS audio while keeping text replies visible.",
                checked = v.ttsMuted,
                onCheckedChange = onTtsMutedToggled,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onSpeakOrBargeIn,
                    modifier = Modifier.weight(1f),
                ) {
                    val label = when (v.phase) {
                        VoicePhase.SPEAKING, VoicePhase.THINKING -> "Interrupt and speak"
                        VoicePhase.LISTENING -> "Listen again"
                        else -> "Speak Command"
                    }
                    Text(label)
                }
                FilledTonalButton(onClick = onStopVoiceLoopback) {
                    Text("Interrupt")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onTestSpokenReply,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Test Spoken Reply")
                }
                OutlinedButton(onClick = onOpenTextCommandSheet) {
                    Text("Type live command")
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val heard = when {
                        v.partialTranscript.isNotBlank() -> "${v.partialTranscript} …"
                        !state.lastCommandText.isNullOrBlank() -> state.lastCommandText
                        v.finalTranscript.isNotBlank() -> v.finalTranscript
                        else -> "—"
                    }
                    Text(
                        text = "Heard: $heard",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    state.proposedActionText?.let { action ->
                        Text(
                            text = "Action: $action",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                    }
                    state.safetyBadgeText?.let { badge ->
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (v.lastSpokenReply.isNotBlank()) {
                        Text(
                            text = "Reply: ${v.lastSpokenReply}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    val t = state.telemetry
                    val telemetryText = if (t != null) {
                        "TTFT ${t.ttftMs}ms · Total ${t.totalMs}ms · ${"%.1f".format(t.evalTokPerSec)} tok/s"
                    } else {
                        "No Ollama voice turn yet"
                    }
                    val bargeInText = v.lastBargeInLatencyMs?.let { "${it} ms" } ?: "—"
                    Text(
                        text = "$telemetryText · Barge-in: $bargeInText (${v.bargeInCount})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            v.statusNotice?.let { note ->
                DiagnosticBanner(
                    text = note,
                    containerColor = palette.warnContainer,
                    contentColor = palette.warnContent,
                )
            }

            (state.errorMessage ?: v.lastError)?.let { err ->
                DiagnosticBanner(
                    text = err,
                    containerColor = palette.errorContainer,
                    contentColor = palette.errorContent,
                )
            }
        }
    }
}

@Composable
private fun Phase4BenchmarkCard(
    state: Phase4BenchmarkState,
    baseUrl: String,
    modelId: String,
    onThinkToggled: (Boolean) -> Unit,
    onVisionToggled: (Boolean) -> Unit,
    onSparseToggled: (Boolean) -> Unit,
    onGoalChanged: (String) -> Unit,
    onRun: () -> Unit,
    onCancel: () -> Unit,
) {
    val palette = LocalStatusPalette.current
    val chipLabel = when {
        state.running -> "Running"
        state.errorMessage != null -> "Error"
        state.proposedActionText != null -> "OK"
        else -> "Ready"
    }
    val (chipBg, chipFg, chipDot) = when {
        state.running -> Triple(palette.warnContainer, palette.warnContent, palette.warnDot)
        state.errorMessage != null -> Triple(palette.errorContainer, palette.errorContent, palette.errorDot)
        state.proposedActionText != null -> Triple(palette.okContainer, palette.okContent, palette.okDot)
        else -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.outline,
        )
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Ollama benchmark",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusChip(
                    label = chipLabel,
                    containerColor = chipBg,
                    contentColor = chipFg,
                    dotColor = chipDot,
                )
            }

            Text(
                text = "Test $modelId on $baseUrl. The model proposes one action on a simulated screen.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = state.goalText,
                onValueChange = onGoalChanged,
                label = { Text("Benchmark goal") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            BenchmarkToggleRow(
                title = "Think mode",
                subtitle = "Passes think=true when enabled (default false for fast UI steps).",
                checked = state.thinkEnabled,
                onCheckedChange = onThinkToggled,
            )
            BenchmarkToggleRow(
                title = "Vision mode",
                subtitle = "Attach a generated image of the simulated screen. Screen sharing is never used here.",
                checked = state.visionModeEnabled,
                onCheckedChange = onVisionToggled,
            )
            BenchmarkToggleRow(
                title = "Sparse tree (<4 nodes)",
                subtitle = "Use a synthetic two-item screen to test automatic screenshot attachment.",
                checked = state.useSparseTree,
                onCheckedChange = onSparseToggled,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onRun,
                    enabled = !state.running,
                    modifier = Modifier.weight(1f),
                ) {
                    if (state.running) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Streaming /api/chat…")
                    } else {
                        Text("Run Benchmark Turn")
                    }
                }
                if (state.running) {
                    OutlinedButton(onClick = onCancel) {
                        Text("Cancel")
                    }
                }
            }

            state.screenshotSource?.let { src ->
                Text(
                    text = "Image: $src",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.proposedActionText?.let { action ->
                Surface(
                    color = palette.okContainer,
                    contentColor = palette.okContent,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Proposed Action",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = action,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                        )
                        state.safetyBadgeText?.let { badge ->
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        state.assistantText?.takeIf { it.isNotBlank() }?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }

            state.telemetry?.let { t ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "TTFT: ${t.ttftMs} ms · Total: ${t.totalMs} ms · Speed: ${"%.1f".format(t.evalTokPerSec)} tok/s",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "promptTok=${t.promptEvalCount} · evalTok=${t.evalCount} · nodes=${t.nodeCount} · img=${if (t.usedImage) "ON" else "OFF"} · think=${if (t.thinkEnabled) "ON" else "OFF"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            state.errorMessage?.let { err ->
                DiagnosticBanner(
                    text = err,
                    containerColor = palette.errorContainer,
                    contentColor = palette.errorContent,
                )
            }
        }
    }
}

@Composable
private fun BenchmarkToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(
            value = checked,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        ).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
        )
    }
}

private val ScreenCaptureState.running: Boolean
    get() = serviceState == CaptureServiceState.ACTIVE ||
        serviceState == CaptureServiceState.PAUSED_SECURE ||
        serviceState == CaptureServiceState.STARTING

@Composable
private fun Phase3VisionTestCard(
    state: ScreenCaptureState,
    flagSecureDemoEnabled: Boolean,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onFlagSecureDemoToggled: (Boolean) -> Unit,
) {
    val palette = LocalStatusPalette.current
    val isRunning = state.running

    val (chipContainer, chipContent, chipDot) = when (state.serviceState) {
        CaptureServiceState.ACTIVE -> Triple(palette.okContainer, palette.okContent, palette.okDot)
        CaptureServiceState.PAUSED_SECURE,
        CaptureServiceState.STARTING,
        -> Triple(palette.warnContainer, palette.warnContent, palette.warnDot)
        CaptureServiceState.ERROR -> Triple(palette.errorContainer, palette.errorContent, palette.errorDot)
        CaptureServiceState.STOPPED -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.outline,
        )
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Vision test",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusChip(
                    label = state.serviceState.label,
                    containerColor = chipContainer,
                    contentColor = chipContent,
                    dotColor = chipDot,
                )
            }

            Text(
                text = "Android asks before screen capture starts. During tasks, Drago may send screenshots to your chosen AI provider.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (isRunning) {
                FilledTonalButton(
                    onClick = onStopCapture,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Stop Capture")
                }
            } else {
                Button(
                    onClick = onStartCapture,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Start Screen Capture")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Protect this window",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Enable FLAG_SECURE to test how Drago responds when Android hides screen content.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = flagSecureDemoEnabled,
                    onCheckedChange = onFlagSecureDemoToggled,
                )
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val sizeText = if (state.targetWidthPx > 0 && state.targetHeightPx > 0) {
                        "${state.targetWidthPx}×${state.targetHeightPx} @ ${state.targetDensityDpi} dpi"
                    } else {
                        "not started"
                    }
                    Text(
                        text = "Target: $sizeText · ${state.statusMessage}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Acq: ${state.totalFramesAcquired} · Emit: ${state.framesEmitted} · Skip(rate=${state.framesSkippedRate}, diff=${state.framesSkippedUnchanged}, sec=${state.framesSkippedSecure})",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    val lastKb = state.lastJpegSizeBytes / 1024.0
                    Text(
                        text = "Last: ${state.lastEmitReason?.name ?: "—"} · diff=${"%.3f".format(state.lastDiffScore)} · JPEG=${"%.1f".format(lastKb)} KB",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state.errorMessage != null) {
                DiagnosticBanner(
                    text = state.errorMessage,
                    containerColor = palette.errorContainer,
                    contentColor = palette.errorContent,
                )
            }

            if (state.isContentSecureOrHidden) {
                Surface(
                    color = palette.warnContainer,
                    contentColor = palette.warnContent,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Paused — FLAG_SECURE / hidden content",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            } else {
                val frame = state.lastFrame
                if (frame != null) {
                    val previewBitmap = remember(frame.sequence) {
                        BitmapFactory.decodeByteArray(frame.jpegBytes, 0, frame.jpegBytes.size)?.asImageBitmap()
                    }
                    if (previewBitmap != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Latest JPEG Preview (#${frame.sequence}, ${frame.widthPx}×${frame.heightPx})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Image(
                                bitmap = previewBitmap,
                                contentDescription = "Latest captured JPEG frame preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Phase2OverlayLabCard(
    state: Phase2OverlayLabState,
    onToggleOverlays: () -> Unit,
    onShowTestCircle: () -> Unit,
    onShowTestArrow: () -> Unit,
    onShowTestTapRipple: () -> Unit,
    onShowTestCaption: () -> Unit,
    onClearAnnotations: () -> Unit,
    onToggleMicMute: () -> Unit,
    onSetVisualState: (OverlayVisualState) -> Unit,
    onOpenTextCommandSheet: () -> Unit,
) {
    val palette = LocalStatusPalette.current

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Overlay lab",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusChip(
                    label = if (state.attached) "Attached" else "Detached",
                    containerColor = if (state.attached) palette.okContainer else palette.warnContainer,
                    contentColor = if (state.attached) palette.okContent else palette.warnContent,
                    dotColor = if (state.attached) palette.okDot else palette.warnDot,
                )
            }

            Text(
                text = "Tap the edge handle to expand controls. Drag to reposition it or hold to stop. Screen annotations let taps pass through.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = onToggleOverlays,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.attached) "Hide Overlays" else "Show Overlays")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onShowTestCircle,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Show Circle")
                }
                FilledTonalButton(
                    onClick = onShowTestArrow,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Show Arrow")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onShowTestTapRipple,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Tap Ripple")
                }
                FilledTonalButton(
                    onClick = onShowTestCaption,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Show Caption")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onClearAnnotations,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Clear")
                }
                OutlinedButton(
                    onClick = onToggleMicMute,
                ) {
                    Text(if (state.micMuted) "Unmute Mic" else "Mute Mic")
                }
                OutlinedButton(
                    onClick = onOpenTextCommandSheet,
                ) {
                    Text("Text")
                }
            }

            Text(
                text = "Pill State Preview",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OverlayVisualState.entries.forEach { preset ->
                    FilterChip(
                        selected = state.visualState == preset,
                        onClick = { onSetVisualState(preset) },
                        label = { Text(preset.shortLabel) },
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "Mic: ${if (state.micMuted) "Muted" else "Unmuted"} · Mic-Tap: ${state.micTapCount} · STOP: ${state.stopCount} · Text-Cmd: ${state.textCommandCount} · Active: ${state.activeAnnotationCount}${if (state.captionVisible) " + caption" else ""}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = state.lastEvent,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.lastSubmittedCommand != null) {
                        Text(
                            text = "Last command · \"${CredentialRedactor.redact(state.lastSubmittedCommand)}\"",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            if (state.errorMessage != null) {
                DiagnosticBanner(
                    text = state.errorMessage,
                    containerColor = palette.errorContainer,
                    contentColor = palette.errorContent,
                )
            }
        }
    }
}

@Composable
private fun Phase1DiagnosticCard(
    state: Phase1DiagnosticState,
    onDumpPrunedTree: () -> Unit,
    onSelfTapTargetClicked: () -> Unit,
    onTestSelfTap: () -> Unit,
    onResetStuckTouch: () -> Unit,
) {
    val palette = LocalStatusPalette.current

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Accessibility diagnostics",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusChip(
                    label = if (state.serviceBound) "Bound" else "Not Bound",
                    containerColor = if (state.serviceBound) palette.okContainer else palette.warnContainer,
                    contentColor = if (state.serviceBound) palette.okContent else palette.warnContent,
                    dotColor = if (state.serviceBound) palette.okDot else palette.warnDot,
                )
            }

            Text(
                text = "Inspect the visible screen after a three-second delay. The redacted tree appears here. Only counts go to Logcat.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val countingDown = state.dumpCountdownSec != null
            Button(
                onClick = onDumpPrunedTree,
                enabled = !countingDown,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (countingDown) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Capturing in ${state.dumpCountdownSec}s…")
                } else {
                    Text("Inspect screen in 3 seconds")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onTestSelfTap,
                    enabled = !state.selfTapRunning,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (state.selfTapRunning) "Tapping…" else "Test tap")
                }
                OutlinedButton(
                    onClick = onResetStuckTouch,
                    enabled = !state.resetTouchRunning,
                ) {
                    Text(if (state.resetTouchRunning) "Resetting…" else "Reset touch")
                }
            }

            FilledTonalButton(
                onClick = onSelfTapTargetClicked,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("${DashboardViewModel.SELF_TAP_TARGET_LABEL} (hits: ${state.selfTapHits})")
            }

            if (state.selfTapStatus != null) {
                val ok = state.selfTapSuccess
                DiagnosticBanner(
                    text = state.selfTapStatus,
                    containerColor = when (ok) {
                        true -> palette.okContainer
                        false -> palette.errorContainer
                        null -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = when (ok) {
                        true -> palette.okContent
                        false -> palette.errorContent
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            if (state.resetTouchStatus != null) {
                val ok = state.resetTouchSuccess
                DiagnosticBanner(
                    text = state.resetTouchStatus,
                    containerColor = when (ok) {
                        true -> palette.okContainer
                        false -> palette.errorContainer
                        null -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = when (ok) {
                        true -> palette.okContent
                        false -> palette.errorContent
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            if (state.lastDumpError != null) {
                DiagnosticBanner(
                    text = state.lastDumpError,
                    containerColor = palette.errorContainer,
                    contentColor = palette.errorContent,
                )
            }

            if (state.lastDumpSummary != null) {
                Text(
                    text = state.lastDumpSummary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (state.lastDumpFormatted != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = state.lastDumpFormatted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticBanner(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(10.dp),
        )
    }
}

@Composable
private fun PermissionsStatusCard(
    uiState: DashboardUiState,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    qsTileStatus: String?,
    onAddQuickSettingsTile: () -> Unit,
) {
    val palette = LocalStatusPalette.current

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "System and permissions",
                style = MaterialTheme.typography.titleMedium,
            )

            StatusActionRow(
                title = "Accessibility service",
                subtitle = if (uiState.accessibilityEnabled) {
                    "Service enabled in system settings"
                } else {
                    "Required to read the screen and carry out actions"
                },
                chipLabel = if (uiState.accessibilityEnabled) "Enabled" else "Disabled",
                isReady = uiState.accessibilityEnabled,
                containerColor = if (uiState.accessibilityEnabled) palette.okContainer else palette.warnContainer,
                contentColor = if (uiState.accessibilityEnabled) palette.okContent else palette.warnContent,
                dotColor = if (uiState.accessibilityEnabled) palette.okDot else palette.warnDot,
                actionLabel = if (uiState.accessibilityEnabled) "Settings" else "Open Settings",
                onActionClick = onOpenAccessibilitySettings,
            )
            if (!uiState.accessibilityEnabled || !uiState.diagnostic.serviceBound) {
                Text(
                    text = "Drago Ascends needs a connected Accessibility service to perform actions.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            StatusActionRow(
                title = "Microphone",
                subtitle = if (uiState.audioPermissionGranted) {
                    "Microphone access granted"
                } else {
                    "Required only for voice commands"
                },
                chipLabel = if (uiState.audioPermissionGranted) "Granted" else "Missing",
                isReady = uiState.audioPermissionGranted,
                containerColor = if (uiState.audioPermissionGranted) palette.okContainer else palette.warnContainer,
                contentColor = if (uiState.audioPermissionGranted) palette.okContent else palette.warnContent,
                dotColor = if (uiState.audioPermissionGranted) palette.okDot else palette.warnDot,
                actionLabel = if (uiState.audioPermissionGranted) null else "Grant",
                onActionClick = onRequestAudioPermission,
                secondaryActionLabel = if (!uiState.audioPermissionGranted && uiState.audioPermissionDeniedOnce) {
                    "App Settings"
                } else {
                    null
                },
                onSecondaryActionClick = onOpenAppSettings,
            )

            val notifReady = uiState.notificationsPermissionGranted || !uiState.notificationsRuntimeRequired
            StatusActionRow(
                title = "Notifications",
                subtitle = when {
                    !uiState.notificationsRuntimeRequired -> "Android 12 does not require notification permission"
                    uiState.notificationsPermissionGranted -> "Notifications allowed"
                    else -> "Show controls for ongoing voice and screen capture sessions"
                },
                chipLabel = when {
                    !uiState.notificationsRuntimeRequired -> "Optional"
                    uiState.notificationsPermissionGranted -> "Granted"
                    else -> "Missing"
                },
                isReady = notifReady,
                containerColor = if (notifReady) palette.okContainer else palette.warnContainer,
                contentColor = if (notifReady) palette.okContent else palette.warnContent,
                dotColor = if (notifReady) palette.okDot else palette.warnDot,
                actionLabel = if (notifReady) null else "Grant",
                onActionClick = onRequestNotificationsPermission,
                secondaryActionLabel = if (
                    uiState.notificationsRuntimeRequired &&
                    !uiState.notificationsPermissionGranted &&
                    uiState.notificationsPermissionDeniedOnce
                ) {
                    "App Settings"
                } else {
                    null
                },
                onSecondaryActionClick = onOpenAppSettings,
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = onAddQuickSettingsTile,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Add Quick Settings Tile")
                }
                qsTileStatus?.let { status ->
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusActionRow(
    title: String,
    subtitle: String,
    chipLabel: String,
    isReady: Boolean,
    containerColor: Color,
    contentColor: Color,
    dotColor: Color,
    actionLabel: String?,
    onActionClick: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryActionClick: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusChip(
                label = chipLabel,
                containerColor = containerColor,
                contentColor = contentColor,
                dotColor = dotColor,
            )
        }

        if (actionLabel != null || (secondaryActionLabel != null && onSecondaryActionClick != null)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (actionLabel != null) {
                    if (isReady) {
                        TextButton(onClick = onActionClick) {
                            Text(text = actionLabel)
                        }
                    } else {
                        FilledTonalButton(onClick = onActionClick) {
                            Text(text = actionLabel)
                        }
                    }
                }
                if (secondaryActionLabel != null && onSecondaryActionClick != null) {
                    TextButton(onClick = onSecondaryActionClick) {
                        Text(text = secondaryActionLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusChip(
    label: String,
    containerColor: Color,
    contentColor: Color,
    dotColor: Color,
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(999.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
