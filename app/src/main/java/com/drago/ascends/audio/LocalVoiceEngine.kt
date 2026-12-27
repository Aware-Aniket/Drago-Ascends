package com.drago.ascends.audio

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
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Keyless-first local voice engine supporting 3 [ContinuousEngineMode]s:
 * 1. [ContinuousEngineMode.VOSK_STREAMING] (default): one continuously open 16 kHz AudioRecord
 *    stream (`VOICE_RECOGNITION`) + offline Vosk STT with zero mic restarts or chimes.
 * 2. [ContinuousEngineMode.CLOUD_STT_API]: same single continuously open AudioRecord + RMS VAD +
 *    sequential FIFO Gemini `generateContent` WAV transcription on Dispatchers.IO (reusing the
 *    existing Keystore API key via `x-goog-api-key`), plus optional offline Vosk stop-word guard.
 * 3. [ContinuousEngineMode.ANDROID_STT] (fallback): Android SpeechRecognizer restart loop.
 * Plus Android TextToSpeech (default muted) with frame-gating when enabled.
 */
class LocalVoiceEngine(
    context: Context,
    private val apiKeyProvider: () -> String? = { null },
    private val onPartialTranscript: (String) -> Boolean = { false },
    private val onFatalListeningError: (String) -> Unit = {},
    private val onFinalTranscript: (String) -> Unit,
) {
    private data class QueuedUtterance(
        val generation: Long,
        val pcmBytes: ByteArray,
    )

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val voskModelManager = VoskModelManager(appContext)
    private val geminiTranscriber = GeminiAudioTranscriber()
    private val geminiLiveTranscriber = GeminiLiveTranscriber()
    private val transcriptionGeneration = AtomicLong(0L)
    private val transcriptionChannel = Channel<QueuedUtterance>(
        capacity = MAX_PENDING_TRANSCRIPTIONS,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val voskEngine = StreamingVoskVoiceEngine(
        context = appContext,
        onPartialTranscript = ::handleVoskPartial,
        onFinalTranscript = ::handleVoskFinal,
        onStreamStateChanged = ::handleVoskStreamState,
        onTtsGateChanged = ::handleVoskTtsGate,
        onFatalError = ::handleVoskFatalError,
        onUtteranceCaptured = ::handleCloudUtteranceCaptured,
        onVadSpeakingChanged = ::handleVadSpeakingChanged,
        onVadLevelUpdated = ::handleVadLevelUpdated,
        onStopGuardStateChanged = ::handleStopGuardStateChanged,
    )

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
        refreshCloudSttApiKeyStatus()
        engineScope.launch(Dispatchers.IO) {
            runTranscriptionQueueLoop()
        }
        engineScope.launch {
            voskModelManager.state.collect { modelState ->
                _state.update {
                    it.copy(
                        voskModelStatus = modelState.status,
                        voskDownloadProgress = modelState.progressPercent,
                        voskModelError = modelState.errorMessage,
                    )
                }
                if (modelState.status == VoskModelStatus.READY &&
                    !destroyed &&
                    _state.value.continuousMode &&
                    _state.value.continuousEngineMode == ContinuousEngineMode.VOSK_STREAMING &&
                    !voskEngine.isRunning
                ) {
                    Log.d(TAG, "Vosk model ready while continuous mode active -> opening AudioRecord stream")
                    voskEngine.start(voskModelManager.getModelDir())
                }
            }
        }
        runOnMain {
            refreshCapabilities()
            initTextToSpeech()
        }
    }

    fun setCloudSttModelId(modelId: String) {
        val clean = modelId.trim().ifEmpty { VoiceState.DEFAULT_CLOUD_STT_MODEL_ID }
        _state.update { it.copy(cloudSttModelId = clean) }
    }

    fun setVadSensitivity(sensitivity: VadSensitivity) {
        _state.update { it.copy(vadSensitivity = sensitivity) }
        voskEngine.setVadThreshold(sensitivity.rmsThreshold)
    }

    fun setVoskSpeechGateEnabled(enabled: Boolean) {
        _state.update { it.copy(voskSpeechGateEnabled = enabled) }
        voskEngine.setVoskSpeechGateEnabled(enabled)
    }

    fun setContinuousMidTaskMode(mode: ContinuousMidTaskMode) {
        _state.update { it.copy(continuousMidTaskMode = mode) }
    }

    fun refreshCloudSttApiKeyStatus() {
        val hasKey = !apiKeyProvider().isNullOrBlank()
        _state.update { current ->
            current.copy(
                cloudSttHasApiKey = hasKey,
                cloudSttStatusNotice = when {
                    hasKey && current.cloudSttStatusNotice == GeminiAudioTranscriber.MISSING_KEY_MESSAGE -> null
                    !hasKey && current.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API ->
                        GeminiAudioTranscriber.MISSING_KEY_MESSAGE
                    else -> current.cloudSttStatusNotice
                },
            )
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

    fun setContinuousEngineMode(mode: ContinuousEngineMode) {
        runOnMain {
            if (destroyed) return@runOnMain
            if (_state.value.continuousEngineMode == mode) return@runOnMain
            val wasContinuous = _state.value.continuousMode
            cancelContinuousRestart()
            cancelPendingTranscriptions()
            voskEngine.stop("Switched continuous engine to ${mode.label}")
            destroyRecognizerInternal()
            val hasKey = !apiKeyProvider().isNullOrBlank()
            _state.update {
                it.copy(
                    continuousEngineMode = mode,
                    cloudSttHasApiKey = hasKey,
                    cloudSttStatusNotice = if (mode == ContinuousEngineMode.CLOUD_STT_API && !hasKey) {
                        GeminiAudioTranscriber.MISSING_KEY_MESSAGE
                    } else {
                        null
                    },
                    suppressedForTts = false,
                    voskFramesGatedForTts = false,
                    cloudSttVadSpeaking = false,
                    cloudSttStopGuardActive = false,
                    partialTranscript = "",
                    lastError = null,
                    statusNotice = "Voice engine: ${mode.label}",
                )
            }
            if (wasContinuous) {
                when (mode) {
                    ContinuousEngineMode.VOSK_STREAMING -> startVoskContinuousOrDownload()
                    ContinuousEngineMode.CLOUD_STT_API -> startCloudSttContinuous()
                    ContinuousEngineMode.ANDROID_STT -> startListeningInternal(forceStandard = !_state.value.preferOffline)
                }
            }
            Log.d(TAG, "LocalVoiceEngine continuousEngineMode=${mode.name}")
        }
    }

    fun downloadOrVerifyVoskModel() {
        if (destroyed) return
        val current = voskModelManager.refreshStatus()
        if (current.status == VoskModelStatus.READY) {
            _state.update { it.copy(statusNotice = "Offline Vosk model ready.") }
            if (_state.value.continuousMode &&
                _state.value.continuousEngineMode == ContinuousEngineMode.VOSK_STREAMING &&
                !voskEngine.isRunning
            ) {
                voskEngine.start(voskModelManager.getModelDir())
            }
            return
        }
        if (current.status == VoskModelStatus.DOWNLOADING || current.status == VoskModelStatus.UNPACKING) {
            return
        }
        engineScope.launch {
            voskModelManager.ensureModelReady()
        }
    }

    fun setContinuousMode(enabled: Boolean) {
        runOnMain {
            if (destroyed) return@runOnMain
            cancelContinuousRestart()
            if (!enabled) {
                cancelPendingTranscriptions()
                voskEngine.stop("Continuous voice mode OFF")
                destroyRecognizerInternal()
                _state.update { current ->
                    current.copy(
                        continuousMode = false,
                        phase = if (current.phase == VoicePhase.LISTENING) VoicePhase.IDLE else current.phase,
                        partialTranscript = "",
                        suppressedForTts = false,
                        voskFramesGatedForTts = false,
                        cloudSttVadSpeaking = false,
                        cloudSttStopGuardActive = false,
                        statusNotice = "Continuous voice mode OFF",
                    )
                }
                Log.d(TAG, "LocalVoiceEngine continuousMode=false")
                return@runOnMain
            }

            val mode = _state.value.continuousEngineMode
            if (mode == ContinuousEngineMode.CLOUD_STT_API) {
                val hasKey = !apiKeyProvider().isNullOrBlank()
                if (!hasKey) {
                    _state.update {
                        it.copy(
                            continuousMode = false,
                            cloudSttHasApiKey = false,
                            cloudSttStatusNotice = GeminiAudioTranscriber.MISSING_KEY_MESSAGE,
                            lastError = GeminiAudioTranscriber.MISSING_KEY_MESSAGE,
                            statusNotice = GeminiAudioTranscriber.MISSING_KEY_MESSAGE,
                        )
                    }
                    Log.w(TAG, "CLOUD_STT_API blocked: missing API key")
                    return@runOnMain
                }
            }

            _state.update {
                it.copy(
                    continuousMode = true,
                    lastError = null,
                    statusNotice = when (mode) {
                        ContinuousEngineMode.VOSK_STREAMING -> "Starting live Vosk stream…"
                        ContinuousEngineMode.CLOUD_STT_API -> "Starting live API voice stream…"
                        ContinuousEngineMode.ANDROID_STT -> "Continuous voice mode ON"
                    },
                )
            }
            when (mode) {
                ContinuousEngineMode.VOSK_STREAMING -> {
                    destroyRecognizerInternal()
                    startVoskContinuousOrDownload()
                }
                ContinuousEngineMode.CLOUD_STT_API -> {
                    destroyRecognizerInternal()
                    startCloudSttContinuous()
                }
                ContinuousEngineMode.ANDROID_STT -> Unit
            }
            Log.d(TAG, "LocalVoiceEngine continuousMode=true (engine=${mode.name})")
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
            if (_state.value.continuousMode && isAudioRecordStreamMode(_state.value.continuousEngineMode)) {
                if (_state.value.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API) {
                    startCloudSttContinuous()
                } else {
                    startVoskContinuousOrDownload()
                }
                return@runOnMain
            }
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
            if (_state.value.continuousMode && isAudioRecordStreamMode(_state.value.continuousEngineMode)) {
                if (_state.value.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API) {
                    startCloudSttContinuous()
                } else {
                    startVoskContinuousOrDownload()
                }
                return@runOnMain
            }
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

            // TTS echo guard: only suppress/gate STT when audio playback will actually run.
            if (!VoiceReplyFormatter.shouldSuppressSttForSpeak(ttsMuted = _state.value.ttsMuted, ttsReady = _state.value.ttsReady)) {
                return@runOnMain
            }
            cancelContinuousRestart()
            val keepVoskOpen = isAudioRecordStreamMode(_state.value.continuousEngineMode) &&
                voskEngine.isRunning
            if (keepVoskOpen) {
                // Keep AudioRecord open and simply drop recognizer frames while TTS plays (zero chimes).
                voskEngine.setTtsSuppressed(true)
            } else {
                destroyRecognizerInternal()
            }
            val utteranceId = "drago_ascends_${UUID.randomUUID().toString().take(8)}"
            activeUtteranceId = utteranceId
            _state.update {
                it.copy(
                    phase = VoicePhase.SPEAKING,
                    suppressedForTts = it.continuousMode,
                    voskFramesGatedForTts = keepVoskOpen,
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
        // Trigger stream stop + cancel in-flight transcription immediately (deadlock-safe on audio thread).
        cancelPendingTranscriptions()
        voskEngine.stop(reason)
        runOnMain {
            cancelContinuousRestart()
            interruptSpeakingInternal(reason = reason, targetPhaseAfterStop = VoicePhase.IDLE)
            destroyRecognizerInternal()
            _state.update {
                it.copy(
                    phase = VoicePhase.IDLE,
                    continuousMode = if (disableContinuous) false else it.continuousMode,
                    suppressedForTts = false,
                    voskFramesGatedForTts = false,
                    cloudSttVadSpeaking = false,
                    cloudSttStopGuardActive = false,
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
            cancelPendingTranscriptions()
            transcriptionChannel.close()
            engineScope.cancel()
            voskEngine.destroy()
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
                                val keepVoskOpen =
                                    isAudioRecordStreamMode(_state.value.continuousEngineMode) &&
                                        voskEngine.isRunning
                                if (keepVoskOpen) {
                                    voskEngine.setTtsSuppressed(true)
                                } else {
                                    destroyRecognizerInternal()
                                }
                                _state.update {
                                    it.copy(
                                        phase = VoicePhase.SPEAKING,
                                        suppressedForTts = it.continuousMode,
                                        voskFramesGatedForTts = keepVoskOpen,
                                    )
                                }
                            }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        runOnMain {
                            if (utteranceId == activeUtteranceId) {
                                activeUtteranceId = null
                                val isVoskStreaming =
                                    isAudioRecordStreamMode(_state.value.continuousEngineMode) &&
                                        voskEngine.isRunning
                                if (isVoskStreaming) {
                                    voskEngine.setTtsSuppressed(false, cooldownMs = TTS_ECHO_COOLDOWN_MS)
                                }
                                _state.update { current ->
                                    current.copy(
                                        phase = if (isVoskStreaming && current.continuousMode) {
                                            VoicePhase.LISTENING
                                        } else if (current.phase == VoicePhase.SPEAKING) {
                                            VoicePhase.IDLE
                                        } else {
                                            current.phase
                                        },
                                        suppressedForTts = false,
                                    )
                                }
                                if (!isVoskStreaming && _state.value.continuousMode && !_state.value.ttsMuted) {
                                    scheduleContinuousRestart(TTS_ECHO_COOLDOWN_MS, "TTS echo cooldown")
                                }
                            }
                        }
                    }

                    // The platform still requires this callback on UtteranceProgressListener.
                    @Suppress("OVERRIDE_DEPRECATION")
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
                                if (voskEngine.isRunning) {
                                    voskEngine.setTtsSuppressed(false, cooldownMs = 0L)
                                }
                                _state.update { current ->
                                    current.copy(
                                        phase = if (voskEngine.isRunning && current.continuousMode) {
                                            VoicePhase.LISTENING
                                        } else if (current.phase == VoicePhase.SPEAKING) {
                                            VoicePhase.IDLE
                                        } else {
                                            current.phase
                                        },
                                        suppressedForTts = false,
                                        voskFramesGatedForTts = false,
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
                val isVoskStreaming =
                    isAudioRecordStreamMode(_state.value.continuousEngineMode) &&
                        voskEngine.isRunning
                if (isVoskStreaming) {
                    voskEngine.setTtsSuppressed(false, cooldownMs = TTS_ECHO_COOLDOWN_MS)
                }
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
                if (!isVoskStreaming && _state.value.continuousMode && !_state.value.ttsMuted) {
                    scheduleContinuousRestart(TTS_ECHO_COOLDOWN_MS, "TTS error recovery")
                }
            }
        }
    }

    private fun startCloudSttContinuous() {
        val hasKey = !apiKeyProvider().isNullOrBlank()
        if (!hasKey) {
            _state.update {
                it.copy(
                    continuousMode = false,
                    cloudSttHasApiKey = false,
                    cloudSttStatusNotice = GeminiAudioTranscriber.MISSING_KEY_MESSAGE,
                    lastError = GeminiAudioTranscriber.MISSING_KEY_MESSAGE,
                    statusNotice = GeminiAudioTranscriber.MISSING_KEY_MESSAGE,
                )
            }
            return
        }
        if (voskEngine.isRunning) {
            voskEngine.setTtsSuppressed(false, cooldownMs = 0L)
            _state.update {
                it.copy(
                    phase = VoicePhase.LISTENING,
                    voskAudioStreamOpen = true,
                    cloudSttHasApiKey = true,
                    cloudSttStatusNotice = null,
                    voskFramesGatedForTts = false,
                    suppressedForTts = false,
                    statusNotice = "API Voice live · Zero chimes",
                )
            }
            return
        }
        val guardDir = if (voskModelManager.refreshStatus().status == VoskModelStatus.READY) {
            voskModelManager.getModelDir()
        } else {
            null
        }
        _state.update {
            it.copy(
                cloudSttHasApiKey = true,
                cloudSttStatusNotice = null,
                lastError = null,
                statusNotice = if (guardDir != null) {
                    "API Voice live (offline Vosk stop guard ON)"
                } else {
                    "API Voice live (standalone VAD)"
                },
            )
        }
        voskEngine.startCloudVad(guardDir)
    }

    private fun handleCloudUtteranceCaptured(pcmBytes: ByteArray) {
        val gen = transcriptionGeneration.get()
        Log.d(VOSK_TAG, "Cloud STT queued (pcmBytes=${pcmBytes.size})")
        val accepted = transcriptionChannel.trySend(QueuedUtterance(gen, pcmBytes)).isSuccess
        if (!accepted) {
            Log.w(VOSK_TAG, "Cloud STT queue full; dropped oldest utterance")
        }
    }

    private suspend fun runTranscriptionQueueLoop() {
        for (item in transcriptionChannel) {
            if (destroyed || item.generation != transcriptionGeneration.get()) continue
            val apiKey = apiKeyProvider()?.trim().orEmpty()
            if (apiKey.isEmpty()) {
                _state.update {
                    it.copy(
                        cloudSttHasApiKey = false,
                        cloudSttTranscribing = false,
                        cloudSttStatusNotice = GeminiAudioTranscriber.MISSING_KEY_MESSAGE,
                        lastError = GeminiAudioTranscriber.MISSING_KEY_MESSAGE,
                    )
                }
                continue
            }
            _state.update {
                it.copy(
                    cloudSttHasApiKey = true,
                    cloudSttTranscribing = true,
                    cloudSttStatusNotice = "Transcribing…",
                )
            }
            val modelId = _state.value.cloudSttModelId
            val result = if (GeminiLiveTranscriber.shouldUseLiveWs(modelId)) {
                Log.d(VOSK_TAG, "Cloud STT Live WS model=$modelId pcmBytes=${item.pcmBytes.size}")
                val liveResult = geminiLiveTranscriber.transcribePcmBytes(
                    pcmBytes = item.pcmBytes,
                    apiKey = apiKey,
                    modelId = modelId,
                )
                val liveError = liveResult.exceptionOrNull()
                if (liveError is GeminiLiveTranscriber.LiveTranscriptionException &&
                    liveError.fallbackEligible &&
                    !destroyed &&
                    item.generation == transcriptionGeneration.get()
                ) {
                    val fallbackModel = VoiceState.DEFAULT_REST_CLOUD_STT_MODEL_ID
                    Log.w(VOSK_TAG, "Live STT unavailable (${liveError.message}); falling back once to REST $fallbackModel")
                    val wavBytes = PcmWavEncoder.encode(item.pcmBytes)
                    geminiTranscriber.transcribeWav(
                        wavBytes = wavBytes,
                        apiKey = apiKey,
                        modelId = fallbackModel,
                    )
                } else {
                    liveResult
                }
            } else {
                val wavBytes = PcmWavEncoder.encode(item.pcmBytes)
                Log.d(VOSK_TAG, "Cloud STT POST model=$modelId wavBytes=${wavBytes.size}")
                geminiTranscriber.transcribeWav(
                    wavBytes = wavBytes,
                    apiKey = apiKey,
                    modelId = modelId,
                )
            }
            _state.update { it.copy(cloudSttTranscribing = false) }
            if (destroyed || item.generation != transcriptionGeneration.get()) continue

            result.fold(
                onSuccess = { transcript ->
                    val clean = transcript.trim()
                    if (clean.isEmpty()) {
                        _state.update { it.copy(cloudSttStatusNotice = null) }
                    } else {
                        Log.d(TAG, "Cloud STT transcript received (len=${clean.length})")
                        runOnMain {
                            if (destroyed || item.generation != transcriptionGeneration.get()) return@runOnMain
                            val consumedAsStop = onPartialTranscript(clean)
                            if (consumedAsStop) return@runOnMain
                            _state.update { current ->
                                current.copy(
                                    phase = if (current.continuousMode && voskEngine.isRunning) VoicePhase.LISTENING else VoicePhase.IDLE,
                                    partialTranscript = "",
                                    finalTranscript = clean,
                                    cloudSttStatusNotice = null,
                                    lastError = null,
                                )
                            }
                            onFinalTranscript(clean)
                        }
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) return@fold
                    val msg = err.message ?: "API voice transcription failed."
                    Log.w(TAG, "Cloud STT error: $msg")
                    _state.update {
                        it.copy(
                            cloudSttStatusNotice = msg,
                            lastError = msg,
                        )
                    }
                },
            )
        }
    }

    private fun handleVadSpeakingChanged(speaking: Boolean) {
        _state.update { it.copy(cloudSttVadSpeaking = speaking) }
    }

    private fun handleVadLevelUpdated(rms: Double, peakRms: Double, thresholdRms: Double) {
        _state.update {
            it.copy(
                cloudSttLastRms = rms,
                cloudSttPeakRms = peakRms,
            )
        }
    }

    private fun handleStopGuardStateChanged(active: Boolean) {
        _state.update { it.copy(cloudSttStopGuardActive = active) }
    }

    private fun cancelPendingTranscriptions() {
        transcriptionGeneration.incrementAndGet()
        geminiLiveTranscriber.cancelActive()
        geminiTranscriber.cancelActive()
        _state.update { it.copy(cloudSttTranscribing = false) }
    }

    private fun isAudioRecordStreamMode(mode: ContinuousEngineMode): Boolean =
        mode == ContinuousEngineMode.VOSK_STREAMING || mode == ContinuousEngineMode.CLOUD_STT_API

    private fun startVoskContinuousOrDownload() {
        if (voskEngine.isRunning) {
            voskEngine.setTtsSuppressed(false, cooldownMs = 0L)
            _state.update {
                it.copy(
                    phase = VoicePhase.LISTENING,
                    voskAudioStreamOpen = true,
                    voskFramesGatedForTts = false,
                    suppressedForTts = false,
                    statusNotice = "Live stream · Zero chimes",
                )
            }
            return
        }
        val modelState = voskModelManager.refreshStatus()
        if (modelState.status == VoskModelStatus.READY) {
            voskEngine.start(voskModelManager.getModelDir())
        } else if (modelState.status != VoskModelStatus.DOWNLOADING &&
            modelState.status != VoskModelStatus.UNPACKING
        ) {
            _state.update {
                it.copy(
                    statusNotice = "Downloading offline Vosk model (~40 MB)…",
                    lastError = null,
                )
            }
            engineScope.launch {
                voskModelManager.ensureModelReady()
            }
        }
    }

    private fun handleVoskPartial(partial: String): Boolean {
        _state.update { it.copy(partialTranscript = partial) }
        return onPartialTranscript(partial)
    }

    private fun handleVoskFinal(transcript: String) {
        runOnMain {
            if (destroyed || !_state.value.continuousMode) return@runOnMain
            _state.update { current ->
                current.copy(
                    phase = if (current.continuousMode && voskEngine.isRunning) VoicePhase.LISTENING else VoicePhase.IDLE,
                    partialTranscript = "",
                    finalTranscript = transcript,
                    lastError = null,
                )
            }
            onFinalTranscript(transcript)
        }
    }

    private fun handleVoskStreamState(open: Boolean) {
        runOnMain {
            if (destroyed) return@runOnMain
            _state.update { current ->
                current.copy(
                    voskAudioStreamOpen = open,
                    phase = when {
                        open && current.phase != VoicePhase.SPEAKING -> VoicePhase.LISTENING
                        !open && current.phase == VoicePhase.LISTENING -> VoicePhase.IDLE
                        else -> current.phase
                    },
                    partialTranscript = if (open) current.partialTranscript else "",
                    voskFramesGatedForTts = if (open) current.voskFramesGatedForTts else false,
                    statusNotice = when {
                        !open -> current.statusNotice
                        current.continuousEngineMode == ContinuousEngineMode.CLOUD_STT_API ->
                            if (current.cloudSttStopGuardActive) {
                                "API Voice live (offline Vosk stop guard ON)"
                            } else {
                                "API Voice live (standalone VAD)"
                            }
                        else -> "Live Vosk stream (AudioRecord open once)"
                    },
                )
            }
        }
    }

    private fun handleVoskTtsGate(gated: Boolean) {
        runOnMain {
            if (destroyed) return@runOnMain
            _state.update { current ->
                current.copy(
                    voskFramesGatedForTts = gated,
                    suppressedForTts = gated && current.continuousMode,
                )
            }
        }
    }

    private fun handleVoskFatalError(message: String) {
        runOnMain {
            if (destroyed) return@runOnMain
            cancelContinuousRestart()
            _state.update {
                it.copy(
                    phase = VoicePhase.ERROR,
                    continuousMode = false,
                    voskAudioStreamOpen = false,
                    voskFramesGatedForTts = false,
                    cloudSttVadSpeaking = false,
                    cloudSttStopGuardActive = false,
                    suppressedForTts = false,
                    partialTranscript = "",
                    lastError = message,
                )
            }
            onFatalListeningError(message)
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
            Log.d(TAG, "STT result received (offline=$usingOfflineInstance)")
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
        if (voskEngine.isRunning) {
            voskEngine.setTtsSuppressed(false, cooldownMs = 0L)
        }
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
                    voskFramesGatedForTts = false,
                    lastBargeInLatencyMs = elapsedMs,
                    bargeInCount = it.bargeInCount + 1,
                    statusNotice = "Interrupted ($reason) in ${elapsedMs} ms",
                )
            }
        }
    }

    private fun scheduleContinuousRestart(delayMs: Long, reason: String) {
        cancelContinuousRestart()
        if (destroyed ||
            !_state.value.continuousMode ||
            _state.value.continuousEngineMode != ContinuousEngineMode.ANDROID_STT ||
            activeUtteranceId != null ||
            _state.value.phase == VoicePhase.SPEAKING
        ) {
            return
        }
        val runnable = Runnable {
            continuousRestartRunnable = null
            if (destroyed ||
                !_state.value.continuousMode ||
                _state.value.continuousEngineMode != ContinuousEngineMode.ANDROID_STT ||
                activeUtteranceId != null ||
                _state.value.phase == VoicePhase.SPEAKING
            ) {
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
        private const val VOSK_TAG = "VoskVoice"
        const val CONTINUOUS_RESTART_BACKOFF_MS = 300L
        const val TTS_ECHO_COOLDOWN_MS = 350L
        private const val MAX_PENDING_TRANSCRIPTIONS = 8
    }
}
