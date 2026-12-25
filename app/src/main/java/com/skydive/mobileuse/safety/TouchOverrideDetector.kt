package com.skydive.mobileuse.safety

/**
 * Pure-Kotlin detector distinguishing physical user screen touches from our own
 * [com.skydive.mobileuse.accessibility.GestureExecutor] dispatches (zero Android imports).
 *
 * Uses the same monotonic clock domain as `AccessibilityEvent.getEventTime()`
 * (`SystemClock.uptimeMillis()` on Android).
 */
class TouchOverrideDetector(
    private val windowMarginMs: Long = DEFAULT_DISPATCH_WINDOW_MARGIN_MS,
) {
    @Volatile
    private var lastDispatchStartMs: Long = Long.MIN_VALUE

    @Volatile
    private var lastDispatchEndMs: Long = Long.MIN_VALUE

    @Volatile
    private var dispatchInFlight: Boolean = false

    @Volatile
    private var lastOwnOverlayTouchMs: Long = Long.MIN_VALUE

    fun recordDispatchWindow(
        startMs: Long,
        endMs: Long,
        inFlight: Boolean,
    ) {
        synchronized(this) {
            lastDispatchStartMs = startMs
            lastDispatchEndMs = endMs
            dispatchInFlight = inFlight
        }
    }

    fun recordOwnOverlayTouch(eventTimeMs: Long) {
        synchronized(this) {
            lastOwnOverlayTouchMs = eventTimeMs
        }
    }

    fun isNearOwnOverlayTouch(eventTimeMs: Long): Boolean {
        val ownTime: Long
        synchronized(this) {
            ownTime = lastOwnOverlayTouchMs
        }
        if (ownTime == Long.MIN_VALUE) return false
        val windowStart = if (ownTime <= Long.MIN_VALUE + windowMarginMs) Long.MIN_VALUE else ownTime - windowMarginMs
        val windowEnd = if (ownTime >= Long.MAX_VALUE - windowMarginMs) Long.MAX_VALUE else ownTime + windowMarginMs
        return eventTimeMs in windowStart..windowEnd
    }

    fun reset() {
        synchronized(this) {
            lastDispatchStartMs = Long.MIN_VALUE
            lastDispatchEndMs = Long.MIN_VALUE
            dispatchInFlight = false
            lastOwnOverlayTouchMs = Long.MIN_VALUE
        }
    }

    /**
     * Returns `true` when [eventTimeMs] represents a physical user touch outside our
     * active dispatch window (`[lastDispatchStartMs - 150ms, lastDispatchEndMs + 150ms]`)
     * and outside any recent touch on our own overlay controls.
     */
    fun isExternalUserTouch(
        eventTimeMs: Long,
        eventTypeMatches: Boolean,
        isOwnOverlayPackage: Boolean = false,
    ): Boolean {
        if (!eventTypeMatches || isOwnOverlayPackage) return false
        if (isNearOwnOverlayTouch(eventTimeMs)) return false
        val start: Long
        val end: Long
        val inFlight: Boolean
        synchronized(this) {
            start = lastDispatchStartMs
            end = lastDispatchEndMs
            inFlight = dispatchInFlight
        }
        if (inFlight) return false
        if (start == Long.MIN_VALUE || end == Long.MIN_VALUE) return true
        val windowStart = if (start <= Long.MIN_VALUE + windowMarginMs) Long.MIN_VALUE else start - windowMarginMs
        val windowEnd = if (end >= Long.MAX_VALUE - windowMarginMs) Long.MAX_VALUE else end + windowMarginMs
        return eventTimeMs !in windowStart..windowEnd
    }

    companion object {
        const val DEFAULT_DISPATCH_WINDOW_MARGIN_MS = 150L
        const val DEFAULT_OVERRIDE_HOLD_MS = 2500L
    }
}
