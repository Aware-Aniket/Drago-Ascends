package com.drago.ascends.audio

import com.drago.ascends.core.network.ModelEndpoint
import com.drago.ascends.safety.CredentialRedactor
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * OkHttp 4 transcriber targeting Gemini `generateContent` with `inlineData` (`audio/wav`).
 *
 * Security guarantees:
 * - Sends the key strictly in the `x-goog-api-key` HTTP header (NEVER in the URL query string).
 * - Never logs the API key, raw PCM bytes, or base64 WAV payloads.
 * - Never returns provider error bodies or follows redirects with a credential header.
 * - All Regex patterns are Android-ICU-safe (no unescaped `{` or `}`).
 */
class GeminiAudioTranscriber(
    private val baseUrl: String = DEFAULT_BASE_URL,
    httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val base64Encoder: (ByteArray) -> String = { Base64.getEncoder().encodeToString(it) },
) {
    private val httpClient = httpClient.newBuilder().followRedirects(false).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile
    private var activeCall: Call? = null

    fun cancelActive() {
        activeCall?.cancel()
        activeCall = null
    }

    suspend fun transcribeWav(
        wavBytes: ByteArray,
        apiKey: String,
        modelId: String = DEFAULT_MODEL_ID,
    ): Result<String> = withContext(ioDispatcher) {
        val cleanKey = apiKey.trim()
        keyError(cleanKey)?.let {
            return@withContext Result.failure(IllegalStateException(it))
        }
        if (wavBytes.size <= PcmWavEncoder.HEADER_SIZE_BYTES) {
            return@withContext Result.success("")
        }

        val cleanModel = modelId.trim().ifEmpty { DEFAULT_MODEL_ID }
        val url = buildGenerateContentUrl(baseUrl, cleanModel).getOrElse {
            return@withContext Result.failure(IllegalStateException("Invalid Gemini voice endpoint or model ID."))
        }

        val audioBase64 = base64Encoder(wavBytes)
        val bodyJson = buildJsonObject {
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put(
                                "parts",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("text", TRANSCRIBE_PROMPT)
                                        },
                                    )
                                    add(
                                        buildJsonObject {
                                            put(
                                                "inlineData",
                                                buildJsonObject {
                                                    put("mimeType", "audio/wav")
                                                    put("data", audioBase64)
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("temperature", 0.0)
                },
            )
        }

        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", cleanKey)
            .header("Accept", "application/json")
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val call = httpClient.newCall(request)
        activeCall = call
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException(mapHttpError(response.code)))
                }
                val transcript = parseCandidateTranscript(response.body?.string().orEmpty())
                if (transcript.contains(cleanKey) || CredentialRedactor.containsSecret(transcript)) {
                    return@withContext Result.failure(IllegalStateException("Sensitive voice content withheld."))
                }
                Result.success(transcript)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: UnknownHostException) {
            Result.failure(IllegalStateException("Offline — check internet connection or switch to Local Vosk."))
        } catch (_: SocketTimeoutException) {
            Result.failure(IllegalStateException("API voice transcription timed out."))
        } catch (_: IOException) {
            if (call.isCanceled()) {
                Result.failure(CancellationException("Transcription cancelled"))
            } else {
                Result.failure(IllegalStateException("The Gemini voice connection failed."))
            }
        } catch (_: Exception) {
            Result.failure(IllegalStateException("Gemini voice transcription failed."))
        } finally {
            if (activeCall === call) {
                activeCall = null
            }
        }
    }

    internal fun parseCandidateTranscript(rawJson: String): String {
        if (rawJson.isBlank()) return ""
        return try {
            val root = json.parseToJsonElement(rawJson).jsonObject
            val candidates = root["candidates"]?.jsonArray ?: return ""
            val first = candidates.firstOrNull()?.jsonObject ?: return ""
            val parts = first["content"]?.jsonObject?.get("parts")?.jsonArray ?: return ""
            val combined = buildString {
                for (part in parts) {
                    val text = part.jsonObject["text"]?.jsonPrimitive?.contentOrNull
                    if (!text.isNullOrEmpty()) {
                        if (isNotEmpty()) append(' ')
                        append(text)
                    }
                }
            }
            cleanTranscript(combined)
        } catch (_: Exception) {
            ""
        }
    }

    private fun mapHttpError(code: Int): String {
        return when (code) {
            in 300..399 -> "Gemini STT redirect blocked (HTTP $code)."
            401, 403 -> "Invalid or unauthorized Gemini API key (HTTP $code)."
            429 -> "Gemini STT rate-limited (HTTP 429). Wait a moment or switch to Local Vosk."
            503 -> "Gemini STT temporarily unavailable (HTTP 503). Retry or switch to Local Vosk."
            else -> "Gemini STT request failed (HTTP $code)."
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com"
        const val DEFAULT_MODEL_ID = VoiceState.DEFAULT_REST_CLOUD_STT_MODEL_ID
        const val MISSING_KEY_MESSAGE = "Add a Gemini key in Settings → AI connection → Cloud API or switch to Local Vosk."
        const val TRANSCRIBE_PROMPT =
            "Transcribe only a clear, direct English device-control command addressed to the phone assistant, in plain text. Return an empty string for silence, background noise, music, TV/video audio, side conversations, non-English chatter, or muffled/unintelligible speech. No quotes, no explanations."

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val MODEL_ID = Regex("[A-Za-z0-9][A-Za-z0-9_.-]*")

        internal fun keyError(key: String): String? = when {
            key.isEmpty() -> MISSING_KEY_MESSAGE
            key.any { it !in '!'..'~' } -> "Enter a Gemini key without spaces or line breaks."
            else -> null
        }

        fun buildGenerateContentUrl(baseUrl: String, modelId: String): Result<String> {
            val base = baseUrl.trim().trimEnd('/').ifEmpty { DEFAULT_BASE_URL }
            val parsed = ModelEndpoint.gemini(base)
                ?: return Result.failure(IllegalArgumentException("Invalid Gemini STT base URL."))
            val normalizedModel = modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL_ID }
            if (!MODEL_ID.matches(normalizedModel) || CredentialRedactor.containsSecret(normalizedModel)) {
                return Result.failure(IllegalArgumentException("Invalid Gemini voice model ID."))
            }
            val built = parsed.newBuilder()
                .addPathSegment("v1beta")
                .addPathSegment("models")
                .addPathSegment("$normalizedModel:generateContent")
                .build()
            return Result.success(built.toString())
        }

        fun cleanTranscript(raw: String): String {
            var s = raw.trim()
            while (s.length >= 2) {
                val first = s.first()
                val last = s.last()
                val matchingQuote = (first == '"' && last == '"') ||
                    (first == '\'' && last == '\'') ||
                    (first == '`' && last == '`')
                if (matchingQuote) {
                    s = s.substring(1, s.length - 1).trim()
                } else {
                    break
                }
            }
            return s
        }

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()
    }
}
