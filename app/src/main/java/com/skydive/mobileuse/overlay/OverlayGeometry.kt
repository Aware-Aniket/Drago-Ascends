package com.skydive.mobileuse.overlay

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure-Kotlin geometry math for positioning the edge-docked ControlPillView and computing arrow
 * heads on AnnotationCanvasView without Android framework dependencies.
 */
object OverlayGeometry {

    const val DEFAULT_DOCK_VERTICAL_FRACTION = 0.36f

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

    fun clampDockedY(
        y: Int,
        viewHeightPx: Int,
        screenHeightPx: Int,
        safeInsets: SafeInsetsPx = SafeInsetsPx(),
    ): Int {
        val minY = safeInsets.top.coerceAtLeast(0)
        val maxY = (screenHeightPx - viewHeightPx - safeInsets.bottom.coerceAtLeast(0)).coerceAtLeast(minY)
        return y.coerceIn(minY, maxY)
    }

    fun computeDefaultDockedY(
        viewHeightPx: Int,
        screenHeightPx: Int,
        safeInsets: SafeInsetsPx = SafeInsetsPx(),
        verticalFraction: Float = DEFAULT_DOCK_VERTICAL_FRACTION,
    ): Int {
        val minY = safeInsets.top.coerceAtLeast(0)
        val usableHeight = (screenHeightPx - minY - safeInsets.bottom.coerceAtLeast(0)).coerceAtLeast(0)
        val fraction = verticalFraction.coerceIn(0f, 1f)
        val targetCenterY = minY + (usableHeight * fraction)
        val rawTopY = (targetCenterY - viewHeightPx / 2f).roundToInt()
        return clampDockedY(rawTopY, viewHeightPx, screenHeightPx, safeInsets)
    }

    fun computeDockedX(
        edge: DockEdge,
        viewWidthPx: Int,
        screenWidthPx: Int,
        safeInsets: SafeInsetsPx = SafeInsetsPx(),
    ): Int {
        val minX = safeInsets.left.coerceAtLeast(0)
        val maxX = (screenWidthPx - viewWidthPx - safeInsets.right.coerceAtLeast(0)).coerceAtLeast(minX)
        return when (edge) {
            DockEdge.LEFT -> minX
            DockEdge.RIGHT -> maxX
        }
    }

    fun alignTopYToCenter(
        previousTopY: Int,
        previousHeightPx: Int,
        newHeightPx: Int,
        screenHeightPx: Int,
        safeInsets: SafeInsetsPx = SafeInsetsPx(),
    ): Int {
        val centerY = previousTopY + previousHeightPx / 2f
        val newTopY = (centerY - newHeightPx / 2f).roundToInt()
        return clampDockedY(newTopY, newHeightPx, screenHeightPx, safeInsets)
    }

    fun resolveSnapEdge(centerX: Float, screenWidthPx: Int): DockEdge =
        if (centerX < screenWidthPx / 2f) DockEdge.LEFT else DockEdge.RIGHT

    fun resolveHandleReleaseAction(
        startEdge: DockEdge,
        totalDx: Float,
        totalDy: Float,
        releaseCenterX: Float,
        screenWidthPx: Int,
        expandSwipeThresholdPx: Float,
    ): HandleReleaseAction {
        val snappedEdge = resolveSnapEdge(releaseCenterX, screenWidthPx)
        if (snappedEdge != startEdge) {
            return HandleReleaseAction.SWITCH_EDGE
        }
        val inwardDx = when (startEdge) {
            DockEdge.LEFT -> totalDx
            DockEdge.RIGHT -> -totalDx
        }
        val threshold = expandSwipeThresholdPx.coerceAtLeast(1f)
        if (inwardDx >= threshold && abs(totalDx) > abs(totalDy) * 1.15f) {
            return HandleReleaseAction.EXPAND
        }
        return HandleReleaseAction.STAY_DOCKED
    }

    fun isOutwardCollapseSwipe(
        edge: DockEdge,
        dx: Float,
        dy: Float,
        thresholdPx: Float,
    ): Boolean {
        val outwardDx = when (edge) {
            DockEdge.LEFT -> -dx
            DockEdge.RIGHT -> dx
        }
        val threshold = thresholdPx.coerceAtLeast(1f)
        return outwardDx >= threshold && abs(dx) > abs(dy) * 1.15f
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
