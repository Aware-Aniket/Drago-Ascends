package com.drago.ascends.runtime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.drago.ascends.accessibility.GestureResult
import com.drago.ascends.audio.ContinuousEngineMode
import com.drago.ascends.audio.ContinuousMidTaskMode
import com.drago.ascends.audio.LocalVoiceEngine
import com.drago.ascends.audio.VadSensitivity
import com.drago.ascends.audio.VoiceClassification
import com.drago.ascends.audio.VoiceCommandClassifier
import com.drago.ascends.audio.VoicePhase
import com.drago.ascends.audio.VoiceState
import com.drago.ascends.brain.BrainEvent
import com.drago.ascends.brain.BrainSessionConfig
import com.drago.ascends.brain.cloud.CloudOpenAiBrain
import com.drago.ascends.brain.laptop.LaptopOllamaBrain
import com.drago.ascends.capture.CaptureServiceState
import com.drago.ascends.capture.VisualSettleEvaluator
import com.drago.ascends.capture.VisualSettleResult
import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.BrainProviderMode
import com.drago.ascends.core.model.CloudApiPreset
import com.drago.ascends.core.model.GesturePacing
import com.drago.ascends.core.model.SafetyDecision
import com.drago.ascends.core.model.ScreenObservation
import com.drago.ascends.core.model.ServerConfig
import com.drago.ascends.core.security.ApiKeySecureStore
import com.drago.ascends.core.security.credentialOrigin
import com.drago.ascends.orchestrator.HybridPerceptionProvider
import com.drago.ascends.orchestrator.MobileUseOrchestrator
import com.drago.ascends.orchestrator.OrchestratorActionRunner
import com.drago.ascends.orchestrator.OrchestratorBrainPort
import com.drago.ascends.orchestrator.OrchestratorConfig
import com.drago.ascends.orchestrator.OrchestratorOverlayBridge
import com.drago.ascends.orchestrator.OrchestratorSnapshot
import com.drago.ascends.orchestrator.OrchestratorState
import com.drago.ascends.orchestrator.OrchestratorVoiceBridge
import com.drago.ascends.orchestrator.TraceLogger
import com.drago.ascends.orchestrator.VisualSettlePort
import com.drago.ascends.overlay.OverlayVisualState
import com.drago.ascends.safety.GateExecutionResult
import com.drago.ascends.safety.CredentialRedactor
import com.drago.ascends.safety.SafetyContext
import com.drago.ascends.safety.SafetyGateEngine
import com.drago.ascends.service.MobileUseAccessibilityService
import com.drago.ascends.service.QuickSettingsVoiceEntryActivity
import com.drago.ascends.service.ScreenCaptureService
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class ActivityEntry(
    val timestampLabel: String,
    val title: String,
    val subtitle: String,
    val kind: String, // "USER", "ACTION", "QUEUE", "DONE", "STOP", "ERROR"
)

data class RuntimeSettingsSnapshot(
    val providerMode: BrainProviderMode = BrainProviderMode.LOCAL_OLLAMA,
    val localBaseUrl: String = ServerConfig.DEFAULT_OLLAMA_BASE_URL,
    val localModelId: String = ServerConfig.DEFAULT_MODEL_ID,
    val cloudBaseUrl: String = CloudApiPreset.DEFAULT.baseUrl,
    val cloudModelId: String = CloudApiPreset.DEFAULT.defaultModel,
    val savedKeyOrigins: Set<String> = emptySet(),
    val pacing: GesturePacing = GesturePacing.SUPERVISED,
    val thinkEnabled: Boolean = false,
    val visionModeEnabled: Boolean = false,
    val speakReplies: Boolean = false,
    val silentActionNarration: Boolean = true,
    val continuousEngineMode: ContinuousEngineMode = ContinuousEngineMode.VOSK_STREAMING,
    val cloudSttModelId: String = VoiceState.DEFAULT_CLOUD_STT_MODEL_ID,
    val vadSensitivity: VadSensitivity = VadSensitivity.NORMAL,
    val voskSpeechGateEnabled: Boolean = true,
    val continuousMidTaskMode: ContinuousMidTaskMode = ContinuousMidTaskMode.QUEUE,
    val onboardingCompleted: Boolean = false,
    val soundEffectsEnabled: Boolean = true,
) {
    val hasApiKey: Boolean get() = credentialOrigin(cloudBaseUrl) in savedKeyOrigins
}

enum class HapticKind {
    TICK,
    CLICK,
    HEAVY_CLICK,
}

/**
 * Pure lifecycle policy helper (JVM unit-testable) verifying that UI ViewModel teardown
 * never cancels an active orchestrator task or continuous listening session.
 */
object RuntimeLifecyclePolicy {
    fun shouldTearDownOnViewModelCleared(): Boolean = false
    fun shouldTearDownOnAccessibilityServiceDestroyed(): Boolean = true
    fun shouldSteerInContinuousMode(
        isRunning: Boolean,
        mode: ContinuousMidTaskMode,
    ): Boolean = isRunning && mode == ContinuousMidTaskMode.STEER
}

