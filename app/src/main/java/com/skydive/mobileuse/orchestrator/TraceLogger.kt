package com.skydive.mobileuse.orchestrator

import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class TraceEntry(
    val tsMs: Long,
    val sessionId: String,
    val step: Int,
    val eventType: String,
    val state: String? = null,
    val packageName: String? = null,
    val nodeCount: Int? = null,
    val keyboardVisible: Boolean? = null,
    val imageAttached: Boolean? = null,
    val imageSizeBytes: Int? = null,
    val actionSummary: String? = null,
    val safetyVerdict: String? = null,
    val safetyRuleId: String? = null,
    val executionMethod: String? = null,
    val ttftMs: Long? = null,
    val totalMs: Long? = null,
    val evalTokPerSec: Double? = null,
    val detail: String? = null,
)

/**
 * Local JSONL metadata-only trace writer stored under `context.filesDir/traces/`.
 * Never writes raw images, base64 payloads, raw audio, or password contents.
 */
class TraceLogger(
    private val tracesDir: File,
    private val maxFilesToKeep: Int = DEFAULT_MAX_FILES,
) {
    private val json = Json { encodeDefaults = false }
    private var currentFile: File? = null
    private var eventsWritten = 0

    @Synchronized
    fun startSession(sessionId: String, nowMs: Long = System.currentTimeMillis()): File {
        if (!tracesDir.exists()) {
            tracesDir.mkdirs()
        }
        pruneOldTraces(maxFiles = (maxFilesToKeep - 1).coerceAtLeast(0))

        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(nowMs))
        val file = File(tracesDir, "trace-$stamp-$sessionId.jsonl")
        currentFile = file
        eventsWritten = 0
        return file
    }

    @Synchronized
    fun append(entry: TraceEntry): Int {
        val file = currentFile ?: return eventsWritten
        val safeEntry = entry.copy(detail = entry.detail?.let(::scrubSecretsAndMedia))
        val line = json.encodeToString(TraceEntry.serializer(), safeEntry)
        FileWriter(file, true).use { writer ->
            writer.append(line).append('\n')
            writer.flush()
        }
        eventsWritten += 1
        return eventsWritten
    }

    @Synchronized
    fun currentTraceFile(): File? = currentFile

    @Synchronized
    fun currentEventCount(): Int = eventsWritten

    @Synchronized
    fun listRecentTraceFiles(limit: Int = 5): List<File> {
        if (!tracesDir.exists()) return emptyList()
        return tracesDir
            .listFiles { f -> f.isFile && f.extension.equals("jsonl", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.take(limit.coerceAtLeast(1))
            .orEmpty()
    }

    @Synchronized
    fun readTracePreview(file: File, maxLines: Int = 40): String {
        if (!file.exists()) return "(trace file not found)"
        return try {
            val lines = file.readLines()
            val tail = if (lines.size > maxLines) lines.takeLast(maxLines) else lines
            val header = if (lines.size > maxLines) {
                "... showing last $maxLines of ${lines.size} events\n"
            } else {
                ""
            }
            header + tail.joinToString("\n")
        } catch (e: Exception) {
            "(failed to read trace: ${e.message})"
        }
    }

    @Synchronized
    fun pruneOldTraces(maxFiles: Int = maxFilesToKeep) {
        if (!tracesDir.exists()) return
        val files = tracesDir
            .listFiles { f -> f.isFile && f.extension.equals("jsonl", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        if (files.size <= maxFiles) return
        files.drop(maxFiles).forEach { oldFile ->
            if (oldFile != currentFile) {
                oldFile.delete()
            }
        }
    }

    @Synchronized
    fun clearAllTraces(): Int {
        if (!tracesDir.exists()) return 0
        var deleted = 0
        tracesDir
            .listFiles { f -> f.isFile && f.extension.equals("jsonl", ignoreCase = true) }
            ?.forEach { file ->
                if (file.delete()) deleted += 1
            }
        currentFile = null
        eventsWritten = 0
        return deleted
    }

    companion object {
        const val DEFAULT_MAX_FILES = 20

        // ICU-safe regexes (zero unescaped braces).
        private val DATA_URL_REGEX = Regex(
            "data:image/[^\\s\"']+;base64,[A-Za-z0-9+/=]+",
            RegexOption.IGNORE_CASE,
        )
        private val BEARER_TOKEN_REGEX = Regex(
            "Bearer\\s+\\S+",
            RegexOption.IGNORE_CASE,
        )
        private val API_KEY_TOKEN_REGEX = Regex(
            "\\b(sk-[A-Za-z0-9_\\-]+|AIza[A-Za-z0-9_\\-]+|gsk_[A-Za-z0-9_\\-]+)\\b",
        )

        fun scrubSecretsAndMedia(input: String): String {
            var scrubbed = DATA_URL_REGEX.replace(input) { "[REDACTED_IMAGE_DATA]" }
            scrubbed = BEARER_TOKEN_REGEX.replace(scrubbed) { "Bearer [REDACTED_SECRET]" }
            scrubbed = API_KEY_TOKEN_REGEX.replace(scrubbed) { "[REDACTED_SECRET]" }
            return if (scrubbed.length > 320) scrubbed.take(319) + "…" else scrubbed
        }
    }
}
