package com.skydive.mobileuse.overlay

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Pure-Kotlin geometry math for positioning the draggable ControlPillView and computing arrow
 * heads on AnnotationCanvasView without Android framework dependencies.
 */
object OverlayGeometry {

    fun clampPillPosition(
        x: Int,
        y: Int,
        pillWidthPx: Int,
        pillHeightPx: Int,
        screenWidthPx: Int,
        screenHeightPx: Int,
        safeInsets: SafeInsetsPx = SafeInsetsPx(),
    ): PillOffset {
        val minX = safeInsets.left.coerceAtLeast(0)
        val minY = safeInsets.top.coerceAtLeast(0)
        val maxX = (screenWidthPx - pillWidthPx - safeInsets.right.coerceAtLeast(0)).coerceAtLeast(minX)
        val maxY = (screenHeightPx - pillHeightPx - safeInsets.bottom.coerceAtLeast(0)).coerceAtLeast(minY)
        return PillOffset(
            x = x.coerceIn(minX, maxX),
            y = y.coerceIn(minY, maxY),
        )
    }

    fun shouldStartDrag(
        dx: Float,
        dy: Float,
        touchSlopPx: Float,
    ): Boolean {
        val safeSlop = touchSlopPx.coerceAtLeast(0f)
        return hypot(dx.toDouble(), dy.toDouble()) >= safeSlop.toDouble()
    }

    fun computeArrowHead(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        headLengthPx: Float,
        halfAngleRad: Double = Math.toRadians(28.0),
    ): ArrowHeadPoints? {
        val dx = endX - startX
        val dy = endY - startY
        if (hypot(dx.toDouble(), dy.toDouble()) < 1e-3 || headLengthPx <= 0f) {
            return null
        }
        val angle = atan2(dy.toDouble(), dx.toDouble())
        val leftAngle = angle + Math.PI - halfAngleRad
        val rightAngle = angle + Math.PI + halfAngleRad
        return ArrowHeadPoints(
            leftX = endX + (headLengthPx * cos(leftAngle)).toFloat(),
            leftY = endY + (headLengthPx * sin(leftAngle)).toFloat(),
            rightX = endX + (headLengthPx * cos(rightAngle)).toFloat(),
            rightY = endY + (headLengthPx * sin(rightAngle)).toFloat(),
        )
    }
}
