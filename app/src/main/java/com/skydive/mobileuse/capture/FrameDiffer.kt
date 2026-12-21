package com.skydive.mobileuse.capture

import kotlin.math.abs

/**
 * Pure-Kotlin 16x16 luma diffing and <= 1 FPS rate limiter.
 * Decides whether a captured frame should be JPEG-encoded and emitted as a transition or keyframe.
 */
class FrameDiffer(
    val gridSize: Int = DEFAULT_GRID_SIZE,
    val minEmitIntervalMs: Long = DEFAULT_MIN_EMIT_INTERVAL_MS,
    val diffThreshold: Float = DEFAULT_DIFF_THRESHOLD,
    val keyframeIntervalMs: Long = DEFAULT_KEYFRAME_INTERVAL_MS,
) {
    private var lastEmittedLuma: IntArray? = null
    private var lastEmitTimestampMs: Long = 0L

    fun evaluate(
        currentLuma: IntArray,
        timestampMs: Long,
        isSecureOrHidden: Boolean = false,
        forceEmit: Boolean = false,
    ): FrameDiffDecision {
        if (isSecureOrHidden) {
            return FrameDiffDecision(
                shouldEmit = false,
                reason = FrameEmitReason.SKIP_SECURE_HIDDEN,
                diffScore = 0f,
            )
        }

        val previous = lastEmittedLuma
        if (previous == null) {
            lastEmittedLuma = currentLuma.copyOf()
            lastEmitTimestampMs = timestampMs
            return FrameDiffDecision(
                shouldEmit = true,
                reason = FrameEmitReason.FIRST_FRAME,
                diffScore = 1f,
            )
        }

        val elapsedMs = (timestampMs - lastEmitTimestampMs).coerceAtLeast(0L)
        val diffScore = computeDiffScore(previous, currentLuma)

        if (elapsedMs < minEmitIntervalMs) {
            return FrameDiffDecision(
                shouldEmit = false,
                reason = FrameEmitReason.SKIP_RATE_LIMITED,
                diffScore = diffScore,
            )
        }

        return when {
            forceEmit -> {
                commitFrame(currentLuma, timestampMs)
                FrameDiffDecision(
                    shouldEmit = true,
                    reason = FrameEmitReason.FORCED_AFTER_RESUME,
                    diffScore = diffScore,
                )
            }
            diffScore >= diffThreshold -> {
                commitFrame(currentLuma, timestampMs)
                FrameDiffDecision(
                    shouldEmit = true,
                    reason = FrameEmitReason.TRANSITION,
                    diffScore = diffScore,
                )
            }
            elapsedMs >= keyframeIntervalMs -> {
                commitFrame(currentLuma, timestampMs)
                FrameDiffDecision(
                    shouldEmit = true,
                    reason = FrameEmitReason.KEYFRAME,
                    diffScore = diffScore,
                )
            }
            else -> FrameDiffDecision(
                shouldEmit = false,
                reason = FrameEmitReason.SKIP_UNCHANGED,
                diffScore = diffScore,
            )
        }
    }

    fun reset() {
        lastEmittedLuma = null
        lastEmitTimestampMs = 0L
    }

    private fun commitFrame(luma: IntArray, timestampMs: Long) {
        lastEmittedLuma = luma.copyOf()
        lastEmitTimestampMs = timestampMs
    }

    companion object {
        const val DEFAULT_GRID_SIZE = 16
        const val DEFAULT_MIN_EMIT_INTERVAL_MS = 1000L
        const val DEFAULT_DIFF_THRESHOLD = 0.04f
        const val DEFAULT_KEYFRAME_INTERVAL_MS = 5000L

        /**
         * Integer ITU-R BT.601 luma approximation in 0..255.
         */
        fun rgbToLuma(r: Int, g: Int, b: Int): Int =
            ((77 * (r and 0xFF) + 150 * (g and 0xFF) + 29 * (b and 0xFF)) shr 8).coerceIn(0, 255)

        fun computeLumaGrid(
            width: Int,
            height: Int,
            gridSize: Int = DEFAULT_GRID_SIZE,
            sampleLuma: (x: Int, y: Int) -> Int,
        ): IntArray {
            if (width <= 0 || height <= 0 || gridSize <= 0) {
                return IntArray(0)
            }
            val grid = IntArray(gridSize * gridSize)
            var idx = 0
            for (row in 0 until gridSize) {
                val y = (((row * 2 + 1) * height) / (gridSize * 2)).coerceIn(0, height - 1)
                for (col in 0 until gridSize) {
                    val x = (((col * 2 + 1) * width) / (gridSize * 2)).coerceIn(0, width - 1)
                    grid[idx++] = sampleLuma(x, y).coerceIn(0, 255)
                }
            }
            return grid
        }

        fun extractLumaFromRgbaBytes(
            bytes: ByteArray,
            width: Int,
            height: Int,
            rowStride: Int,
            pixelStride: Int,
            gridSize: Int = DEFAULT_GRID_SIZE,
        ): IntArray {
            if (pixelStride < 3 || rowStride <= 0) return IntArray(0)
            return computeLumaGrid(width, height, gridSize) { x, y ->
                val offset = y * rowStride + x * pixelStride
                if (offset + 2 >= bytes.size) {
                    0
                } else {
                    rgbToLuma(
                        r = bytes[offset].toInt() and 0xFF,
                        g = bytes[offset + 1].toInt() and 0xFF,
                        b = bytes[offset + 2].toInt() and 0xFF,
                    )
                }
            }
        }

        fun computeDiffScore(previous: IntArray, current: IntArray): Float {
            if (previous.isEmpty() || current.isEmpty() || previous.size != current.size) {
                return 1f
            }
            var totalAbsDiff = 0L
            for (i in previous.indices) {
                totalAbsDiff += abs(previous[i] - current[i])
            }
            val maxPossible = previous.size * 255.0
            return (totalAbsDiff.toDouble() / maxPossible).toFloat().coerceIn(0f, 1f)
        }
    }
}
