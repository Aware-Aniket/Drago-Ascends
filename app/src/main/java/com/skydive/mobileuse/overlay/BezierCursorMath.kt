package com.skydive.mobileuse.overlay

import com.skydive.mobileuse.capture.NormalizedRect
import kotlin.math.hypot

/**
 * Ghost cursor glide speed presets persisted in SharedPreferences.
 */
enum class CursorSpeed(
    val label: String,
    val durationMs: Long,
) {
    DELIBERATE("Deliberate", 420L),
    DEFAULT("Default", 180L),
    FASTEST("Fastest", 50L),
}

data class CursorPoint(
    val x: Float,
    val y: Float,
)

/**
 * Pure-Kotlin quadratic Bezier curve math for the animated ghost cursor overlay
 * (zero Android imports, JVM unit-testable). Coordinates live in normalized 0..1000 space.
 */
object BezierCursorMath {

    const val DEFAULT_CURVE_RATIO = 0.22f
    const val MIN_ARC_OFFSET_NORM = 18f
    const val MAX_ARC_OFFSET_NORM = 120f
    const val DEFAULT_CURSOR_EXCLUSION_RADIUS_NORM = 55f

    /**
     * Computes a perpendicular quadratic Bezier control point offset from the chord midpoint
     * so cursor motion feels smooth and human-readable instead of a rigid straight jump.
     */
    fun computeControlPoint(
        start: CursorPoint,
        end: CursorPoint,
        curveRatio: Float = DEFAULT_CURVE_RATIO,
    ): CursorPoint {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val midX = (start.x + end.x) / 2f
        val midY = (start.y + end.y) / 2f
        if (dist < 1e-3f) {
            return CursorPoint(
                x = midX.coerceIn(0f, 1000f),
                y = midY.coerceIn(0f, 1000f),
            )
        }
        val offset = (dist * curveRatio.coerceAtLeast(0f))
            .coerceIn(MIN_ARC_OFFSET_NORM, MAX_ARC_OFFSET_NORM)
        val perpX = -dy / dist
        val perpY = dx / dist
        // Keep arc bowing inward if one side would clip off screen.
        val candX1 = midX + perpX * offset
        val candY1 = midY + perpY * offset
        val chosen = if (candX1 in 0f..1000f && candY1 in 0f..1000f) {
            CursorPoint(candX1, candY1)
        } else {
            CursorPoint(midX - perpX * offset, midY - perpY * offset)
        }
        return CursorPoint(
            x = chosen.x.coerceIn(0f, 1000f),
            y = chosen.y.coerceIn(0f, 1000f),
        )
    }

    /**
     * Evaluates B(t) = (1 - t)^2 * P0 + 2(1 - t)t * P1 + t^2 * P2 in normalized 0..1000 space.
     */
    fun evaluateQuadraticBezier(
        start: CursorPoint,
        control: CursorPoint,
        end: CursorPoint,
        t: Float,
    ): CursorPoint {
        val u = t.coerceIn(0f, 1f)
        val oneMinusU = 1f - u
        val a = oneMinusU * oneMinusU
        val b = 2f * oneMinusU * u
        val c = u * u
        return CursorPoint(
            x = (a * start.x + b * control.x + c * end.x).coerceIn(0f, 1000f),
            y = (a * start.y + b * control.y + c * end.y).coerceIn(0f, 1000f),
        )
    }

    /**
     * Returns the normalized bounding box around the ghost cursor so [FrameDiffer] excludes
     * cursor animations from false visual diffs.
     */
    fun computeCursorExclusionRect(
        centerNormX: Float,
        centerNormY: Float,
        radiusNorm: Float = DEFAULT_CURSOR_EXCLUSION_RADIUS_NORM,
    ): NormalizedRect {
        val r = radiusNorm.coerceAtLeast(10f)
        return NormalizedRect(
            left = (centerNormX - r).coerceIn(0f, 1000f),
            top = (centerNormY - r).coerceIn(0f, 1000f),
            right = (centerNormX + r).coerceIn(0f, 1000f),
            bottom = (centerNormY + r).coerceIn(0f, 1000f),
        )
    }
}
