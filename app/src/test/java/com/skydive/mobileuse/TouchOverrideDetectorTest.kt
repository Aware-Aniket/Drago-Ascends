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

    @Test
    fun suppressesOutsideTouchWhenOwnOverlayWasTouchedWithinMargin() {
        val detector = TouchOverrideDetector(windowMarginMs = 150L)

        // User taps ControlPillView at t=3000 -> FLAG_WATCH_OUTSIDE_TOUCH fires at t=3005.
        detector.recordOwnOverlayTouch(eventTimeMs = 3000L)
        assertTrue(detector.isNearOwnOverlayTouch(eventTimeMs = 2850L))
        assertTrue(detector.isNearOwnOverlayTouch(eventTimeMs = 3150L))
        assertFalse(detector.isExternalUserTouch(eventTimeMs = 3005L, eventTypeMatches = true))
        assertFalse(detector.isExternalUserTouch(eventTimeMs = 3150L, eventTypeMatches = true))

        // Touch outside the +-150 ms margin is still detected as external physical touch.
        assertTrue(detector.isExternalUserTouch(eventTimeMs = 3151L, eventTypeMatches = true))
        assertTrue(detector.isExternalUserTouch(eventTimeMs = 2849L, eventTypeMatches = true))

        // reset() clears own-overlay touch history.
        detector.reset()
        assertFalse(detector.isNearOwnOverlayTouch(eventTimeMs = 3000L))
        assertTrue(detector.isExternalUserTouch(eventTimeMs = 3005L, eventTypeMatches = true))
    }
}
