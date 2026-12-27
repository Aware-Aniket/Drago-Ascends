package com.drago.ascends.brain.cloud

import android.util.Log
import com.drago.ascends.brain.AgentBrain
import com.drago.ascends.brain.BrainEvent
import com.drago.ascends.brain.BrainSessionConfig
import com.drago.ascends.brain.BrainState
import com.drago.ascends.brain.laptop.LaptopOllamaBrain
import com.drago.ascends.brain.laptop.MobileUseToolSchema
import com.drago.ascends.brain.laptop.ToolParseResult
import com.drago.ascends.core.model.CloudApiPreset
import com.drago.ascends.core.model.ScreenObservation
import com.drago.ascends.core.network.ModelEndpoint
import com.drago.ascends.safety.CredentialRedactor
import java.io.IOException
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
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Optional OpenAI-compatible Cloud [AgentBrain] (`POST {baseUrl}/chat/completions`).
 * Reuses [MobileUseToolSchema] (9 tools + tutor/action instruction),
 * [LaptopOllamaBrain.buildUserPromptContent] (PromptSanitizer), and screenshot gating rules.
 *
 * Security: API keys are kept transiently in memory only and scrubbed from all logs & error events.
 */
class CloudOpenAiBrain(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val logger: (String) -> Unit = { Log.d(TAG, it) },
) : AgentBrain {

    private data class CloudMessageRecord(
        val role: String,
        val text: String,
        val imageDataUrl: String? = null,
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
    private var sessionActive = false
    private var hasReceivedObservation = false
    private var latestUserGoal: String? = null
    private val history = mutableListOf<CloudMessageRecord>()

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

            val effectiveModel = scrubApiKey(config.modelId?.takeIf { it.isNotBlank() } ?: CloudApiPreset.DEFAULT.defaultModel, config.apiKey)
            logger("startSession id=$sessionId vision=${config.visionModeEnabled} hasKey=${!config.apiKey.isNullOrBlank()}")
            _events.emit(
                BrainEvent.SessionStarted(
                    sessionId = sessionId!!,
                    backendName = "CloudAPI($effectiveModel)",
                ),
            )
            _events.emit(BrainEvent.StateChanged(BrainState.ACTIVE, "Cloud API ready ($effectiveModel)"))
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
        }
    }

    suspend fun runTurn(
        userText: String,
        observation: ScreenObservation,
    ) {
        val trimmed = userText.trim()
        turnMutex.withLock {
            if (trimmed.isNotEmpty()) latestUserGoal = trimmed
        }
        executeTurn(observation = observation, userText = trimmed.ifEmpty { null })
    }

    override suspend fun stopSession() {
        activeCall?.cancel()
        activeCall = null
        turnMutex.withLock {
            sessionActive = false
            activeConfig = BrainSessionConfig()
            hasReceivedObservation = false
            latestUserGoal = null
            history.clear()
        }
        logger("stopSession")
        _events.emit(BrainEvent.StateChanged(BrainState.STOPPED, "Cloud API session stopped"))
        _events.emit(BrainEvent.SessionStopped("Stopped by caller"))
    }

    /**
     * Lightweight connectivity & credential probe for the Diagnostics "Test API" button.
     * Never exposes the API key in return strings or logs.
     */
    suspend fun testConnection(
        baseUrl: String,
        modelId: String,
        apiKey: String,
    ): Result<String> = withContext(ioDispatcher) {
        val cleanKey = apiKey.trim()
        keyError(cleanKey)?.let {
            return@withContext Result.failure(IllegalArgumentException(it))
        }
        val url = buildChatCompletionsUrl(baseUrl).getOrElse { err ->
            return@withContext Result.failure(err)
        }
        val model = modelId.trim().ifEmpty { CloudApiPreset.DEFAULT.defaultModel }
        val payload = buildJsonObject {
            put("model", model)
            put("stream", false)
            put("max_tokens", 16)
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("content", "Reply with OK.")
                        },
                    )
                },
            )
        }
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val startNanos = System.nanoTime()
        try {
            httpClient.newCall(request).execute().use { response ->
                val elapsedMs = elapsedMillisSince(startNanos)
                if (response.isSuccessful) {
                    // Login pages and generic HTTP 200 responses are not usable chat endpoints.
                    val hasCompletion = runCatching {
                        val root = json.parseToJsonElement(response.peekBody(65_536).string()).jsonObject
                        val first = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
                        first?.get("message") is JsonObject
                    }.getOrDefault(false)
                    if (hasCompletion) {
                        Result.success(scrubApiKey("Connected · ${elapsedMs} ms · HTTP ${response.code} ($model)", cleanKey))
                    } else {
                        Result.failure(IllegalStateException("Unexpected response. Check the provider URL and model ID."))
                    }
                } else {
                    Result.failure(IllegalStateException(httpError(response.code)))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(scrubApiKey(e.message ?: e.javaClass.simpleName, cleanKey)))
        }
    }

    private suspend fun executeTurn(
        observation: ScreenObservation?,
        userText: String?,
    ) = turnMutex.withLock {
        if (!sessionActive) {
            _events.emit(BrainEvent.Error("Cloud API session is not active. Call startSession() first.", recoverable = true))
            return@withLock
        }

        val config = activeConfig
        val apiKey = config.apiKey?.trim().orEmpty()
        keyError(apiKey)?.let {
            _events.emit(BrainEvent.Error(it, recoverable = true))
            return@withLock
        }

        val baseUrl = config.baseUrl ?: CloudApiPreset.DEFAULT.baseUrl
        val modelId = config.modelId?.takeIf { it.isNotBlank() } ?: CloudApiPreset.DEFAULT.defaultModel
        val url = buildChatCompletionsUrl(baseUrl).getOrElse { err ->
            _events.emit(BrainEvent.Error(scrubApiKey(err.message ?: "Invalid API base URL.", apiKey), recoverable = true))
            return@withLock
        }

        // Strip previous images from history so only the current step can carry screenshot data.
        stripImagesFromHistory()

        val attachImage = observation != null && LaptopOllamaBrain.shouldAttachScreenshot(
            observation = observation,
            visionModeEnabled = config.visionModeEnabled,
            sparseNodeThreshold = config.sparseNodeThreshold,
        )
        val imageDataUrl = if (attachImage) {
            val raw = observation!!.screenshot!!.base64Payload!!
            val stripped = LaptopOllamaBrain.stripDataUrlPrefix(raw)
            val mime = observation.screenshot.mimeType.ifBlank { "image/jpeg" }
            "data:$mime;base64,$stripped"
        } else {
            null
        }

        if (observation != null) hasReceivedObservation = true

        val promptContent = LaptopOllamaBrain.buildUserPromptContent(
            userText = userText,
            observation = observation,
            onInjectionDetected = {
                logger("WARNING: Potential prompt injection neutralized inside <untrusted_screen_ui_data>")
            },
        )
        history += CloudMessageRecord(role = "user", text = promptContent, imageDataUrl = imageDataUrl)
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
        )
        logger("Cloud request image=$attachImage nodes=${observation?.nodes?.size ?: 0}")

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json, text/event-stream")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val nodeCount = observation?.nodes?.size ?: 0
        withContext(ioDispatcher) {
            executeHttpTurn(
                request = request,
                apiKey = apiKey,
                usedImage = attachImage,
                nodeCount = nodeCount,
            )
        }
    }

    private suspend fun executeHttpTurn(
        request: Request,
        apiKey: String,
        usedImage: Boolean,
        nodeCount: Int,
    ) {
        val startNanos = System.nanoTime()
        var ttftMs: Long? = null
        val contentBuilder = StringBuilder()
        val toolCalls = mutableListOf<RawToolCall>()
        var promptTokens = 0
        var completionTokens = 0

        val call = httpClient.newCall(request)
        activeCall = call
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val safeMsg = httpError(response.code)
                    logger(safeMsg)
                    _events.emit(BrainEvent.Error(safeMsg, recoverable = true))
                    return
                }

                val body = response.body ?: run {
                    _events.emit(BrainEvent.Error("Empty response body from Cloud API.", recoverable = true))
                    return
                }
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (contentType.contains("text/event-stream")) {
                    val source = body.source()
                    val partialCalls = mutableMapOf<Int, Triple<String?, StringBuilder, StringBuilder>>()
                    var complete = false
                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data.isEmpty()) continue
                        if (data == "[DONE]") {
                            complete = true
                            break
                        }

                        val chunk = try {
                            json.parseToJsonElement(data).jsonObject
                        } catch (_: Exception) {
                            _events.emit(BrainEvent.Error("Malformed response from the cloud provider."))
                            return
                        }
                        if (chunk["error"] is JsonObject) {
                            _events.emit(BrainEvent.Error("The provider interrupted the response. Please try again."))
                            return
                        }
                        if (ttftMs == null) ttftMs = elapsedMillisSince(startNanos)

                        val usage = chunk["usage"] as? JsonObject
                        if (usage != null) {
                            promptTokens = (usage["prompt_tokens"] as? JsonPrimitive)?.intOrNull ?: promptTokens
                            completionTokens = (usage["completion_tokens"] as? JsonPrimitive)?.intOrNull ?: completionTokens
                        }

                        val choices = chunk["choices"] as? JsonArray ?: continue
                        val choice = choices.firstOrNull() as? JsonObject ?: continue
                        val finish = (choice["finish_reason"] as? JsonPrimitive)?.contentOrNull
                        if (finish != null) {
                            if (finish !in COMPLETE_FINISH_REASONS) {
                                _events.emit(BrainEvent.Error("The provider stopped before completing the response."))
                                return
                            }
                            complete = true
                        }
                        val delta = choice["delta"] as? JsonObject ?: continue
                        val deltaContent = (delta["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        if (deltaContent.isNotEmpty()) {
                            contentBuilder.append(deltaContent)
                            _events.emit(BrainEvent.AssistantMessage(text = deltaContent, isPartial = true))
                        }

                        val deltaToolCalls = delta["tool_calls"] as? JsonArray
                        deltaToolCalls?.forEach { elem ->
                            val obj = elem as? JsonObject ?: return@forEach
                            val idx = (obj["index"] as? JsonPrimitive)?.intOrNull ?: 0
                            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull
                            val fn = obj["function"] as? JsonObject
                            val namePart = (fn?.get("name") as? JsonPrimitive)?.contentOrNull.orEmpty()
                            val argsPart = (fn?.get("arguments") as? JsonPrimitive)?.contentOrNull.orEmpty()
                            val entry = partialCalls.getOrPut(idx) { Triple(id, StringBuilder(), StringBuilder()) }
                            if (namePart.isNotEmpty()) entry.second.append(namePart)
                            if (argsPart.isNotEmpty()) entry.third.append(argsPart)
                            if (id != null && entry.first == null) {
                                partialCalls[idx] = Triple(id, entry.second, entry.third)
                            }
                        }
                    }
                    if (!complete) {
                        _events.emit(BrainEvent.Error("Cloud response ended early. Please try again."))
                        return
                    }
                    partialCalls.toSortedMap().values.forEach { (id, nameBuf, argsBuf) ->
                        val name = nameBuf.toString().trim()
                        if (name.isNotEmpty()) {
                            toolCalls += RawToolCall(
                                name = name,
                                arguments = JsonPrimitive(argsBuf.toString()),
                                callId = id,
                            )
                        }
                    }
                } else {
                    val rawText = body.string()
                    ttftMs = elapsedMillisSince(startNanos)
                    val root = json.parseToJsonElement(rawText).jsonObject
                    val usage = root["usage"] as? JsonObject
                    if (usage != null) {
                        promptTokens = (usage["prompt_tokens"] as? JsonPrimitive)?.intOrNull ?: 0
                        completionTokens = (usage["completion_tokens"] as? JsonPrimitive)?.intOrNull ?: 0
                    }
                    val firstChoice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
                    val finish = (firstChoice?.get("finish_reason") as? JsonPrimitive)?.contentOrNull
                    if (finish != null && finish !in COMPLETE_FINISH_REASONS) {
                        _events.emit(BrainEvent.Error("The provider stopped before completing the response."))
                        return
                    }
                    val msgObj = firstChoice?.get("message") as? JsonObject
                    val textContent = (msgObj?.get("content") as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (textContent.isNotEmpty()) {
                        contentBuilder.append(textContent)
                    }
                    val rawCalls = msgObj?.get("tool_calls") as? JsonArray
                    rawCalls?.forEach { elem ->
                        val callObj = elem as? JsonObject ?: return@forEach
                        val fn = callObj["function"] as? JsonObject ?: return@forEach
                        val name = (fn["name"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
                        val args = fn["arguments"]
                        val id = (callObj["id"] as? JsonPrimitive)?.contentOrNull
                        toolCalls += RawToolCall(name = name, arguments = args, callId = id)
                    }
                }
            }

            val totalMs = elapsedMillisSince(startNanos).coerceAtLeast(0L)
            val effectiveTtftMs = (ttftMs ?: totalMs).coerceIn(0L, totalMs)
            val tokPerSec = if (completionTokens > 0 && totalMs > 0L) {
                completionTokens.toDouble() / (totalMs.toDouble() / 1000.0)
            } else {
                0.0
            }
            val fullContent = contentBuilder.toString().trim()
            if (fullContent.isNotEmpty()) {
                _events.emit(BrainEvent.AssistantMessage(text = fullContent, isPartial = false))
                history += CloudMessageRecord(role = "assistant", text = fullContent)
                trimHistory()
            }

            emitParsedToolCallOrFallback(toolCalls = toolCalls, content = fullContent)

            val telemetry = BrainEvent.TurnTelemetry(
                ttftMs = effectiveTtftMs,
                totalMs = totalMs,
                evalTokPerSec = tokPerSec,
                promptEvalCount = promptTokens,
                evalCount = completionTokens,
                usedImage = usedImage,
                thinkEnabled = false,
                nodeCount = nodeCount,
            )
            logger("Cloud telemetry ttft=${telemetry.ttftMs}ms total=${telemetry.totalMs}ms promptTok=$promptTokens outTok=$completionTokens img=$usedImage")
            _events.emit(telemetry)
        } catch (e: CancellationException) {
            throw e
        } catch (_: SocketTimeoutException) {
            _events.emit(BrainEvent.Error("Timed out waiting for Cloud API.", recoverable = true))
        } catch (_: UnknownHostException) {
            _events.emit(BrainEvent.Error("Unknown Cloud API host.", recoverable = true))
        } catch (e: IOException) {
            if (call.isCanceled()) {
                logger("Cloud API HTTP call canceled by stopSession")
            } else {
                val safeMsg = scrubApiKey("Cloud API network error: ${e.message ?: "IO error"}", apiKey)
                _events.emit(BrainEvent.Error(safeMsg, recoverable = true))
            }
        } catch (_: Exception) {
            _events.emit(BrainEvent.Error("Unexpected provider response. Check the base URL and model ID."))
        } finally {
            if (activeCall === call) activeCall = null
        }
    }

    private suspend fun emitParsedToolCallOrFallback(
        toolCalls: List<RawToolCall>,
        content: String,
    ) {
        if (toolCalls.isNotEmpty()) {
            val first = toolCalls.first()
            when (val parsed = MobileUseToolSchema.parseToolCall(first.name, first.arguments, first.callId)) {
                is ToolParseResult.Parsed -> {
                    if (content.isEmpty()) {
                        history += CloudMessageRecord(role = "assistant", text = "[Called tool: ${parsed.toolName}]")
                        trimHistory()
                    }
                    logger("Proposed tool: ${parsed.toolName}")
                    _events.emit(
                        BrainEvent.ActionProposed(
                            action = parsed.action,
                            callId = parsed.callId,
                            rationale = content.takeIf { it.isNotBlank() },
                        ),
                    )
                }
                is ToolParseResult.Invalid -> {
                    logger("Malformed cloud tool call")
                    _events.emit(BrainEvent.Error(scrubApiKey(parsed.reason, activeConfig.apiKey), recoverable = true))
                }
            }
            return
        }

        when (val fallback = MobileUseToolSchema.parseContentFallbackToolCall(content)) {
            is ToolParseResult.Parsed -> {
                _events.emit(
                    BrainEvent.ActionProposed(
                        action = fallback.action,
                        callId = fallback.callId,
                        rationale = null,
                    ),
                )
            }
            is ToolParseResult.Invalid -> {
                _events.emit(BrainEvent.Error(scrubApiKey(fallback.reason, activeConfig.apiKey), recoverable = true))
            }
            null -> {
                _events.emit(
                    BrainEvent.Error(
                        message = "Cloud model returned no tool call for this turn.",
                        recoverable = true,
                    ),
                )
            }
        }
    }

    private fun buildRequestPayload(
        modelId: String,
        systemPrompt: String,
        messages: List<CloudMessageRecord>,
    ): JsonObject = buildJsonObject {
        put("model", modelId)
        put("stream", false)
        put("temperature", 0.1)
        put("tool_choice", "auto")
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
                            if (msg.imageDataUrl != null) {
                                put(
                                    "content",
                                    buildJsonArray {
                                        add(
                                            buildJsonObject {
                                                put("type", "text")
                                                put("text", msg.text)
                                            },
                                        )
                                        add(
                                            buildJsonObject {
                                                put("type", "image_url")
                                                put(
                                                    "image_url",
                                                    buildJsonObject {
                                                        put("url", msg.imageDataUrl)
                                                    },
                                                )
                                            },
                                        )
                                    },
                                )
                            } else {
                                put("content", msg.text)
                            }
                        },
                    )
                }
            },
        )
    }

    private fun stripImagesFromHistory() {
        for (i in history.indices) {
            if (history[i].imageDataUrl != null) {
                history[i] = history[i].copy(imageDataUrl = null)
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
        private const val MAX_HISTORY_MESSAGES = 10
        private val COMPLETE_FINISH_REASONS = setOf("stop", "tool_calls", "function_call")
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun keyError(key: String): String? = when {
            key.isBlank() -> "Add a key in Settings → AI connection → Cloud API."
            key.any { it !in '!'..'~' } -> "Enter the API key without spaces, line breaks or a Bearer prefix."
            else -> null
        }

        // Never echo provider error bodies. They can contain credentials, prompts and screen text.
        private fun httpError(code: Int): String {
            val hint = when (code) {
                in 300..399 -> "Redirect blocked. Enter the provider's final URL."
                401, 403 -> "Check your API key and model access."
                400, 404, 422 -> "Check the base URL, model ID and tool support."
                429 -> "Check your quota or wait before trying again."
                in 500..599 -> "The provider is unavailable. Try again shortly."
                else -> "The provider rejected the request."
            }
            return "Cloud API HTTP $code. $hint"
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .build()

        fun buildChatCompletionsUrl(rawBaseUrl: String): Result<HttpUrl> = ModelEndpoint.cloudChat(rawBaseUrl)

        fun scrubApiKey(message: String, apiKey: String?): String =
            CredentialRedactor.redact(message, marker = "[REDACTED_KEY]", apiKey = apiKey)
    }
}
