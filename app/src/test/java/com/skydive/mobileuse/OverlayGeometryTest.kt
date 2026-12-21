package com.skydive.mobileuse

import com.skydive.mobileuse.overlay.OverlayGeometry
import com.skydive.mobileuse.overlay.OverlaySnapshotState
import com.skydive.mobileuse.overlay.OverlayVisualState
import com.skydive.mobileuse.overlay.PillOffset
import com.skydive.mobileuse.overlay.SafeInsetsPx
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayGeometryTest {

    @Test
    fun clampPillPositionKeepsPillInsideSafeBounds() {
        val insets = SafeInsetsPx(left = 16, top = 120, right = 16, bottom = 80)
        val screenW = 1220
        val screenH = 2712
        val pillW = 320
        val pillH = 96

        assertEquals(
            PillOffset(400, 500),
            OverlayGeometry.clampPillPosition(400, 500, pillW, pillH, screenW, screenH, insets),
        )
        assertEquals(
            PillOffset(16, 120),
            OverlayGeometry.clampPillPosition(-50, 10, pillW, pillH, screenW, screenH, insets),
        )
        assertEquals(
            PillOffset(1220 - 320 - 16, 2712 - 96 - 80),
            OverlayGeometry.clampPillPosition(2000, 4000, pillW, pillH, screenW, screenH, insets),
        )
    }

    @Test
    fun clampPillPositionHandlesOversizedPillWithoutInverting() {
        val insets = SafeInsetsPx(left = 12, top = 40, right = 12, bottom = 40)
        val result = OverlayGeometry.clampPillPosition(
            x = 500,
            y = 500,
            pillWidthPx = 2000,
            pillHeightPx = 1000,
            screenWidthPx = 800,
            screenHeightPx = 600,
            safeInsets = insets,
        )
        assertEquals(PillOffset(12, 40), result)
    }

    @Test
    fun shouldStartDragRespectsTouchSlop() {
        assertFalse(OverlayGeometry.shouldStartDrag(0f, 0f, 16f))
        assertFalse(OverlayGeometry.shouldStartDrag(10f, 10f, 16f)) // hypot = ~14.14 < 16
        assertTrue(OverlayGeometry.shouldStartDrag(16f, 0f, 16f))
        assertTrue(OverlayGeometry.shouldStartDrag(12f, 12f, 16f)) // hypot = ~16.97 >= 16
        assertTrue(OverlayGeometry.shouldStartDrag(-20f, 5f, 16f))
    }

    @Test
    fun computeArrowHeadBuildsSymmetricWingsAndGuardsZeroLength() {
        assertNull(OverlayGeometry.computeArrowHead(10f, 10f, 10f, 10f, headLengthPx = 20f))
        assertNull(OverlayGeometry.computeArrowHead(0f, 0f, 100f, 0f, headLengthPx = 0f))

        // Rightward arrow ending at (100, 50)
        val rightHead = OverlayGeometry.computeArrowHead(0f, 50f, 100f, 50f, headLengthPx = 20f)
        assertNotNull(rightHead)
        rightHead!!
        assertTrue(rightHead.leftX < 100f)
        assertTrue(rightHead.rightX < 100f)
        assertEquals(rightHead.leftX, rightHead.rightX, 0.01f)
        assertTrue(abs((rightHead.leftY - 50f) + (rightHead.rightY - 50f)) < 0.01f)
        assertEquals(20.0, hypot((rightHead.leftX - 100f).toDouble(), (rightHead.leftY - 50f).toDouble()), 0.05)

        // Downward arrow ending at (50, 200)
        val downHead = OverlayGeometry.computeArrowHead(50f, 0f, 50f, 200f, headLengthPx = 18f)
        assertNotNull(downHead)
        downHead!!
        assertTrue(downHead.leftY < 200f)
        assertTrue(downHead.rightY < 200f)
        assertEquals(downHead.leftY, downHead.rightY, 0.01f)
    }

    @Test
    fun overlayVisualStatesHaveOpaqueDistinctColorsAndLabels() {
        val states = OverlayVisualState.entries
        assertEquals(6, states.size)
        states.forEach { state ->
            assertTrue(state.shortLabel.isNotBlank())
            val alpha = (state.colorArgb ushr 24) and 0xFF
            assertEquals("Expected opaque color for $state", 0xFF, alpha)
        }
        assertEquals(states.size, states.map { it.colorArgb }.toSet().size)
    }

    @Test
    fun overlaySnapshotStateDefaultsMicUnmutedWithZeroTapCount() {
        val state = OverlaySnapshotState()
        assertFalse(state.micMuted)
        assertEquals(0, state.micTapCount)
    }
}
