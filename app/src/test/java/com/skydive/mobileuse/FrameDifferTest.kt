package com.skydive.mobileuse

import com.skydive.mobileuse.capture.FrameDiffer
import com.skydive.mobileuse.capture.FrameEmitReason
import com.skydive.mobileuse.capture.NormalizedRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameDifferTest {

    private fun solidGrid(luma: Int, size: Int = 16): IntArray = IntArray(size * size) { luma }

    @Test
    fun firstFrameAlwaysEmitsAndRateLimitsBelowOneFps() {
        val differ = FrameDiffer(
            minEmitIntervalMs = 1000L,
            diffThreshold = 0.04f,
            keyframeIntervalMs = 5000L,
        )

        val first = differ.evaluate(solidGrid(20), timestampMs = 1000L)
        assertTrue(first.shouldEmit)
        assertEquals(FrameEmitReason.FIRST_FRAME, first.reason)

        // Drastically changed frame only 400 ms later MUST be rate-limited (<= 1 FPS).
        val tooSoon = differ.evaluate(solidGrid(240), timestampMs = 1400L)
        assertFalse(tooSoon.shouldEmit)
        assertEquals(FrameEmitReason.SKIP_RATE_LIMITED, tooSoon.reason)
        assertTrue(tooSoon.diffScore > 0.8f)

        // At exactly 1000 ms elapsed, transition emits.
        val transition = differ.evaluate(solidGrid(240), timestampMs = 2000L)
        assertTrue(transition.shouldEmit)
        assertEquals(FrameEmitReason.TRANSITION, transition.reason)
        assertTrue(transition.diffScore > 0.8f)
    }

    @Test
    fun staticScreenSkipsUnchangedThenEmitsKeyframeAtFiveSeconds() {
        val differ = FrameDiffer(
            minEmitIntervalMs = 1000L,
            diffThreshold = 0.04f,
            keyframeIntervalMs = 5000L,
        )
        val base = solidGrid(100)
        assertTrue(differ.evaluate(base, timestampMs = 0L).shouldEmit)

        // Minor 2% change below 4% threshold skips.
        val minorChange = solidGrid(105)
        val unchanged = differ.evaluate(minorChange, timestampMs = 1500L)
        assertFalse(unchanged.shouldEmit)
        assertEquals(FrameEmitReason.SKIP_UNCHANGED, unchanged.reason)
        assertTrue(unchanged.diffScore < 0.04f)

        // At 5000 ms elapsed on unchanged frame, emit KEYFRAME.
        val keyframe = differ.evaluate(base, timestampMs = 5000L)
        assertTrue(keyframe.shouldEmit)
        assertEquals(FrameEmitReason.KEYFRAME, keyframe.reason)
    }

    @Test
    fun secureHiddenSkipsWithoutMutatingBaselineAndResumeForcesEmit() {
        val differ = FrameDiffer(
            minEmitIntervalMs = 1000L,
            diffThreshold = 0.04f,
            keyframeIntervalMs = 5000L,
        )
        val base = solidGrid(80)
        assertTrue(differ.evaluate(base, timestampMs = 0L).shouldEmit)

        // While secure/hidden, completely different frame is skipped without updating baseline.
        val secure = differ.evaluate(solidGrid(250), timestampMs = 2000L, isSecureOrHidden = true)
        assertFalse(secure.shouldEmit)
        assertEquals(FrameEmitReason.SKIP_SECURE_HIDDEN, secure.reason)

        // On resume with identical frame after >= 1000 ms, forceEmit emits FORCED_AFTER_RESUME.
        val resumed = differ.evaluate(base, timestampMs = 2500L, isSecureOrHidden = false, forceEmit = true)
        assertTrue(resumed.shouldEmit)
        assertEquals(FrameEmitReason.FORCED_AFTER_RESUME, resumed.reason)
    }

    @Test
    fun extractLumaHandlesRowPaddingAndBt601Formula() {
        assertEquals(0, FrameDiffer.rgbToLuma(0, 0, 0))
        assertEquals(255, FrameDiffer.rgbToLuma(255, 255, 255))
        // Pure green should outweigh pure blue.
        assertTrue(FrameDiffer.rgbToLuma(0, 255, 0) > FrameDiffer.rgbToLuma(0, 0, 255))

        val width = 32
        val height = 32
        val pixelStride = 4
        val rowPadding = 16
        val rowStride = width * pixelStride + rowPadding
        val bytes = ByteArray(height * rowStride)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val off = y * rowStride + x * pixelStride
                bytes[off] = 255.toByte()     // R
                bytes[off + 1] = 255.toByte() // G
                bytes[off + 2] = 255.toByte() // B
                bytes[off + 3] = 255.toByte() // A
            }
        }
        val grid = FrameDiffer.extractLumaFromRgbaBytes(
            bytes = bytes,
            width = width,
            height = height,
            rowStride = rowStride,
            pixelStride = pixelStride,
            gridSize = 16,
        )
        assertEquals(256, grid.size)
        assertTrue(grid.all { it >= 250 })
    }

    @Test
    fun resetRestoresFirstFrameBehavior() {
        val differ = FrameDiffer()
        assertEquals(FrameEmitReason.FIRST_FRAME, differ.evaluate(solidGrid(50), 1000L).reason)
        differ.reset()
        assertEquals(FrameEmitReason.FIRST_FRAME, differ.evaluate(solidGrid(50), 1100L).reason)
    }

    @Test
    fun overlayExclusionMaskIgnoresEdgeDockedHandleAnimations() {
        val differ = FrameDiffer(minEmitIntervalMs = 1000L, diffThreshold = 0.04f, keyframeIntervalMs = 5000L)
        val base = solidGrid(120)
        assertTrue(differ.evaluate(base, timestampMs = 0L).shouldEmit)

        // Exclude right-edge docked handle region (x: 900..1000, y: 300..600).
        val handleRect = NormalizedRect(left = 900f, top = 300f, right = 1000f, bottom = 600f)
        val mask = FrameDiffer.buildExclusionMask(gridSize = 16, excludedRects = listOf(handleRect))!!
        assertTrue(mask.any { it })

        // Mutate pixels strictly inside the excluded handle columns to extreme white.
        val handleChanged = base.copyOf()
        for (i in handleChanged.indices) {
            if (mask[i]) handleChanged[i] = 255
        }
        val skipped = differ.evaluate(handleChanged, timestampMs = 1500L, excludedMask = mask)
        assertFalse(skipped.shouldEmit)
        assertEquals(FrameEmitReason.SKIP_UNCHANGED, skipped.reason)
        assertEquals(0f, skipped.diffScore, 0.0001f)
    }

    @Test
    fun detectsBlackFrameAndComputesDHashHammingDistance() {
        val differ = FrameDiffer()
        val pureBlack = solidGrid(0)
        assertTrue(FrameDiffer.isBlackFrame(pureBlack))
        val blackDecision = differ.evaluate(pureBlack, timestampMs = 1000L)
        assertFalse(blackDecision.shouldEmit)
        assertEquals(FrameEmitReason.SKIP_BLACK_FRAME, blackDecision.reason)

        // 70% dark (luma=1 < 2), 30% bright status bar/pill -> still detected as black frame.
        val mostlyBlack = IntArray(256) { idx -> if (idx < 180) 1 else 200 }
        assertTrue(FrameDiffer.isBlackFrame(mostlyBlack))

        // 50% dark, 50% bright -> NOT black frame.
        val halfDark = IntArray(256) { idx -> if (idx < 128) 0 else 180 }
        assertFalse(FrameDiffer.isBlackFrame(halfDark))

        // dHash64 gradient check.
        val leftBright = IntArray(FrameDiffer.DHASH_WIDTH * FrameDiffer.DHASH_HEIGHT) { i ->
            val col = i % FrameDiffer.DHASH_WIDTH
            255 - col * 25
        }
        val rightBright = IntArray(FrameDiffer.DHASH_WIDTH * FrameDiffer.DHASH_HEIGHT) { i ->
            val col = i % FrameDiffer.DHASH_WIDTH
            col * 25
        }
        val h1 = FrameDiffer.computeDHash64(leftBright)
        val h2 = FrameDiffer.computeDHash64(rightBright)
        assertEquals(0, FrameDiffer.hammingDistance(h1, h1))
        assertEquals(64, FrameDiffer.hammingDistance(h1, h2))
    }
}
