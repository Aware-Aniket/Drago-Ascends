package com.skydive.mobileuse.audio

enum class ContinuousEngineMode(val label: String, val shortLabel: String) {
    VOSK_STREAMING("Vosk Streaming", "Local Vosk"),
    CLOUD_STT_API("API Voice STT", "API Voice"),
    ANDROID_STT("Android STT", "Android STT"),
}

enum class VadSensitivity(
    val label: String,
    val rmsThreshold: Double,
) {
    LOW("Low (160)", 160.0),
    NORMAL("Normal (220)", 220.0),
    HIGH("High (350)", 350.0),
}

enum class ContinuousMidTaskMode(val label: String) {
    QUEUE("Queue commands"),
    STEER("Steer immediately"),
}

enum class VoskModelStatus(val label: String) {
    MISSING("Model missing"),
    DOWNLOADING("Downloading"),
    UNPACKING("Unpacking"),
    READY("Model ready"),
    ERROR("Model error"),
}

data class VoskModelState(
    val status: VoskModelStatus = VoskModelStatus.MISSING,
    val progressPercent: Int = 0,
    val errorMessage: String? = null,
)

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
    val continuousEngineMode: ContinuousEngineMode = ContinuousEngineMode.VOSK_STREAMING,
    val continuousMode: Boolean = false,
    val voskModelStatus: VoskModelStatus = VoskModelStatus.MISSING,
    val voskDownloadProgress: Int = 0,
    val voskModelError: String? = null,
    val voskAudioStreamOpen: Boolean = false,
    val voskFramesGatedForTts: Boolean = false,
    val cloudSttModelId: String = DEFAULT_CLOUD_STT_MODEL_ID,
    val cloudSttHasApiKey: Boolean = false,
    val cloudSttTranscribing: Boolean = false,
    val cloudSttVadSpeaking: Boolean = false,
    val cloudSttStopGuardActive: Boolean = false,
    val cloudSttStatusNotice: String? = null,
    val vadSensitivity: VadSensitivity = VadSensitivity.NORMAL,
    val voskSpeechGateEnabled: Boolean = true,
    val continuousMidTaskMode: ContinuousMidTaskMode = ContinuousMidTaskMode.QUEUE,
    val cloudSttLastRms: Double = 0.0,
    val cloudSttPeakRms: Double = 0.0,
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
) {
    companion object {
        const val CLOUD_STT_LIVE_MODEL_ID = "gemini-transcribe-live-1"
        const val DEFAULT_REST_CLOUD_STT_MODEL_ID = "gemini-3.5-flash-lite"
        const val DEFAULT_CLOUD_STT_MODEL_ID = CLOUD_STT_LIVE_MODEL_ID
    }
}
