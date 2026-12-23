package com.skydive.mobileuse

import com.skydive.mobileuse.overlay.DockEdge
import com.skydive.mobileuse.overlay.HandleReleaseAction
import com.skydive.mobileuse.overlay.OverlayGeometry
import com.skydive.mobileuse.overlay.OverlaySnapshotState
import com.skydive.mobileuse.overlay.OverlayVisualState
import com.skydive.mobileuse.overlay.PillDockMode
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
    fun computeDockedXAndYRespectSafeInsetsAndVerticalFraction() {
        val insets = SafeInsetsPx(left = 20, top = 100, right = 30, bottom = 80)
        assertEquals(20, OverlayGeometry.computeDockedX(DockEdge.LEFT, viewWidthPx = 42, screenWidthPx = 1220, safeInsets = insets))
        assertEquals(1220 - 42 - 30, OverlayGeometry.computeDockedX(DockEdge.RIGHT, viewWidthPx = 42, screenWidthPx = 1220, safeInsets = insets))

        val defaultY = OverlayGeometry.computeDefaultDockedY(
            viewHeightPx = 180,
            screenHeightPx = 2700,
            safeInsets = insets,
            verticalFraction = 0.5f,
        )
        // Usable = 2700 - 100 - 80 = 2520, midpoint = 100 + 1260 = 1360, top = 1360 - 90 = 1270
        assertEquals(1270, defaultY)
    }

    @Test
    fun alignTopYToCenterKeepsVerticalCenterAndClampsToBounds() {
        val insets = SafeInsetsPx(top = 100, bottom = 100)
        // Handle at top=500, height=180 => center=590; expanded height=120 => top=530
        assertEquals(
            530,
            OverlayGeometry.alignTopYToCenter(
                previousTopY = 500,
                previousHeightPx = 180,
                newHeightPx = 120,
                screenHeightPx = 2400,
                safeInsets = insets,
            ),
        )
        // Near top edge clamps safely
        assertEquals(
            100,
            OverlayGeometry.alignTopYToCenter(
                previousTopY = 100,
                previousHeightPx = 60,
                newHeightPx = 180,
                screenHeightPx = 2400,
                safeInsets = insets,
            ),
        )
    }

    @Test
    fun resolveHandleReleaseActionHandlesExpandSwitchAndStay() {
        assertEquals(
            HandleReleaseAction.EXPAND,
            OverlayGeometry.resolveHandleReleaseAction(
                startEdge = DockEdge.RIGHT,
                totalDx = -120f,
                totalDy = 10f,
                releaseCenterX = 1060f,
                screenWidthPx = 1220,
                expandSwipeThresholdPx = 80f,
            ),
        )
        assertEquals(
            HandleReleaseAction.SWITCH_EDGE,
            OverlayGeometry.resolveHandleReleaseAction(
                startEdge = DockEdge.RIGHT,
                totalDx = -700f,
                totalDy = 20f,
                releaseCenterX = 480f,
                screenWidthPx = 1220,
                expandSwipeThresholdPx = 80f,
            ),
        )
        assertEquals(
            HandleReleaseAction.STAY_DOCKED,
            OverlayGeometry.resolveHandleReleaseAction(
                startEdge = DockEdge.RIGHT,
                totalDx = -40f,
                totalDy = 250f,
                releaseCenterX = 1160f,
                screenWidthPx = 1220,
                expandSwipeThresholdPx = 80f,
            ),
        )
        assertEquals(
            HandleReleaseAction.EXPAND,
            OverlayGeometry.resolveHandleReleaseAction(
                startEdge = DockEdge.LEFT,
                totalDx = 120f,
                totalDy = 10f,
                releaseCenterX = 150f,
                screenWidthPx = 1220,
                expandSwipeThresholdPx = 80f,
            ),
        )
    }

    @Test
    fun isOutwardCollapseSwipeMatchesDockedEdge() {
        assertTrue(OverlayGeometry.isOutwardCollapseSwipe(DockEdge.RIGHT, dx = 110f, dy = 12f, thresholdPx = 80f))
        assertFalse(OverlayGeometry.isOutwardCollapseSwipe(DockEdge.RIGHT, dx = -110f, dy = 12f, thresholdPx = 80f))
        assertTrue(OverlayGeometry.isOutwardCollapseSwipe(DockEdge.LEFT, dx = -110f, dy = 12f, thresholdPx = 80f))
        assertFalse(OverlayGeometry.isOutwardCollapseSwipe(DockEdge.LEFT, dx = -110f, dy = 120f, thresholdPx = 80f))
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
    fun overlaySnapshotStateDefaultsToCollapsedRightEdgeAndMicUnmuted() {
        val state = OverlaySnapshotState()
        assertFalse(state.micMuted)
        assertEquals(0, state.micTapCount)
        assertEquals(DockEdge.RIGHT, state.dockEdge)
        assertEquals(PillDockMode.COLLAPSED, state.dockMode)
    }
}