/**
 * App/Service-scoped runtime singleton owning [MobileUseOrchestrator], [LocalVoiceEngine],
 * [LaptopOllamaBrain], [CloudOpenAiBrain], [ApiKeySecureStore], and [TraceLogger].
 *
 * Pressing GlobalAction(BACK), Home, or minimizing Drago Ascends destroys only the Activity/ViewModel;
 * this holder keeps tasks and Continuous Voice Mode alive seamlessly over any app.
 */
class AgentRuntimeHolder private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val apiKeyStore = ApiKeySecureStore(appContext)
    val traceLogger = TraceLogger(File(appContext.filesDir, "traces"))
    val localBrain = LaptopOllamaBrain()
    val cloudBrain = CloudOpenAiBrain()

    @Volatile
    private var activeBrainMode: BrainProviderMode = BrainProviderMode.LOCAL_OLLAMA

    private enum class OneShotVoiceTarget { TASK, LOOPBACK }

    @Volatile
    private var nextVoiceTarget: OneShotVoiceTarget? = null

    @Volatile
    private var lastEmergencyStopElapsedMs: Long = 0L

    private var lastObservedVoicePhase: VoicePhase = VoicePhase.IDLE
    private var lastObservedKillCount: Int = -1
    private var lastObservedIsRunning: Boolean = false
    private var lastRecordedActionSummary: String? = null
    private var lastRecordedErrorMessage: String? = null
    private var lastRecordedQueueCount: Int = 0

    // Optional hook so DashboardViewModel can route Phase 5 loopback button transcripts back to UI.
    @Volatile
    var loopbackTranscriptHandler: ((String) -> Unit)? = null

    @Volatile
    var safetyAuditHook: ((entry: String, kind: String) -> Unit)? = null

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<RuntimeSettingsSnapshot> = _settings.asStateFlow()

    private val _recentActivity = MutableStateFlow<List<ActivityEntry>>(emptyList())
    val recentActivity: StateFlow<List<ActivityEntry>> = _recentActivity.asStateFlow()

    val voiceEngine: LocalVoiceEngine = LocalVoiceEngine(
        context = appContext,
        apiKeyProvider = { apiKeyStore.readApiKey(CloudApiPreset.GEMINI.baseUrl) },
        onPartialTranscript = ::handlePartialVoiceTranscript,
        onFatalListeningError = { err ->
            Log.w(TAG, "Background STT fatal error disabled continuous mode: $err")
            orchestrator.onListeningStopped()
            recordRecentActivity("Voice stopped", err, "ERROR")
        },
        onFinalTranscript = ::handleFinalVoiceTranscript,
    )

    val voiceState: StateFlow<VoiceState> get() = voiceEngine.state

    val orchestrator: MobileUseOrchestrator = MobileUseOrchestrator(
        scope = runtimeScope,
        perceptionProvider = HybridPerceptionProvider(),
        brainPort = object : OrchestratorBrainPort {
            override val events: Flow<BrainEvent> = merge(
                localBrain.events.filter { activeBrainMode == BrainProviderMode.LOCAL_OLLAMA },
                cloudBrain.events.filter { activeBrainMode == BrainProviderMode.CLOUD_API },
            )

            override suspend fun startSession(config: OrchestratorConfig) {
                activeBrainMode = config.providerMode
                if (config.providerMode == BrainProviderMode.CLOUD_API) {
                    val key = apiKeyStore.readApiKey(config.cloudBaseUrl)
                    cloudBrain.startSession(
                        BrainSessionConfig(
                            baseUrl = config.cloudBaseUrl,
                            modelId = config.cloudModelId,
                            visionModeEnabled = config.visionModeEnabled,
                            sparseNodeThreshold = config.sparseNodeThreshold,
                            apiKey = key,
                        ),
                    )
                } else {
                    localBrain.startSession(
                        BrainSessionConfig(
                            baseUrl = config.baseUrl,
                            modelId = config.modelId,
                            thinkEnabled = config.thinkEnabled,
                            visionModeEnabled = config.visionModeEnabled,
                            sparseNodeThreshold = config.sparseNodeThreshold,
                        ),
                    )
                }
            }

            override suspend fun runTurn(userText: String, observation: ScreenObservation) {
                if (activeBrainMode == BrainProviderMode.CLOUD_API) {
                    cloudBrain.runTurn(userText, observation)
                } else {
                    localBrain.runTurn(userText, observation)
                }
            }

            override suspend fun stopSession() {
                if (activeBrainMode == BrainProviderMode.CLOUD_API) {
                    cloudBrain.stopSession()
                } else {
                    localBrain.stopSession()
                }
            }
        },
        actionRunner = object : OrchestratorActionRunner {
            override suspend fun executeChecked(
                action: AgentAction,
                context: SafetyContext,
            ): GateExecutionResult {
                val service = MobileUseAccessibilityService.instance
                return if (service != null) {
                    service.safetyActionExecutor.executeChecked(action, context, dryRun = false)
                } else {
                    GateExecutionResult.Blocked(
                        SafetyDecision.Block("Accessibility disconnected. Check access in Settings.", "SERVICE_UNBOUND"),
                    )
                }
            }

            override suspend fun resetStuckTouch(): GestureResult {
                val service = MobileUseAccessibilityService.instance
                    ?: return GestureResult.Failure("resetStuckTouch", "Accessibility service not bound")
                val obs = service.capturePrunedTree(logOutput = false)?.observation
                val resetCtx = SafetyContext(
                    observation = obs,
                    isCaptureSecureOrHidden = ScreenCaptureService.state.value.isContentSecureOrHidden,
                )
                if (orchestrator.state.value.state == OrchestratorState.AWAITING_CONFIRMATION ||
                    !SafetyGateEngine.canAutoResetStuckTouch(resetCtx)
                ) {
                    return GestureResult.Failure(
                        "resetStuckTouch",
                        "Skipped by safety gate (secure/blocked screen or active confirmation modal)",
                    )
                }
                return service.gestureExecutor.resetStuckTouch()
            }
        },
        overlayBridge = object : OrchestratorOverlayBridge {
            override fun setVisualState(state: OverlayVisualState) {
                MobileUseAccessibilityService.instance?.overlayController?.setVisualState(state)
            }
            override fun showCircle(normX: Float, normY: Float, label: String?) {
                MobileUseAccessibilityService.instance?.overlayController?.showCircle(normX, normY, label = label)
            }
            override fun showTapRipple(normX: Float, normY: Float) {
                MobileUseAccessibilityService.instance?.overlayController?.showTapRipple(normX, normY)
            }
            override fun showCaption(text: String) {
                MobileUseAccessibilityService.instance?.overlayController?.showCaptionBanner(text)
            }
            override fun showCaptionIfAttached(text: String) {
                MobileUseAccessibilityService.instance?.overlayController?.showCaptionIfAttached(text)
            }
            override fun clearAnnotations() {
                MobileUseAccessibilityService.instance?.overlayController?.clearAnnotations()
            }
            override fun dismissConfirmation(reason: String) {
                MobileUseAccessibilityService.instance?.overlayController?.dismissConfirmationModal(reason)
            }
        },
        voiceBridge = object : OrchestratorVoiceBridge {
            override fun speak(text: String) = voiceEngine.speak(text)
            override fun stopAll(reason: String) = voiceEngine.stopAll(reason)
            override fun stopSpeakingOnly(reason: String) = voiceEngine.interruptSpeaking(reason)
            override fun isContinuousVoiceActive(): Boolean = voiceEngine.state.value.continuousMode
        },
        traceLogger = traceLogger,
        visualSettlePort = object : VisualSettlePort {
            override suspend fun awaitVisualSettle(
                tapNormX: Float?,
                tapNormY: Float?,
                baselineFingerprint: Long,
                timeoutMs: Long,
                cancelSignal: CompletableDeferred<Boolean>?,
            ): VisualSettleResult? {
                if (ScreenCaptureService.state.value.serviceState != CaptureServiceState.ACTIVE) {
                    return null
                }
                val startMs = SystemClock.elapsedRealtime()
                ScreenCaptureService.activeRoiTarget =
                    if (tapNormX != null && tapNormY != null) tapNormX to tapNormY else null
                try {
                    val baseSig = ScreenCaptureService.latestSignature.value?.takeIf { !it.isBlackFrame }
                    val evaluator = VisualSettleEvaluator(
                        baselineTreeFingerprint = baselineFingerprint,
                        baselineDHash = baseSig?.dHash64,
                        baselineRoiLuma = baseSig?.roiLuma,
                        maxTimeoutMs = timeoutMs,
                    )
                    while (true) {
                        if (cancelSignal?.isCompleted == true) return null
                        val steered = withTimeoutOrNull(VisualSettleEvaluator.POLL_INTERVAL_MS) {
                            cancelSignal?.await() ?: false
                        } == true
                        if (steered || cancelSignal?.isCompleted == true) return null
                        if (ScreenCaptureService.state.value.serviceState != CaptureServiceState.ACTIVE) {
                            return null
                        }
                        val elapsed = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(0L)
                        val currentFp = MobileUseAccessibilityService.instance
                            ?.capturePrunedTree(logOutput = false)
                            ?.observation
                            ?.let { MobileUseOrchestrator.computeScreenFingerprint(it) }
                            ?: baselineFingerprint
                        val sig = ScreenCaptureService.latestSignature.value?.takeIf { !it.isBlackFrame }
                        val result = evaluator.onSample(
                            elapsedMs = elapsed,
                            currentTreeFingerprint = currentFp,
                            currentDHash = sig?.dHash64,
                            currentRoiLuma = sig?.roiLuma,
                        )
                        if (result != null) return result
                    }
                } finally {
                    ScreenCaptureService.activeRoiTarget = null
                }
            }
        },
        onTaskCompletedHaptic = { performHaptic(HapticKind.CLICK) },
    )

    val orchestratorState: StateFlow<OrchestratorSnapshot> get() = orchestrator.state

    init {
        voiceEngine.setTtsMuted(!_settings.value.speakReplies)
        voiceEngine.setCloudSttModelId(_settings.value.cloudSttModelId)
        voiceEngine.setVadSensitivity(_settings.value.vadSensitivity)
        voiceEngine.setVoskSpeechGateEnabled(_settings.value.voskSpeechGateEnabled)
        voiceEngine.setContinuousMidTaskMode(_settings.value.continuousMidTaskMode)
        voiceEngine.setContinuousEngineMode(_settings.value.continuousEngineMode)
        voiceEngine.refreshCloudSttApiKeyStatus()
        runtimeScope.launch {
            orchestrator.state.collect { snap ->
                if (snap.isRunning != lastObservedIsRunning) {
                    lastObservedIsRunning = snap.isRunning
                    MobileUseAccessibilityService.instance?.overlayController?.let { controls ->
                        if (snap.isRunning) controls.showOverlays()
                        controls.setExternalTouchWatchEnabled(snap.isRunning)
                    }
                }
                if (snap.lastActionSummary != null && snap.lastActionSummary != lastRecordedActionSummary) {
                    lastRecordedActionSummary = snap.lastActionSummary
                    val kind = if (snap.lastActionSummary.startsWith("Done:")) "DONE" else "ACTION"
                    recordRecentActivity(
                        title = snap.lastActionSummary,
                        subtitle = snap.lastPackage ?: "Active screen",
                        kind = kind,
                    )
                }
                if (snap.commandQueueCount > lastRecordedQueueCount && snap.commandQueuePreview.isNotEmpty()) {
                    recordRecentActivity(
                        title = "Queued (#${snap.commandQueueCount})",
                        subtitle = snap.commandQueuePreview.last(),
                        kind = "QUEUE",
                    )
                }
                lastRecordedQueueCount = snap.commandQueueCount
                if (snap.errorMessage != null && snap.errorMessage != lastRecordedErrorMessage) {
                    lastRecordedErrorMessage = snap.errorMessage
                    recordRecentActivity(
                        title = "Stopped · Error",
                        subtitle = snap.errorMessage,
                        kind = "ERROR",
                    )
                } else if (snap.errorMessage == null) {
                    lastRecordedErrorMessage = null
                }
            }
        }
        runtimeScope.launch {
            var lastPartial = ""
            var wasContinuous = false
            voiceEngine.state.collect { vs ->
                val controls = MobileUseAccessibilityService.instance?.overlayController
                if (vs.continuousMode && !wasContinuous) controls?.showOverlays()
                wasContinuous = vs.continuousMode
                if (vs.partialTranscript != lastPartial) {
                    lastPartial = vs.partialTranscript
                    if (vs.continuousMode && lastPartial.isNotBlank() && !orchestrator.state.value.isRunning) {
                        controls?.showCaptionIfAttached(CredentialRedactor.redact(lastPartial).take(80), durationMs = 1200L)
                    }
                }
                val prevPhase = lastObservedVoicePhase
                lastObservedVoicePhase = vs.phase
                if (prevPhase == VoicePhase.LISTENING && vs.phase != VoicePhase.LISTENING) {
                    orchestrator.onListeningStopped()
                    if (vs.phase == VoicePhase.ERROR) {
                        Log.w(TAG, "STT background diagnostic error: ${vs.lastError} (continuous=${vs.continuousMode})")
                    }
                }
            }
        }
        runtimeScope.launch {
            MobileUseAccessibilityService.killSwitchState.collect { ks ->
                val prev = lastObservedKillCount
                lastObservedKillCount = ks.triggerCount
                if (prev >= 0 && ks.triggerCount > prev) {
                    handleEmergencyStopOnce(
                        source = "Hardware kill switch (${ks.lastSource})",
                        showVoiceStoppedCaption = false,
                        triggerServiceStop = false,
                    )
                    safetyAuditHook?.invoke("KILL-SWITCH: ${ks.lastSource ?: "Volume Down ×2"}", "BLOCK")
                }
            }
        }
        Log.d(TAG, "AgentRuntimeHolder initialized (app-scoped; survives Activity/BACK minimize)")
    }

    fun bindAccessibilityService(service: MobileUseAccessibilityService) {
        val controller = service.overlayController
        controller.onStopCallback = { source ->
            handleEmergencyStopOnce(
                source = source,
                showVoiceStoppedCaption = false,
                triggerServiceStop = false,
            )
        }
        controller.onMicTapCallback = ::onControlPillMicTap
        controller.onMicMuteCallback = { muted ->
            if (muted) {
                nextVoiceTarget = null
                voiceEngine.stopAll("Mic muted from Control Pill", disableContinuous = true)
                orchestrator.onListeningStopped()
            }
        }
        controller.onConfirmationStateCallback = { awaiting ->
            orchestrator.onConfirmationModalVisibilityChanged(awaiting)
        }
        controller.setExternalTouchWatchEnabled(orchestrator.state.value.isRunning)
        Log.d(TAG, "AgentRuntimeHolder bound to MobileUseAccessibilityService overlay callbacks")
    }

    fun onAccessibilityServiceDestroyed(service: MobileUseAccessibilityService) {
        if (RuntimeLifecyclePolicy.shouldTearDownOnAccessibilityServiceDestroyed()) {
            Log.d(TAG, "MobileUseAccessibilityService destroyed -> stopping active task & continuous voice")
            orchestrator.stopTask("Accessibility service destroyed")
            voiceEngine.stopAll("Accessibility service destroyed", disableContinuous = true)
        }
    }

    fun buildOrchestratorConfig(): OrchestratorConfig {
        val s = _settings.value
        return OrchestratorConfig(
            providerMode = s.providerMode,
            baseUrl = s.localBaseUrl,
            modelId = s.localModelId,
            cloudBaseUrl = s.cloudBaseUrl,
            cloudModelId = s.cloudModelId,
            pacingMs = s.pacing.delayMs,
            maxSteps = OrchestratorConfig.DEFAULT_MAX_STEPS,
            thinkEnabled = s.thinkEnabled,
            visionModeEnabled = s.visionModeEnabled,
            sparseNodeThreshold = 4,
            speakReplies = s.speakReplies,
            silentActionNarration = s.silentActionNarration,
        )
    }

    fun setProviderMode(mode: BrainProviderMode) {
        _settings.update { it.copy(providerMode = mode) }
        prefs.edit().putString(KEY_PROVIDER_MODE, mode.name).apply()
        Log.d(TAG, "Brain provider mode updated to ${mode.name}")
    }

    fun setLocalBaseUrl(value: String) {
        _settings.update { it.copy(localBaseUrl = value) }
        prefs.edit().putString(KEY_BASE_URL, value).apply()
    }

    fun setLocalModelId(value: String) {
        _settings.update { it.copy(localModelId = value) }
        prefs.edit().putString(KEY_MODEL_ID, value).apply()
    }

    fun setCloudBaseUrl(value: String) {
        _settings.update { it.copy(cloudBaseUrl = value) }
        prefs.edit().putString(KEY_CLOUD_BASE_URL, value).apply()
    }

    fun setCloudModelId(value: String) {
        _settings.update { it.copy(cloudModelId = value) }
        prefs.edit().putString(KEY_CLOUD_MODEL_ID, value).apply()
    }

    fun saveApiKey(baseUrl: String, rawKey: String): Boolean {
        if (!apiKeyStore.saveApiKey(baseUrl, rawKey)) return false
        _settings.update { it.copy(savedKeyOrigins = apiKeyStore.savedOrigins()) }
        voiceEngine.refreshCloudSttApiKeyStatus()
        return true
    }

    fun clearApiKey(baseUrl: String) {
        if (credentialOrigin(baseUrl) == credentialOrigin(CloudApiPreset.GEMINI.baseUrl) &&
            voiceState.value.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API
        ) setContinuousVoiceMode(false)
        apiKeyStore.clearApiKey(baseUrl)
        _settings.update { it.copy(savedKeyOrigins = apiKeyStore.savedOrigins()) }
        voiceEngine.refreshCloudSttApiKeyStatus()
    }

    fun setPacing(pacing: GesturePacing) {
        _settings.update { it.copy(pacing = pacing) }
        prefs.edit().putString(KEY_PACING, pacing.name).apply()
        Log.d(TAG, "Gesture pacing updated to ${pacing.name} (${pacing.delayMs} ms)")
    }

    fun setThinkEnabled(enabled: Boolean) {
        _settings.update { it.copy(thinkEnabled = enabled) }
    }

    fun setVisionModeEnabled(enabled: Boolean) {
        _settings.update { it.copy(visionModeEnabled = enabled) }
    }

    fun setSpeakReplies(enabled: Boolean) {
        _settings.update { it.copy(speakReplies = enabled) }
        prefs.edit().putBoolean(KEY_SPEAK_REPLIES, enabled).apply()
        voiceEngine.setTtsMuted(!enabled)
        Log.d(TAG, "Voice replies updated to enabled=$enabled (ttsMuted=${!enabled})")
    }

    fun setSilentActionNarration(enabled: Boolean) {
        _settings.update { it.copy(silentActionNarration = enabled) }
    }

    fun setContinuousEngineMode(mode: ContinuousEngineMode) {
        _settings.update { it.copy(continuousEngineMode = mode) }
        prefs.edit().putString(KEY_CONTINUOUS_ENGINE_MODE, mode.name).apply()
        voiceEngine.setContinuousEngineMode(mode)
        Log.d(TAG, "Continuous voice engine mode updated to ${mode.name}")
    }

    fun setCloudSttModelId(modelId: String) {
        val clean = modelId.trim().ifEmpty { VoiceState.DEFAULT_CLOUD_STT_MODEL_ID }
        _settings.update { it.copy(cloudSttModelId = clean) }
        prefs.edit().putString(KEY_CLOUD_STT_MODEL_ID, clean).apply()
        voiceEngine.setCloudSttModelId(clean)
    }

    fun setVadSensitivity(sensitivity: VadSensitivity) {
        _settings.update { it.copy(vadSensitivity = sensitivity) }
        prefs.edit().putString(KEY_VAD_SENSITIVITY, sensitivity.name).apply()
        voiceEngine.setVadSensitivity(sensitivity)
        Log.d(TAG, "VAD sensitivity updated to ${sensitivity.name} (thr=${sensitivity.rmsThreshold})")
    }

    fun setVoskSpeechGateEnabled(enabled: Boolean) {
        _settings.update { it.copy(voskSpeechGateEnabled = enabled) }
        prefs.edit().putBoolean(KEY_VOSK_SPEECH_GATE_ENABLED, enabled).apply()
        voiceEngine.setVoskSpeechGateEnabled(enabled)
        Log.d(TAG, "Vosk speech-presence gate updated to $enabled")
    }

    fun setContinuousMidTaskMode(mode: ContinuousMidTaskMode) {
        _settings.update { it.copy(continuousMidTaskMode = mode) }
        prefs.edit().putString(KEY_CONTINUOUS_MID_TASK_MODE, mode.name).apply()
        voiceEngine.setContinuousMidTaskMode(mode)
        Log.d(TAG, "Continuous mid-task mode updated to ${mode.name}")
    }

    fun setOnboardingCompleted(completed: Boolean) {
        _settings.update { it.copy(onboardingCompleted = completed) }
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, completed).apply()
    }

    fun setSoundEffectsEnabled(enabled: Boolean) {
        _settings.update { it.copy(soundEffectsEnabled = enabled) }
        prefs.edit().putBoolean(KEY_SOUND_EFFECTS_ENABLED, enabled).apply()
    }

    fun onExternalUserTouch(source: String) {
        orchestrator.onExternalUserTouch(source)
    }

    fun downloadOrVerifyVoskModel() {
        voiceEngine.downloadOrVerifyVoskModel()
    }

    fun setContinuousVoiceMode(enabled: Boolean) {
        if (enabled) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.w(TAG, "Continuous voice mode blocked: RECORD_AUDIO not granted")
                return
            }
            voiceEngine.setContinuousMode(true)
            if (_settings.value.continuousEngineMode == ContinuousEngineMode.ANDROID_STT) {
                startVoiceOrBargeIn(useOrchestratorWhenIdle = true)
            }
        } else {
            voiceEngine.setContinuousMode(false)
            orchestrator.onListeningStopped()
        }
    }

    fun onControlPillMicTap() {
        val granted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            Log.w(TAG, "Control pill Mic tap blocked: RECORD_AUDIO not granted; launching MainActivity")
            MobileUseAccessibilityService.instance?.overlayController?.let { controller ->
                controller.showCaptionBanner("Grant microphone permission in Drago Ascends", durationMs = 2000L)
                controller.launchMainForVoiceCommand()
            }
            return
        }
        val vs = voiceEngine.state.value
        if (vs.phase == VoicePhase.SPEAKING) {
            startVoiceOrBargeIn(useOrchestratorWhenIdle = true)
        } else if (vs.continuousMode) {
            voiceEngine.setContinuousMode(false)
            orchestrator.onListeningStopped()
        } else {
            // Hand off to a visible, private Activity before requesting microphone access.
            val service = MobileUseAccessibilityService.instance ?: return
            try {
                service.startActivity(
                    Intent(service, QuickSettingsVoiceEntryActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (e: RuntimeException) {
                service.overlayController.showCaptionBanner("Open Drago Ascends to start voice", durationMs = 2000L)
            }
        }
    }

    fun startVoiceOrBargeIn(useOrchestratorWhenIdle: Boolean = false) {
        nextVoiceTarget = if (useOrchestratorWhenIdle) OneShotVoiceTarget.TASK else OneShotVoiceTarget.LOOPBACK
        val phase = voiceEngine.state.value.phase
        orchestrator.onListeningStarted()
        if (phase == VoicePhase.SPEAKING || phase == VoicePhase.THINKING) {
            voiceEngine.interruptAndStartListening()
        } else {
            voiceEngine.startListening()
        }
    }

    fun stopVoice(reason: String, disableContinuous: Boolean = false) {
        nextVoiceTarget = null
        voiceEngine.stopAll(reason, disableContinuous = disableContinuous)
    }

    fun startTask(goal: String) {
        orchestrator.startTask(goal, buildOrchestratorConfig())
    }

    fun submitTextCommand(command: String) {
        val clean = command.trim()
        if (clean.isEmpty()) return
        recordRecentActivity("Text command", clean, "USER")
        if (orchestrator.state.value.isRunning) {
            orchestrator.steerTask(clean)
        } else {
            orchestrator.onUserCommand(clean, buildOrchestratorConfig())
        }
    }

    fun stopTask(reason: String = "Stopped by user") {
        handleEmergencyStopOnce(
            source = reason,
            showVoiceStoppedCaption = false,
            triggerServiceStop = false,
        )
    }

    fun clearQueue(reason: String = "Cleared by user") {
        orchestrator.clearQueue(reason)
    }

    private fun handlePartialVoiceTranscript(partial: String): Boolean {
        val classification = VoiceCommandClassifier.classify(partial)
        if (classification is VoiceClassification.EmergencyStop) {
            triggerVoiceEmergencyStop(classification.matchedPhrase)
            return true
        }
        return false
    }

    private fun handleFinalVoiceTranscript(transcript: String) {
        val target = nextVoiceTarget
        nextVoiceTarget = null
        val classification = VoiceCommandClassifier.classify(transcript)
        if (classification is VoiceClassification.EmergencyStop) {
            triggerVoiceEmergencyStop(classification.matchedPhrase)
            return
        }
        orchestrator.onListeningStopped()
        // A diagnostic transcript must never fall through to a live command, even when
        // the dashboard is destroyed or another task starts while speech is in flight.
        if (target == OneShotVoiceTarget.LOOPBACK) {
            if (!orchestrator.state.value.isRunning && !voiceEngine.state.value.continuousMode) {
                loopbackTranscriptHandler?.invoke(transcript)
            }
            return
        }
        if (target == null && !voiceEngine.state.value.continuousMode) return
        performHaptic(HapticKind.TICK)
        recordRecentActivity("Voice command", transcript, "USER")
        when {
            voiceEngine.state.value.continuousMode ->
                if (RuntimeLifecyclePolicy.shouldSteerInContinuousMode(
                        isRunning = orchestrator.state.value.isRunning,
                        mode = _settings.value.continuousMidTaskMode,
                    )
                ) {
                    orchestrator.steerTask(transcript)
                } else {
                    orchestrator.enqueueOrStartCommand(transcript, buildOrchestratorConfig())
                }
            orchestrator.state.value.isRunning ->
                orchestrator.steerTask(transcript)
            else ->
                orchestrator.onUserCommand(transcript, buildOrchestratorConfig())
        }
    }

    private fun triggerVoiceEmergencyStop(phrase: String) {
        val reason = "Voice stop: $phrase"
        Log.w("SafetyGate", "Instant voice emergency stop matched phrase=\"$phrase\"")
        handleEmergencyStopOnce(
            source = reason,
            showVoiceStoppedCaption = true,
            triggerServiceStop = true,
        )
        safetyAuditHook?.invoke("VOICE-STOP: \"$phrase\"", "BLOCK")
    }

    fun handleEmergencyStopOnce(
        source: String,
        showVoiceStoppedCaption: Boolean,
        triggerServiceStop: Boolean,
    ) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastEmergencyStopElapsedMs < STOP_DEDUP_WINDOW_MS) {
            Log.d(TAG, "Emergency stop deduplicated for source=\"$source\"")
            return
        }
        lastEmergencyStopElapsedMs = now
        performHaptic(HapticKind.HEAVY_CLICK)
        nextVoiceTarget = null
        orchestrator.stopTask(source)
        voiceEngine.stopAll(source, disableContinuous = true)
        if (triggerServiceStop) {
            val service = MobileUseAccessibilityService.instance
            if (service != null) {
                service.triggerEmergencyStop(source)
                if (showVoiceStoppedCaption) {
                    service.overlayController.showCaptionBanner("Stopped by voice", durationMs = 1800L)
                }
            }
        }
        recordRecentActivity(
            title = if (showVoiceStoppedCaption) "Stopped by voice" else "Emergency stop",
            subtitle = source,
            kind = "STOP",
        )
    }

    private fun recordRecentActivity(title: String, subtitle: String, kind: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        _recentActivity.update { current ->
            (listOf(ActivityEntry(ts, title, subtitle, kind)) + current).take(4)
        }
    }

    private fun loadSettings(): RuntimeSettingsSnapshot {
        val modeName = prefs.getString(KEY_PROVIDER_MODE, BrainProviderMode.LOCAL_OLLAMA.name)
        val mode = BrainProviderMode.entries.firstOrNull { it.name == modeName }
            ?: BrainProviderMode.LOCAL_OLLAMA
        val localBase = prefs.getString(KEY_BASE_URL, ServerConfig.DEFAULT_OLLAMA_BASE_URL)
            ?.takeIf { it.isNotBlank() } ?: ServerConfig.DEFAULT_OLLAMA_BASE_URL
        val localModel = prefs.getString(KEY_MODEL_ID, ServerConfig.DEFAULT_MODEL_ID)
            ?.takeIf { it.isNotBlank() } ?: ServerConfig.DEFAULT_MODEL_ID
        val cloudBase = prefs.getString(KEY_CLOUD_BASE_URL, CloudApiPreset.DEFAULT.baseUrl)
            ?.takeIf { it.isNotBlank() } ?: CloudApiPreset.DEFAULT.baseUrl
        val cloudModel = prefs.getString(KEY_CLOUD_MODEL_ID, CloudApiPreset.DEFAULT.defaultModel)
            ?.takeIf { it.isNotBlank() } ?: CloudApiPreset.DEFAULT.defaultModel
        val pacingName = prefs.getString(KEY_PACING, GesturePacing.SUPERVISED.name)
        val pacing = GesturePacing.entries.firstOrNull { it.name == pacingName }
            ?: GesturePacing.SUPERVISED
        val speakReplies = prefs.getBoolean(KEY_SPEAK_REPLIES, false)
        val engineModeName = prefs.getString(
            KEY_CONTINUOUS_ENGINE_MODE,
            ContinuousEngineMode.VOSK_STREAMING.name,
        )
        val continuousEngineMode = ContinuousEngineMode.entries.firstOrNull { it.name == engineModeName }
            ?: ContinuousEngineMode.VOSK_STREAMING
        val cloudSttModelId = prefs.getString(KEY_CLOUD_STT_MODEL_ID, VoiceState.DEFAULT_CLOUD_STT_MODEL_ID)
            ?.takeIf { it.isNotBlank() } ?: VoiceState.DEFAULT_CLOUD_STT_MODEL_ID
        val vadName = prefs.getString(KEY_VAD_SENSITIVITY, VadSensitivity.NORMAL.name)
        val vadSensitivity = VadSensitivity.entries.firstOrNull { it.name == vadName }
            ?: VadSensitivity.NORMAL
        val voskSpeechGateEnabled = prefs.getBoolean(KEY_VOSK_SPEECH_GATE_ENABLED, true)
        val midTaskName = prefs.getString(KEY_CONTINUOUS_MID_TASK_MODE, ContinuousMidTaskMode.QUEUE.name)
        val continuousMidTaskMode = ContinuousMidTaskMode.entries.firstOrNull { it.name == midTaskName }
            ?: ContinuousMidTaskMode.QUEUE
        val onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        val soundEffectsEnabled = prefs.getBoolean(KEY_SOUND_EFFECTS_ENABLED, true)
        return RuntimeSettingsSnapshot(
            providerMode = mode,
            localBaseUrl = localBase,
            localModelId = localModel,
            cloudBaseUrl = cloudBase,
            cloudModelId = cloudModel,
            savedKeyOrigins = apiKeyStore.savedOrigins(),
            pacing = pacing,
            speakReplies = speakReplies,
            continuousEngineMode = continuousEngineMode,
            cloudSttModelId = cloudSttModelId,
            vadSensitivity = vadSensitivity,
            voskSpeechGateEnabled = voskSpeechGateEnabled,
            continuousMidTaskMode = continuousMidTaskMode,
            onboardingCompleted = onboardingCompleted,
            soundEffectsEnabled = soundEffectsEnabled,
        )
    }

    private fun performHaptic(kind: HapticKind) {
        try {
            val vm = appContext.getSystemService(VibratorManager::class.java) ?: return
            val vibrator = vm.defaultVibrator
            if (!vibrator.hasVibrator()) return
            val effect = when (kind) {
                HapticKind.TICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                HapticKind.CLICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                HapticKind.HEAVY_CLICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
            }
            vibrator.vibrate(effect)
        } catch (_: Exception) {
            // Haptics are strictly best-effort and must never interrupt voice or orchestration.
        }
    }

    companion object {
        private const val TAG = "MobileUse"
        private const val PREFS_NAME = "drago_ascends_prefs"
        private const val KEY_PROVIDER_MODE = "brain_provider_mode"
        private const val KEY_BASE_URL = "ollama_base_url"
        private const val KEY_MODEL_ID = "ollama_model_id"
        private const val KEY_CLOUD_BASE_URL = "cloud_api_base_url"
        private const val KEY_CLOUD_MODEL_ID = "cloud_api_model_id"
        private const val KEY_PACING = "gesture_pacing"
        private const val KEY_SPEAK_REPLIES = "speak_replies_enabled"
        private const val KEY_CONTINUOUS_ENGINE_MODE = "continuous_voice_engine_mode"
        private const val KEY_CLOUD_STT_MODEL_ID = "cloud_stt_model_id"
        private const val KEY_VAD_SENSITIVITY = "cloud_stt_vad_sensitivity"
        private const val KEY_VOSK_SPEECH_GATE_ENABLED = "vosk_speech_gate_enabled"
        private const val KEY_CONTINUOUS_MID_TASK_MODE = "continuous_mid_task_mode"
        private const val KEY_ONBOARDING_COMPLETED = "drago_onboarding_completed"
        private const val KEY_SOUND_EFFECTS_ENABLED = "drago_sound_effects_enabled"
        private const val STOP_DEDUP_WINDOW_MS = 400L

        @Volatile
        private var instance: AgentRuntimeHolder? = null

        fun getInstance(context: Context): AgentRuntimeHolder =
            instance ?: synchronized(this) {
                instance ?: AgentRuntimeHolder(context.applicationContext).also { instance = it }
            }

        fun peek(): AgentRuntimeHolder? = instance
    }
}
