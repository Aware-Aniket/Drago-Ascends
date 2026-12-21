package com.skydive.mobileuse.audio

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Keyless local voice engine built strictly on Android SpeechRecognizer (offline-first with
 * single retry fallback to standard recognizer) and Android TextToSpeech configured with
 * USAGE_VOICE_COMMUNICATION / CONTENT_TYPE_SPEECH and instant barge-in / STOP interruption.
 */
class LocalVoiceEngine(
    context: Context,
    private val onPartialTranscript: (String) -> Boolean = { false },
    private val onFatalListeningError: (String) -> Unit = {},
    private val onFinalTranscript: (String) -> Unit,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var usingOfflineInstance = false
    private var hasRetriedStandardStt = false
    private var stopConsumedForUtterance = false
    private var continuousRestartRunnable: Runnable? = null
    private var activeUtteranceId: String? = null
    private var destroyed = false

    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    init {
        runOnMain {
            refreshCapabilities()
            initTextToSpeech()
        }
    }

    fun setPreferOffline(preferOffline: Boolean) {
        _state.update {
            it.copy(
                preferOffline = preferOffline,
                statusNotice = null,
            )
        }
    }

    fun setContinuousMode(enabled: Boolean) {
        runOnMain {
            if (destroyed) return@runOnMain
            cancelContinuousRestart()
            _state.update {
                it.copy(
                    continuousMode = enabled,
                    statusNotice = if (enabled) "Continuous voice mode ON" else "Continuous voice mode OFF",
                )
            }
            if (!enabled) {
                destroyRecognizerInternal()
                _state.update { current ->
                    current.copy(
                        phase = if (current.phase == VoicePhase.LISTENING) VoicePhase.IDLE else current.phase,
                        partialTranscript = "",
                        suppressedForTts = false,
                    )
                }
            }
            Log.d(TAG, "LocalVoiceEngine continuousMode=$enabled")
        }
    }

    fun setTtsMuted(muted: Boolean) {
        _state.update { it.copy(ttsMuted = muted) }
        if (muted) {
            interruptSpeaking("TTS muted")
        }
    }

    fun setThinking(thinking: Boolean) {
        _state.update { current ->
            val nextPhase = when {
                thinking -> VoicePhase.THINKING
                current.phase == VoicePhase.THINKING -> VoicePhase.IDLE
                else -> current.phase
            }
            current.copy(phase = nextPhase)
        }
    }

    fun startListening() {
        runOnMain {
            if (destroyed) return@runOnMain
            cancelContinuousRestart()
            refreshCapabilities()
            hasRetriedStandardStt = false
            // Always silence any active TTS immediately before opening the mic (instant barge-in).
            interruptSpeakingInternal(reason = "Start listening barge-in", targetPhaseAfterStop = VoicePhase.IDLE)
            startListeningInternal(forceStandard = !_state.value.preferOffline)
        }
    }

    fun interruptAndStartListening() {
        runOnMain {
            if (destroyed) return@runOnMain
            cancelContinuousRestart()
            refreshCapabilities()
            hasRetriedStandardStt = false
            interruptSpeakingInternal(reason = "User barge-in", targetPhaseAfterStop = VoicePhase.IDLE)
            startListeningInternal(forceStandard = !_state.value.preferOffline)
        }
    }

    fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        runOnMain {
            if (destroyed) return@runOnMain
            if (_state.value.ttsMuted) {
                Log.d(TAG, "TTS muted; skipping audio playback for reply len=${clean.length}")
                _state.update {
                    it.copy(
                        lastSpokenReply = clean,
                        phase = if (it.phase == VoicePhase.THINKING) VoicePhase.IDLE else it.phase,
                        statusNotice = "Reply muted (TTS mute ON).",
                    )
                }
                return@runOnMain
            }

            val engine = tts
            if (engine == null || !_state.value.ttsReady) {
                _state.update {
                    it.copy(
                        lastSpokenReply = clean,
                        phase = VoicePhase.IDLE,
                        statusNotice = "TextToSpeech not ready yet.",
                    )
                }
                return@runOnMain
            }

            // TTS echo guard: only pause/suppress STT when audio playback will actually run.
            if (!VoiceReplyFormatter.shouldSuppressSttForSpeak(ttsMuted = _state.value.ttsMuted, ttsReady = _state.value.ttsReady)) {
                return@runOnMain
            }
            cancelContinuousRestart()
            destroyRecognizerInternal()
            val utteranceId = "skydive_${UUID.randomUUID().toString().take(8)}"
            activeUtteranceId = utteranceId
            _state.update {
                it.copy(
                    phase = VoicePhase.SPEAKING,
                    suppressedForTts = it.continuousMode,
                    partialTranscript = "",
                    lastSpokenReply = clean,
                    lastError = null,
                )
            }
            val result = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                activeUtteranceId = null
                _state.update {
                    it.copy(
                        phase = VoicePhase.ERROR,
                        suppressedForTts = false,
                        lastError = "TextToSpeech.speak() failed (result=$result).",
                    )
                }
            } else {
                Log.d(TAG, "TTS speaking utterance=$utteranceId len=${clean.length}")
            }
        }
    }

    fun interruptSpeaking(reason: String = "Manual interrupt") {
        runOnMain {
            interruptSpeakingInternal(reason = reason, targetPhaseAfterStop = VoicePhase.IDLE)
        }
    }

    fun stopAll(
        reason: String = "Stop requested",
        disableContinuous: Boolean = false,
    ) {
        runOnMain {
            cancelContinuousRestart()
            interruptSpeakingInternal(reason = reason, targetPhaseAfterStop = VoicePhase.IDLE)
            destroyRecognizerInternal()
            _state.update {
                it.copy(
                    phase = VoicePhase.IDLE,
                    continuousMode = if (disableContinuous) false else it.continuousMode,
                    suppressedForTts = false,
                    partialTranscript = "",
                    statusNotice = reason,
                )
            }
            Log.d(TAG, "LocalVoiceEngine.stopAll(disableContinuous=$disableContinuous): $reason")
        }
    }

    fun destroy() {
        runOnMain {
            if (destroyed) return@runOnMain
            destroyed = true
            cancelContinuousRestart()
            destroyRecognizerInternal()
            tts?.let { engine ->
                try {
                    engine.stop()
                    engine.shutdown()
                } catch (e: Exception) {
                    Log.w(TAG, "TTS shutdown ignored: ${e.message}")
                }
            }
            tts = null
            activeUtteranceId = null
            Log.d(TAG, "LocalVoiceEngine destroyed")
        }
    }

    private fun refreshCapabilities() {
        val sttAvailable = SpeechRecognizer.isRecognitionAvailable(appContext)
        val offlineSupported = SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        _state.update {
            it.copy(
                sttAvailable = sttAvailable,
                offlineSttSupported = offlineSupported,
            )
        }
    }

    private fun initTextToSpeech() {
        tts = TextToSpeech(appContext) { status ->
            runOnMain {
                if (destroyed) return@runOnMain
                if (status != TextToSpeech.SUCCESS) {
                    Log.w(TAG, "TextToSpeech init failed (status=$status)")
                    _state.update {
                        it.copy(
                            ttsReady = false,
                            lastError = "TextToSpeech init failed (status=$status).",
                        )
                    }
                    return@runOnMain
                }

                val engine = tts ?: return@runOnMain
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                engine.setAudioAttributes(audioAttrs)

                val langResult = engine.setLanguage(Locale.getDefault())
                if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                    langResult == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    engine.setLanguage(Locale.US)
                }

                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        runOnMain {
                            if (utteranceId == activeUtteranceId) {
                                cancelContinuousRestart()
                                destroyRecognizerInternal()
                                _state.update {
                                    it.copy(
                                        phase = VoicePhase.SPEAKING,
                                        suppressedForTts = it.continuousMode,
                                    )
                                }
                            }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        runOnMain {
                            if (utteranceId == activeUtteranceId) {
                                activeUtteranceId = null
                                _state.update { current ->
                                    current.copy(
                                        phase = if (current.phase == VoicePhase.SPEAKING) VoicePhase.IDLE else current.phase,
                                        suppressedForTts = false,
                                    )
                                }
                                if (_state.value.continuousMode && !_state.value.ttsMuted) {
                                    scheduleContinuousRestart(TTS_ECHO_COOLDOWN_MS, "TTS echo cooldown")
                                }
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        handleTtsError(utteranceId)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        handleTtsError(utteranceId, errorCode)
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        runOnMain {
                            if (utteranceId == activeUtteranceId) {
                                activeUtteranceId = null
                                _state.update { current ->
                                    current.copy(
                                        phase = if (current.phase == VoicePhase.SPEAKING) VoicePhase.IDLE else current.phase,
                                        suppressedForTts = false,
                                    )
                                }
                            }
                        }
                    }
                })

                _state.update { it.copy(ttsReady = true) }
                Log.d(TAG, "LocalVoiceEngine TTS ready (USAGE_VOICE_COMMUNICATION / CONTENT_TYPE_SPEECH)")
            }
        }
    }

    private fun handleTtsError(utteranceId: String?, errorCode: Int = -1) {
        runOnMain {
            if (utteranceId == activeUtteranceId) {
                activeUtteranceId = null
                _state.update {
                    it.copy(
                        phase = VoicePhase.ERROR,
                        suppressedForTts = false,
                        lastError = if (errorCode >= 0) {
                            "TTS playback error (code=$errorCode)."
                        } else {
                            "TTS playback error."
                        },
                    )
                }
                if (_state.value.continuousMode && !_state.value.ttsMuted) {
                    scheduleContinuousRestart(TTS_ECHO_COOLDOWN_MS, "TTS error recovery")
                }
            }
        }
    }

    private fun startListeningInternal(forceStandard: Boolean) {
        val current = _state.value
        val useOffline = !forceStandard && current.preferOffline && current.offlineSttSupported
        if (!useOffline && !current.sttAvailable) {
            _state.update {
                it.copy(
                    phase = VoicePhase.ERROR,
                    lastError = "No SpeechRecognizer service available on this device.",
                )
            }
            return
        }

        destroyRecognizerInternal()
        stopConsumedForUtterance = false

        val recognizer = try {
            if (useOffline) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
            } else {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }
        } catch (e: Exception) {
            if (useOffline && !hasRetriedStandardStt && current.sttAvailable) {
                hasRetriedStandardStt = true
                Log.w(TAG, "On-device SpeechRecognizer creation failed (${e.message}); falling back to standard")
                _state.update {
                    it.copy(statusNotice = "Offline recognizer unavailable; retrying with standard STT.")
                }
                startListeningInternal(forceStandard = true)
                return
            }
            _state.update {
                it.copy(
                    phase = VoicePhase.ERROR,
                    lastError = "Failed to start SpeechRecognizer: ${e.message ?: "error"}",
                )
            }
            return
        }

        usingOfflineInstance = useOffline
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(createRecognitionListener())

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, useOffline || current.preferOffline)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        _state.update {
            it.copy(
                phase = VoicePhase.LISTENING,
                suppressedForTts = false,
                usingOfflineStt = useOffline,
                partialTranscript = "",
                lastError = null,
                statusNotice = if (useOffline) {
                    if (it.continuousMode) "Continuous listening (offline STT)" else "Listening (offline STT)"
                } else {
                    if (it.continuousMode) "Continuous listening (standard STT)" else it.statusNotice ?: "Listening (standard STT)"
                },
            )
        }

        try {
            recognizer.startListening(intent)
            Log.d(TAG, "SpeechRecognizer listening (offline=$useOffline)")
        } catch (e: Exception) {
            destroyRecognizerInternal()
            _state.update {
                it.copy(
                    phase = VoicePhase.ERROR,
                    lastError = "startListening failed: ${e.message ?: "error"}",
                )
            }
        }
    }

    private fun createRecognitionListener(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.update { it.copy(phase = VoicePhase.LISTENING) }
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            Log.w(TAG, "SpeechRecognizer error=$error (offline=$usingOfflineInstance)")
            if (!hasRetriedStandardStt &&
                _state.value.sttAvailable &&
                VoiceReplyFormatter.shouldFallbackToOnlineStt(error, usingOfflineInstance)
            ) {
                hasRetriedStandardStt = true
                _state.update {
                    it.copy(statusNotice = "Offline speech pack unavailable; retried with standard STT.")
                }
                startListeningInternal(forceStandard = true)
                return
            }

            destroyRecognizerInternal()
            val message = VoiceReplyFormatter.mapSpeechErrorCode(error)
            val isFatal = error == VoiceReplyFormatter.ERROR_INSUFFICIENT_PERMISSIONS ||
                error == VoiceReplyFormatter.ERROR_AUDIO
            val isBenignSilence = error == VoiceReplyFormatter.ERROR_NO_MATCH ||
                error == VoiceReplyFormatter.ERROR_SPEECH_TIMEOUT

            if (isFatal) {
                cancelContinuousRestart()
                _state.update {
                    it.copy(
                        phase = VoicePhase.ERROR,
                        continuousMode = false,
                        suppressedForTts = false,
                        partialTranscript = "",
                        lastError = message,
                    )
                }
                onFatalListeningError(message)
                return
            }

            if (isBenignSilence && _state.value.continuousMode && !stopConsumedForUtterance) {
                _state.update {
                    it.copy(
                        phase = VoicePhase.IDLE,
                        partialTranscript = "",
                        lastError = null,
                        statusNotice = "Listening continuously…",
                    )
                }
                scheduleContinuousRestart(CONTINUOUS_RESTART_BACKOFF_MS, "Continuous retry after silence")
                return
            }

            _state.update {
                it.copy(
                    phase = if (isBenignSilence) VoicePhase.IDLE else VoicePhase.ERROR,
                    partialTranscript = "",
                    lastError = message,
                )
            }
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val transcript = matches?.firstOrNull()?.trim().orEmpty()
            val alreadyStopped = stopConsumedForUtterance
            destroyRecognizerInternal()
            if (alreadyStopped) {
                return
            }
            if (transcript.isEmpty()) {
                _state.update {
                    it.copy(
                        phase = VoicePhase.IDLE,
                        partialTranscript = "",
                        statusNotice = if (it.continuousMode) "Listening continuously…" else "No speech recognized.",
                    )
                }
                if (_state.value.continuousMode) {
                    scheduleContinuousRestart(CONTINUOUS_RESTART_BACKOFF_MS, "Continuous retry after empty result")
                }
                return
            }
            Log.d(TAG, "STT final transcript (offline=$usingOfflineInstance): \"$transcript\"")
            _state.update {
                it.copy(
                    phase = VoicePhase.IDLE,
                    partialTranscript = "",
                    finalTranscript = transcript,
                    lastError = null,
                )
            }
            onFinalTranscript(transcript)
            if (_state.value.continuousMode &&
                !stopConsumedForUtterance &&
                activeUtteranceId == null &&
                _state.value.phase != VoicePhase.SPEAKING
            ) {
                scheduleContinuousRestart(CONTINUOUS_RESTART_BACKOFF_MS, "Continuous next turn")
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (stopConsumedForUtterance) return
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (partial.isNotEmpty()) {
                _state.update { it.copy(partialTranscript = partial) }
                val consumedAsStop = onPartialTranscript(partial)
                if (consumedAsStop) {
                    stopConsumedForUtterance = true
                    cancelContinuousRestart()
                    destroyRecognizerInternal()
                }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun interruptSpeakingInternal(reason: String, targetPhaseAfterStop: VoicePhase) {
        val wasSpeaking = _state.value.phase == VoicePhase.SPEAKING || activeUtteranceId != null
        val t0 = SystemClock.elapsedRealtime()
        activeUtteranceId = null
        try {
            tts?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "tts.stop() ignored: ${e.message}")
        }
        val elapsedMs = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(0L)
        if (wasSpeaking) {
            Log.d(TAG, "Instant TTS barge-in ($reason) stopped in ${elapsedMs}ms")
            _state.update {
                it.copy(
                    phase = targetPhaseAfterStop,
                    suppressedForTts = false,
                    lastBargeInLatencyMs = elapsedMs,
                    bargeInCount = it.bargeInCount + 1,
                    statusNotice = "Interrupted ($reason) in ${elapsedMs} ms",
                )
            }
        }
    }

    private fun scheduleContinuousRestart(delayMs: Long, reason: String) {
        cancelContinuousRestart()
        if (destroyed || !_state.value.continuousMode || activeUtteranceId != null || _state.value.phase == VoicePhase.SPEAKING) {
            return
        }
        val runnable = Runnable {
            continuousRestartRunnable = null
            if (destroyed || !_state.value.continuousMode || activeUtteranceId != null || _state.value.phase == VoicePhase.SPEAKING) {
                return@Runnable
            }
            Log.d(TAG, "Continuous STT restart (${delayMs}ms): $reason")
            hasRetriedStandardStt = false
            startListeningInternal(forceStandard = !_state.value.preferOffline)
        }
        continuousRestartRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelContinuousRestart() {
        continuousRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        continuousRestartRunnable = null
    }

    private fun destroyRecognizerInternal() {
        val rec = speechRecognizer
        speechRecognizer = null
        usingOfflineInstance = false
        if (rec != null) {
            try {
                rec.cancel()
                rec.destroy()
            } catch (e: Exception) {
                Log.w(TAG, "SpeechRecognizer cleanup ignored: ${e.message}")
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private const val TAG = "MobileUse"
        const val CONTINUOUS_RESTART_BACKOFF_MS = 300L
        const val TTS_ECHO_COOLDOWN_MS = 350L
    }
}
