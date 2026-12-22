package com.skydive.mobileuse.audio

/**
 * Pure-Kotlin, thread-safe frame-gating state machine used by [StreamingVoskVoiceEngine].
 * Keeps AudioRecord open continuously while draining and discarding frames during TTS playback
 * (plus a short echo cooldown) and signaling a single recognizer reset when feeding resumes.
 */
class StreamingAudioGate(
    private val defaultCooldownMs: Long = DEFAULT_COOLDOWN_MS,
) {
    enum class FrameAction {
        FEED,
        DROP_SUPPRESSED,
        RESET_THEN_FEED,
    }

    private val lock = Any()
    private var ttsSpeaking = false
    private var cooldownUntilMs = 0L
    private var needsResetAfterSuppression = false

    fun onTtsStarted() {
        synchronized(lock) {
            ttsSpeaking = true
            needsResetAfterSuppression = true
        }
    }

    fun onTtsStopped(nowMs: Long, cooldownMs: Long = defaultCooldownMs) {
        synchronized(lock) {
            ttsSpeaking = false
            val safeCooldown = cooldownMs.coerceAtLeast(0L)
            cooldownUntilMs = if (safeCooldown > 0L) nowMs + safeCooldown else 0L
            if (safeCooldown == 0L && !needsResetAfterSuppression) {
                return
            }
            needsResetAfterSuppression = true
        }
    }

    fun isSuppressed(nowMs: Long): Boolean = synchronized(lock) {
        ttsSpeaking || nowMs < cooldownUntilMs
    }

    fun evaluateFrame(nowMs: Long): FrameAction = synchronized(lock) {
        if (ttsSpeaking || nowMs < cooldownUntilMs) {
            return FrameAction.DROP_SUPPRESSED
        }
        if (needsResetAfterSuppression) {
            needsResetAfterSuppression = false
            cooldownUntilMs = 0L
            return FrameAction.RESET_THEN_FEED
        }
        return FrameAction.FEED
    }

    fun reset() {
        synchronized(lock) {
            ttsSpeaking = false
            cooldownUntilMs = 0L
            needsResetAfterSuppression = false
        }
    }

    companion object {
        const val DEFAULT_COOLDOWN_MS = 350L

        fun shouldEmitPartial(newPartial: String, lastPartial: String): Boolean =
            newPartial.isNotBlank() && newPartial != lastPartial
    }
}
