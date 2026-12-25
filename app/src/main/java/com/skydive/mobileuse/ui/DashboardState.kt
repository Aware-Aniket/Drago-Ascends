package com.skydive.mobileuse.ui

import com.skydive.mobileuse.audio.VoiceState
import com.skydive.mobileuse.brain.BrainEvent
import com.skydive.mobileuse.capture.ScreenCaptureState
import com.skydive.mobileuse.core.model.BrainProviderMode
import com.skydive.mobileuse.core.model.CloudApiPreset
import com.skydive.mobileuse.core.model.GesturePacing
import com.skydive.mobileuse.core.model.ServerConfig
import com.skydive.mobileuse.core.network.OllamaPingResult
import com.skydive.mobileuse.orchestrator.OrchestratorSnapshot
import com.skydive.mobileuse.overlay.CursorSpeed
import com.skydive.mobileuse.overlay.OverlayVisualState
import com.skydive.mobileuse.runtime.ActivityEntry

sealed interface PingUiState {
    data object Idle : PingUiState
    data object Pinging : PingUiState
    data class Completed(val result: OllamaPingResult) : PingUiState
}

sealed interface ApiTestUiState {
    data object Idle : ApiTestUiState
    data object Testing : ApiTestUiState
    data class Success(val message: String) : ApiTestUiState
    data class Failure(val message: String) : ApiTestUiState
}

data class Phase1DiagnosticState(
    val serviceBound: Boolean = false,
    val dumpCountdownSec: Int? = null,
    val lastDumpSummary: String? = null,
    val lastDumpFormatted: String? = null,
    val lastDumpError: String? = null,
    val selfTapHits: Int = 0,
    val selfTapRunning: Boolean = false,
    val selfTapSuccess: Boolean? = null,
    val selfTapStatus: String? = null,
    val resetTouchRunning: Boolean = false,
    val resetTouchSuccess: Boolean? = null,
    val resetTouchStatus: String? = null,
)

data class Phase2OverlayLabState(
    val attached: Boolean = false,
    val visualState: OverlayVisualState = OverlayVisualState.IDLE,
    val micMuted: Boolean = false,
    val micTapCount: Int = 0,
    val stopCount: Int = 0,
    val textCommandCount: Int = 0,
    val activeAnnotationCount: Int = 0,
    val captionVisible: Boolean = false,
    val lastEvent: String = "Overlays detached",
    val errorMessage: String? = null,
    val showTextCommandSheet: Boolean = false,
    val textCommandDraft: String = "",
    val lastSubmittedCommand: String? = null,
)

data class Phase4BenchmarkState(
    val running: Boolean = false,
    val thinkEnabled: Boolean = false,
    val visionModeEnabled: Boolean = false,
    val useSparseTree: Boolean = false,
    val goalText: String = "Turn on Wi-Fi",
    val proposedActionText: String? = null,
    val safetyBadgeText: String? = null,
    val assistantText: String? = null,
    val errorMessage: String? = null,
    val telemetry: BrainEvent.TurnTelemetry? = null,
    val screenshotSource: String? = null,
)

data class Phase5VoiceLoopbackState(
    val voice: VoiceState = VoiceState(),
    val loopbackRunning: Boolean = false,
    val lastCommandText: String? = null,
    val proposedActionText: String? = null,
    val safetyBadgeText: String? = null,
    val telemetry: BrainEvent.TurnTelemetry? = null,
    val errorMessage: String? = null,
)

data class Phase6SafetyLabState(
    val killSwitchTriggers: Int = 0,
    val lastKillSwitchSource: String? = null,
    val lastVerdictKind: String? = null, // "ALLOW", "CONFIRM", "DENIED", "BLOCK"
    val lastVerdictText: String? = null,
    val sanitizerPreview: String? = null,
    val auditLog: List<String> = emptyList(),
)

data class Phase7OrchestratorUiState(
    val snapshot: OrchestratorSnapshot = OrchestratorSnapshot(),
    val goalDraft: String = "Open Wi-Fi settings",
    val thinkEnabled: Boolean = false,
    val visionModeEnabled: Boolean = false,
    val speakReplies: Boolean = false,
    val silentActionNarration: Boolean = true,
    val recentActivity: List<ActivityEntry> = emptyList(),
    val tracePreviewText: String? = null,
    val traceFileCount: Int = 0,
)

data class DashboardUiState(
    val accessibilityEnabled: Boolean = false,
    val audioPermissionGranted: Boolean = false,
    val notificationsPermissionGranted: Boolean = false,
    val notificationsRuntimeRequired: Boolean = true,
    val audioPermissionDeniedOnce: Boolean = false,
    val notificationsPermissionDeniedOnce: Boolean = false,
    val providerMode: BrainProviderMode = BrainProviderMode.LOCAL_OLLAMA,
    val baseUrl: String = ServerConfig.DEFAULT_OLLAMA_BASE_URL,
    val modelId: String = ServerConfig.DEFAULT_MODEL_ID,
    val cloudBaseUrl: String = CloudApiPreset.DEFAULT.baseUrl,
    val cloudModelId: String = CloudApiPreset.DEFAULT.defaultModel,
    val hasApiKey: Boolean = false,
    val apiTestState: ApiTestUiState = ApiTestUiState.Idle,
    val apiKeyPromptNotice: String? = null,
    val expandDiagnosticsNonce: Int = 0,
    val pacing: GesturePacing = GesturePacing.SUPERVISED,
    val cursorSpeed: CursorSpeed = CursorSpeed.DEFAULT,
    val pingState: PingUiState = PingUiState.Idle,
    val diagnostic: Phase1DiagnosticState = Phase1DiagnosticState(),
    val overlayLab: Phase2OverlayLabState = Phase2OverlayLabState(),
    val visionCapture: ScreenCaptureState = ScreenCaptureState(),
    val flagSecureDemoEnabled: Boolean = false,
    val benchmark: Phase4BenchmarkState = Phase4BenchmarkState(),
    val voiceLoopback: Phase5VoiceLoopbackState = Phase5VoiceLoopbackState(),
    val safetyLab: Phase6SafetyLabState = Phase6SafetyLabState(),
    val orchestrator: Phase7OrchestratorUiState = Phase7OrchestratorUiState(),
)
