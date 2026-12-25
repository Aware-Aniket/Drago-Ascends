package com.skydive.mobileuse.brain.laptop

import android.util.Log
import com.skydive.mobileuse.accessibility.UiTreePruner
import com.skydive.mobileuse.brain.AgentBrain
import com.skydive.mobileuse.brain.BrainEvent
import com.skydive.mobileuse.brain.BrainSessionConfig
import com.skydive.mobileuse.brain.BrainState
import com.skydive.mobileuse.core.model.ScreenObservation
import com.skydive.mobileuse.core.model.ServerConfig
import com.skydive.mobileuse.perception.TreeRichnessScorer
import com.skydive.mobileuse.safety.PromptSanitizer
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Laptop-as-Server [AgentBrain] targeting Ollama's native streaming `POST /api/chat` endpoint.
 * Zero API keys required; pairs with `adb reverse tcp:11434 tcp:11434` or a LAN base URL.
 */
class LaptopOllamaBrain(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val logger: (String) -> Unit = { Log.d(TAG, it) },
) : AgentBrain {

    private data class ChatMessageRecord(
        val role: String,
        val content: String,
        val images: List<String> = emptyList(),
    )

    private data class RawToolCall(
        val name: String,
        val arguments: JsonElement?,
        val callId: String?,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val turnMutex = Mutex()

    private val _events = MutableSharedFlow<BrainEvent>(extraBufferCapacity = 32)
    override val events: Flow<BrainEvent> = _events.asSharedFlow()

    private var activeConfig: BrainSessionConfig = BrainSessionConfig()
    private var sessionId: String? = null
    private var sessionActive: Boolean = false
    private var hasReceivedObservation: Boolean = false
    private var latestUserGoal: String? = null
    private val history = mutableListOf<ChatMessageRecord>()

    @Volatile
    private var activeCall: Call? = null

    override suspend fun startSession(config: BrainSessionConfig) {
        turnMutex.withLock {
            activeConfig = config
            sessionId = UUID.randomUUID().toString().take(8)
            sessionActive = true
            hasReceivedObservation = false
            latestUserGoal = null
            history.clear()

            val effectiveModel = config.modelId?.takeIf { it.isNotBlank() } ?: ServerConfig.DEFAULT_MODEL_ID
            logger(
                "startSession id=$sessionId model=$effectiveModel think=${config.thinkEnabled} vision=${config.visionModeEnabled}",
            )
            _events.emit(
                BrainEvent.SessionStarted(
                    sessionId = sessionId!!,
                    backendName = "LaptopOllama($effectiveModel)",
                ),
            )
            _events.emit(BrainEvent.StateChanged(BrainState.ACTIVE, "Connected to $effectiveModel"))
        }
    }

    override suspend fun sendObservation(observation: ScreenObservation) {
        executeTurn(observation = observation, userText = latestUserGoal)
    }

    override suspend fun sendUserText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return

        val shouldAutoRespond = turnMutex.withLock {
            latestUserGoal = trimmed
            hasReceivedObservation
        }

        if (shouldAutoRespond) {
            executeTurn(observation = null, userText = trimmed)
        } else {
            _events.emit(BrainEvent.StateChanged(BrainState.ACTIVE, "Goal queued; awaiting screen observation"))
        }
    }

    /**
     * One-shot convenience combining a user goal and screen observation into a single `/api/chat`
     * turn (used by the Phase 4 Benchmark card to avoid duplicate LLM calls).
     */
    suspend fun runTurn(
        userText: String,
        observation: ScreenObservation,
    ) {
        val trimmed = userText.trim()
        turnMutex.withLock {
            if (trimmed.isNotEmpty()) {
                latestUserGoal = trimmed
            }
        }
        executeTurn(observation = observation, userText = trimmed.ifEmpty { null })
    }

    override suspend fun stopSession() {
        activeCall?.cancel()
        activeCall = null
        turnMutex.withLock {
            sessionActive = false
            hasReceivedObservation = false
            latestUserGoal = null
            history.clear()
        }
        logger("stopSession")
        _events.emit(BrainEvent.StateChanged(BrainState.STOPPED, "Session stopped"))
        _events.emit(BrainEvent.SessionStopped("Stopped by caller"))
    }

    private suspend fun executeTurn(
        observation: ScreenObservation?,
        userText: String?,
    ) = turnMutex.withLock {
        if (!sessionActive) {
            _events.emit(BrainEvent.Error("Brain session is not active. Call startSession() first.", recoverable = true))
            return@withLock
        }

        val config = activeConfig
        val baseUrl = config.baseUrl?.takeIf { it.isNotBlank() } ?: ServerConfig.DEFAULT_OLLAMA_BASE_URL
        val modelId = config.modelId?.takeIf { it.isNotBlank() } ?: ServerConfig.DEFAULT_MODEL_ID
        val chatUrl = buildChatUrl(baseUrl).getOrElse { err ->
            _events.emit(BrainEvent.Error(err.message ?: "Invalid Ollama base URL.", recoverable = true))
            return@withLock
        }

        // Strip base64 images from previous turns to bound memory and prompt size.
        stripImagesFromHistory()

        val attachImage = observation != null && shouldAttachScreenshot(
            observation = observation,
            visionModeEnabled = config.visionModeEnabled,
            sparseNodeThreshold = config.sparseNodeThreshold,
        )
        val images = if (attachImage) {
            listOf(stripDataUrlPrefix(observation!!.screenshot!!.base64Payload!!))
        } else {
            emptyList()
        }

        if (observation != null) {
            hasReceivedObservation = true
        }

        val promptContent = buildUserPromptContent(
            userText = userText,
            observation = observation,
            onInjectionDetected = {
                logger("WARNING: Potential prompt injection neutralized inside <untrusted_screen_ui_data>")
            },
        )
        history += ChatMessageRecord(role = "user", content = promptContent, images = images)
        trimHistory()

        val systemPrompt = buildString {
            append(MobileUseToolSchema.DEFAULT_SYSTEM_INSTRUCTION)
            val extra = config.systemPrompt.trim()
            if (extra.isNotEmpty()) {
                append("\n\n").append(extra)
            }
        }

        val payload = buildRequestPayload(
            modelId = modelId,
            systemPrompt = systemPrompt,
            messages = history,
            thinkEnabled = config.thinkEnabled,
        )

        logger(
            "POST $chatUrl model=$modelId think=${config.thinkEnabled} image=$attachImage nodes=${observation?.nodes?.size ?: 0}",
        )

        val request = Request.Builder()
            .url(chatUrl)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/x-ndjson")
            .build()

        val nodeCount = observation?.nodes?.size ?: 0
        withContext(ioDispatcher) {
            streamChatTurn(
                request = request,
                chatUrl = chatUrl,
                usedImage = attachImage,
                thinkEnabled = config.thinkEnabled,
                nodeCount = nodeCount,
            )
        }
    }

    private suspend fun streamChatTurn(
        request: Request,
        chatUrl: HttpUrl,
        usedImage: Boolean,
        thinkEnabled: Boolean,
        nodeCount: Int,
    ) {
        val startNanos = System.nanoTime()
        var ttftMs: Long? = null
        val contentBuilder = StringBuilder()
        val toolCalls = mutableListOf<RawToolCall>()
        var promptEvalCount = 0
        var evalCount = 0
        var evalDurationNs = 0L

        val call = httpClient.newCall(request)
        activeCall = call
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string().orEmpty().take(300)
                    val msg = "Ollama HTTP ${response.code}: ${errorBody.ifBlank { response.message }}"
                    logger(msg)
                    _events.emit(BrainEvent.Error(msg, recoverable = true))
                    return
                }

                val source = response.body?.source() ?: run {
                    _events.emit(BrainEvent.Error("Empty response body from Ollama /api/chat.", recoverable = true))
                    return
                }

                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    val trimmedLine = line.trim()
                    if (trimmedLine.isEmpty()) continue

                    val chunk = try {
                        json.parseToJsonElement(trimmedLine).jsonObject
                    } catch (e: Exception) {
                        logger("Malformed NDJSON line skipped: ${trimmedLine.take(120)}")
                        _events.emit(
                            BrainEvent.Error(
                                message = "Malformed NDJSON chunk from Ollama: ${e.message ?: "parse error"}",
                                recoverable = true,
                            ),
                        )
                        continue
                    }

                    // Handle inline Ollama error JSON object.
                    val errorText = (chunk["error"] as? JsonPrimitive)?.contentOrNull
                    if (!errorText.isNullOrBlank()) {
                        _events.emit(BrainEvent.Error("Ollama error: $errorText", recoverable = true))
                        return
                    }

                    val messageObj = chunk["message"] as? JsonObject
                    val deltaContent = (messageObj?.get("content") as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val deltaThinking = (messageObj?.get("thinking") as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val rawCallsArray = messageObj?.get("tool_calls") as? JsonArray

                    if (ttftMs == null && (deltaContent.isNotEmpty() || deltaThinking.isNotEmpty() || !rawCallsArray.isNullOrEmpty())) {
                        ttftMs = elapsedMillisSince(startNanos)
                    }

                    if (deltaContent.isNotEmpty()) {
                        contentBuilder.append(deltaContent)
                        _events.emit(BrainEvent.AssistantMessage(text = deltaContent, isPartial = true))
                    }

                    rawCallsArray?.forEach { elem ->
                        val callObj = elem as? JsonObject ?: return@forEach
                        val fnObj = callObj["function"] as? JsonObject ?: return@forEach
                        val name = (fnObj["name"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
                        val args = fnObj["arguments"]
                        val id = (callObj["id"] as? JsonPrimitive)?.contentOrNull
                        toolCalls += RawToolCall(name = name, arguments = args, callId = id)
                    }

                    val isDone = (chunk["done"] as? JsonPrimitive)?.booleanOrNull == true
                    if (isDone) {
                        promptEvalCount = (chunk["prompt_eval_count"] as? JsonPrimitive)?.intOrNull ?: promptEvalCount
                        evalCount = (chunk["eval_count"] as? JsonPrimitive)?.intOrNull ?: evalCount
                        evalDurationNs = (chunk["eval_duration"] as? JsonPrimitive)?.longOrNull ?: evalDurationNs
                        break
                    }
                }
            }

            val totalMs = elapsedMillisSince(startNanos).coerceAtLeast(0L)
            val effectiveTtftMs = (ttftMs ?: totalMs).coerceIn(0L, totalMs)
            val tokPerSec = computeEvalTokPerSec(evalCount, evalDurationNs, totalMs)
            val fullContent = contentBuilder.toString().trim()

            if (fullContent.isNotEmpty()) {
                _events.emit(BrainEvent.AssistantMessage(text = fullContent, isPartial = false))
                history += ChatMessageRecord(role = "assistant", content = fullContent)
                trimHistory()
            }

            emitParsedToolCallOrFallback(toolCalls = toolCalls, content = fullContent)

            val telemetry = BrainEvent.TurnTelemetry(
                ttftMs = effectiveTtftMs,
                totalMs = totalMs,
                evalTokPerSec = tokPerSec,
                promptEvalCount = promptEvalCount,
                evalCount = evalCount,
                usedImage = usedImage,
                thinkEnabled = thinkEnabled,
                nodeCount = nodeCount,
            )
            logger(
                "Telemetry ttft=${telemetry.ttftMs}ms total=${telemetry.totalMs}ms tok/s=${"%.1f".format(telemetry.evalTokPerSec)} promptTok=$promptEvalCount evalTok=$evalCount img=$usedImage think=$thinkEnabled",
            )
            _events.emit(telemetry)
        } catch (_: CancellationException) {
            logger("Ollama stream cancelled")
        } catch (e: ConnectException) {
            val hint = if (chatUrl.host == "127.0.0.1" || chatUrl.host == "localhost") {
                " Run `adb reverse tcp:${chatUrl.port} tcp:${chatUrl.port}` and check Ollama."
            } else {
                ""
            }
            _events.emit(BrainEvent.Error("Connection refused at ${chatUrl.host}:${chatUrl.port}.$hint", recoverable = true))
        } catch (_: SocketTimeoutException) {
            _events.emit(BrainEvent.Error("Timed out waiting for Ollama at ${chatUrl.host}:${chatUrl.port}.", recoverable = true))
        } catch (_: UnknownHostException) {
            _events.emit(BrainEvent.Error("Unknown host: ${chatUrl.host}.", recoverable = true))
        } catch (e: IOException) {
            if (call.isCanceled()) {
                logger("Ollama HTTP call canceled by stopSession")
            } else {
                _events.emit(BrainEvent.Error("Network error calling Ollama: ${e.message ?: "IO error"}", recoverable = true))
            }
        } catch (e: Exception) {
            _events.emit(BrainEvent.Error("Unexpected Ollama error: ${e.message ?: "error"}", recoverable = true))
        } finally {
            if (activeCall === call) {
                activeCall = null
            }
        }
    }

    private suspend fun emitParsedToolCallOrFallback(
        toolCalls: List<RawToolCall>,
        content: String,
    ) {
        if (toolCalls.isNotEmpty()) {
            if (toolCalls.size > 1) {
                logger("Model returned ${toolCalls.size} tool calls; keeping only the first to enforce 1 call/turn")
            }
            val first = toolCalls.first()
            when (val parsed = MobileUseToolSchema.parseToolCall(first.name, first.arguments, first.callId)) {
                is ToolParseResult.Parsed -> {
                    if (content.isEmpty()) {
                        history += ChatMessageRecord(role = "assistant", content = "[Called tool: ${parsed.toolName}]")
                        trimHistory()
                    }
                    logger("Proposed action: ${parsed.action}")
                    _events.emit(
                        BrainEvent.ActionProposed(
                            action = parsed.action,
                            callId = parsed.callId,
                            rationale = content.takeIf { it.isNotBlank() },
                        ),
                    )
                }
                is ToolParseResult.Invalid -> {
                    logger("Malformed tool call: ${parsed.reason} snippet=${parsed.rawSnippet}")
                    _events.emit(BrainEvent.Error(parsed.reason, recoverable = true))
                }
            }
            return
        }

        // Defensive secondary parse if the model emitted raw JSON inside `message.content`.
        when (val fallback = MobileUseToolSchema.parseContentFallbackToolCall(content)) {
            is ToolParseResult.Parsed -> {
                logger("Parsed tool call via content JSON fallback: ${fallback.action}")
                _events.emit(
                    BrainEvent.ActionProposed(
                        action = fallback.action,
                        callId = fallback.callId,
                        rationale = null,
                    ),
                )
            }
            is ToolParseResult.Invalid -> {
                logger("Fallback tool JSON invalid: ${fallback.reason}")
                _events.emit(BrainEvent.Error(fallback.reason, recoverable = true))
            }
            null -> {
                logger("No tool call returned by model")
                _events.emit(
                    BrainEvent.Error(
                        message = "Model returned no tool call for this turn.",
                        recoverable = true,
                    ),
                )
            }
        }
    }

    private fun buildRequestPayload(
        modelId: String,
        systemPrompt: String,
        messages: List<ChatMessageRecord>,
        thinkEnabled: Boolean,
    ): JsonObject = buildJsonObject {
        put("model", modelId)
        put("stream", true)
        put("think", thinkEnabled)
        put("keep_alive", KEEP_ALIVE)
        put(
            "options",
            buildJsonObject {
                put("temperature", 0.1)
            },
        )
        put("tools", MobileUseToolSchema.buildToolsJson())
        put(
            "messages",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("role", "system")
                        put("content", systemPrompt)
                    },
                )
                messages.forEach { msg ->
                    add(
                        buildJsonObject {
                            put("role", msg.role)
                            put("content", msg.content)
                            if (msg.images.isNotEmpty()) {
                                put(
                                    "images",
                                    buildJsonArray {
                                        msg.images.forEach { add(JsonPrimitive(it)) }
                                    },
                                )
                            }
                        },
                    )
                }
            },
        )
    }

    private fun stripImagesFromHistory() {
        for (i in history.indices) {
            if (history[i].images.isNotEmpty()) {
                history[i] = history[i].copy(images = emptyList())
            }
        }
    }

    private fun trimHistory() {
        while (history.size > MAX_HISTORY_MESSAGES) {
            history.removeAt(0)
        }
    }

    private fun elapsedMillisSince(startNanos: Long): Long =
        ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(0L)

    companion object {
        private const val TAG = "LocalServerBrain"
        private const val KEEP_ALIVE = "15m"
        private const val MAX_HISTORY_MESSAGES = 10
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .build()

        fun buildChatUrl(rawBaseUrl: String): Result<HttpUrl> {
            val trimmed = rawBaseUrl.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("Base URL cannot be empty."))
            }
            val parsed = trimmed.toHttpUrlOrNull()
                ?: return Result.failure(
                    IllegalArgumentException("Enter a valid http:// or https:// URL (e.g., http://127.0.0.1:11434)."),
                )
            val segments = parsed.pathSegments.toMutableList()
            while (segments.isNotEmpty() && segments.last().isEmpty()) {
                segments.removeAt(segments.lastIndex)
            }
            if (segments.isNotEmpty() && segments.last().equals("v1", ignoreCase = true)) {
                segments.removeAt(segments.lastIndex)
            }
            val builder = parsed.newBuilder()
                .encodedPath("/")
                .query(null)
                .fragment(null)
            for (segment in segments) {
                builder.addPathSegment(segment)
            }
            builder.addPathSegment("api")
            builder.addPathSegment("chat")
            return Result.success(builder.build())
        }

        fun shouldAttachScreenshot(
            observation: ScreenObservation,
            visionModeEnabled: Boolean,
            sparseNodeThreshold: Int = TreeRichnessScorer.DEFAULT_RICH_CLICKABLE_MIN,
        ): Boolean {
            if (observation.isContentSecureOrHidden) return false
            val base64 = observation.screenshot?.base64Payload?.takeIf { it.isNotBlank() } ?: return false
            return visionModeEnabled ||
                observation.perceptionLevel == TreeRichnessScorer.LEVEL_1_VISUAL_SOM ||
                TreeRichnessScorer.treeRichnessScore(observation, sparseNodeThreshold) == TreeRichnessScorer.LEVEL_1_VISUAL_SOM
        }

        fun stripDataUrlPrefix(rawBase64: String): String {
            val trimmed = rawBase64.trim()
            if (trimmed.startsWith("data:", ignoreCase = true)) {
                val commaIdx = trimmed.indexOf(',')
                if (commaIdx in 0 until trimmed.lastIndex) {
                    return trimmed.substring(commaIdx + 1).trim()
                }
            }
            return trimmed
        }

        fun buildUserPromptContent(
            userText: String?,
            observation: ScreenObservation?,
            onInjectionDetected: () -> Unit = {},
        ): String = buildString {
            val goal = userText?.trim()
            if (!goal.isNullOrEmpty()) {
                append("User goal: ").append(goal)
            } else {
                append("Determine the single next best UI action for the current screen.")
            }
            if (observation != null) {
                val rawTree = UiTreePruner.formatObservationForLog(observation)
                if (PromptSanitizer.detectSuspiciousInjection(rawTree)) {
                    onInjectionDetected()
                }
                append("\n\n")
                append(PromptSanitizer.wrapUntrustedUiData(rawTree))
            }
        }

        internal fun computeEvalTokPerSec(
            evalCount: Int,
            evalDurationNs: Long,
            totalMs: Long,
        ): Double = when {
            evalCount > 0 && evalDurationNs > 0L ->
                evalCount.toDouble() / (evalDurationNs.toDouble() / 1_000_000_000.0)
            evalCount > 0 && totalMs > 0L ->
                evalCount.toDouble() / (totalMs.toDouble() / 1000.0)
            else -> 0.0
        }
    }
}
