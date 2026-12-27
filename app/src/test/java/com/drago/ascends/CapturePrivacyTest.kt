package com.drago.ascends

import com.drago.ascends.capture.CaptureServiceState
import com.drago.ascends.capture.CaptureWindow
import com.drago.ascends.capture.CapturedFrame
import com.drago.ascends.capture.FrameEmitReason
import com.drago.ascends.capture.ScreenCaptureState
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class CapturePrivacyTest {
    @Test fun framesBelongOnlyToTheExactWindowThatProducedThem() {
        val original = CaptureWindow("com.example.clock", "Main", 10)
        val frame = CapturedFrame(1, 500, 2, 2, 2, byteArrayOf(1), 0f, FrameEmitReason.FIRST_FRAME, original)
        val active = ScreenCaptureState(serviceState = CaptureServiceState.ACTIVE, lastFrame = frame)
        assertSame(frame, active.frameFor(original, original.packageName))
        assertNull(active.frameFor(original, "com.example.other"))
        assertNull(active.frameFor(null, original.packageName))
        assertNull(active.frameFor(CaptureWindow(original.packageName, "Main", 900), original.packageName))
        assertNull(active.copy(serviceState = CaptureServiceState.STOPPED).frameFor(original, original.packageName))
        assertNull(active.copy(isContentSecureOrHidden = true).frameFor(original, original.packageName))
    }

    @Test fun staleFrameIsNeverSharedOutsideAnActiveVisibleSession() {
        val frame = CapturedFrame(1, 10, 2, 2, 2, byteArrayOf(1), 0f, FrameEmitReason.FIRST_FRAME)
        val active = ScreenCaptureState(serviceState = CaptureServiceState.ACTIVE, lastFrame = frame)
        assertSame(frame, active.shareableFrame)
        assertNull(active.copy(isContentSecureOrHidden = true).shareableFrame)
        assertNull(active.copy(pausedByBlackFrame = true).shareableFrame)
        for (state in CaptureServiceState.entries - CaptureServiceState.ACTIVE) {
            assertNull(active.copy(serviceState = state).shareableFrame)
        }
    }
}
