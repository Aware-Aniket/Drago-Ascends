package com.drago.ascends

import com.drago.ascends.audio.ContinuousMidTaskMode
import com.drago.ascends.audio.EnergyVadSegmenter
import com.drago.ascends.audio.EnergyVadSegmenter.VadEvent
import com.drago.ascends.audio.StreamingVoskVoiceEngine
import com.drago.ascends.audio.VadSensitivity
import com.drago.ascends.audio.VoiceState
import com.drago.ascends.runtime.RuntimeLifecyclePolicy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyVadSegmenterTest {

    private fun makePcmChunk100ms(amplitude: Short): ByteArray {
        val samples = 1600 // 100 ms @ 16 kHz mono
        val buf = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(samples) { i ->
            val signed = if (i % 2 == 0) amplitude else (-amplitude).toShort()
            buf.putShort(signed)
        }
        return buf.array()
    }

    @Test
    fun usesHysteresisDefaultsPresetsAndSpeechGatePolicy() {
        assertEquals(220.0, EnergyVadSegmenter.DEFAULT_SPEECH_RMS_THRESHOLD, 0.001)
        assertEquals(0.6, EnergyVadSegmenter.DEFAULT_KEEP_SPEAKING_FACTOR, 0.001)
        assertEquals(200L, EnergyVadSegmenter.DEFAULT_MIN_SPEECH_MS)
        assertEquals(200L, EnergyVadSegmenter.DEFAULT_PRE_ROLL_MS)
        assertEquals(500L, EnergyVadSegmenter.DEFAULT_END_SILENCE_MS)
        assertEquals(12_000L, EnergyVadSegmenter.DEFAULT_MAX_UTTERANCE_MS)

        assertEquals(160.0, VadSensitivity.LOW.rmsThreshold, 0.001)
        assertEquals(220.0, VadSensitivity.NORMAL.rmsThreshold, 0.001)
        assertEquals(350.0, VadSensitivity.HIGH.rmsThreshold, 0.001)

        // When Vosk guard is active, require recognized words unless user turned speech gate OFF.
        assertFalse(StreamingVoskVoiceEngine.shouldForwardCloudUtterance(guardActive = true, voskSawWords = false, gateEnabled = true))
        assertTrue(StreamingVoskVoiceEngine.shouldForwardCloudUtterance(guardActive = true, voskSawWords = true, gateEnabled = true))
        assertTrue(StreamingVoskVoiceEngine.shouldForwardCloudUtterance(guardActive = true, voskSawWords = false, gateEnabled = false))
        assertTrue(StreamingVoskVoiceEngine.shouldForwardCloudUtterance(guardActive = false, voskSawWords = false, gateEnabled = true))

        // Issue #6 quick-win defaults and mid-task routing policy.
        assertTrue(VoiceState().voskSpeechGateEnabled)
        assertEquals(ContinuousMidTaskMode.QUEUE, VoiceState().continuousMidTaskMode)
        assertFalse(RuntimeLifecyclePolicy.shouldSteerInContinuousMode(isRunning = true, mode = ContinuousMidTaskMode.QUEUE))
        assertTrue(RuntimeLifecyclePolicy.shouldSteerInContinuousMode(isRunning = true, mode = ContinuousMidTaskMode.STEER))
        assertFalse(RuntimeLifecyclePolicy.shouldSteerInContinuousMode(isRunning = false, mode = ContinuousMidTaskMode.STEER))
    }

    @Test
    fun ignoresAmbientNoiseAndDiscardsShortClicksUnder200ms() {
        val events = mutableListOf<VadEvent>()
        val vad = EnergyVadSegmenter(onEvent = { events += it })
        val silence = makePcmChunk100ms(amplitude = 40)
        val click = makePcmChunk100ms(amplitude = 260)

        repeat(20) {
            assertNull(vad.processChunk(silence))
            assertFalse(vad.isSpeaking)
        }

        // 100 ms click (< 200 ms minSpeechMs) followed by silence -> discarded.
        assertNull(vad.processChunk(click))
        assertTrue(vad.isSpeaking)
        repeat(6) {
            assertNull(vad.processChunk(silence))
        }
        assertFalse(vad.isSpeaking)
        assertTrue(events.any { it is VadEvent.SpeechStarted })
        assertTrue(events.any { it is VadEvent.DiscardedShort && it.speechMs == 100 })
    }

    @Test
    fun hysteresisKeepsSoftSyllablesAliveWithoutTriggeringFromIdle() {
        val events = mutableListOf<VadEvent>()
        val vad = EnergyVadSegmenter(onEvent = { events += it })
        assertEquals(132.0, vad.getKeepSpeakingRmsThreshold(), 0.001)

        val silence = makePcmChunk100ms(amplitude = 35)
        val softSyllable = makePcmChunk100ms(amplitude = 160) // > 132 keepSpeaking, < 220 enter
        val quietSpeech = makePcmChunk100ms(amplitude = 250) // POCO F6 quiet speech (215-331)

        // From IDLE, amplitude 160 (< 220 enter) must NOT trigger SPEAKING.
        repeat(5) {
            assertNull(vad.processChunk(softSyllable))
            assertFalse(vad.isSpeaking)
        }

        // Enter SPEAKING with 100 ms @ 250, then 200 ms soft syllable @ 160 -> stays active & counts as speech!
        repeat(2) { assertNull(vad.processChunk(silence)) }
        assertNull(vad.processChunk(quietSpeech))
        assertTrue(vad.isSpeaking)
        assertNull(vad.processChunk(softSyllable))
        assertNull(vad.processChunk(softSyllable))
        assertTrue(vad.isSpeaking)

        // 200 ms of pre-roll + 300 ms of speech + 500 ms of silence.
        repeat(4) { assertNull(vad.processChunk(silence)) }
        val emitted = vad.processChunk(silence)
        assertNotNull(emitted)
        assertEquals(32_000, emitted!!.size)
        val emittedEvent = events.filterIsInstance<VadEvent.UtteranceEmitted>().single()
        assertEquals(300, emittedEvent.speechMs)
        assertEquals(1000, emittedEvent.durationMs)

        // Live threshold updates: HIGH (350) rejects 250; LOW (160) accepts 180.
        vad.setSpeechRmsThreshold(VadSensitivity.HIGH.rmsThreshold)
        assertEquals(210.0, vad.getKeepSpeakingRmsThreshold(), 0.001)
        repeat(4) {
            assertNull(vad.processChunk(quietSpeech))
            assertFalse(vad.isSpeaking)
        }
        vad.setSpeechRmsThreshold(VadSensitivity.LOW.rmsThreshold)
        assertNull(vad.processChunk(makePcmChunk100ms(amplitude = 180)))
        assertTrue(vad.isSpeaking)
    }

    @Test
    fun quietRoomPreservesSoftStartAndDoesNotLearnFromSpeech() {
        val vad = EnergyVadSegmenter()
        val idle = makePcmChunk100ms(30)
        val speech = makePcmChunk100ms(185)
        repeat(4) { assertNull(vad.processChunk(idle)) }
        val threshold = vad.getSpeechRmsThreshold()
        assertTrue(threshold in 160.0..184.0)
        assertNull(vad.processChunk(speech))
        assertTrue(vad.isSpeaking)
        // A soft syllable after the attack still counts toward the minimum duration.
        assertNull(vad.processChunk(makePcmChunk100ms(125)))
        repeat(4) { assertNull(vad.processChunk(idle)) }
        val utterance = requireNotNull(vad.processChunk(idle))
        assertEquals(28_800, utterance.size)
        assertEquals(threshold, vad.getSpeechRmsThreshold(), 0.001)
        vad.reset()
        assertEquals(220.0, vad.getSpeechRmsThreshold(), 0.001)
        assertEquals(0.0, vad.lastChunkRms, 0.001)
    }

    @Test
    fun noisyRoomRejectsSmallRisesAndStillEndsLoudSpeech() {
        val vad = EnergyVadSegmenter()
        val noise = makePcmChunk100ms(190)
        repeat(10) { assertNull(vad.processChunk(noise)) }
        assertTrue(vad.getSpeechRmsThreshold() > 250)
        assertNull(vad.processChunk(makePcmChunk100ms(245)))
        assertFalse(vad.isSpeaking)
        val gate = vad.getSpeechRmsThreshold()
        repeat(3) { assertNull(vad.processChunk(makePcmChunk100ms(600))) }
        assertTrue(vad.isSpeaking)
        assertEquals(gate, vad.getSpeechRmsThreshold(), 0.001)
        repeat(4) { assertNull(vad.processChunk(noise)) }
        assertNotNull(vad.processChunk(noise))
        assertFalse(vad.isSpeaking)
        repeat(8) { assertNull(vad.processChunk(makePcmChunk100ms(30))) }
        assertTrue(vad.getSpeechRmsThreshold() < 220.0)
    }

    @Test
    fun steadyFanAtStartupDoesNotEmitUploadsOrSuppressFollowingCommand() {
        val events = mutableListOf<VadEvent>()
        val vad = EnergyVadSegmenter(onEvent = { events += it })
        val fan = makePcmChunk100ms(275)
        repeat(130) { assertNull(vad.processChunk(fan)) }
        assertEquals(1, events.filterIsInstance<VadEvent.StationaryNoise>().size)
        assertFalse(vad.isSpeaking)
        repeat(3) { assertNull(vad.processChunk(makePcmChunk100ms(700))) }
        repeat(4) { assertNull(vad.processChunk(fan)) }
        assertNotNull(vad.processChunk(fan))
    }

    @Test
    fun recognizedSpeechIsNotReclassifiedAsSteadyNoise() {
        val vad = EnergyVadSegmenter()
        val sustained = makePcmChunk100ms(275)
        repeat(14) { assertNull(vad.processChunk(sustained, hasSpeechEvidence = true)) }
        val quiet = makePcmChunk100ms(20)
        repeat(4) { assertNull(vad.processChunk(quiet)) }
        assertNotNull(vad.processChunk(quiet))
    }

    @Test
    fun extraRecognitionFrameAndPartialPcmReadsPreserveCommandBoundaries() {
        val vad = EnergyVadSegmenter()
        val speech = makePcmChunk100ms(500)
        val quiet = makePcmChunk100ms(0)
        assertNull(vad.processChunk(speech, length = 1))
        assertFalse(vad.isSpeaking)
        repeat(4) { assertNull(vad.processChunk(speech, length = 1_601)) }
        repeat(5) { assertNull(vad.processChunk(quiet, extraSilenceMs = 100L)) }
        assertTrue(vad.isSpeaking)
        val utterance = requireNotNull(vad.processChunk(quiet, extraSilenceMs = 100L))
        assertEquals(25_600, utterance.size)
        assertFalse(vad.isSpeaking)
    }

    @Test
    fun capsRunawayUtteranceAtMaxDurationAndResetClearsState() {
        val vad = EnergyVadSegmenter(
            EnergyVadSegmenter.Config(
                speechRmsThreshold = 220.0,
                preRollMs = 200L,
                endSilenceMs = 600L,
                minSpeechMs = 200L,
                maxUtteranceMs = 1_000L,
            ),
        )
        val speech = makePcmChunk100ms(amplitude = 3000)

        repeat(9) { assertNull(vad.processChunk(speech)) }
        val capped = vad.processChunk(speech)
        assertNotNull(capped)
        assertEquals(32_000, capped!!.size)
        assertFalse(vad.isSpeaking)

        assertNull(vad.processChunk(speech))
        assertTrue(vad.isSpeaking)
        vad.reset()
        assertFalse(vad.isSpeaking)
    }
}
