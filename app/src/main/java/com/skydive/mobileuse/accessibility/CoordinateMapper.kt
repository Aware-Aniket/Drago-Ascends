package com.skydive.mobileuse.accessibility

import kotlin.math.roundToInt

data class PixelBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val isEmpty: Boolean get() = right <= left || bottom <= top
}

data class PixelPoint(
    val x: Float,
    val y: Float,
)

data class DisplayBounds(
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int,
)

/**
 * Pure-Kotlin coordinate conversion between device pixel coordinates and normalized 0..1000 space.
 */
object CoordinateMapper {

    const val NORM_MIN = 0
    const val NORM_MAX = 1000

    fun normalizeCoord(px: Int, maxPx: Int): Int {
        if (maxPx <= 0) return NORM_MIN
        val clampedPx = px.coerceIn(0, maxPx)
        return ((clampedPx.toDouble() / maxPx.toDouble()) * NORM_MAX.toDouble())
            .roundToInt()
            .coerceIn(NORM_MIN, NORM_MAX)
    }

    /**
     * Clips [left, top, right, bottom] to [0, 0, screenWidthPx, screenHeightPx] and scales to 0..1000.
     * Guarantees `right >= left` and `bottom >= top`.
     */
    fun normalizeBounds(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        screenWidthPx: Int,
        screenHeightPx: Int,
    ): PixelBounds {
        if (screenWidthPx <= 0 || screenHeightPx <= 0) {
            return PixelBounds(0, 0, 0, 0)
        }
        val clipped = clipToScreen(left, top, right, bottom, screenWidthPx, screenHeightPx)
        val normLeft = normalizeCoord(clipped.left, screenWidthPx)
        val normTop = normalizeCoord(clipped.top, screenHeightPx)
        val normRight = normalizeCoord(clipped.right, screenWidthPx).coerceAtLeast(normLeft)
        val normBottom = normalizeCoord(clipped.bottom, screenHeightPx).coerceAtLeast(normTop)
        return PixelBounds(
            left = normLeft,
            top = normTop,
            right = normRight,
            bottom = normBottom,
        )
    }

    fun clipToScreen(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        screenWidthPx: Int,
        screenHeightPx: Int,
    ): PixelBounds {
        if (screenWidthPx <= 0 || screenHeightPx <= 0) {
            return PixelBounds(0, 0, 0, 0)
        }
        val safeLeft = left.coerceIn(0, screenWidthPx)
        val safeTop = top.coerceIn(0, screenHeightPx)
        val safeRight = right.coerceIn(0, screenWidthPx)
        val safeBottom = bottom.coerceIn(0, screenHeightPx)
        return PixelBounds(
            left = safeLeft,
            top = safeTop,
            right = safeRight,
            bottom = safeBottom,
        )
    }

    /**
     * Maps normalized X (0..1000) to pixel X clamped into [0, screenWidthPx - 1] so gesture
     * dispatch never targets out-of-bounds edge pixels.
     */
    fun denormalizeX(normX: Float, screenWidthPx: Int): Float {
        if (screenWidthPx <= 0) return 0f
        val clampedNorm = normX.coerceIn(NORM_MIN.toFloat(), NORM_MAX.toFloat())
        val maxPixel = (screenWidthPx - 1).coerceAtLeast(0).toFloat()
        return ((clampedNorm / NORM_MAX.toFloat()) * screenWidthPx.toFloat()).coerceIn(0f, maxPixel)
    }

    /**
     * Maps normalized Y (0..1000) to pixel Y clamped into [0, screenHeightPx - 1] so gesture
     * dispatch never targets out-of-bounds edge pixels.
     */
    fun denormalizeY(normY: Float, screenHeightPx: Int): Float {
        if (screenHeightPx <= 0) return 0f
        val clampedNorm = normY.coerceIn(NORM_MIN.toFloat(), NORM_MAX.toFloat())
        val maxPixel = (screenHeightPx - 1).coerceAtLeast(0).toFloat()
        return ((clampedNorm / NORM_MAX.toFloat()) * screenHeightPx.toFloat()).coerceIn(0f, maxPixel)
    }

    fun centerOf(bounds: PixelBounds): PixelPoint = PixelPoint(
        x = (bounds.left + bounds.right) / 2f,
        y = (bounds.top + bounds.bottom) / 2f,
    )

    fun isValidNormalized(x: Float, y: Float): Boolean =
        x.isFinite() && y.isFinite() &&
            x >= NORM_MIN.toFloat() && x <= NORM_MAX.toFloat() &&
            y >= NORM_MIN.toFloat() && y <= NORM_MAX.toFloat()

    /**
     * Rejects out-of-range normalized tap coordinates (< 0, > 1000, NaN, Infinity)
     * before dispatching any gesture. Returns null when valid, or an error message when invalid.
     */
    fun validateNormalizedTap(x: Float, y: Float): String? =
        if (isValidNormalized(x, y)) {
            null
        } else {
            "Out-of-range normalized tap coordinate ($x, $y); expected [$NORM_MIN, $NORM_MAX]."
        }

    /**
     * Rejects out-of-range normalized swipe endpoints (< 0, > 1000, NaN, Infinity)
     * before dispatching any gesture. Returns null when valid, or an error message when invalid.
     */
    fun validateNormalizedSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
    ): String? {
        if (!isValidNormalized(startX, startY)) {
            return "Out-of-range normalized swipe start ($startX, $startY); expected [$NORM_MIN, $NORM_MAX]."
        }
        if (!isValidNormalized(endX, endY)) {
            return "Out-of-range normalized swipe end ($endX, $endY); expected [$NORM_MIN, $NORM_MAX]."
        }
        return null
    }
}
