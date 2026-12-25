package com.skydive.mobileuse

import com.skydive.mobileuse.overlay.BezierCursorMath
import com.skydive.mobileuse.overlay.CursorPoint
import com.skydive.mobileuse.overlay.CursorSpeed
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BezierCursorMathTest {

    @Test
    fun quadraticBezierInterpolatesEndpointsAndCurvesMidpoint() {
        val start = CursorPoint(100f, 200f)
        val end = CursorPoint(700f, 600f)
        val control = BezierCursorMath.computeControlPoint(start, end)

        val p0 = BezierCursorMath.evaluateQuadraticBezier(start, control, end, 0f)
        val pHalf = BezierCursorMath.evaluateQuadraticBezier(start, control, end, 0.5f)
        val p1 = BezierCursorMath.evaluateQuadraticBezier(start, control, end, 1f)

        assertEquals(start.x, p0.x, 0.001f)
        assertEquals(start.y, p0.y, 0.001f)
        assertEquals(end.x, p1.x, 0.001f)
        assertEquals(end.y, p1.y, 0.001f)

        val straightMidX = (start.x + end.x) / 2f
        val straightMidY = (start.y + end.y) / 2f
        val deviation = kotlin.math.hypot((pHalf.x - straightMidX).toDouble(), (pHalf.y - straightMidY).toDouble())
        assertTrue("Expected midpoint to curve smoothly off straight chord, deviation=$deviation", deviation > 5.0)
        assertTrue(pHalf.x in 0f..1000f && pHalf.y in 0f..1000f)

        // Clamps out-of-range t values safely.
        assertEquals(p0, BezierCursorMath.evaluateQuadraticBezier(start, control, end, -1f))
        assertEquals(p1, BezierCursorMath.evaluateQuadraticBezier(start, control, end, 2f))
    }

    @Test
    fun cursorSpeedPresetsAndExclusionRectBounds() {
        assertEquals(420L, CursorSpeed.DELIBERATE.durationMs)
        assertEquals(180L, CursorSpeed.DEFAULT.durationMs)
        assertEquals(50L, CursorSpeed.FASTEST.durationMs)

        val edgeRect = BezierCursorMath.computeCursorExclusionRect(centerNormX = 10f, centerNormY = 990f, radiusNorm = 55f)
        assertEquals(0f, edgeRect.left, 0.001f)
        assertEquals(65f, edgeRect.right, 0.001f)
        assertEquals(935f, edgeRect.top, 0.001f)
        assertEquals(1000f, edgeRect.bottom, 0.001f)

        val zeroMoveCtrl = BezierCursorMath.computeControlPoint(CursorPoint(500f, 500f), CursorPoint(500f, 500f))
        assertTrue(abs(zeroMoveCtrl.x - 500f) < 0.01f && abs(zeroMoveCtrl.y - 500f) < 0.01f)
    }
}
