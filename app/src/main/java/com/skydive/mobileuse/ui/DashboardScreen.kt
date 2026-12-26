package com.skydive.mobileuse.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydive.mobileuse.R
import com.skydive.mobileuse.audio.ContinuousEngineMode
import com.skydive.mobileuse.audio.ContinuousMidTaskMode
import com.skydive.mobileuse.audio.VadSensitivity
import com.skydive.mobileuse.audio.VoicePhase
import com.skydive.mobileuse.audio.VoiceState
import com.skydive.mobileuse.audio.VoskModelStatus
import com.skydive.mobileuse.capture.CaptureServiceState
import com.skydive.mobileuse.capture.ScreenCaptureState
import com.skydive.mobileuse.core.model.BrainProviderMode
import com.skydive.mobileuse.core.model.CloudApiPreset
import com.skydive.mobileuse.core.model.GesturePacing
import com.skydive.mobileuse.core.model.ServerConfig
import com.skydive.mobileuse.core.network.OllamaPingResult
import com.skydive.mobileuse.orchestrator.OrchestratorState
import com.skydive.mobileuse.overlay.OverlayVisualState
import com.skydive.mobileuse.runtime.ActivityEntry
import com.skydive.mobileuse.ui.theme.AmethystThink
import com.skydive.mobileuse.ui.theme.AstralCyan
import com.skydive.mobileuse.ui.theme.CrimsonSoft
import com.skydive.mobileuse.ui.theme.CrimsonStop
import com.skydive.mobileuse.ui.theme.DragoTextMuted
import com.skydive.mobileuse.ui.theme.DragoTextPrimary
import com.skydive.mobileuse.ui.theme.DragoTextSecondary
import com.skydive.mobileuse.ui.theme.EmeraldAct
import com.skydive.mobileuse.ui.theme.GlassElevated
import com.skydive.mobileuse.ui.theme.GlassSurface
import com.skydive.mobileuse.ui.theme.HairlineRim
import com.skydive.mobileuse.ui.theme.LocalStatusPalette
import com.skydive.mobileuse.ui.theme.MoltenAmber
import com.skydive.mobileuse.ui.theme.MoltenAmberBright
import com.skydive.mobileuse.ui.theme.ObsidianVoid
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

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
    onPingOllama: () -> Unit,
    onProviderModeSelected: (BrainProviderMode) -> Unit,
    onCloudBaseUrlChanged: (String) -> Unit,
    onCloudModelIdChanged: (String) -> Unit,
    onApplyCloudPreset: (CloudApiPreset) -> Unit,
    onSaveCloudApiKey: (String) -> Unit,
    onClearCloudApiKey: () -> Unit,
    onTestCloudApi: (String) -> Unit,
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
    var isAwakening by remember { mutableStateOf(false) }
    var awakeningJob by remember { mutableStateOf<Job?>(null) }
    val awakeningAnim = remember { Animatable(0f) }
    val uiScope = rememberCoroutineScope()
    var homePromptDraft by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(uiState.expandDiagnosticsNonce) {
        if (uiState.expandDiagnosticsNonce > 0) {
            showSettings = true
        }
    }

    // Clear Home awakening state whenever the floating pill STOP or hardware kill switch fires.
    LaunchedEffect(uiState.overlayLab.stopCount) {
        if (uiState.overlayLab.stopCount > 0 && isAwakening) {
            awakeningJob?.cancel()
            awakeningJob = null
            isAwakening = false
            awakeningAnim.snapTo(0f)
            android.util.Log.d("MobileUse", "Home cleared awakening on external STOP #${uiState.overlayLab.stopCount}")
        }
    }

    val snap = uiState.orchestrator.snapshot
    val voice = uiState.voiceLoopback.voice
    val isVoiceLive = voice.continuousMode || voice.phase == VoicePhase.LISTENING || voice.voskAudioStreamOpen
    val isActiveSession = isVoiceLive || snap.isRunning || snap.state == OrchestratorState.PAUSED_USER_OVERRIDE

    val (statusLabel, statusColor) = when {
        isAwakening -> "Awakening" to AstralCyan
        snap.state == OrchestratorState.PAUSED_USER_OVERRIDE -> "Paused" to MoltenAmber
        snap.state == OrchestratorState.AWAITING_CONFIRMATION -> "Paused" to MoltenAmber
        snap.state == OrchestratorState.EXECUTING -> "Acting" to EmeraldAct
        snap.state == OrchestratorState.OBSERVING || snap.state == OrchestratorState.THINKING -> "Thinking" to AmethystThink
        snap.state == OrchestratorState.ERROR -> "Stopped" to CrimsonStop
        isVoiceLive -> "Listening" to AstralCyan
        else -> "Ready" to EmeraldAct
    }

    fun stopEverything(reason: String) {
        awakeningJob?.cancel()
        awakeningJob = null
        isAwakening = false
        uiScope.launch { awakeningAnim.snapTo(0f) }
        android.util.Log.d("MobileUse", "Home STOP fired: $reason")
        onStopOrchestratorTask()
    }

    fun triggerUnleash() {
        if (isAwakening || isVoiceLive || snap.isRunning) {
            stopEverything("Hero tap while active/awakening")
            return
        }
        // MainActivity enforces strict once-per-app-launch gating for chain-break SFX.
        onPlayChainBreakSfx()
        // Start continuous voice IMMEDIATELY without blocking on animation!
        onContinuousVoiceModeToggled(true)
        isAwakening = true
        awakeningJob?.cancel()
        awakeningJob = uiScope.launch {
            awakeningAnim.snapTo(0f)
            awakeningAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            )
            isAwakening = false
            awakeningJob = null
        }
    }

    if (!uiState.onboardingCompleted) {
        OnboardingScreen(
            uiState = uiState,
            onRequestAudioPermission = onRequestAudioPermission,
            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
            onContinue = onCompleteOnboarding,
            onSkip = onCompleteOnboarding,
        )
        return
    }

    AnimatedContent(
        targetState = showSettings,
        transitionSpec = {
            if (targetState) {
                // Opening Settings: slide in from right (+20%) + fade in (240 ms)
                (slideInHorizontally(
                    initialOffsetX = { fullWidth -> (fullWidth * 0.20f).toInt() },
                    animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                ) + fadeIn(animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing))) togetherWith
                    fadeOut(animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing))
            } else {
                // Closing Settings: slide out to right (+20%) + fade out (200 ms)
                fadeIn(animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)) togetherWith
                    (slideOutHorizontally(
                        targetOffsetX = { fullWidth -> (fullWidth * 0.20f).toInt() },
                        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                    ) + fadeOut(animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)))
            }
        },
        label = "settingsNav",
    ) { inSettings ->
    if (inSettings) {
        DragoSettingsScreen(
            uiState = uiState,
            statusLabel = statusLabel,
            statusColor = statusColor,
            qsTileStatus = qsTileStatus,
            onBack = { showSettings = false },
            onProviderModeSelected = onProviderModeSelected,
            onCloudBaseUrlChanged = onCloudBaseUrlChanged,
            onCloudModelIdChanged = onCloudModelIdChanged,
            onApplyCloudPreset = onApplyCloudPreset,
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

                BrainProviderCard(
                    uiState = uiState,
                    onModeSelected = onProviderModeSelected,
                    onCloudBaseUrlChanged = onCloudBaseUrlChanged,
                    onCloudModelIdChanged = onCloudModelIdChanged,
                    onApplyPreset = onApplyCloudPreset,
                    onSaveApiKey = onSaveCloudApiKey,
                    onClearApiKey = onClearCloudApiKey,
                    onTestApi = onTestCloudApi,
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

                LaptopServerCard(
                    uiState = uiState,
                    onBaseUrlChanged = onBaseUrlChanged,
                    onModelIdChanged = onModelIdChanged,
                    onPingOllama = onPingOllama,
                )

                GesturePacingCard(
                    selectedPacing = uiState.pacing,
                    onPacingSelected = onPacingSelected,
                )
            },
        )
    } else {
        // --- DRAGO HOME (States A: Idle, B: Awakening, C: Active Listening/Acting) ---
        val heroMode = when {
            isAwakening -> DragoHeroMode.AWAKENING
            isActiveSession -> DragoHeroMode.ACTIVE
            else -> DragoHeroMode.IDLE
        }
        val privacyText = if (uiState.providerMode == BrainProviderMode.CLOUD_API) {
            "Cloud API mode · Auto-pauses on UPI"
        } else {
            "Private local mode · Auto-pauses on UPI"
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
            DragoHeaderBar(
                title = "Drago Ascends",
                statusLabel = statusLabel,
                statusColor = statusColor,
                onSettingsClick = { showSettings = true },
            )

            // Center hero stage + state copy + timeline (State C)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                DragoRuneHero(
                    mode = heroMode,
                    accentColor = statusColor,
                    awakeningProgress = awakeningAnim.value,
                    onTap = { triggerUnleash() },
                )

                Spacer(modifier = Modifier.height(12.dp))

                when (heroMode) {
                    DragoHeroMode.IDLE -> {
                        Text(
                            text = "Tap to Unleash",
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 26.sp),
                            color = DragoTextPrimary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val idleSub = when {
                            voice.continuousEngineMode == ContinuousEngineMode.VOSK_STREAMING &&
                                voice.voskModelStatus == VoskModelStatus.DOWNLOADING ->
                                "Downloading Vosk model (${voice.voskDownloadProgress}%)"
                            voice.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API &&
                                !voice.cloudSttHasApiKey ->
                                "Add API key in Settings or switch to Local Vosk"
                            else -> "Hands-free ready"
                        }
                        Text(
                            text = idleSub,
                            style = MaterialTheme.typography.bodyLarge,
                            color = DragoTextSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        DragoPrivacyPill(text = privacyText)
                    }

                    DragoHeroMode.AWAKENING -> {
                        Text(
                            text = "Unleashing...",
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 28.sp),
                            color = DragoTextPrimary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val startMsg = when (voice.continuousEngineMode) {
                            ContinuousEngineMode.VOSK_STREAMING -> "Starting offline Vosk stream"
                            ContinuousEngineMode.CLOUD_STT_API -> "Starting API Voice stream"
                            ContinuousEngineMode.ANDROID_STT -> "Starting hands-free Android STT"
                        }
                        Text(
                            text = startMsg,
                            style = MaterialTheme.typography.bodyLarge,
                            color = DragoTextSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        DragoPrivacyPill(
                            text = privacyText,
                            accentColor = EmeraldAct,
                            borderColor = EmeraldAct.copy(alpha = 0.45f),
                            containerColor = EmeraldAct.copy(alpha = 0.10f),
                        )
                    }

                    DragoHeroMode.ACTIVE -> {
                        val headline = when {
                            snap.state == OrchestratorState.PAUSED_USER_OVERRIDE -> "You have control"
                            snap.state == OrchestratorState.AWAITING_CONFIRMATION -> "Awaiting approval"
                            !snap.activeGoal.isNullOrBlank() && snap.isRunning -> snap.activeGoal
                            voice.partialTranscript.isNotBlank() -> voice.partialTranscript
                            else -> "Listening for command"
                        }
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 25.sp),
                            color = DragoTextPrimary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (snap.state == OrchestratorState.PAUSED_USER_OVERRIDE) {
                                "Stopped — you have control"
                            } else {
                                "Say \"stop\" anytime · Vol-Down ×2 kill switch"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = DragoTextSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(18.dp))

                        // Step Timeline Card (matches 105800224_1798251683798876.png) with smooth height transitions.
                        DragoGlassCard(modifier = Modifier.animateContentSize(animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing))) {
                            val completed = uiState.orchestrator.recentActivity.take(2)
                            if (completed.isEmpty() && !snap.isRunning) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .border(2.dp, AstralCyan, CircleShape),
                                    )
                                    Text(
                                        text = "Speak a command or type below",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = DragoTextPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "Live",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = AstralCyan,
                                    )
                                }
                            } else {
                                completed.forEachIndexed { idx, entry ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(if (entry.kind == "ERROR") CrimsonStop else EmeraldAct),
                                        )
                                        Text(
                                            text = entry.title,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp),
                                            color = DragoTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = entry.timestampLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = DragoTextSecondary,
                                        )
                                    }
                                    if (idx < completed.lastIndex || snap.isRunning) {
                                        HorizontalDivider(thickness = 1.dp, color = HairlineRim)
                                    }
                                }
                                if (snap.isRunning) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        DragoActiveStepRing(color = AstralCyan, size = 14.dp)
                                        Text(
                                            text = snap.lastActionSummary ?: "Observing screen…",
                                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.5.sp),
                                            color = DragoTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "Step ${snap.stepIndex.coerceAtLeast(1)}/${snap.maxSteps}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = AstralCyan,
                                        )
                                    }
                                    HorizontalDivider(thickness = 1.dp, color = HairlineRim)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        DragoDashedCircle(color = DragoTextMuted, size = 13.dp)
                                        Text(
                                            text = "Verifying next action…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = DragoTextMuted,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom chrome matching reference specs A, B, and C.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (heroMode == DragoHeroMode.ACTIVE) {
                    Text(
                        text = "${voice.continuousEngineMode.shortLabel} · ${if (voice.voskAudioStreamOpen || voice.continuousMode) "Live" else "Standby"} · Queue ${snap.commandQueueCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = DragoTextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    // Quick-prompt chips (Idle & Awakening states).
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QuickPromptChip(
                            label = "Turn on Wi-Fi",
                            accent = AstralCyan,
                            locked = false,
                            onClick = { onSubmitDirectCommand("Turn on Wi-Fi") },
                        )
                        QuickPromptChip(
                            label = "Open Settings",
                            accent = DragoTextSecondary,
                            locked = false,
                            onClick = { onSubmitDirectCommand("Open Settings") },
                        )
                        QuickPromptChip(
                            label = "Pay ₹500..",
                            accent = MoltenAmber,
                            locked = true,
                            onClick = onTestSafetyAmberModal,
                        )
                    }
                }

                // Bottom input bar.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(999.dp),
                        color = GlassSurface,
                        border = BorderStroke(1.dp, HairlineRim),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (homePromptDraft.isEmpty()) {
                                Text(
                                    text = if (heroMode == DragoHeroMode.ACTIVE) {
                                        "Type or steer..."
                                    } else {
                                        "Ask Drago anything..."
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = DragoTextMuted,
                                )
                            }
                            BasicTextField(
                                value = homePromptDraft,
                                onValueChange = { homePromptDraft = it },
                                singleLine = true,
                                textStyle = TextStyle(color = DragoTextPrimary, fontSize = 15.sp),
                                cursorBrush = SolidColor(if (heroMode == DragoHeroMode.ACTIVE) AstralCyan else MoltenAmber),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(
                                    onSend = {
                                        if (homePromptDraft.isNotBlank()) {
                                            val cmd = homePromptDraft.trim()
                                            homePromptDraft = ""
                                            onSubmitDirectCommand(cmd)
                                        }
                                    },
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    when (heroMode) {
                        DragoHeroMode.IDLE -> {
                            Surface(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        if (homePromptDraft.isNotBlank()) {
                                            val cmd = homePromptDraft.trim()
                                            homePromptDraft = ""
                                            onSubmitDirectCommand(cmd)
                                        } else {
                                            onOpenTextCommandSheet()
                                        }
                                    },
                                shape = CircleShape,
                                color = MoltenAmber,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_drago_arrow_forward),
                                        contentDescription = "Send command",
                                        tint = ObsidianVoid,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                        }

                        DragoHeroMode.AWAKENING -> {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(AstralCyan, MoltenAmber)))
                                    .clickable { stopEverything("Awakening stop square") },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(ObsidianVoid),
                                )
                            }
                        }

                        DragoHeroMode.ACTIVE -> {
                            Surface(
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { stopEverything("Active Stop pill") },
                                shape = RoundedCornerShape(999.dp),
                                color = CrimsonStop.copy(alpha = 0.16f),
                                border = BorderStroke(1.3.dp, CrimsonStop),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(CrimsonSoft),
                                    )
                                    Text(
                                        text = "Stop",
                                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.5.sp),
                                        color = CrimsonSoft,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    } // end AnimatedContent(settingsNav)

    if (uiState.overlayLab.showTextCommandSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissTextCommandSheet,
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
                    text = "Voice or Text Command",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = "Runs through Drago's active brain and keeps floating controls FLAG_NOT_FOCUSABLE.",
                    style = MaterialTheme.typography.labelMedium,
                    color = DragoTextSecondary,
                )
                OutlinedTextField(
                    value = uiState.overlayLab.textCommandDraft,
                    onValueChange = onTextCommandDraftChanged,
                    label = { Text("Command") },
                    placeholder = { Text("e.g., Turn on Wi-Fi") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            onDismissTextCommandSheet()
                            onOrchestratorSpeakOrSteer()
                        },
                        border = BorderStroke(1.dp, AstralCyan.copy(alpha = 0.6f)),
                    ) {
                        Text("Speak", color = AstralCyan)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismissTextCommandSheet) {
                            Text("Cancel", color = DragoTextSecondary)
                        }
                        Button(
                            onClick = onSubmitTextCommand,
                            enabled = uiState.overlayLab.textCommandDraft.isNotBlank(),
                        ) {
                            Text("Send")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickPromptChip(
    label: String,
    accent: Color,
    locked: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = if (locked) MoltenAmber.copy(alpha = 0.12f) else GlassSurface,
        border = BorderStroke(1.dp, if (locked) MoltenAmber.copy(alpha = 0.72f) else HairlineRim),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (locked) {
                Icon(
                    painter = painterResource(R.drawable.ic_drago_lock),
                    contentDescription = "Requires confirmation",
                    tint = MoltenAmber,
                    modifier = Modifier.size(13.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                color = if (locked) MoltenAmberBright else DragoTextPrimary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SkydiveHomeHeroCard(
    uiState: DashboardUiState,
    onToggleContinuousVoice: () -> Unit,
    onContinuousEngineModeSelected: (ContinuousEngineMode) -> Unit,
    onOpenDiagnosticsForApiKey: () -> Unit,
    onDownloadVoskModel: () -> Unit,
    onPingOllama: () -> Unit,
    onProviderModeSelected: (BrainProviderMode) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onClearQueue: () -> Unit,
    onVoiceRepliesToggled: (Boolean) -> Unit,
    onSilentNarrationToggled: (Boolean) -> Unit,
    onOpenTextCommandSheet: () -> Unit,
    onStopTask: () -> Unit,
) {
    val palette = LocalStatusPalette.current
    val snap = uiState.orchestrator.snapshot
    val voice = uiState.voiceLoopback.voice

    val isListeningVisual = voice.phase == VoicePhase.LISTENING ||
        voice.voskAudioStreamOpen ||
        (voice.continuousMode && snap.state == OrchestratorState.IDLE)
    val isVoskModelPending = voice.continuousEngineMode == ContinuousEngineMode.VOSK_STREAMING &&
        voice.voskModelStatus != VoskModelStatus.READY
    val isCloudSttMode = voice.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API
    val isCloudSttMissingKey = isCloudSttMode && !voice.cloudSttHasApiKey
    val (accentColor, primaryLabel, secondaryHint) = when {
        snap.state == OrchestratorState.PAUSED_USER_OVERRIDE -> Triple(
            Color(0xFFF59E0B),
            "You have control",
            "Stopped — you have control",
        )
        snap.state == OrchestratorState.AWAITING_CONFIRMATION -> Triple(
            Color(0xFFF59E0B),
            "Confirm Action",
            "Check amber modal on screen",
        )
        snap.state == OrchestratorState.EXECUTING -> Triple(
            Color(0xFF10B981),
            "Acting…",
            snap.lastActionSummary ?: snap.activeGoal ?: "Executing gesture",
        )
        snap.state == OrchestratorState.OBSERVING || snap.state == OrchestratorState.THINKING -> Triple(
            Color(0xFF8B5CF6),
            "Thinking…",
            snap.activeGoal ?: "Analyzing screen",
        )
        snap.state == OrchestratorState.ERROR -> Triple(
            Color(0xFFEF4444),
            "Stopped",
            snap.errorMessage ?: "Tap to start again",
        )
        isCloudSttMissingKey -> Triple(
            Color(0xFFF59E0B),
            "API Key Needed",
            "Add API key in Diagnostics or switch to Local Vosk",
        )
        voice.voskFramesGatedForTts -> Triple(
            Color(0xFF06B6D4),
            "Speaking…",
            "AudioRecord open · frames gated during reply",
        )
        voice.suppressedForTts -> Triple(
            Color(0xFF06B6D4),
            "Speaking…",
            "Mic paused during reply (echo guard)",
        )
        voice.cloudSttTranscribing -> Triple(
            Color(0xFF8B5CF6),
            "Transcribing…",
            "AudioRecord stays open · uploading utterance",
        )
        voice.voskModelStatus == VoskModelStatus.DOWNLOADING && voice.continuousMode && !isCloudSttMode -> Triple(
            Color(0xFF06B6D4),
            "Model ${voice.voskDownloadProgress}%",
            "One-time offline Vosk model download…",
        )
        voice.voskModelStatus == VoskModelStatus.UNPACKING && voice.continuousMode && !isCloudSttMode -> Triple(
            Color(0xFF06B6D4),
            "Unpacking…",
            "Preparing offline voice model",
        )
        isListeningVisual -> Triple(
            Color(0xFF06B6D4),
            if (voice.cloudSttVadSpeaking) "Hearing speech…" else "Listening…",
            when {
                voice.partialTranscript.isNotBlank() -> voice.partialTranscript
                isCloudSttMode && voice.voskAudioStreamOpen ->
                    if (voice.cloudSttStopGuardActive) {
                        "API Voice live · Zero chimes · Offline stop guard ON"
                    } else {
                        "API Voice live · Zero chimes · VAD active"
                    }
                voice.voskAudioStreamOpen ->
                    "Live stream · Zero chimes · Say \"stop\" anytime"
                else ->
                    "Say a command, or \"stop\" anytime"
            },
        )
        else -> Triple(
            Color(0xFF64748B),
            "Tap to Talk",
            when (voice.continuousEngineMode) {
                ContinuousEngineMode.VOSK_STREAMING -> "Constant offline Vosk stream · Zero cloud keys"
                ContinuousEngineMode.CLOUD_STT_API -> "Constant AudioRecord + Gemini STT (${voice.cloudSttModelId})"
                ContinuousEngineMode.ANDROID_STT -> "Hands-free Android STT · Zero cloud keys"
            },
        )
    }

    val shouldPulse = isListeningVisual ||
        snap.state == OrchestratorState.THINKING ||
        snap.state == OrchestratorState.OBSERVING ||
        snap.state == OrchestratorState.EXECUTING ||
        snap.state == OrchestratorState.AWAITING_CONFIRMATION
    val infinite = rememberInfiniteTransition(label = "heroPulse")
    val pulseScale by infinite.animateFloat(
        initialValue = 1f,
        targetValue = if (shouldPulse) 1.14f else 1.01f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isListeningVisual) 850 else 1100),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseScale",
    )
    val pulseAlpha by infinite.animateFloat(
        initialValue = if (shouldPulse) 0.42f else 0.14f,
        targetValue = if (shouldPulse) 0.10f else 0.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isListeningVisual) 850 else 1100),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )

    val serverDot = if (uiState.providerMode == BrainProviderMode.CLOUD_API) {
        when (uiState.apiTestState) {
            is ApiTestUiState.Success -> palette.okDot
            is ApiTestUiState.Failure -> palette.errorDot
            ApiTestUiState.Testing -> palette.warnDot
            ApiTestUiState.Idle -> if (uiState.hasApiKey) palette.okDot else palette.warnDot
        }
    } else {
        when (val p = uiState.pingState) {
            is PingUiState.Completed -> when (p.result) {
                is OllamaPingResult.Success -> if (p.result.targetModelFound) palette.okDot else palette.warnDot
                is OllamaPingResult.Failure -> palette.errorDot
            }
            PingUiState.Pinging -> palette.warnDot
            PingUiState.Idle -> MaterialTheme.colorScheme.outline
        }
    }
    val serverLabel = if (uiState.providerMode == BrainProviderMode.CLOUD_API) {
        when (uiState.apiTestState) {
            is ApiTestUiState.Success -> "API Ready"
            is ApiTestUiState.Failure -> "API Error"
            ApiTestUiState.Testing -> "Testing…"
            ApiTestUiState.Idle -> if (uiState.hasApiKey) "API Key Set" else "No API Key"
        }
    } else {
        when (val p = uiState.pingState) {
            is PingUiState.Completed -> when (p.result) {
                is OllamaPingResult.Success -> if (p.result.targetModelFound) "Server Ready" else "Model Missing"
                is OllamaPingResult.Failure -> "Server Offline"
            }
            PingUiState.Pinging -> "Pinging…"
            PingUiState.Idle -> "Server"
        }
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Animated Hero Voice Button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(204.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(168.dp)
                        .scale(pulseScale)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = pulseAlpha)),
                )
                Surface(
                    shape = CircleShape,
                    border = BorderStroke(3.dp, accentColor.copy(alpha = 0.85f)),
                    color = Color.Transparent,
                    shadowElevation = if (shouldPulse) 12.dp else 4.dp,
                    modifier = Modifier
                        .size(156.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleContinuousVoice),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        accentColor.copy(alpha = 0.36f),
                                        accentColor.copy(alpha = 0.16f),
                                    ),
                                ),
                            ),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = if (voice.continuousMode || snap.isRunning) "●" else "◎",
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = accentColor,
                            )
                            Text(
                                text = primaryLabel,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (voice.continuousMode) "Tap to stop mic" else "Hands-free mode",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Compact live status line
            Text(
                text = secondaryHint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            // Subtle live status chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (uiState.providerMode == BrainProviderMode.CLOUD_API) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    modifier = Modifier.clickable {
                        val next = if (uiState.providerMode == BrainProviderMode.LOCAL_OLLAMA) {
                            BrainProviderMode.CLOUD_API
                        } else {
                            BrainProviderMode.LOCAL_OLLAMA
                        }
                        onProviderModeSelected(next)
                    },
                ) {
                    Text(
                        text = uiState.providerMode.chipLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (uiState.providerMode == BrainProviderMode.CLOUD_API) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.clickable(onClick = onPingOllama),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(serverDot),
                        )
                        Text(serverLabel, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.clickable(onClick = onOpenAccessibilitySettings),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (uiState.diagnostic.serviceBound) palette.okDot else palette.warnDot),
                        )
                        Text(
                            text = if (uiState.diagnostic.serviceBound) "A11y" else "A11y Off",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (snap.commandQueueCount > 0) palette.warnContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.clickable(enabled = snap.commandQueueCount > 0, onClick = onClearQueue),
                ) {
                    Text(
                        text = if (snap.commandQueueCount > 0) "Queue (${snap.commandQueueCount}) ×" else "Queue (0)",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (snap.commandQueueCount > 0) palette.warnContent else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                // Compact Home Voice Engine quick chips: Local Vosk | API Voice (Android STT in Diagnostics)
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (voice.continuousEngineMode == ContinuousEngineMode.VOSK_STREAMING) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    modifier = Modifier.clickable {
                        onContinuousEngineModeSelected(ContinuousEngineMode.VOSK_STREAMING)
                    },
                ) {
                    Text(
                        text = ContinuousEngineMode.VOSK_STREAMING.shortLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (voice.continuousEngineMode == ContinuousEngineMode.VOSK_STREAMING) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isCloudSttMode) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    modifier = Modifier.clickable {
                        onContinuousEngineModeSelected(ContinuousEngineMode.CLOUD_STT_API)
                    },
                ) {
                    Text(
                        text = ContinuousEngineMode.CLOUD_STT_API.shortLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isCloudSttMode) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                if (isCloudSttMissingKey) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = palette.warnContainer,
                        modifier = Modifier.clickable(onClick = onOpenDiagnosticsForApiKey),
                    ) {
                        Text(
                            text = "Add API key",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.warnContent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                } else if (isCloudSttMode && voice.voskAudioStreamOpen) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = palette.okContainer,
                    ) {
                        Text(
                            text = if (voice.cloudSttTranscribing) "Transcribing…" else "API Voice Live",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.okContent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                } else if (isVoskModelPending) {
                    val (bg, fg, label) = when (voice.voskModelStatus) {
                        VoskModelStatus.DOWNLOADING -> Triple(
                            palette.warnContainer,
                            palette.warnContent,
                            "Model ${voice.voskDownloadProgress}%",
                        )
                        VoskModelStatus.UNPACKING -> Triple(
                            palette.warnContainer,
                            palette.warnContent,
                            "Unpacking model…",
                        )
                        VoskModelStatus.ERROR -> Triple(
                            palette.errorContainer,
                            palette.errorContent,
                            "Model error · Retry",
                        )
                        else -> Triple(
                            palette.warnContainer,
                            palette.warnContent,
                            "Download model (~40 MB)",
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = bg,
                        modifier = Modifier.clickable(
                            enabled = voice.voskModelStatus != VoskModelStatus.DOWNLOADING &&
                                voice.voskModelStatus != VoskModelStatus.UNPACKING,
                            onClick = onDownloadVoskModel,
                        ),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = fg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                } else if (voice.voskAudioStreamOpen) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = palette.okContainer,
                    ) {
                        Text(
                            text = "Vosk Live",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.okContent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
                FilterChip(
                    selected = uiState.orchestrator.speakReplies,
                    onClick = { onVoiceRepliesToggled(!uiState.orchestrator.speakReplies) },
                    label = { Text(if (uiState.orchestrator.speakReplies) "Voice replies: ON" else "Voice replies: OFF") },
                )
                if (uiState.orchestrator.speakReplies) {
                    FilterChip(
                        selected = uiState.orchestrator.silentActionNarration,
                        onClick = { onSilentNarrationToggled(!uiState.orchestrator.silentActionNarration) },
                        label = { Text("Silent narration") },
                    )
                }
            }

            // Secondary actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenTextCommandSheet,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Type command")
                }
                if (snap.isRunning || voice.continuousMode || snap.commandQueueCount > 0) {
                    FilledTonalButton(
                        onClick = onStopTask,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Stop", color = palette.errorContent)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentActivityCard(entries: List<ActivityEntry>) {
    val palette = LocalStatusPalette.current
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Recent Activity",
                style = MaterialTheme.typography.titleMedium,
            )
            if (entries.isEmpty()) {
                Text(
                    text = "Tap the orb above and say \"Open Settings\" or \"Where is Wi-Fi?\".",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                entries.forEach { entry ->
                    val dotColor = when (entry.kind) {
                        "DONE" -> palette.okDot
                        "USER" -> Color(0xFF06B6D4)
                        "QUEUE" -> Color(0xFFF59E0B)
                        "STOP", "ERROR" -> palette.errorDot
                        else -> Color(0xFF8B5CF6)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = entry.subtitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = entry.timestampLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrainProviderCard(
    uiState: DashboardUiState,
    onModeSelected: (BrainProviderMode) -> Unit,
    onCloudBaseUrlChanged: (String) -> Unit,
    onCloudModelIdChanged: (String) -> Unit,
    onApplyPreset: (CloudApiPreset) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onTestApi: (String) -> Unit,
) {
    val palette = LocalStatusPalette.current
    var apiKeyDraft by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }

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
                    text = "Brain Provider",
                    style = MaterialTheme.typography.titleMedium,
                )
                StatusChip(
                    label = if (uiState.hasApiKey) "Keystore Saved" else "Local Default",
                    containerColor = if (uiState.hasApiKey) palette.okContainer else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (uiState.hasApiKey) palette.okContent else MaterialTheme.colorScheme.onSurfaceVariant,
                    dotColor = if (uiState.hasApiKey) palette.okDot else MaterialTheme.colorScheme.outline,
                )
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val modes = BrainProviderMode.entries
                modes.forEachIndexed { idx, mode ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                        selected = uiState.providerMode == mode,
                        onClick = { onModeSelected(mode) },
                        label = { Text(mode.label, maxLines = 1) },
                    )
                }
            }

            uiState.apiKeyPromptNotice?.let { notice ->
                DiagnosticBanner(
                    text = notice,
                    containerColor = palette.warnContainer,
                    contentColor = palette.warnContent,
                )
            }

            Text(
                text = "Optional OpenAI-compatible presets",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CloudApiPreset.PRESETS.forEach { preset ->
                    FilterChip(
                        selected = uiState.cloudBaseUrl.trim().equals(preset.baseUrl, ignoreCase = true),
                        onClick = { onApplyPreset(preset) },
                        label = { Text(preset.label) },
                    )
                }
            }
            Text(
                text = "Screen text/images are sent to the selected cloud provider.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = uiState.cloudBaseUrl,
                onValueChange = onCloudBaseUrlChanged,
                label = { Text("API Base URL") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = uiState.cloudModelId,
                onValueChange = onCloudModelIdChanged,
                label = { Text("API Model ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = apiKeyDraft,
                onValueChange = { apiKeyDraft = it },
                label = { Text(if (uiState.hasApiKey) "Replace API Key (saved in Keystore)" else "API Key (encrypted at rest)") },
                placeholder = { Text("Paste key… never logged or saved to traces") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TextButton(onClick = { showKey = !showKey }) {
                        Text(if (showKey) "Hide" else "Show")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        onSaveApiKey(apiKeyDraft)
                        apiKeyDraft = ""
                        showKey = false
                    },
                    enabled = apiKeyDraft.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Save Key")
                }
                OutlinedButton(
                    onClick = {
                        onClearApiKey()
                        apiKeyDraft = ""
                    },
                    enabled = uiState.hasApiKey || apiKeyDraft.isNotEmpty(),
                ) {
                    Text("Clear Key")
                }
            }

            OutlinedButton(
                onClick = { onTestApi(apiKeyDraft) },
                enabled = uiState.apiTestState !is ApiTestUiState.Testing &&
                    (uiState.hasApiKey || apiKeyDraft.isNotBlank()),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (uiState.apiTestState is ApiTestUiState.Testing) "Testing API…" else "Test API")
            }

            when (val t = uiState.apiTestState) {
                is ApiTestUiState.Success -> DiagnosticBanner(
                    text = t.message,
                    containerColor = palette.okContainer,
                    contentColor = palette.okContent,
                )
                is ApiTestUiState.Failure -> DiagnosticBanner(
                    text = t.message,
                    containerColor = palette.errorContainer,
                    contentColor = palette.errorContent,
                )
                else -> Unit
            }
        }
    }
}

@Composable
private fun Phase7OrchestratorCard(
    state: Phase7OrchestratorUiState,
    voiceState: com.skydive.mobileuse.audio.VoiceState,
    continuousVoiceMode: Boolean,
    sttSuppressedForTts: Boolean,
    pacingMs: Long,
    onGoalChanged: (String) -> Unit,
    onThinkToggled: (Boolean) -> Unit,
    onVisionToggled: (Boolean) -> Unit,
    onSpeakToggled: (Boolean) -> Unit,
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
                    text = "Phase 7 Agent Orchestrator",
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
                text = "Hybrid Perception → LaptopOllamaBrain → SafetyGate → GestureExecutor + Overlays + JSONL Traces.",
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
                subtitle = "Passes think=true to Ollama (default false).",
                checked = state.thinkEnabled,
                onCheckedChange = onThinkToggled,
            )
            BenchmarkToggleRow(
                title = "Vision mode",
                subtitle = "Attach 540 px JPEG every step (else auto-attach when <4 nodes).",
                checked = state.visionModeEnabled,
                onCheckedChange = onVisionToggled,
            )
            BenchmarkToggleRow(
                title = "Speak replies",
                subtitle = "Read actions and warnings via local TextToSpeech.",
                checked = state.speakReplies,
                onCheckedChange = onSpeakToggled,
            )
            BenchmarkToggleRow(
                title = "Continuous voice mode",
                subtitle = when {
                    voiceState.voskFramesGatedForTts ->
                        "AudioRecord open · frames gated while TTS speaks."
                    sttSuppressedForTts ->
                        "STT paused (TTS echo guard) · auto-restarts after reply."
                    voiceState.continuousEngineMode == ContinuousEngineMode.VOSK_STREAMING ->
                        "Single open 16 kHz AudioRecord + offline Vosk · zero chimes."
                    voiceState.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API ->
                        "Single open AudioRecord + RMS VAD + Gemini STT (${voiceState.cloudSttModelId}) · zero chimes."
                    else ->
                        "Android SpeechRecognizer fallback loop · queues commands FIFO."
                },
                checked = continuousVoiceMode,
                onCheckedChange = onContinuousVoiceModeToggled,
            )

            Text(
                text = "Continuous Listening Engine",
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
                        label = { Text(mode.label, maxLines = 1) },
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
                    text = "VAD Sensitivity (RMS threshold · applies live)",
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
                    text = "OFF sends ambient sound to cloud STT.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "RMS: ${"%.0f".format(voiceState.cloudSttLastRms)} · Peak: ${"%.0f".format(voiceState.cloudSttPeakRms)} · Thr: ${"%.0f".format(voiceState.vadSensitivity.rmsThreshold)} · VAD: ${if (voiceState.cloudSttVadSpeaking) "SPEAKING" else "idle"}",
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
                        text = "Add API key in Diagnostics → Brain Provider or switch to Local Vosk.",
                        containerColor = palette.warnContainer,
                        contentColor = palette.warnContent,
                    )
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
                text = "Mid-Task Continuous Voice Behavior",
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
                        label = { Text(mode.label, maxLines = 1) },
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
                    text = "Phase 6 Safety Gate Lab",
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
                text = "Vol-Down ×2 Kill Switch (≤500 ms): Triggers=${state.killSwitchTriggers}${state.lastKillSwitchSource?.let { " · Last: $it" }.orEmpty()}",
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
                    Text("5s Amber Modal")
                }
            }

            OutlinedButton(
                onClick = onTestSanitizer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Test Prompt Sanitizer")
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
                    text = "Phase 5 Voice Loopback",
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
                text = "Speak → Laptop Ollama → Spoken Reply + Interrupt Test (no cloud API keys).",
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
                subtitle = "Uses createOnDeviceSpeechRecognizer; retries standard STT once if pack is missing.",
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
                        VoicePhase.SPEAKING, VoicePhase.THINKING -> "Barge-In (Speak)"
                        VoicePhase.LISTENING -> "Restart Listen"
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
                    Text("Text Sheet")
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
                    text = "Phase 4 Laptop Brain Benchmark",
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
                text = "POST /api/chat → $baseUrl ($modelId) · zero API key · 1 tool call/turn.",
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
                subtitle = "Always attach 540 px JPEG even when UI tree has >= 4 nodes.",
                checked = state.visionModeEnabled,
                onCheckedChange = onVisionToggled,
            )
            BenchmarkToggleRow(
                title = "Sparse tree (<4 nodes)",
                subtitle = "Sends 2-node synthetic tree to trigger automatic JPEG attachment.",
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
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun Phase3VisionTestCard(
    state: ScreenCaptureState,
    flagSecureDemoEnabled: Boolean,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onFlagSecureDemoToggled: (Boolean) -> Unit,
) {
    val palette = LocalStatusPalette.current
    val isRunning = state.serviceState == CaptureServiceState.ACTIVE ||
        state.serviceState == CaptureServiceState.PAUSED_SECURE ||
        state.serviceState == CaptureServiceState.STARTING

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
                    text = "Phase 3 Vision Test",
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
                text = "MediaProjection (540 px short edge via WindowMetrics, <= 1 FPS, 16×16 luma diff, JPEG q=65). Single-use consent token.",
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
                        text = "FLAG_SECURE Demo",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Sets FLAG_SECURE on this window. Use Single-app capture to test onCapturedContentVisibilityChanged(false).",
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
                    text = "Phase 2 Overlay Lab",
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
                text = "Two trusted TYPE_ACCESSIBILITY_OVERLAY windows: non-touchable AnnotationCanvasView + edge-docked FLAG_NOT_FOCUSABLE ControlPillView (tap/swipe handle = Expand · long-press handle = STOP · drag = Move/Switch edge).",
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
                    Text("Clear Annotations")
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
                        text = "Mic: ${if (state.micMuted) "Muted" else "Live"} · Mic-Tap: ${state.micTapCount} · STOP: ${state.stopCount} · Text-Cmd: ${state.textCommandCount} · Active: ${state.activeAnnotationCount}${if (state.captionVisible) " + caption" else ""}",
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
                            text = "Last stub cmd: \"${state.lastSubmittedCommand}\"",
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
                    text = "Phase 1 Diagnostic",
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
                text = "Prunes rootInActiveWindow (max 60 nodes, 0..1000 bounds, IME detection, password redaction) and tests live GestureExecutor actions.",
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
                    Text("Dump Pruned Tree (3s delay)")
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
                    Text(if (state.selfTapRunning) "Tapping…" else "Test Self-Tap")
                }
                OutlinedButton(
                    onClick = onResetStuckTouch,
                    enabled = !state.resetTouchRunning,
                ) {
                    Text(if (state.resetTouchRunning) "Resetting…" else "Reset Stuck Touch")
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
                text = "System & Permissions",
                style = MaterialTheme.typography.titleMedium,
            )

            StatusActionRow(
                title = "Accessibility Service",
                subtitle = if (uiState.accessibilityEnabled) {
                    "Service enabled in system settings"
                } else {
                    "Required for UI tree pruning and gesture execution"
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
                    text = "After an app update on HyperOS, toggle Accessibility OFF → ON if it doesn't respond.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            StatusActionRow(
                title = "RECORD_AUDIO",
                subtitle = if (uiState.audioPermissionGranted) {
                    "Microphone access granted"
                } else {
                    "Needed for future voice interaction"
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
                title = "POST_NOTIFICATIONS",
                subtitle = when {
                    !uiState.notificationsRuntimeRequired -> "Runtime prompt not required on Android 12"
                    uiState.notificationsPermissionGranted -> "Notifications allowed"
                    else -> "Needed for foreground MediaProjection notification"
                },
                chipLabel = when {
                    !uiState.notificationsRuntimeRequired -> "Not Req."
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

@Composable
private fun LaptopServerCard(
    uiState: DashboardUiState,
    onBaseUrlChanged: (String) -> Unit,
    onModelIdChanged: (String) -> Unit,
    onPingOllama: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Laptop Ollama Server",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Default loopback uses `adb reverse tcp:11434 tcp:11434`. Health check probes GET /api/tags.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = uiState.baseUrl,
                onValueChange = onBaseUrlChanged,
                label = { Text("Base URL") },
                placeholder = { Text(ServerConfig.DEFAULT_OLLAMA_BASE_URL) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = uiState.modelId,
                onValueChange = onModelIdChanged,
                label = { Text("Model ID") },
                placeholder = { Text(ServerConfig.DEFAULT_MODEL_ID) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ServerConfig.SUGGESTED_MODELS.forEach { preset ->
                    FilterChip(
                        selected = uiState.modelId.trim().equals(preset, ignoreCase = true),
                        onClick = { onModelIdChanged(preset) },
                        label = { Text(preset) },
                    )
                }
            }

            val isPinging = uiState.pingState is PingUiState.Pinging
            Button(
                onClick = onPingOllama,
                enabled = !isPinging,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isPinging) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Pinging /api/tags...")
                } else {
                    Text("Ping Laptop Ollama")
                }
            }

            if (uiState.pingState is PingUiState.Completed) {
                PingResultBanner(result = uiState.pingState.result)
            }
        }
    }
}

@Composable
private fun PingResultBanner(result: OllamaPingResult) {
    val palette = LocalStatusPalette.current

    when (result) {
        is OllamaPingResult.Success -> {
            val modelOk = result.targetModelFound
            Surface(
                color = if (modelOk) palette.okContainer else palette.warnContainer,
                contentColor = if (modelOk) palette.okContent else palette.warnContent,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (modelOk) {
                            "Reachable · ${result.latencyMs} ms · ${result.targetModel} ready"
                        } else {
                            "Reachable · ${result.latencyMs} ms · ${result.targetModel} not found"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = result.url,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        text = if (result.models.isEmpty()) {
                            "Installed models: (none returned)"
                        } else {
                            "Installed models (${result.models.size}): ${result.models.joinToString(", ")}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }

        is OllamaPingResult.Failure -> {
            Surface(
                color = palette.errorContainer,
                contentColor = palette.errorContent,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Ping failed",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (result.url != null) {
                        Text(
                            text = result.url,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Text(
                        text = result.message,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun GesturePacingCard(
    selectedPacing: GesturePacing,
    onPacingSelected: (GesturePacing) -> Unit,
) {
    val options = GesturePacing.entries

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Gesture Pacing",
                style = MaterialTheme.typography.titleMedium,
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, pacing ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                        onClick = { onPacingSelected(pacing) },
                        selected = pacing == selectedPacing,
                        label = {
                            Text(
                                text = pacing.label,
                                maxLines = 1,
                            )
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = selectedPacing.description,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
