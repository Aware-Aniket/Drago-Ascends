package com.skydive.mobileuse.core.network

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface OllamaPingResult {
    data class Success(
        val url: String,
        val latencyMs: Long,
        val models: List<String>,
        val targetModel: String,
        val targetModelFound: Boolean,
    ) : OllamaPingResult

    data class Failure(
        val url: String?,
        val message: String,
        val httpCode: Int? = null,
    ) : OllamaPingResult
}

@Serializable
internal data class OllamaTagsResponse(
    val models: List<OllamaModelTag> = emptyList(),
)

@Serializable
internal data class OllamaModelTag(
    val name: String = "",
    @SerialName("model")
    val model: String? = null,
)

/**
 * Lightweight Phase 0 connectivity probe against Ollama's GET /api/tags endpoint.
 * Does NOT perform model inference or call /v1/chat/completions.
 */
class OllamaHealthClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun pingTags(
        baseUrl: String,
        expectedModelId: String,
    ): OllamaPingResult = withContext(ioDispatcher) {
        val tagsUrl = buildTagsUrl(baseUrl).getOrElse { error ->
            return@withContext OllamaPingResult.Failure(
                url = null,
                message = error.message ?: "Invalid base URL.",
            )
        }

        val request = Request.Builder()
            .url(tagsUrl)
            .get()
            .header("Accept", "application/json")
            .build()

        val startNanos = System.nanoTime()
        try {
            httpClient.newCall(request).execute().use { response ->
                val latencyMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(0L)
                val body = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    return@withContext OllamaPingResult.Failure(
                        url = tagsUrl.toString(),
                        message = "HTTP ${response.code}: ${response.message.ifBlank { "Request failed" }}",
                        httpCode = response.code,
                    )
                }

                parseTagsResponse(
                    body = body,
                    url = tagsUrl.toString(),
                    latencyMs = latencyMs,
                    targetModel = expectedModelId,
                )
            }
        } catch (e: ConnectException) {
            val hint = if (tagsUrl.host == "127.0.0.1" || tagsUrl.host == "localhost") {
                " Run `adb reverse tcp:${tagsUrl.port} tcp:${tagsUrl.port}` and verify Ollama is running."
            } else {
                " Check laptop IP, port ${tagsUrl.port}, and firewall rules."
            }
            OllamaPingResult.Failure(
                url = tagsUrl.toString(),
                message = "Connection refused at ${tagsUrl.host}:${tagsUrl.port}.$hint",
            )
        } catch (e: SocketTimeoutException) {
            OllamaPingResult.Failure(
                url = tagsUrl.toString(),
                message = "Timed out waiting for ${tagsUrl.host}:${tagsUrl.port}.",
            )
        } catch (e: UnknownHostException) {
            OllamaPingResult.Failure(
                url = tagsUrl.toString(),
                message = "Unknown host: ${tagsUrl.host}.",
            )
        } catch (e: SSLException) {
            OllamaPingResult.Failure(
                url = tagsUrl.toString(),
                message = "TLS error connecting to ${tagsUrl.host}: ${e.message ?: "handshake failed"}",
            )
        } catch (e: Exception) {
            OllamaPingResult.Failure(
                url = tagsUrl.toString(),
                message = e.message ?: "Unexpected error while pinging Ollama.",
            )
        }
    }

    internal fun parseTagsResponse(
        body: String,
        url: String,
        latencyMs: Long,
        targetModel: String,
    ): OllamaPingResult {
        return try {
            val parsed = json.decodeFromString(OllamaTagsResponse.serializer(), body)
            val modelNames = parsed.models
                .map { tag -> tag.name.ifBlank { tag.model.orEmpty() }.trim() }
                .filter { it.isNotEmpty() }
            val trimmedTarget = targetModel.trim()
            OllamaPingResult.Success(
                url = url,
                latencyMs = latencyMs,
                models = modelNames,
                targetModel = trimmedTarget,
                targetModelFound = isTargetModelPresent(modelNames, trimmedTarget),
            )
        } catch (e: Exception) {
            OllamaPingResult.Failure(
                url = url,
                message = "Invalid JSON returned from /api/tags: ${e.message ?: "parse error"}",
            )
        }
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()

        /**
         * Normalizes a user-supplied Ollama base URL (with or without trailing `/` or `/v1`)
         * into the corresponding `/api/tags` endpoint URL.
         */
        fun buildTagsUrl(rawBaseUrl: String): Result<HttpUrl> {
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
            builder.addPathSegment("tags")

            return Result.success(builder.build())
        }

        internal fun isTargetModelPresent(models: List<String>, targetModel: String): Boolean {
            if (targetModel.isBlank()) return false
            val hasExplicitTag = targetModel.contains(':')
            return models.any { candidate ->
                candidate.equals(targetModel, ignoreCase = true) ||
                    (!hasExplicitTag && candidate.equals("$targetModel:latest", ignoreCase = true))
            }
        }
    }
}
