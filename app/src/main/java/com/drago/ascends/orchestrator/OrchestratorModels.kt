package com.drago.ascends.orchestrator

import com.drago.ascends.accessibility.GestureResult
import com.drago.ascends.brain.BrainEvent
import com.drago.ascends.capture.VisualSettleResult
import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.BrainProviderMode
import com.drago.ascends.core.model.GesturePacing
import com.drago.ascends.core.model.SafetyDecision
import com.drago.ascends.core.model.ScreenObservation
import com.drago.ascends.core.model.ServerConfig
import com.drago.ascends.overlay.OverlayVisualState
import com.drago.ascends.safety.ConfirmationOutcome
import com.drago.ascends.safety.GateExecutionResult
import com.drago.ascends.safety.SafetyContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow

enum class OrchestratorState(val label: String) {
    IDLE("IDLE"),
    LISTENING("LISTENING"),
    OBSERVING("OBSERVING"),
    THINKING("THINKING"),
    AWAITING_CONFIRMATION("AWAITING_CONFIRMATION"),
    PAUSED_USER_OVERRIDE("PAUSED_USER_OVERRIDE"),
    EXECUTING("EXECUTING"),
    ERROR("ERROR"),
    ;

    fun toOverlayVisualState(): OverlayVisualState = when (this) {
        IDLE -> OverlayVisualState.IDLE
        LISTENING -> OverlayVisualState.LISTENING
        OBSERVING -> OverlayVisualState.THINKING
        THINKING -> OverlayVisualState.THINKING
        AWAITING_CONFIRMATION -> OverlayVisualState.PAUSED
        PAUSED_USER_OVERRIDE -> OverlayVisualState.PAUSED
        EXECUTING -> OverlayVisualState.ACTING
        ERROR -> OverlayVisualState.STOPPED
    }
}

data class OrchestratorConfig(
    val providerMode: BrainProviderMode = BrainProviderMode.LOCAL_OLLAMA,
    val baseUrl: String = ServerConfig.DEFAULT_OLLAMA_BASE_URL,
    val modelId: String = ServerConfig.DEFAULT_MODEL_ID,
    val cloudBaseUrl: String = "",
    val cloudModelId: String = "",
    val pacingMs: Long = GesturePacing.SUPERVISED.delayMs,
    val maxSteps: Int = DEFAULT_MAX_STEPS,
    val thinkEnabled: Boolean = false,
    val visionModeEnabled: Boolean = false,
    val sparseNodeThreshold: Int = 4,
    val speakReplies: Boolean = false,
    val silentActionNarration: Boolean = true,
) {
    companion object {
        const val DEFAULT_MAX_STEPS = 12
    }
}

data class OrchestratorSnapshot(
    val state: OrchestratorState = OrchestratorState.IDLE,
    val sessionId: String? = null,
    val activeGoal: String? = null,
    val stepIndex: Int = 0,
    val maxSteps: Int = OrchestratorConfig.DEFAULT_MAX_STEPS,
    val lastPackage: String? = null,
    val lastActionSummary: String? = null,
    val lastSafetyVerdict: String? = null,
    val lastSpokenReply: String? = null,
    val lastTelemetry: BrainEvent.TurnTelemetry? = null,
    val traceFileName: String? = null,
    val traceFilePath: String? = null,
    val traceEventsWritten: Int = 0,
    val steeringCount: Int = 0,
    val commandQueueCount: Int = 0,
    val commandQueuePreview: List<String> = emptyList(),
    val errorMessage: String? = null,
) {
    val isRunning: Boolean
        get() = state == OrchestratorState.OBSERVING ||
            state == OrchestratorState.THINKING ||
            state == OrchestratorState.AWAITING_CONFIRMATION ||
            state == OrchestratorState.EXECUTING
}

data class CapturedPerception(
    val observation: ScreenObservation,
    val isCaptureSecureOrHidden: Boolean = false,
    val imageAttached: Boolean = false,
    val imageSizeBytes: Int = 0,
)

interface PerceptionProvider {
    fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int): CapturedPerception

    suspend fun enrichWithSom(
        captured: CapturedPerception,
        visionModeEnabled: Boolean,
        sparseNodeThreshold: Int,
    ): CapturedPerception = captured
}

interface OrchestratorBrainPort {
    val events: Flow<BrainEvent>
    suspend fun startSession(config: OrchestratorConfig)
    suspend fun runTurn(userText: String, observation: ScreenObservation)
    suspend fun stopSession()
}

interface OrchestratorActionRunner {
    suspend fun executeChecked(
        action: AgentAction,
        context: SafetyContext,
    ): GateExecutionResult

    suspend fun resetStuckTouch(): GestureResult = GestureResult.Success("noop")
}

interface VisualSettlePort {
    /**
     * Waits for the screen to visually settle after a gesture completes.
     * Returns `null` when screen capture is inactive (caller falls back to `pacingMs`)
     * or when interrupted by [cancelSignal] (steering/stop).
     */
    suspend fun awaitVisualSettle(
        tapNormX: Float?,
        tapNormY: Float?,
        baselineFingerprint: Long,
        timeoutMs: Long = 900L,
        cancelSignal: CompletableDeferred<Boolean>?,
    ): VisualSettleResult?
}

interface OrchestratorOverlayBridge {
    fun setVisualState(state: OverlayVisualState)
    fun showCircle(normX: Float, normY: Float, label: String?)
    fun showTapRipple(normX: Float, normY: Float)
    fun showCaption(text: String)
    fun showCaptionIfAttached(text: String) = showCaption(text)
    fun clearAnnotations()
    fun dismissConfirmation(reason: String)
}

interface OrchestratorVoiceBridge {
    fun speak(text: String)
    fun stopAll(reason: String)
    fun stopSpeakingOnly(reason: String) = stopAll(reason)
    fun isContinuousVoiceActive(): Boolean = false
}
