package com.drago.ascends.audio

import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * Pure-Kotlin RMS energy Voice Activity Detector (zero Android deps, JVM unit-testable).
 * Keeps a bounded pre-roll ring while idle so opening consonants are preserved, emits completed
 * utterances after [Config.endSilenceMs] of silence (if >= [Config.minSpeechMs] of speech was
 * heard), and enforces [Config.maxUtteranceMs] to prevent runaway uploads. The selected
 * sensitivity is a baseline. Only idle samples influence the room estimate during normal use.
 */
class EnergyVadSegmenter(
    private val config: Config = Config(),
    private val onEvent: ((VadEvent) -> Unit)? = null,
) {
    data class Config(
        val sampleRateHz: Int = PcmWavEncoder.DEFAULT_SAMPLE_RATE_HZ,
        val speechRmsThreshold: Double = DEFAULT_SPEECH_RMS_THRESHOLD,
        val keepSpeakingFactor: Double = DEFAULT_KEEP_SPEAKING_FACTOR,
        val preRollMs: Long = DEFAULT_PRE_ROLL_MS,
        val endSilenceMs: Long = DEFAULT_END_SILENCE_MS,
        val minSpeechMs: Long = DEFAULT_MIN_SPEECH_MS,
        val maxUtteranceMs: Long = DEFAULT_MAX_UTTERANCE_MS,
    )

    sealed interface VadEvent {
        data class SpeechStarted(val rms: Double, val threshold: Double) : VadEvent
        data class DiscardedShort(val speechMs: Int, val minSpeechMs: Long, val peakRms: Double) : VadEvent
        data class StationaryNoise(val rms: Double) : VadEvent
        data class UtteranceEmitted(val pcmBytes: Int, val durationMs: Int, val speechMs: Int, val peakRms: Double) : VadEvent
    }

    private val bytesPerMs: Double = (config.sampleRateHz * 2.0) / 1000.0
    private val preRollMaxBytes: Int = (config.preRollMs * bytesPerMs).toInt().coerceAtLeast(0)
    private val preRollChunks = ArrayDeque<ByteArray>()
    private var preRollTotalBytes = 0

    @Volatile
    private var speechRmsThreshold: Double = config.speechRmsThreshold.coerceAtLeast(1.0)

    // Calibration is owned by the audio thread. A live sensitivity change invalidates the
    // old estimate without racing the current chunk or losing buffered speech.
    private var calibratedFor = speechRmsThreshold
    private var ambientRms = 0.0
    private var ambientMs = 0.0

    private val utteranceStream = ByteArrayOutputStream()
    private var speaking = false
    private var speechDurationMs = 0.0
    private var silenceDurationMs = 0.0
    private var totalDurationMs = 0.0
    private var utterancePeakRms = 0.0
    private var utteranceMinRms = 0.0

    var lastChunkRms: Double = 0.0
        private set

    val isSpeaking: Boolean
        get() = speaking

    fun getSpeechRmsThreshold(): Double {
        val baseline = speechRmsThreshold
        if (baseline != calibratedFor || ambientMs < CALIBRATION_MS) return baseline
        return (ambientRms * 1.8).coerceIn(baseline * 0.8, baseline * 4.0)
    }

    fun getKeepSpeakingRmsThreshold(): Double {
        val start = getSpeechRmsThreshold()
        val keep = start * config.keepSpeakingFactor.coerceIn(0.1, 1.0)
        // Hysteresis alone can keep a noisy room above the release threshold forever.
        if (speechRmsThreshold != calibratedFor || ambientMs < CALIBRATION_MS) return keep
        return maxOf(keep, ambientRms * 1.2).coerceAtMost(start)
    }

    fun setSpeechRmsThreshold(threshold: Double) {
        speechRmsThreshold = threshold.coerceAtLeast(1.0)
    }

    fun processChunk(
        chunk: ByteArray,
        length: Int = chunk.size,
        extraSilenceMs: Long = 0L,
        hasSpeechEvidence: Boolean = false,
    ): ByteArray? {
        val safeLen = length.coerceIn(0, chunk.size) / 2 * 2
        if (safeLen < 2) return null

        if (calibratedFor != speechRmsThreshold) resetCalibration()
        val rms = computeRms(chunk, safeLen)
        lastChunkRms = rms
        val enterThreshold = getSpeechRmsThreshold()
        val keepThreshold = getKeepSpeakingRmsThreshold()
        val chunkMs = safeLen / bytesPerMs

        if (!speaking) {
            if (rms < enterThreshold) {
                // Weight by elapsed audio rather than number of reads. Track quieter rooms
                // quickly and resist brief, louder transients near the start threshold.
                val timeConstant = if (rms < ambientRms) 100.0 else 500.0
                val weight = if (ambientMs == 0.0) 1.0 else chunkMs / (timeConstant + chunkMs)
                ambientRms += (rms - ambientRms) * weight
                ambientMs += chunkMs
                appendPreRoll(chunk, safeLen)
                return null
            }
            // Transition IDLE -> SPEAKING: flush pre-roll + current chunk.
            speaking = true
            utteranceStream.reset()
            var preBytes = 0
            for (pre in preRollChunks) {
                utteranceStream.write(pre)
                preBytes += pre.size
            }
            preRollChunks.clear()
            preRollTotalBytes = 0

            utteranceStream.write(chunk, 0, safeLen)
            speechDurationMs = chunkMs
            silenceDurationMs = 0.0
            totalDurationMs = (preBytes / bytesPerMs) + chunkMs
            utterancePeakRms = rms
            utteranceMinRms = rms
            onEvent?.invoke(VadEvent.SpeechStarted(rms = rms, threshold = enterThreshold))

            return if (totalDurationMs >= config.maxUtteranceMs) {
                finalizeUtterance()
            } else {
                null
            }
        }

        // Already speaking: use lower hysteresis threshold so soft syllables don't cut out mid-word.
        val isSpeechFrame = rms >= keepThreshold
        utteranceStream.write(chunk, 0, safeLen)
        totalDurationMs += chunkMs
        if (rms > utterancePeakRms) {
            utterancePeakRms = rms
        }
        utteranceMinRms = minOf(utteranceMinRms, rms)
        // A fan already above the initial threshold would otherwise trigger 12-second
        // uploads before we ever see an idle frame. Only learn a weak, sustained,
        // nearly constant signal. Do not absorb a changing or loud voice into the floor.
        if (!hasSpeechEvidence && speechDurationMs + chunkMs >= STATIONARY_NOISE_MS &&
            utterancePeakRms <= speechRmsThreshold * 2.0 &&
            utterancePeakRms <= utteranceMinRms * 1.15
        ) {
            ambientRms = (utterancePeakRms + utteranceMinRms) / 2.0
            ambientMs = CALIBRATION_MS
            resetUtterance()
            onEvent?.invoke(VadEvent.StationaryNoise(ambientRms))
            return null
        }
        if (isSpeechFrame) {
            speechDurationMs += chunkMs
            silenceDurationMs = 0.0
        } else {
            silenceDurationMs += chunkMs
        }

        val silenceTargetMs = config.endSilenceMs + extraSilenceMs.coerceAtLeast(0L)
        return if (totalDurationMs >= config.maxUtteranceMs || silenceDurationMs >= silenceTargetMs) {
            finalizeUtterance()
        } else {
            null
        }
    }

    fun reset() {
        resetCalibration()
        resetUtterance()
        lastChunkRms = 0.0
    }

    private fun resetCalibration() {
        calibratedFor = speechRmsThreshold
        ambientRms = 0.0
        ambientMs = 0.0
    }

    private fun resetUtterance() {
        preRollChunks.clear()
        preRollTotalBytes = 0
        utteranceStream.reset()
        speaking = false
        speechDurationMs = 0.0
        silenceDurationMs = 0.0
        totalDurationMs = 0.0
        utterancePeakRms = 0.0
        utteranceMinRms = 0.0
    }

    private fun finalizeUtterance(): ByteArray? {
        val pcm = utteranceStream.toByteArray()
        val speechMs = speechDurationMs.toInt()
        val durationMs = totalDurationMs.toInt()
        val peak = utterancePeakRms
        val meetsMinSpeech = speechDurationMs >= config.minSpeechMs
        resetUtterance()
        if (meetsMinSpeech && pcm.isNotEmpty()) {
            onEvent?.invoke(
                VadEvent.UtteranceEmitted(
                    pcmBytes = pcm.size,
                    durationMs = durationMs,
                    speechMs = speechMs,
                    peakRms = peak,
                ),
            )
            return pcm
        }
        onEvent?.invoke(
            VadEvent.DiscardedShort(
                speechMs = speechMs,
                minSpeechMs = config.minSpeechMs,
                peakRms = peak,
            ),
        )
        return null
    }

    private fun appendPreRoll(chunk: ByteArray, length: Int) {
        if (preRollMaxBytes <= 0) return
        val copy = chunk.copyOf(length)
        preRollChunks.addLast(copy)
        preRollTotalBytes += copy.size
        while (preRollTotalBytes > preRollMaxBytes && preRollChunks.isNotEmpty()) {
            val removed = preRollChunks.removeFirst()
            preRollTotalBytes -= removed.size
        }
    }

    companion object {
        const val DEFAULT_SPEECH_RMS_THRESHOLD = 220.0
        const val DEFAULT_KEEP_SPEAKING_FACTOR = 0.6
        const val DEFAULT_PRE_ROLL_MS = 200L
        const val DEFAULT_END_SILENCE_MS = 500L
        const val DEFAULT_MIN_SPEECH_MS = 200L
        const val DEFAULT_MAX_UTTERANCE_MS = 12_000L
        private const val CALIBRATION_MS = 400.0
        private const val STATIONARY_NOISE_MS = 1_200.0

        fun computeRms(pcm16: ByteArray, length: Int = pcm16.size): Double {
            val safeLen = (length.coerceIn(0, pcm16.size) / 2) * 2
            if (safeLen == 0) return 0.0
            val sampleCount = safeLen / 2
            var sumSquares = 0.0
            var i = 0
            while (i < safeLen) {
                val lo = pcm16[i].toInt() and 0xFF
                val hi = pcm16[i + 1].toInt()
                val sample = ((hi shl 8) or lo).toShort().toDouble()
                sumSquares += sample * sample
                i += 2
            }
            return sqrt(sumSquares / sampleCount)
        }
    }
}
