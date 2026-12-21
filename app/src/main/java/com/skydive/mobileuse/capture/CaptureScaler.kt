package com.skydive.mobileuse.capture

import kotlin.math.roundToInt

/**
 * Pure-Kotlin aspect-preserving downscaler constraining the short edge to 540 px
 * (even dimensions >= 2) for low-latency VLM payloads and low RSS overhead.
 */
object CaptureScaler {

    const val DEFAULT_SHORT_EDGE_PX = 540

    fun scaleToShortEdge(
        widthPx: Int,
        heightPx: Int,
        densityDpi: Int,
        targetShortEdgePx: Int = DEFAULT_SHORT_EDGE_PX,
    ): ScaledSize {
        if (widthPx <= 0 || heightPx <= 0 || targetShortEdgePx <= 0) {
            return ScaledSize(widthPx = 0, heightPx = 0, densityDpi = densityDpi.coerceAtLeast(1))
        }

        val shortEdge = minOf(widthPx, heightPx)
        val safeTarget = targetShortEdgePx.coerceAtLeast(2)
        if (shortEdge <= safeTarget) {
            return ScaledSize(
                widthPx = ensureEven(widthPx),
                heightPx = ensureEven(heightPx),
                densityDpi = densityDpi.coerceAtLeast(1),
            )
        }

        val scale = safeTarget.toDouble() / shortEdge.toDouble()
        val scaledWidth = ensureEven((widthPx * scale).roundToInt())
        val scaledHeight = ensureEven((heightPx * scale).roundToInt())
        val scaledDpi = (densityDpi * scale).roundToInt().coerceAtLeast(1)

        return ScaledSize(
            widthPx = scaledWidth,
            heightPx = scaledHeight,
            densityDpi = scaledDpi,
        )
    }

    private fun ensureEven(value: Int): Int {
        val clamped = value.coerceAtLeast(2)
        return if (clamped % 2 == 0) clamped else clamped - 1
    }
}
