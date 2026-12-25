package com.skydive.mobileuse

import com.skydive.mobileuse.safety.TouchOverrideDetector
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchOverrideDetectorTest {

    @Test
    fun suppressesTouchesInsidePlusMinus150MsDispatchWindowAndTriggersOutside() {
        val detector = TouchOverrideDetector(windowMarginMs = 150L)

        // Prior to any dispatch, external touches trigger immediately.
        assertTrue(detector.isExternalUserTouch(eventTimeMs = 500L, eventTypeMatches = true))

        // While dispatch is actively in flight, suppress touch events.
        detector.recordDispatchWindow(startMs = 1000L, endMs = 1000L, inFlight = true)
        assertFalse(detector.isExternalUserTouch(eventTimeMs = 1000L, eventTypeMatches = true))
        assertFalse(detector.isExternalUserTouch(eventTimeMs = 1500L, eventTypeMatches = true))

        // Dispatch completes [1000, 1060] -> protected window is [850, 1210].
        detector.recordDispatchWindow(startMs = 1000L, endMs = 1060L, inFlight = false)
        assertFalse(detector.isExternalUserTouch(eventTimeMs = 850L, eventTypeMatches = true))
        assertFalse(detector.isExternalUserTouch(eventTimeMs = 1030L, eventTypeMatches = true))
        assertFalse(detector.isExternalUserTouch(eventTimeMs = 1210L, eventTypeMatches = true))

        // 1 ms outside either edge is detected as physical user touch.
        assertTrue(detector.isExternalUserTouch(eventTimeMs = 849L, eventTypeMatches = true))
        assertTrue(detector.isExternalUserTouch(eventTimeMs = 1211L, eventTypeMatches = true))

        // Non-matching event types and own overlay package touches are ignored.
        assertFalse(detector.isExternalUserTouch(eventTimeMs = 2000L, eventTypeMatches = false))
        assertFalse(
            detector.isExternalUserTouch(
                eventTimeMs = 2000L,
                eventTypeMatches = true,
                isOwnOverlayPackage = true,
            ),
        )
    }
}
