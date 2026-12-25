package com.skydive.mobileuse

import com.skydive.mobileuse.accessibility.CoordinateMapper
import com.skydive.mobileuse.accessibility.PixelBounds
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinateMapperTest {

    @Test
    fun normalizeCoordHandlesEndpointsClampingAndInvalidMax() {
        assertEquals(0, CoordinateMapper.normalizeCoord(0, 1220))
        assertEquals(500, CoordinateMapper.normalizeCoord(610, 1220))
        assertEquals(1000, CoordinateMapper.normalizeCoord(1220, 1220))
        assertEquals(0, CoordinateMapper.normalizeCoord(-50, 1220))
        assertEquals(1000, CoordinateMapper.normalizeCoord(1500, 1220))
        assertEquals(0, CoordinateMapper.normalizeCoord(100, 0))
        assertEquals(0, CoordinateMapper.normalizeCoord(100, -10))
    }

    @Test
    fun normalizeBoundsClipsPartialAndDegenerateRects() {
        val normal = CoordinateMapper.normalizeBounds(
            left = 122,
            top = 271,
            right = 610,
            bottom = 1356,
            screenWidthPx = 1220,
            screenHeightPx = 2712,
        )
        assertEquals(PixelBounds(100, 100, 500, 500), normal)

        val clipped = CoordinateMapper.normalizeBounds(
            left = -100,
            top = -50,
            right = 610,
            bottom = 3000,
            screenWidthPx = 1220,
            screenHeightPx = 2712,
        )
        assertEquals(PixelBounds(0, 0, 500, 1000), clipped)

        val inverted = CoordinateMapper.normalizeBounds(
            left = 600,
            top = 900,
            right = 300,
            bottom = 400,
            screenWidthPx = 1220,
            screenHeightPx = 2712,
        )
        assertTrue(inverted.right >= inverted.left)
        assertTrue(inverted.bottom >= inverted.top)
    }

    @Test
    fun denormalizeStaysStrictlyWithinDisplayBounds() {
        assertEquals(0f, CoordinateMapper.denormalizeX(0f, 1220), 0.001f)
        assertEquals(610f, CoordinateMapper.denormalizeX(500f, 1220), 0.001f)
        assertEquals(1219f, CoordinateMapper.denormalizeX(1000f, 1220), 0.001f)
        assertEquals(0f, CoordinateMapper.denormalizeX(-200f, 1220), 0.001f)
        assertEquals(1219f, CoordinateMapper.denormalizeX(1400f, 1220), 0.001f)
        assertEquals(0f, CoordinateMapper.denormalizeX(500f, 0), 0.001f)

        assertEquals(0f, CoordinateMapper.denormalizeY(0f, 2712), 0.001f)
        assertEquals(1356f, CoordinateMapper.denormalizeY(500f, 2712), 0.001f)
        assertEquals(2711f, CoordinateMapper.denormalizeY(1000f, 2712), 0.001f)
    }

    @Test
    fun centerAndRoundTripAccuracyOnPocoF6Resolution() {
        val center = CoordinateMapper.centerOf(PixelBounds(100, 200, 300, 600))
        assertEquals(200f, center.x, 0.001f)
        assertEquals(400f, center.y, 0.001f)

        val width = 1220
        val height = 2712
        val sampleX = listOf(0, 122, 305, 610, 915, 1100)
        val sampleY = listOf(0, 271, 678, 1356, 2034, 2500)

        for (px in sampleX) {
            val norm = CoordinateMapper.normalizeCoord(px, width)
            val back = CoordinateMapper.denormalizeX(norm.toFloat(), width)
            assertTrue("X drift too large for px=$px -> norm=$norm -> back=$back", abs(back - px) <= 1.5f)
        }
        for (py in sampleY) {
            val norm = CoordinateMapper.normalizeCoord(py, height)
            val back = CoordinateMapper.denormalizeY(norm.toFloat(), height)
            assertTrue("Y drift too large for py=$py -> norm=$norm -> back=$back", abs(back - py) <= 2.0f)
        }
    }

    @Test
    fun validatorAcceptsClosedUnitRangeAndRejectsOutOfRangeOrNonFinite() {
        assertTrue(CoordinateMapper.isValidNormalized(0f, 0f))
        assertTrue(CoordinateMapper.isValidNormalized(500f, 750f))
        assertTrue(CoordinateMapper.isValidNormalized(1000f, 1000f))
        assertNull(CoordinateMapper.validateNormalizedTap(0f, 1000f))
        assertNull(CoordinateMapper.validateNormalizedSwipe(0f, 200f, 1000f, 800f))

        assertFalse(CoordinateMapper.isValidNormalized(-0.1f, 500f))
        assertFalse(CoordinateMapper.isValidNormalized(500f, 1000.1f))
        assertFalse(CoordinateMapper.isValidNormalized(Float.NaN, 500f))
        assertFalse(CoordinateMapper.isValidNormalized(500f, Float.POSITIVE_INFINITY))

        assertNotNull(CoordinateMapper.validateNormalizedTap(-1f, 500f))
        assertNotNull(CoordinateMapper.validateNormalizedTap(500f, 1001f))
        assertNotNull(CoordinateMapper.validateNormalizedSwipe(-5f, 100f, 500f, 500f))
        assertNotNull(CoordinateMapper.validateNormalizedSwipe(100f, 100f, 1005f, 500f))
    }
}
