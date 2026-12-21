package com.skydive.mobileuse.audio

enum class VoicePhase(val label: String) {
    IDLE("Idle"),
    LISTENING("Listening"),
    THINKING("Thinking"),
    SPEAKING("Speaking"),
    ERROR("Error"),
}

data class VoiceState(
    val phase: VoicePhase = VoicePhase.IDLE,
    val sttAvailable: Boolean = false,
    val offlineSttSupported: Boolean = false,
    val usingOfflineStt: Boolean = false,
    val preferOffline: Boolean = true,
    val continuousMode: Boolean = false,
    val suppressedForTts: Boolean = false,
    val ttsReady: Boolean = false,
    val ttsMuted: Boolean = true,
    val partialTranscript: String = "",
    val finalTranscript: String = "",
    val lastSpokenReply: String = "",
    val lastBargeInLatencyMs: Long? = null,
    val bargeInCount: Int = 0,
    val statusNotice: String? = null,
    val lastError: String? = null,
)
