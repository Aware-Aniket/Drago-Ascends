package com.skydive.mobileuse

import com.skydive.mobileuse.safety.HardwareKillSwitchDetector
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareKillSwitchDetectorTest {

    @Test
    fun triggersOnlyOnTwoNonRepeatPressesWithinWindow() {
        val detector = HardwareKillSwitchDetector(doublePressWindowMs = 500L)

        // Single press -> false
        assertFalse(detector.onVolumeDownActionDown(eventTimeMs = 1000L, repeatCount = 0))

        // Long-press key repeat -> ignored
        assertFalse(detector.onVolumeDownActionDown(eventTimeMs = 1100L, repeatCount = 1))
        assertFalse(detector.onVolumeDownActionDown(eventTimeMs = 1200L, repeatCount = 2))

        // Second real press within 500 ms -> triggers!
        assertTrue(detector.onVolumeDownActionDown(eventTimeMs = 1400L, repeatCount = 0))

        // Third press immediately afterward must NOT double-fire (detector reset).
        assertFalse(detector.onVolumeDownActionDown(eventTimeMs = 1500L, repeatCount = 0))

        // Press outside 500 ms window -> false
        assertFalse(detector.onVolumeDownActionDown(eventTimeMs = 2100L, repeatCount = 0))

        // Reset clears previous press state.
        detector.reset()
        assertFalse(detector.onVolumeDownActionDown(eventTimeMs = 2200L, repeatCount = 0))
    }
}
