package com.skydive.mobileuse.capture

/**
 * Pure-Kotlin closed-loop visual settle state machine (zero Android deps, JVM unit-testable).
 *
 * After a gesture executes, polls at ~50 ms:
 * - Returns [VisualSettleOutcome.SETTLED] immediately when the accessibility tree mutates.
 * - Returns [VisualSettleOutcome.SETTLED] once a visual change occurred (dHash or 160x160 ROI)
 *   and consecutive frames remain stable for [stabilizeFrames] polls (~100-120 ms).
 * - Returns [VisualSettleOutcome.POST_ACTION_NO_OP] after [noOpTimeoutMs] (600 ms) with zero
 *   tree change and zero visual change.
 * - Caps ongoing animations at [maxTimeoutMs] (900 ms) as [VisualSettleOutcome.SETTLED].
 */
class VisualSettleEvaluator(
    private val baselineTreeFingerprint: Long,
    private val baselineDHash: Long?,
    private val baselineRoiLuma: IntArray?,
    private val stabilizeFrames: Int = DEFAULT_STABILIZE_FRAMES,
    private val noOpTimeoutMs: Long = DEFAULT_NO_OP_TIMEOUT_MS,
    private val maxTimeoutMs: Long = DEFAULT_MAX_TIMEOUT_MS,
) {
    private var prevDHash: Long? = baselineDHash
    private var prevRoiLuma: IntArray? = baselineRoiLuma?.copyOf()
    private var sawVisualChange = false
    private var stableConsecutiveCount = 0

    fun onSample(
        elapsedMs: Long,
        currentTreeFingerprint: Long,
        currentDHash: Long?,
        currentRoiLuma: IntArray?,
    ): VisualSettleResult? {
        if (currentTreeFingerprint != baselineTreeFingerprint) {
            return VisualSettleResult(
                outcome = VisualSettleOutcome.SETTLED,
                elapsedMs = elapsedMs,
                reason = "UI tree mutated",
            )
        }

        val dHashDeltaFromBase = if (baselineDHash != null && currentDHash != null) {
            FrameDiffer.hammingDistance(baselineDHash, currentDHash)
        } else {
            0
        }
        val roiDeltaFromBase = if (baselineRoiLuma != null && currentRoiLuma != null &&
            baselineRoiLuma.size == currentRoiLuma.size
        ) {
            FrameDiffer.computeDiffScore(baselineRoiLuma, currentRoiLuma)
        } else {
            0f
        }

        if (dHashDeltaFromBase >= MIN_DHASH_CHANGE_BITS || roiDeltaFromBase >= MIN_ROI_CHANGE_SCORE) {
            sawVisualChange = true
        }

        if (sawVisualChange) {
            val previousHash = prevDHash
            val previousRoi = prevRoiLuma
            val dHashStep = if (previousHash != null && currentDHash != null) {
                FrameDiffer.hammingDistance(previousHash, currentDHash)
            } else {
                0
            }
            val roiStep = if (previousRoi != null && currentRoiLuma != null &&
                previousRoi.size == currentRoiLuma.size
            ) {
                FrameDiffer.computeDiffScore(previousRoi, currentRoiLuma)
            } else {
                0f
            }
            val isStableStep = dHashStep <= MAX_DHASH_STABLE_BITS && roiStep < MAX_ROI_STABLE_SCORE
            if (isStableStep) {
                stableConsecutiveCount += 1
                if (stableConsecutiveCount >= stabilizeFrames) {
                    return VisualSettleResult(
                        outcome = VisualSettleOutcome.SETTLED,
                        elapsedMs = elapsedMs,
                        reason = "Visual delta stabilized (${stableConsecutiveCount} frames)",
                    )
                }
            } else {
                stableConsecutiveCount = 0
            }
        }

        prevDHash = currentDHash
        prevRoiLuma = currentRoiLuma?.copyOf()

        if (!sawVisualChange && elapsedMs >= noOpTimeoutMs) {
            return VisualSettleResult(
                outcome = VisualSettleOutcome.POST_ACTION_NO_OP,
                elapsedMs = elapsedMs,
                reason = "No tree or visual delta after ${elapsedMs}ms",
            )
        }
        if (elapsedMs >= maxTimeoutMs) {
            return VisualSettleResult(
                outcome = VisualSettleOutcome.SETTLED,
                elapsedMs = elapsedMs,
                reason = "Reached ${maxTimeoutMs}ms visual settle cap during transition",
            )
        }
        return null
    }

    companion object {
        const val POLL_INTERVAL_MS = 50L
        const val DEFAULT_STABILIZE_FRAMES = 2
        const val DEFAULT_NO_OP_TIMEOUT_MS = 600L
        const val DEFAULT_MAX_TIMEOUT_MS = 900L

        const val MIN_DHASH_CHANGE_BITS = 2
        const val MAX_DHASH_STABLE_BITS = 1
        const val MIN_ROI_CHANGE_SCORE = 0.03f
        const val MAX_ROI_STABLE_SCORE = 0.02f
    }
}
