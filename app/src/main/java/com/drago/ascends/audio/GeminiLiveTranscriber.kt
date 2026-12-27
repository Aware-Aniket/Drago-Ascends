package com.drago.ascends.audio

import com.drago.ascends.core.network.ModelEndpoint
import com.drago.ascends.safety.CredentialRedactor
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

/**
 * OkHttp WebSocket client targeting Gemini Live Transcription (`BidiGenerateContent`)
 * so Cloud STT uses the dedicated Live API quota bucket instead of colliding with
 * `gemini-3.5-flash-lite` Brain requests (HTTP 429).
 *
 * Security guarantees:
 * - Sends the API key strictly in the `x-goog-api-key` upgrade header (NEVER in the URL).
 * - Never logs the API key, raw PCM bytes, or base64 payloads.
 * - Never returns provider error bodies or follows redirects with a credential header.
 */
class GeminiLiveTranscriber(
    private val wsUrl: String = DEFAULT_WS_URL,
    httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val utteranceTimeoutMs: Long = DEFAULT_UTTERANCE_TIMEOUT_MS,
    private val base64Encoder: (ByteArray) -> String = { Base64.getEncoder().encodeToString(it) },
) {
    private val httpClient = httpClient.newBuilder().followRedirects(false).build()
    class LiveTranscriptionException(
        message: String,
        val httpCode: Int? = null,
        val fallbackEligible: Boolean = false,
    ) : IllegalStateException(message)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val stateLock = Any()

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var activeCancelFlag: AtomicBoolean? = null

    fun cancelActive() {
        val socket: WebSocket?
        val flag: AtomicBoolean?
        synchronized(stateLock) {
            socket = activeSocket
            flag = activeCancelFlag
            activeSocket = null
            activeCancelFlag = null
        }
        flag?.set(true)
        socket?.cancel()
    }

    suspend fun transcribePcm(
        pcmSamples: ShortArray,
        apiKey: String,
        modelId: String = DEFAULT_MODEL_ID,
    ): Result<String> {
        if (pcmSamples.isEmpty()) return Result.success("")
        return transcribePcmBytes(
            pcmBytes = shortsToPcmBytes(pcmSamples),
            apiKey = apiKey,
            modelId = modelId,
        )
    }

    suspend fun transcribePcmBytes(
        pcmBytes: ByteArray,
        apiKey: String,
        modelId: String = DEFAULT_MODEL_ID,
    ): Result<String> = withContext(ioDispatcher) {
        val cleanKey = apiKey.trim()
        GeminiAudioTranscriber.keyError(cleanKey)?.let {
            return@withContext Result.failure(LiveTranscriptionException(it))
        }
        if (pcmBytes.isEmpty()) {
            return@withContext Result.success("")
        }

        val cleanModel = normalizeModelId(modelId)
        val url = ModelEndpoint.gemini(wsUrl, webSocket = true)
            ?: return@withContext Result.failure(LiveTranscriptionException("Invalid Gemini Live endpoint."))
        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", cleanKey)
            .build()

        val resultDeferred = CompletableDeferred<Result<String>>()
        val cancelled = AtomicBoolean(false)
        val audioSent = AtomicBoolean(false)
        val segmentsLock = Any()
        val transcriptSegments = mutableListOf<String>()

        fun assembleTranscript(): Result<String> {
            val joined = synchronized(segmentsLock) {
                transcriptSegments.joinToString(" ")
            }
            if (joined.contains(cleanKey) || CredentialRedactor.containsSecret(joined)) {
                return Result.failure(LiveTranscriptionException("Sensitive voice content withheld."))
            }
            return Result.success(GeminiAudioTranscriber.cleanTranscript(joined))
        }

        fun hasTranscript(): Boolean = synchronized(segmentsLock) {
            transcriptSegments.isNotEmpty()
        }

        fun finish(result: Result<String>, socket: WebSocket?, closeCode: Int = WS_NORMAL_CLOSE, closeReason: String = "Done") {
            if (resultDeferred.complete(result)) {
                try {
                    if (closeCode == WS_CANCEL_CLOSE) {
                        socket?.cancel()
                    } else {
                        socket?.close(closeCode, closeReason)
                    }
                } catch (_: Exception) {
                    // Best-effort close.
                }
            }
        }

        fun sendBufferedAudio(socket: WebSocket) {
            if (!audioSent.compareAndSet(false, true)) return
            var offset = 0
            while (offset < pcmBytes.size) {
                if (cancelled.get()) return
                val end = (offset + CHUNK_BYTES).coerceAtMost(pcmBytes.size)
                val chunk = pcmBytes.copyOfRange(offset, end)
                val payload = buildAudioChunkMessage(base64Encoder(chunk))
                if (!socket.send(payload)) {
                    finish(
                        Result.failure(
                            LiveTranscriptionException(
                                message = "Live STT connection closed while streaming audio.",
                                fallbackEligible = !hasTranscript(),
                            ),
                        ),
                        socket = socket,
                        closeCode = WS_CANCEL_CLOSE,
                    )
                    return
                }
                offset = end
            }
            if (!socket.send(buildAudioStreamEndMessage())) {
                finish(
                    Result.failure(
                        LiveTranscriptionException(
                            message = "Live STT connection closed before audioStreamEnd.",
                            fallbackEligible = !hasTranscript(),
                        ),
                    ),
                    socket = socket,
                    closeCode = WS_CANCEL_CLOSE,
                )
            }
        }

        fun handleJsonFrame(socket: WebSocket, rawText: String) {
            if (rawText.isBlank() || cancelled.get()) return
            val root = try {
                json.parseToJsonElement(rawText).jsonObject
            } catch (_: Exception) {
                return
            }

            if (root.containsKey("error")) {
                val errObj = root["error"] as? JsonObject
                val code = (errObj?.get("code") as? JsonPrimitive)?.intOrNull
                val status = (errObj?.get("status") as? JsonPrimitive)?.contentOrNull.orEmpty()
                val isRateOrAuth = code == 429 || code == 401 || code == 403 ||
                    status.equals("RESOURCE_EXHAUSTED", ignoreCase = true) ||
                    status.equals("UNAUTHENTICATED", ignoreCase = true) ||
                    status.equals("PERMISSION_DENIED", ignoreCase = true)
                val isUnsupported = code == 404 || code == 400 || code == 501 ||
                    status.equals("NOT_FOUND", ignoreCase = true) ||
                    status.equals("UNIMPLEMENTED", ignoreCase = true)
                finish(
                    Result.failure(
                        LiveTranscriptionException(
                            message = if (code != null) "Gemini Live STT error ($code)." else "Gemini Live STT error.",
                            httpCode = code,
                            fallbackEligible = !isRateOrAuth && isUnsupported,
                        ),
                    ),
                    socket = socket,
                )
                return
            }

            if (root.containsKey("setupComplete")) {
                sendBufferedAudio(socket)
            }

            val serverContent = root["serverContent"] as? JsonObject ?: return
            val transcription = serverContent["inputTranscription"] as? JsonObject
            val inputText = (transcription?.get("text") as? JsonPrimitive)?.contentOrNull?.trim()
            if (!inputText.isNullOrEmpty()) {
                synchronized(segmentsLock) {
                    transcriptSegments.add(inputText)
                }
            }

            val generationComplete = (serverContent["generationComplete"] as? JsonPrimitive)?.booleanOrNull == true
            val turnComplete = (serverContent["turnComplete"] as? JsonPrimitive)?.booleanOrNull == true
            if (audioSent.get() && (generationComplete || turnComplete)) {
                finish(assembleTranscript(), socket = socket)
            }
        }

        fun handleClosed(code: Int, reason: String) {
            if (resultDeferred.isCompleted) return
            val result: Result<String> = when {
                cancelled.get() -> Result.failure(CancellationException("Live transcription cancelled"))
                audioSent.get() && code == WS_NORMAL_CLOSE -> assembleTranscript()
                else -> Result.failure(
                    LiveTranscriptionException(
                        "Gemini Live STT closed (code=$code).",
                        fallbackEligible = !hasTranscript() && isCloseFallbackEligible(code, reason),
                    ),
                )
            }
            finish(result, socket = null)
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (cancelled.get()) {
                    webSocket.cancel()
                    return
                }
                if (!webSocket.send(buildSetupMessage(cleanModel))) {
                    finish(
                        Result.failure(
                            LiveTranscriptionException(
                                message = "Failed to send Live STT setup frame.",
                                fallbackEligible = true,
                            ),
                        ),
                        socket = webSocket,
                        closeCode = WS_CANCEL_CLOSE,
                    )
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleJsonFrame(webSocket, text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                // BidiGenerateContent often delivers UTF-8 JSON inside binary frames.
                handleJsonFrame(webSocket, bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                try {
                    webSocket.close(WS_NORMAL_CLOSE, null)
                } catch (_: Exception) {
                    // Best-effort close handshake.
                }
                handleClosed(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                handleClosed(code, reason)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (resultDeferred.isCompleted) return
                if (cancelled.get() || t is CancellationException) {
                    finish(Result.failure(CancellationException("Live transcription cancelled")), socket = null)
                    return
                }
                val httpCode = response?.code
                val errText = mapFailure(httpCode, t, audioSent.get())
                val fallbackEligible = when (httpCode) {
                    429, 401, 403 -> false
                    404, 400, 501 -> true
                    null -> t !is UnknownHostException && t !is SocketTimeoutException && !audioSent.get()
                    else -> false
                }
                finish(
                    Result.failure(
                        LiveTranscriptionException(
                            message = errText,
                            httpCode = httpCode,
                            fallbackEligible = fallbackEligible,
                        ),
                    ),
                    socket = null,
                )
            }
        }

        val socket = httpClient.newWebSocket(request, listener)
        synchronized(stateLock) {
            activeSocket = socket
            activeCancelFlag = cancelled
        }

        try {
            val outcome = withTimeoutOrNull(utteranceTimeoutMs) {
                resultDeferred.await()
            }
            if (outcome != null) {
                outcome
            } else {
                cancelled.set(true)
                socket.cancel()
                // A partial transcript is not a complete device command.
                Result.failure(LiveTranscriptionException("Gemini Live STT timed out."))
            }
        } catch (ce: CancellationException) {
            cancelled.set(true)
            socket.cancel()
            throw ce
        } finally {
            synchronized(stateLock) {
                if (activeSocket === socket) {
                    activeSocket = null
                    activeCancelFlag = null
                }
            }
        }
    }

    private fun mapFailure(
        httpCode: Int?,
        t: Throwable,
        audioWasSent: Boolean,
    ): String {
        return when (httpCode) {
            401, 403 -> "Invalid or unauthorized Gemini API key (HTTP $httpCode)."
            404 -> "Gemini Live STT model unavailable (HTTP 404)."
            429 -> "Gemini Live STT rate-limited (HTTP 429). Wait a moment or switch to Local Vosk."
            503 -> "Gemini Live STT temporarily unavailable (HTTP 503). Retry or switch to Local Vosk."
            null -> when {
                t is UnknownHostException -> "Offline — check internet connection or switch to Local Vosk."
                t is SocketTimeoutException -> "Gemini Live STT timed out."
                audioWasSent -> "Live STT stream interrupted."
                else -> "Live STT connection failed."
            }
            else -> "Gemini Live STT HTTP $httpCode"
        }
    }

    private fun isCloseFallbackEligible(code: Int, reason: String): Boolean {
        val lower = reason.lowercase()
        val isRateOrAuth = lower.contains("429") ||
            lower.contains("quota") ||
            lower.contains("resource_exhausted") ||
            lower.contains("api key") ||
            lower.contains("unauthorized") ||
            lower.contains("unauthenticated") ||
            lower.contains("permission")
        if (isRateOrAuth) return false
        return code == 1003 || code == 1007 || code == 1008 || code == 1011
    }

    companion object {
        const val DEFAULT_WS_URL =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        const val DEFAULT_MODEL_ID = VoiceState.CLOUD_STT_LIVE_MODEL_ID
        const val DEFAULT_LANGUAGE_CODE = "en-US"
        const val PCM_MIME_TYPE = "audio/pcm;rate=16000"
        const val CHUNK_BYTES = 3200 // 100 ms of 16 kHz mono 16-bit PCM
        const val DEFAULT_UTTERANCE_TIMEOUT_MS = 15_000L

        private const val WS_NORMAL_CLOSE = 1000
        private const val WS_CANCEL_CLOSE = -1

        fun shouldUseLiveWs(modelId: String): Boolean =
            modelId.contains("transcribe", ignoreCase = true)

        fun normalizeModelId(modelId: String): String =
            modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL_ID }

        fun buildSetupMessage(
            modelId: String,
            languageCode: String = DEFAULT_LANGUAGE_CODE,
        ): String = buildJsonObject {
            put(
                "setup",
                buildJsonObject {
                    put("model", "models/${normalizeModelId(modelId)}")
                    put(
                        "generationConfig",
                        buildJsonObject {
                            put(
                                "responseModalities",
                                buildJsonArray {
                                    add(kotlinx.serialization.json.JsonPrimitive("TEXT"))
                                },
                            )
                        },
                    )
                    put(
                        "inputAudioTranscription",
                        buildJsonObject {
                            put(
                                "languageCodes",
                                buildJsonArray {
                                    add(kotlinx.serialization.json.JsonPrimitive(languageCode))
                                },
                            )
                        },
                    )
                },
            )
        }.toString()

        fun buildAudioChunkMessage(pcmBase64: String): String = buildJsonObject {
            put(
                "realtimeInput",
                buildJsonObject {
                    put(
                        "audio",
                        buildJsonObject {
                            put("mimeType", PCM_MIME_TYPE)
                            put("data", pcmBase64)
                        },
                    )
                },
            )
        }.toString()

        fun buildAudioStreamEndMessage(): String = buildJsonObject {
            put(
                "realtimeInput",
                buildJsonObject {
                    put("audioStreamEnd", true)
                },
            )
        }.toString()

        fun shortsToPcmBytes(samples: ShortArray): ByteArray {
            val buffer = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (sample in samples) {
                buffer.putShort(sample)
            }
            return buffer.array()
        }

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
