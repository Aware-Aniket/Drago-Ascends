package com.drago.ascends

import com.drago.ascends.orchestrator.TraceEntry
import com.drago.ascends.orchestrator.TraceLogger
import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TraceLoggerTest {

    @Test
    fun scrubsActionAndDetailBeforeTruncationAndHonorsOneFileLimit() {
        val dir = Files.createTempDirectory("drago_trace_limit").toFile()
        try {
            val logger = TraceLogger(dir, maxFilesToKeep = 1)
            repeat(2) { index ->
                val file = logger.startSession("id$index")
                logger.append(
                    TraceEntry(
                        tsMs = 1L, sessionId = "id$index", step = 1, eventType = "ACTION_PROPOSED",
                        actionSummary = "Tap node 1 AQ.private-secret.foo_bar",
                        detail = "x".repeat(300) + " gsk_private-secret-" + "A".repeat(60),
                    ),
                )
                val json = Json.parseToJsonElement(file.readText()).jsonObject
                assertFalse(json.toString().contains("private-secret"))
                assertTrue(json["actionSummary"].toString().contains("[REDACTED_SECRET]"))
                assertTrue(json["detail"].toString().contains("[REDACTED_SECRET]"))
            }
            assertEquals(1, logger.listRecentTraceFiles().size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rawGoalsAndCompletionsAreOmittedFromMetadata() {
        val dir = Files.createTempDirectory("drago_trace_privacy").toFile()
        try {
            val logger = TraceLogger(dir)
            val file = logger.startSession("s1")
            listOf("GOAL_RECEIVED", "COMMAND_QUEUED", "STEERING", "SESSION_END").forEach { type ->
                logger.append(TraceEntry(1, "s1", 0, type, detail = "Done: my private note"))
            }
            logger.append(TraceEntry(2, "s1", 1, "ACTION_PROPOSED", actionSummary = "Done: my private note"))
            assertEquals(5, file.readLines().size)
            assertFalse(file.readText().contains("private note"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun writesValidJsonlRedactsInlineDataUrlsAndPrunesOldTraces() {
        val tempDir: File = Files.createTempDirectory("drago_ascends_traces_test").toFile()
        try {
            val logger = TraceLogger(tracesDir = tempDir, maxFilesToKeep = 3)
            val file = logger.startSession("abc12345", nowMs = 1_700_000_000_000L)
            logger.append(
                TraceEntry(
                    tsMs = 1_700_000_000_100L,
                    sessionId = "abc12345",
                    step = 1,
                    eventType = "OBSERVATION_META",
                    state = "OBSERVING",
                    packageName = "com.android.settings",
                    nodeCount = 8,
                    imageAttached = true,
                    imageSizeBytes = 32000,
                    detail = "safe note data:image/jpeg;base64,/9j/4AAQSkZJRg== end",
                ),
            )
            logger.append(
                TraceEntry(
                    tsMs = 1_700_000_000_200L,
                    sessionId = "abc12345",
                    step = 1,
                    eventType = "TELEMETRY",
                    ttftMs = 180L,
                    totalMs = 640L,
                    evalTokPerSec = 42.5,
                ),
            )

            val lines = file.readLines()
            assertEquals(2, lines.size)
            val firstObj = Json.parseToJsonElement(lines[0]).jsonObject
            val detail = (firstObj["detail"] as JsonPrimitive).content
            assertFalse(detail.contains("/9j/4AAQ"))
            assertTrue(detail.contains("[REDACTED_IMAGE_DATA]"))
            assertEquals(32000, (firstObj["imageSizeBytes"] as JsonPrimitive).content.toInt())

            // Create 4 more files to verify pruning keeps at most 3 files.
            repeat(4) { idx ->
                Thread.sleep(15)
                val f = logger.startSession("s$idx", nowMs = 1_700_000_001_000L + idx * 1000L)
                logger.append(TraceEntry(tsMs = 1000L + idx, sessionId = "s$idx", step = 0, eventType = "SESSION_START"))
                assertTrue(f.exists())
            }
            val remaining = logger.listRecentTraceFiles(limit = 20)
            assertTrue("Expected <= 3 trace files, found ${remaining.size}", remaining.size <= 3)

            val cleared = logger.clearAllTraces()
            assertEquals(remaining.size, cleared)
            assertTrue(logger.listRecentTraceFiles().isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
