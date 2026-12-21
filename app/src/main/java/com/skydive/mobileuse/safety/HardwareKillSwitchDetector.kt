package com.skydive.mobileuse.safety

/**
 * Pure-Kotlin detector for the double-press Volume Down hardware kill switch.
 * Key-hold repeats (`repeatCount > 0`) are strictly ignored so normal volume lowering works.
 */
class HardwareKillSwitchDetector(
    private val doublePressWindowMs: Long = DEFAULT_DOUBLE_PRESS_WINDOW_MS,
) {
    private var lastPressEventTimeMs: Long = NO_PREVIOUS_PRESS

    @Synchronized
    fun onVolumeDownActionDown(eventTimeMs: Long, repeatCount: Int): Boolean {
        if (repeatCount > 0) return false

        val previous = lastPressEventTimeMs
        val delta = eventTimeMs - previous
        return if (previous != NO_PREVIOUS_PRESS && delta in 0L..doublePressWindowMs) {
            lastPressEventTimeMs = NO_PREVIOUS_PRESS
            true
        } else {
            lastPressEventTimeMs = eventTimeMs
            false
        }
    }

    @Synchronized
    fun reset() {
        lastPressEventTimeMs = NO_PREVIOUS_PRESS
    }

    companion object {
        const val DEFAULT_DOUBLE_PRESS_WINDOW_MS = 500L
        private const val NO_PREVIOUS_PRESS = -1L
    }
}
