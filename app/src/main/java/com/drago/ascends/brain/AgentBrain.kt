package com.drago.ascends.brain

import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.ScreenObservation
import kotlinx.coroutines.flow.Flow

/**
 * Unified backend contract for reasoning engines (laptop Ollama server, optional on-device
 * LiteRT-LM, or cloud Gemini Live). Concrete implementations are added per phase.
 */
interface AgentBrain {
    val events: Flow<BrainEvent>

    suspend fun startSession(config: BrainSessionConfig = BrainSessionConfig())
    suspend fun sendObservation(observation: ScreenObservation)
    suspend fun sendUserText(text: String)
    suspend fun stopSession()
}

data class BrainSessionConfig(
    val baseUrl: String? = null,
    val modelId: String? = null,
    val systemPrompt: String = "",
    val thinkEnabled: Boolean = false,
    val visionModeEnabled: Boolean = false,
    val sparseNodeThreshold: Int = 4,
    // Transient in-memory credential passed only to CloudOpenAiBrain; never logged or serialized.
    val apiKey: String? = null,
) {
    // Kotlin's generated data-class string would otherwise expose the credential and prompt.
    override fun toString(): String =
        "BrainSessionConfig(visionModeEnabled=$visionModeEnabled, thinkEnabled=$thinkEnabled, hasApiKey=${!apiKey.isNullOrBlank()})"
}

enum class BrainState {
    IDLE,
    CONNECTING,
    ACTIVE,
    STOPPED,
    ERROR,
}

sealed interface BrainEvent {
    data class SessionStarted(
        val sessionId: String,
        val backendName: String,
    ) : BrainEvent

    data class SessionStopped(
        val reason: String? = null,
    ) : BrainEvent

    data class AssistantMessage(
        val text: String,
        val isPartial: Boolean = false,
    ) : BrainEvent

    data class ActionProposed(
        val action: AgentAction,
        val callId: String? = null,
        val rationale: String? = null,
    ) : BrainEvent

    data class TurnTelemetry(
        val ttftMs: Long,
        val totalMs: Long,
        val evalTokPerSec: Double,
        val promptEvalCount: Int = 0,
        val evalCount: Int = 0,
        val usedImage: Boolean = false,
        val thinkEnabled: Boolean = false,
        val nodeCount: Int = 0,
    ) : BrainEvent

    data class StateChanged(
        val state: BrainState,
        val detail: String? = null,
    ) : BrainEvent

    data class Error(
        val message: String,
        val recoverable: Boolean = true,
    ) : BrainEvent
}
