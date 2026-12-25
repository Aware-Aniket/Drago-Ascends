package com.skydive.mobileuse.capture

import kotlin.math.abs

/**
 * Pure-Kotlin 16x16 luma diffing, overlay-rect masking, fast black-frame detection,
 * 64-bit dHash, 160x160 ROI sampling, and <= 1 FPS rate limiting.
 */
class FrameDiffer(
    val gridSize: Int = DEFAULT_GRID_SIZE,
    val minEmitIntervalMs: Long = DEFAULT_MIN_EMIT_INTERVAL_MS,
    val diffThreshold: Float = DEFAULT_DIFF_THRESHOLD,
    val keyframeIntervalMs: Long = DEFAULT_KEYFRAME_INTERVAL_MS,
    val blackLumaMax: Int = DEFAULT_BLACK_LUMA_MAX,
    val blackFractionThreshold: Float = DEFAULT_BLACK_FRACTION_THRESHOLD,
) {
    private var lastEmittedLuma: IntArray? = null
    private var lastEmitTimestampMs: Long = 0L

    fun evaluate(
        currentLuma: IntArray,
        timestampMs: Long,
        isSecureOrHidden: Boolean = false,
        forceEmit: Boolean = false,
        excludedMask: BooleanArray? = null,
    ): FrameDiffDecision {
        if (isSecureOrHidden) {
            return FrameDiffDecision(
                shouldEmit = false,
                reason = FrameEmitReason.SKIP_SECURE_HIDDEN,
                diffScore = 0f,
            )
        }

        if (isBlackFrame(currentLuma, excludedMask, blackLumaMax, blackFractionThreshold)) {
            return FrameDiffDecision(
                shouldEmit = false,
                reason = FrameEmitReason.SKIP_BLACK_FRAME,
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
        val diffScore = computeDiffScore(previous, currentLuma, excludedMask)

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
        const val DEFAULT_BLACK_LUMA_MAX = 2
        const val DEFAULT_BLACK_FRACTION_THRESHOLD = 0.60f
        const val DEFAULT_ROI_SIZE_PX = 160
        const val DEFAULT_ROI_GRID_SIZE = 8
        const val DHASH_WIDTH = 9
        const val DHASH_HEIGHT = 8

        /**
         * Integer ITU-R BT.601 luma approximation in 0..255.
         */
        fun rgbToLuma(r: Int, g: Int, b: Int): Int =
            ((77 * (r and 0xFF) + 150 * (g and 0xFF) + 29 * (b and 0xFF)) shr 8).coerceIn(0, 255)

        fun buildExclusionMask(
            gridSize: Int,
            excludedRects: List<NormalizedRect>,
        ): BooleanArray? {
            if (gridSize <= 0 || excludedRects.isEmpty()) return null
            val mask = BooleanArray(gridSize * gridSize)
            var anyExcluded = false
            var idx = 0
            for (row in 0 until gridSize) {
                val normY = ((row + 0.5f) / gridSize.toFloat()) * 1000f
                for (col in 0 until gridSize) {
                    val normX = ((col + 0.5f) / gridSize.toFloat()) * 1000f
                    val excluded = excludedRects.any { rect -> rect.containsNormalized(normX, normY) }
                    mask[idx++] = excluded
                    if (excluded) anyExcluded = true
                }
            }
            return if (anyExcluded) mask else null
        }

        fun isBlackFrame(
            lumaGrid: IntArray,
            excludedMask: BooleanArray? = null,
            darkLumaMax: Int = DEFAULT_BLACK_LUMA_MAX,
            fractionThreshold: Float = DEFAULT_BLACK_FRACTION_THRESHOLD,
        ): Boolean {
            if (lumaGrid.isEmpty()) return false
            val useMask = excludedMask != null && excludedMask.size == lumaGrid.size
            var activeCount = 0
            var darkCount = 0
            for (i in lumaGrid.indices) {
                if (useMask && excludedMask!![i]) continue
                activeCount += 1
                if (lumaGrid[i] < darkLumaMax) {
                    darkCount += 1
                }
            }
            if (activeCount == 0) return false
            return (darkCount.toFloat() / activeCount.toFloat()) > fractionThreshold
        }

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

        fun computeRectLumaGrid(
            width: Int,
            height: Int,
            gridCols: Int,
            gridRows: Int,
            sampleLuma: (x: Int, y: Int) -> Int,
        ): IntArray {
            if (width <= 0 || height <= 0 || gridCols <= 0 || gridRows <= 0) {
                return IntArray(0)
            }
            val grid = IntArray(gridCols * gridRows)
            var idx = 0
            for (row in 0 until gridRows) {
                val y = (((row * 2 + 1) * height) / (gridRows * 2)).coerceIn(0, height - 1)
                for (col in 0 until gridCols) {
                    val x = (((col * 2 + 1) * width) / (gridCols * 2)).coerceIn(0, width - 1)
                    grid[idx++] = sampleLuma(x, y).coerceIn(0, 255)
                }
            }
            return grid
        }

        fun computeRoiLumaGrid(
            width: Int,
            height: Int,
            centerNormX: Float,
            centerNormY: Float,
            roiSizePx: Int = DEFAULT_ROI_SIZE_PX,
            gridSize: Int = DEFAULT_ROI_GRID_SIZE,
            sampleLuma: (x: Int, y: Int) -> Int,
        ): IntArray {
            if (width <= 0 || height <= 0 || roiSizePx <= 0 || gridSize <= 0) return IntArray(0)
            val cx = ((centerNormX.coerceIn(0f, 1000f) / 1000f) * (width - 1)).toInt()
            val cy = ((centerNormY.coerceIn(0f, 1000f) / 1000f) * (height - 1)).toInt()
            val half = roiSizePx / 2
            val left = (cx - half).coerceIn(0, width - 1)
            val top = (cy - half).coerceIn(0, height - 1)
            val right = (cx + half).coerceIn(left, width - 1)
            val bottom = (cy + half).coerceIn(top, height - 1)
            val roiW = (right - left + 1).coerceAtLeast(1)
            val roiH = (bottom - top + 1).coerceAtLeast(1)

            val out = IntArray(gridSize * gridSize)
            var idx = 0
            for (row in 0 until gridSize) {
                val y = (top + ((row * 2 + 1) * roiH) / (gridSize * 2)).coerceIn(top, bottom)
                for (col in 0 until gridSize) {
                    val x = (left + ((col * 2 + 1) * roiW) / (gridSize * 2)).coerceIn(left, right)
                    out[idx++] = sampleLuma(x, y).coerceIn(0, 255)
                }
            }
            return out
        }

        /**
         * Computes a 64-bit horizontal-gradient difference hash from a 9x8 grayscale grid.
         */
        fun computeDHash64(gray9x8: IntArray): Long {
            if (gray9x8.size < DHASH_WIDTH * DHASH_HEIGHT) return 0L
            var hash = 0L
            var bitIndex = 0
            for (row in 0 until DHASH_HEIGHT) {
                val rowOffset = row * DHASH_WIDTH
                for (col in 0 until DHASH_WIDTH - 1) {
                    if (gray9x8[rowOffset + col] > gray9x8[rowOffset + col + 1]) {
                        hash = hash or (1L shl bitIndex)
                    }
                    bitIndex += 1
                }
            }
            return hash
        }

        fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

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

        fun computeDiffScore(
            previous: IntArray,
            current: IntArray,
            excludedMask: BooleanArray? = null,
        ): Float {
            if (previous.isEmpty() || current.isEmpty() || previous.size != current.size) {
                return 1f
            }
            val useMask = excludedMask != null && excludedMask.size == previous.size
            var totalAbsDiff = 0L
            var activeCount = 0
            for (i in previous.indices) {
                if (useMask && excludedMask!![i]) continue
                totalAbsDiff += abs(previous[i] - current[i])
                activeCount += 1
            }
            if (activeCount == 0) return 0f
            val maxPossible = activeCount * 255.0
            return (totalAbsDiff.toDouble() / maxPossible).toFloat().coerceIn(0f, 1f)
        }
    }
}
