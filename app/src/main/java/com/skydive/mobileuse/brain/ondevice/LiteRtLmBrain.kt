package com.skydive.mobileuse.brain.ondevice

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.tool
import com.skydive.mobileuse.brain.AgentBrain
import com.skydive.mobileuse.brain.BrainEvent
import com.skydive.mobileuse.brain.BrainSessionConfig
import com.skydive.mobileuse.brain.BrainState
import com.skydive.mobileuse.brain.laptop.MobileUseToolSchema
import com.skydive.mobileuse.brain.laptop.ToolParseResult
import com.skydive.mobileuse.core.model.ScreenObservation
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext

/**
 * Reference on-device [AgentBrain] implementation powered by Google AI Edge LiteRT-LM.
 *
 * Non-negotiable architectural invariants:
 * - Single-thread executor owns ALL `Engine` and `Conversation` creation, inference, and close calls.
 * - Always calls `engine.initialize()` off the Main thread.
 * - Tries `Backend.GPU()` first and falls back unconditionally to `Backend.CPU()`.
 * - Sets `automaticToolCalling = false` so every proposed action passes through `SafetyGateEngine`.
 * - Closes `Conversation` before `Engine`, each at most once, and never closes an uninitialized engine.
 * - Never bundles `.litertlm` files inside the APK; loads only absolute paths from `filesDir/models/`.
 */
