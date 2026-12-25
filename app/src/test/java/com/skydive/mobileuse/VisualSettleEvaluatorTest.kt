package com.skydive.mobileuse

import com.skydive.mobileuse.capture.VisualSettleEvaluator
import com.skydive.mobileuse.capture.VisualSettleOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VisualSettleEvaluatorTest {

    @Test
    fun returnsSettledImmediatelyWhenTreeFingerprintMutates() {
        val evaluator = VisualSettleEvaluator(
            baselineTreeFingerprint = 101L,
            baselineDHash = 0L,
            baselineRoiLuma = IntArray(64) { 100 },
        )
        val res = evaluator.onSample(
            elapsedMs = 50L,
            currentTreeFingerprint = 202L,
            currentDHash = 0L,
            currentRoiLuma = IntArray(64) { 100 },
        )
        assertNotNull(res)
        assertEquals(VisualSettleOutcome.SETTLED, res!!.outcome)
        assertEquals(50L, res.elapsedMs)
    }

    @Test
    fun returnsSettledAfterTwoConsecutiveStabilizedFramesPostChange() {
        val baseRoi = IntArray(64) { 50 }
        val changedRoi = IntArray(64) { 180 }
        val evaluator = VisualSettleEvaluator(
            baselineTreeFingerprint = 1L,
            baselineDHash = 0x0000L,
            baselineRoiLuma = baseRoi,
            stabilizeFrames = 2,
        )

        // Frame 1 (50 ms): visual change starts -> not settled yet.
        assertNull(evaluator.onSample(50L, 1L, 0x00FFL, changedRoi))
        // Frame 2 (100 ms): unchanged from frame 1 (1st stable poll).
        assertNull(evaluator.onSample(100L, 1L, 0x00FFL, changedRoi))
        // Frame 3 (150 ms): unchanged from frame 2 (2nd stable poll) -> SETTLED!
        val settled = evaluator.onSample(150L, 1L, 0x00FFL, changedRoi)
        assertNotNull(settled)
        assertEquals(VisualSettleOutcome.SETTLED, settled!!.outcome)
        assertEquals(150L, settled.elapsedMs)
    }

    @Test
    fun returnsPostActionNoOpAfter600msWithoutAnyChange() {
        val roi = IntArray(64) { 80 }
        val evaluator = VisualSettleEvaluator(
            baselineTreeFingerprint = 7L,
            baselineDHash = 0x1234L,
            baselineRoiLuma = roi,
        )
        assertNull(evaluator.onSample(200L, 7L, 0x1234L, roi))
        assertNull(evaluator.onSample(550L, 7L, 0x1234L, roi))
        val noOp = evaluator.onSample(600L, 7L, 0x1234L, roi)
        assertNotNull(noOp)
        assertEquals(VisualSettleOutcome.POST_ACTION_NO_OP, noOp!!.outcome)
    }

    @Test
    fun capsOngoingAnimationAtMaxTimeoutAsSettled() {
        val evaluator = VisualSettleEvaluator(
            baselineTreeFingerprint = 9L,
            baselineDHash = 0x00L,
            baselineRoiLuma = IntArray(64) { 40 },
        )
        // Visual keeps changing every poll -> never mislabeled as NO_OP; caps at 900 ms as SETTLED.
        assertNull(evaluator.onSample(100L, 9L, 0x0FL, IntArray(64) { 100 }))
        assertNull(evaluator.onSample(600L, 9L, 0xFFL, IntArray(64) { 160 }))
        val capped = evaluator.onSample(900L, 9L, 0xFF00L, IntArray(64) { 210 })
        assertNotNull(capped)
        assertEquals(VisualSettleOutcome.SETTLED, capped!!.outcome)
    }
}
