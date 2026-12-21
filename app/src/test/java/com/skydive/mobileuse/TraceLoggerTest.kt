package com.skydive.mobileuse

import com.skydive.mobileuse.orchestrator.TraceEntry
import com.skydive.mobileuse.orchestrator.TraceLogger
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
    fun writesValidJsonlRedactsInlineDataUrlsAndPrunesOldTraces() {
        val tempDir: File = Files.createTempDirectory("skydive_traces_test").toFile()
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