class LiteRtLmBrain(
    context: Context,
) : AgentBrain {

    private val appContext = context.applicationContext
    private val singleExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SkydiveLiteRtLm").apply { isDaemon = true }
    }
    private val lmDispatcher = singleExecutor.asCoroutineDispatcher()

    private val _events = MutableSharedFlow<BrainEvent>(extraBufferCapacity = 64)
    override val events: Flow<BrainEvent> = _events.asSharedFlow()

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var loadedModelPath: String? = null
    private var loadedWithVision: Boolean = false
    private var activeBackendName: String = "CPU"
    private var activeSessionId: String? = null
    private var activeConfig: BrainSessionConfig = BrainSessionConfig()
    private var latestObservation: ScreenObservation? = null

    override suspend fun startSession(config: BrainSessionConfig) = withContext(lmDispatcher) {
        activeConfig = config
        val modelPath = config.baseUrl?.trim().orEmpty()
        if (modelPath.isEmpty() || !File(modelPath).isFile) {
            val msg = "No on-device .litertlm model selected or file missing. Download a model in Model Hub first."
            _events.emit(BrainEvent.StateChanged(BrainState.ERROR, msg))
            _events.emit(BrainEvent.Error(msg, recoverable = true))
            return@withContext
        }

        val sessionId = UUID.randomUUID().toString().take(8)
        activeSessionId = sessionId
        _events.emit(BrainEvent.StateChanged(BrainState.CONNECTING, "Loading on-device model…"))

        try {
            val wantVision = config.visionModeEnabled
            if (engine == null || loadedModelPath != modelPath || loadedWithVision != wantVision) {
                closeResourcesLocked()
                initEngineWithGpuFallbackLocked(modelPath = modelPath, enableVision = wantVision)
            } else {
                closeConversationOnlyLocked()
            }

            val readyEngine = engine ?: throw IllegalStateException("LiteRT-LM engine unavailable after initialize().")
            val tools = LiteRtLmToolAdapter.buildOpenApiToolDefinitions().map { (toolName, schemaJson) ->
                tool(
                    object : OpenApiTool {
                        override fun getToolDescriptionJsonString(): String = schemaJson

                        // automaticToolCalling = false guarantees this is never invoked by the runtime.
                        override fun execute(paramsJsonString: String): String =
                            """{"status":"blocked","reason":"Manual SafetyGateEngine execution only"}"""
                    },
                )
            }

            val sysPrompt = config.systemPrompt.ifBlank { MobileUseToolSchema.DEFAULT_SYSTEM_INSTRUCTION }
            val conversationConfig = ConversationConfig(
                systemInstruction = Contents.of(sysPrompt),
                tools = tools,
                samplerConfig = SamplerConfig(
                    topK = DEFAULT_TOP_K,
                    topP = DEFAULT_TOP_P,
                    temperature = DEFAULT_TEMPERATURE,
                ),
                // NON-NEGOTIABLE: zero auto-execution — every tool call returns to SafetyGateEngine.
                automaticToolCalling = false,
                thinkingConfig = if (config.thinkEnabled) {
                    ThinkingConfig(enableThinking = true, thinkingTokenBudget = DEFAULT_THINK_BUDGET)
                } else {
                    ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0)
                },
                maxOutputToken = DEFAULT_MAX_OUTPUT_TOKENS,
            )
            conversation = readyEngine.createConversation(conversationConfig)

            _events.emit(BrainEvent.StateChanged(BrainState.ACTIVE, "On-device ($activeBackendName)"))
            _events.emit(
                BrainEvent.SessionStarted(
                    sessionId = sessionId,
                    backendName = "LiteRT-LM ($activeBackendName)",
                ),
            )
            Log.d(TAG, "LiteRT-LM session $sessionId started backend=$activeBackendName model=${File(modelPath).name}")
        } catch (t: Throwable) {
            val msg = "LiteRT-LM init failed: ${t.message ?: t::class.java.simpleName}"
            Log.e(TAG, msg, t)
            _events.emit(BrainEvent.StateChanged(BrainState.ERROR, msg))
            _events.emit(BrainEvent.Error(msg, recoverable = true))
        }
    }

    override suspend fun sendObservation(observation: ScreenObservation) {
        latestObservation = observation
    }

    override suspend fun sendUserText(text: String) {
        val obs = latestObservation
            ?: ScreenObservation(timestampMs = System.currentTimeMillis(), packageName = "unknown", nodes = emptyList())
        runTurn(userText = text, observation = obs)
    }

    suspend fun runTurn(userText: String, observation: ScreenObservation) = withContext(lmDispatcher) {
        latestObservation = observation
        val activeConv = conversation
        if (activeConv == null) {
            _events.emit(BrainEvent.Error("On-device LiteRT-LM session is not active.", recoverable = true))
            return@withContext
        }

        val startMs = SystemClock.elapsedRealtime()
        val prompt = LiteRtLmToolAdapter.buildTurnPrompt(userGoal = userText, observation = observation)
        val contentsList = mutableListOf<Content>()
        val screenshot = observation.screenshot
        val attachImage = activeConfig.visionModeEnabled &&
            loadedWithVision &&
            !observation.isContentSecureOrHidden &&
            screenshot != null &&
            !screenshot.base64Payload.isNullOrBlank()

        if (attachImage) {
            try {
                val jpegBytes = Base64.getDecoder().decode(screenshot.base64Payload)
                contentsList.add(Content.ImageBytes(jpegBytes))
            } catch (e: Exception) {
                Log.w(TAG, "Skipping invalid screenshot bytes for LiteRT-LM: ${e.message}")
            }
        }
        contentsList.add(Content.Text(prompt))

        try {
            val response = activeConv.sendMessage(Contents.of(contentsList))
            val totalMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
            val responseText = response.toString().trim()

            val parseResult = if (response.toolCalls.isNotEmpty()) {
                val call = response.toolCalls.first()
                LiteRtLmToolAdapter.parseNativeToolCall(
                    toolName = call.name,
                    arguments = call.arguments,
                )
            } else {
                LiteRtLmToolAdapter.parseFallbackText(responseText)
            }

            if (responseText.isNotEmpty()) {
                _events.emit(BrainEvent.AssistantMessage(text = responseText, isPartial = false))
            }
            _events.emit(
                BrainEvent.TurnTelemetry(
                    ttftMs = totalMs,
                    totalMs = totalMs,
                    evalTokPerSec = 0.0,
                    usedImage = attachImage,
                    thinkEnabled = activeConfig.thinkEnabled,
                    nodeCount = observation.nodes.size,
                ),
            )

            when (parseResult) {
                is ToolParseResult.Parsed -> {
                    _events.emit(
                        BrainEvent.ActionProposed(
                            action = parseResult.action,
                            callId = parseResult.callId,
                            rationale = responseText.takeIf { it.isNotEmpty() },
                        ),
                    )
                }
                is ToolParseResult.Invalid -> {
                    _events.emit(
                        BrainEvent.Error(
                            message = "On-device model did not emit a valid action: ${parseResult.reason}",
                            recoverable = true,
                        ),
                    )
                }
            }
        } catch (t: Throwable) {
            val msg = "LiteRT-LM inference error: ${t.message ?: t::class.java.simpleName}"
            Log.e(TAG, msg, t)
            _events.emit(BrainEvent.Error(msg, recoverable = true))
        }
    }

    override suspend fun stopSession() = withContext(lmDispatcher) {
        val hadSession = activeSessionId != null
        activeSessionId = null
        closeConversationOnlyLocked()
        if (hadSession) {
            _events.emit(BrainEvent.StateChanged(BrainState.STOPPED, "Session stopped"))
            _events.emit(BrainEvent.SessionStopped("Stopped"))
        }
    }

    fun release() {
        singleExecutor.execute {
            closeResourcesLocked()
            singleExecutor.shutdown()
        }
    }

    private fun initEngineWithGpuFallbackLocked(modelPath: String, enableVision: Boolean) {
        val cacheDir = File(appContext.cacheDir, "litertlm").apply { mkdirs() }.absolutePath
        // Always try GPU first, then fall back unconditionally to CPU.
        val gpuAttempt = tryCreateAndInitEngine(
            modelPath = modelPath,
            backend = Backend.GPU(),
            visionBackend = if (enableVision) Backend.GPU() else null,
            cacheDir = cacheDir,
        )
        if (gpuAttempt != null) {
            engine = gpuAttempt
            loadedModelPath = modelPath
            loadedWithVision = enableVision
            activeBackendName = "GPU"
            return
        }

        Log.w(TAG, "LiteRT-LM GPU init failed; falling back to CPU backend.")
        val cpuConfig = EngineConfig(
            modelPath = modelPath,
            backend = Backend.CPU(),
            visionBackend = if (enableVision) Backend.CPU() else null,
            audioBackend = null,
            cacheDir = cacheDir,
        )
        val cpuEngine = Engine(cpuConfig)
        cpuEngine.initialize()
        // Only store reference AFTER initialize() succeeds so close() is never called on failed init.
        engine = cpuEngine
        loadedModelPath = modelPath
        loadedWithVision = enableVision
        activeBackendName = "CPU"
    }

    private fun tryCreateAndInitEngine(
        modelPath: String,
        backend: Backend,
        visionBackend: Backend?,
        cacheDir: String,
    ): Engine? = try {
        val candidate = Engine(
            EngineConfig(
                modelPath = modelPath,
                backend = backend,
                visionBackend = visionBackend,
                audioBackend = null,
                cacheDir = cacheDir,
            ),
        )
        candidate.initialize()
        candidate
    } catch (t: Throwable) {
        Log.w(TAG, "LiteRT-LM ${backend.name} backend init failed: ${t.message}")
        null
    }

    private fun closeConversationOnlyLocked() {
        val conv = conversation ?: return
        conversation = null
        try {
            conv.close()
        } catch (e: Exception) {
            Log.w(TAG, "LiteRT-LM conversation.close() ignored: ${e.message}")
        }
    }

    private fun closeResourcesLocked() {
        // Always close Conversation before Engine, each at most once.
        closeConversationOnlyLocked()
        val eng = engine ?: return
        engine = null
        loadedModelPath = null
        loadedWithVision = false
        try {
            eng.close()
        } catch (e: Exception) {
            Log.w(TAG, "LiteRT-LM engine.close() ignored: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "LiteRtLmBrain"
        private const val DEFAULT_TOP_K = 40
        private const val DEFAULT_TOP_P = 0.95
        private const val DEFAULT_TEMPERATURE = 0.2
        private const val DEFAULT_THINK_BUDGET = 256
        private const val DEFAULT_MAX_OUTPUT_TOKENS = 512
    }
}
