package com.skydive.mobileuse

import com.skydive.mobileuse.capture.CaptureScaler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureScalerTest {

    @Test
    fun scalesPocoF6PortraitTo540ShortEdgeWithEvenDimensions() {
        val scaled = CaptureScaler.scaleToShortEdge(
            widthPx = 1220,
            heightPx = 2712,
            densityDpi = 480,
            targetShortEdgePx = 540,
        )
        assertEquals(540, scaled.widthPx)
        assertEquals(1200, scaled.heightPx)
        assertEquals(540, scaled.shortEdgePx)
        assertEquals(0, scaled.widthPx % 2)
        assertEquals(0, scaled.heightPx % 2)
        assertEquals(212, scaled.densityDpi)
    }

    @Test
    fun scalesLandscapeAndSquareCorrectly() {
        val landscape = CaptureScaler.scaleToShortEdge(2712, 1220, 480, 540)
        assertEquals(1200, landscape.widthPx)
        assertEquals(540, landscape.heightPx)

        val square = CaptureScaler.scaleToShortEdge(1080, 1080, 440, 540)
        assertEquals(540, square.widthPx)
        assertEquals(540, square.heightPx)
        assertEquals(220, square.densityDpi)
    }

    @Test
    fun doesNotUpscaleSmallerDisplaysAndGuardsInvalidDimensions() {
        val small = CaptureScaler.scaleToShortEdge(480, 801, 320, 540)
        assertEquals(480, small.widthPx)
        assertEquals(800, small.heightPx)
        assertEquals(320, small.densityDpi)

        val invalid = CaptureScaler.scaleToShortEdge(0, -100, 0, 540)
        assertEquals(0, invalid.widthPx)
        assertEquals(0, invalid.heightPx)
        assertTrue(invalid.densityDpi >= 1)
    }
}
