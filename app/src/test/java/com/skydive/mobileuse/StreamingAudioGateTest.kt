package com.skydive.mobileuse

import com.skydive.mobileuse.audio.StreamingAudioGate
import com.skydive.mobileuse.audio.StreamingAudioGate.FrameAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingAudioGateTest {

    @Test
    fun gatesFramesDuringTtsAndCooldownThenResetsOnce() {
        val gate = StreamingAudioGate(defaultCooldownMs = 350L)

        assertEquals(FrameAction.FEED, gate.evaluateFrame(nowMs = 100L))
        assertFalse(gate.isSuppressed(100L))

        gate.onTtsStarted()
        assertEquals(FrameAction.DROP_SUPPRESSED, gate.evaluateFrame(nowMs = 200L))
        assertTrue(gate.isSuppressed(200L))

        gate.onTtsStopped(nowMs = 1000L)
        assertEquals(FrameAction.DROP_SUPPRESSED, gate.evaluateFrame(nowMs = 1000L))
        assertEquals(FrameAction.DROP_SUPPRESSED, gate.evaluateFrame(nowMs = 1349L))
        assertTrue(gate.isSuppressed(1349L))

        assertFalse(gate.isSuppressed(1350L))
        assertEquals(FrameAction.RESET_THEN_FEED, gate.evaluateFrame(nowMs = 1350L))
        assertEquals(FrameAction.FEED, gate.evaluateFrame(nowMs = 1450L))
    }

    @Test
    fun zeroCooldownBargeInResetsImmediatelyAndResetClearsAll() {
        val gate = StreamingAudioGate(defaultCooldownMs = 350L)
        gate.onTtsStarted()
        gate.onTtsStopped(nowMs = 500L, cooldownMs = 0L)
        assertFalse(gate.isSuppressed(500L))
        assertEquals(FrameAction.RESET_THEN_FEED, gate.evaluateFrame(nowMs = 500L))
        assertEquals(FrameAction.FEED, gate.evaluateFrame(nowMs = 510L))

        gate.onTtsStarted()
        gate.reset()
        assertEquals(FrameAction.FEED, gate.evaluateFrame(nowMs = 600L))
        assertFalse(gate.isSuppressed(600L))
    }

    @Test
    fun deduplicatesBlankAndUnchangedPartials() {
        assertFalse(StreamingAudioGate.shouldEmitPartial("", ""))
        assertFalse(StreamingAudioGate.shouldEmitPartial("   ", ""))
        assertFalse(StreamingAudioGate.shouldEmitPartial("wait", "wait"))
        assertTrue(StreamingAudioGate.shouldEmitPartial("wait", ""))
        assertTrue(StreamingAudioGate.shouldEmitPartial("wait wait", "wait"))
    }
}
