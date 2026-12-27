package com.drago.ascends.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer

/**
 * True constant-listening voice engine backed by ONE continuously open AudioRecord stream
 * (16 kHz, mono, 16-bit PCM, MediaRecorder.AudioSource.VOICE_RECOGNITION) and offline Vosk STT.
 *
 * Thread-safety & native pointer guarantees:
 * - All start/stop/destroy transitions are serialized on [controlExecutor] with generation checks.
 * - Each `start()` creates an isolated [ActiveSession]; `org.vosk.Recognizer` is created and closed
 *   EXCLUSIVELY on that session's audio thread so concurrent stop/toggle calls can never
 *   double-close or race native pointers.
 * - `AudioRecord.release()` is guarded by `recordReleased.compareAndSet(false, true)` under
 *   `session.recordLock`, ensuring single release and zero use-after-release.
 * - `org.vosk.Model` is closed ONLY in `destroy()` after joining the audio thread so no live
 *   `Recognizer` can reference a freed `Model`.
 * - Calling `stop()` from inside the audio thread (e.g., partial-transcript "stop" word) never
 *   self-joins or deadlocks.
 */
class StreamingVoskVoiceEngine(
    context: Context,
    private val onPartialTranscript: (String) -> Boolean,
    private val onFinalTranscript: (String) -> Unit,
    private val onStreamStateChanged: (open: Boolean) -> Unit,
    private val onTtsGateChanged: (gated: Boolean) -> Unit,
    private val onFatalError: (String) -> Unit,
    private val onUtteranceCaptured: (ByteArray) -> Unit = {},
    private val onVadSpeakingChanged: (Boolean) -> Unit = {},
    private val onVadLevelUpdated: (rms: Double, peakRms: Double, thresholdRms: Double) -> Unit = { _, _, _ -> },
    private val onStopGuardStateChanged: (Boolean) -> Unit = {},
) {
    private enum class StreamMode {
        VOSK_FULL,
        CLOUD_VAD,
    }

    private class ActiveSession(
        val generation: Long,
        val mode: StreamMode,
        val model: Model?,
        val audioRecord: AudioRecord,
        val stopRequested: AtomicBoolean = AtomicBoolean(false),
        val recordLock: Any = Any(),
        val recordReleased: AtomicBoolean = AtomicBoolean(false),
        val exited: CountDownLatch = CountDownLatch(1),
        @Volatile var thread: Thread? = null,
    )

    private val appContext = context.applicationContext
    private val audioGate = StreamingAudioGate()
    private val controlExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "DragoVoskControl").apply { isDaemon = true }
    }

    private val requestedGeneration = AtomicLong(0L)
    private val destroyed = AtomicBoolean(false)
    private val modelLock = Any()

    @Volatile
    private var loadedModel: Model? = null

    @Volatile
    private var loadedModelPath: String? = null

    @Volatile
    private var activeSession: ActiveSession? = null

    @Volatile
    private var logLevelConfigured = false

    @Volatile
    private var vadThresholdRms: Double = EnergyVadSegmenter.DEFAULT_SPEECH_RMS_THRESHOLD

    @Volatile
    private var voskSpeechGateEnabled: Boolean = true

    @Volatile
    private var activeVadSegmenter: EnergyVadSegmenter? = null

    val isRunning: Boolean
        get() = activeSession?.let { !it.stopRequested.get() && it.exited.count > 0L } == true

    fun setVoskSpeechGateEnabled(enabled: Boolean) {
        voskSpeechGateEnabled = enabled
        Log.d(TAG, "CLOUD_VAD Vosk speech-presence gate enabled=$enabled")
    }

    fun setVadThreshold(thresholdRms: Double) {
        val safe = thresholdRms.coerceAtLeast(1.0)
        vadThresholdRms = safe
        activeVadSegmenter?.setSpeechRmsThreshold(safe)
        Log.d(TAG, "CLOUD_VAD threshold updated live to thr=${"%.1f".format(safe)}")
    }

    fun start(modelDir: File) {
        if (destroyed.get()) return
        val gen = requestedGeneration.incrementAndGet()
        controlExecutor.execute {
            startSerialized(gen, StreamMode.VOSK_FULL, modelDir)
        }
    }

    fun startCloudVad(optionalStopGuardModelDir: File?) {
        if (destroyed.get()) return
        val gen = requestedGeneration.incrementAndGet()
        controlExecutor.execute {
            startSerialized(gen, StreamMode.CLOUD_VAD, optionalStopGuardModelDir)
        }
    }

    fun setTtsSuppressed(suppressed: Boolean, cooldownMs: Long = StreamingAudioGate.DEFAULT_COOLDOWN_MS) {
        if (suppressed) {
            audioGate.onTtsStarted()
            onTtsGateChanged(true)
        } else {
            audioGate.onTtsStopped(SystemClock.elapsedRealtime(), cooldownMs)
            onTtsGateChanged(audioGate.isSuppressed(SystemClock.elapsedRealtime()))
        }
    }

    fun stop(reason: String = "Stop requested") {
        requestedGeneration.incrementAndGet()
        val current = activeSession
        if (current != null) {
            signalSessionStop(current, reason)
        }
        if (current != null && Thread.currentThread() === current.thread) {
            // Do NOT self-join when triggered synchronously from a partial "stop" word on audio thread.
            return
        }
        controlExecutor.execute {
            stopAndJoinCurrentSession(reason)
        }
    }

    fun destroy() {
        if (!destroyed.compareAndSet(false, true)) return
        requestedGeneration.incrementAndGet()
        val current = activeSession
        if (current != null) {
            signalSessionStop(current, "Engine destroyed")
        }
        val onAudioThread = current != null && Thread.currentThread() === current.thread
        controlExecutor.execute {
            val threadExitedCleanly = stopAndJoinCurrentSession("Engine destroyed")
            if (threadExitedCleanly) {
                closeModelSafely()
            } else {
                Log.w(TAG, "Skipping Model.close() because audio thread did not exit within timeout")
            }
            controlExecutor.shutdown()
        }
        if (onAudioThread) {
            return
        }
    }

    @SuppressLint("MissingPermission")
    private fun startSerialized(gen: Long, mode: StreamMode, modelDir: File?) {
        if (destroyed.get() || gen != requestedGeneration.get()) return
        if (activeSession?.let { !it.stopRequested.get() && it.exited.count > 0L } == true) {
            Log.d(TAG, "AudioRecord stream already open (no reopen)")
            return
        }

        // Wait for any previous session to exit fully before opening a new AudioRecord.
        if (!stopAndJoinCurrentSession("Restarting stream")) {
            onFatalError("Previous audio stream did not stop cleanly.")
            return
        }
        if (destroyed.get() || gen != requestedGeneration.get()) return

        val hasPermission = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) {
            onFatalError("RECORD_AUDIO permission is required.")
            return
        }

        val model: Model? = when (mode) {
            StreamMode.VOSK_FULL -> {
                if (modelDir == null) {
                    onFatalError("Vosk model directory is missing.")
                    return
                }
                try {
                    loadOrReuseModel(modelDir)
                } catch (e: Throwable) {
                    Log.e(TAG, "Failed to load Vosk model from ${modelDir.absolutePath}: ${e.message}", e)
                    onFatalError("Failed to load Vosk model: ${e.message ?: "error"}")
                    return
                }
            }
            StreamMode.CLOUD_VAD -> {
                if (modelDir == null) {
                    null
                } else {
                    try {
                        loadOrReuseModel(modelDir)
                    } catch (e: Throwable) {
                        Log.w(TAG, "Optional Vosk stop-word guard skipped (${e.message}); running standalone Cloud VAD")
                        null
                    }
                }
            }
        }
        if (destroyed.get() || gen != requestedGeneration.get()) return

        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE_HZ, CHANNEL_CONFIG, AUDIO_ENCODING)
        if (minBuf <= 0) {
            onFatalError("AudioRecord.getMinBufferSize returned $minBuf for 16 kHz mono PCM.")
            return
        }
        val bufferSizeBytes = maxOf(minBuf * 2, SAMPLE_RATE_HZ * 2) // >= 1 second ring buffer

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE_HZ,
                CHANNEL_CONFIG,
                AUDIO_ENCODING,
                bufferSizeBytes,
            )
        } catch (e: SecurityException) {
            onFatalError("RECORD_AUDIO permission denied: ${e.message ?: "SecurityException"}")
            return
        } catch (e: Exception) {
            onFatalError("Failed to create AudioRecord: ${e.message ?: "error"}")
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            try {
                recorder.release()
            } catch (_: Exception) {
            }
            onFatalError("AudioRecord failed to initialize (VOICE_RECOGNITION, 16 kHz mono).")
            return
        }

        val session = ActiveSession(
            generation = gen,
            mode = mode,
            model = model,
            audioRecord = recorder,
        )

        audioGate.reset()
        activeSession = session

        try {
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("AudioRecord did not enter RECORDSTATE_RECORDING")
            }
        } catch (e: Exception) {
            releaseAudioRecordOnce(session)
            if (activeSession === session) {
                activeSession = null
            }
            session.exited.countDown()
            onFatalError("AudioRecord.startRecording failed: ${e.message ?: "error"}")
            return
        }

        val thread = Thread(
            { runAudioLoop(session) },
            "DragoVoskAudio-$gen",
        ).apply {
            isDaemon = true
        }
        session.thread = thread
        Log.d(TAG, "AudioRecord OPEN ONCE (gen=$gen, mode=$mode, stopGuard=${model != null}, VOICE_RECOGNITION, 16kHz mono PCM16, buf=${bufferSizeBytes}B)")
        onStreamStateChanged(true)
        thread.start()
    }

    private fun runAudioLoop(session: ActiveSession) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        } catch (_: Exception) {
        }

        var recognizer: Recognizer? = null
        var voskHeardAnySpeechThisUtterance = false
        val vadSegmenter = if (session.mode == StreamMode.CLOUD_VAD) {
            EnergyVadSegmenter(
                config = EnergyVadSegmenter.Config(speechRmsThreshold = vadThresholdRms),
                onEvent = { ev ->
                    when (ev) {
                        is EnergyVadSegmenter.VadEvent.SpeechStarted -> Log.d(
                            TAG,
                            "CLOUD_VAD IDLE->SPEAKING rms=${"%.1f".format(ev.rms)} thr=${"%.1f".format(ev.threshold)}",
                        )
                        is EnergyVadSegmenter.VadEvent.DiscardedShort -> {
                            voskHeardAnySpeechThisUtterance = false
                            Log.d(
                                TAG,
                                "CLOUD_VAD discarded short utterance speechMs=${ev.speechMs} minMs=${ev.minSpeechMs} peak=${"%.1f".format(ev.peakRms)}",
                            )
                        }
                        is EnergyVadSegmenter.VadEvent.StationaryNoise -> {
                            voskHeardAnySpeechThisUtterance = false
                            Log.d(TAG, "CLOUD_VAD calibrated steady background noise")
                        }
                        is EnergyVadSegmenter.VadEvent.UtteranceEmitted -> Log.d(
                            TAG,
                            "CLOUD_VAD emitted utterance pcmBytes=${ev.pcmBytes} durationMs=${ev.durationMs} speechMs=${ev.speechMs} peak=${"%.1f".format(ev.peakRms)}",
                        )
                    }
                },
            ).also { activeVadSegmenter = it }
        } else {
            null
        }
        var lastPartial = ""
        var stopConsumedForUtterance = false
        var lastReportedGate = false
        var lastVadSpeaking = false
        var windowPeakRms = 0.0
        var lastVadLogMs = SystemClock.elapsedRealtime()
        var fatalErrorMessage: String? = null
        val pcmBuffer = ByteArray(READ_CHUNK_BYTES)

        try {
            if (session.model != null) {
                recognizer = Recognizer(session.model, SAMPLE_RATE_HZ.toFloat())
                Log.d(TAG, "Vosk Recognizer created on audio thread (gen=${session.generation}, mode=${session.mode})")
            }
            onStopGuardStateChanged(session.mode == StreamMode.CLOUD_VAD && recognizer != null)

            while (!session.stopRequested.get() && !destroyed.get()) {
                val bytesRead = try {
                    session.audioRecord.read(pcmBuffer, 0, pcmBuffer.size)
                } catch (e: Exception) {
                    if (!session.stopRequested.get()) {
                        fatalErrorMessage = "AudioRecord.read threw: ${e.message ?: "error"}"
                    }
                    break
                }

                if (session.stopRequested.get() || destroyed.get()) break

                if (bytesRead < 0) {
                    fatalErrorMessage = when (bytesRead) {
                        AudioRecord.ERROR_INVALID_OPERATION -> "AudioRecord error: ERROR_INVALID_OPERATION"
                        AudioRecord.ERROR_BAD_VALUE -> "AudioRecord error: ERROR_BAD_VALUE"
                        AudioRecord.ERROR_DEAD_OBJECT -> "AudioRecord error: ERROR_DEAD_OBJECT"
                        else -> "AudioRecord read error ($bytesRead)"
                    }
                    Log.e(TAG, fatalErrorMessage)
                    break
                }
                if (bytesRead == 0) continue

                val nowMs = SystemClock.elapsedRealtime()
                when (audioGate.evaluateFrame(nowMs)) {
                    StreamingAudioGate.FrameAction.DROP_SUPPRESSED -> {
                        if (!lastReportedGate) {
                            lastReportedGate = true
                            onTtsGateChanged(true)
                        }
                        // Keep draining AudioRecord so the mic never closes or chimes.
                        continue
                    }
                    StreamingAudioGate.FrameAction.RESET_THEN_FEED -> {
                        if (lastReportedGate) {
                            lastReportedGate = false
                            onTtsGateChanged(false)
                        }
                        vadSegmenter?.reset()
                        if (lastVadSpeaking) {
                            lastVadSpeaking = false
                            onVadSpeakingChanged(false)
                        }
                        if (session.model != null) {
                            closeRecognizerSafely(recognizer)
                            recognizer = Recognizer(session.model, SAMPLE_RATE_HZ.toFloat())
                        }
                        lastPartial = ""
                        stopConsumedForUtterance = false
                        voskHeardAnySpeechThisUtterance = false
                    }
                    StreamingAudioGate.FrameAction.FEED -> {
                        if (lastReportedGate) {
                            lastReportedGate = false
                            onTtsGateChanged(false)
                        }
                    }
                }

                if (session.mode == StreamMode.CLOUD_VAD) {
                    // Optional zero-latency offline Vosk stop-word + speech-presence gate.
                    // Never emits non-stop Vosk text as a command.
                    val guardRecognizer = recognizer
                    if (guardRecognizer != null && !stopConsumedForUtterance) {
                        val done = guardRecognizer.acceptWaveForm(pcmBuffer, bytesRead)
                        if (done) {
                            val text = VoskResultParser.extractText(guardRecognizer.result)
                            lastPartial = ""
                            if (text.isNotEmpty()) {
                                voskHeardAnySpeechThisUtterance = true
                                if (VoiceCommandClassifier.classify(text) is VoiceClassification.EmergencyStop) {
                                    stopConsumedForUtterance = true
                                    vadSegmenter?.reset()
                                    onPartialTranscript(text)
                                    session.stopRequested.set(true)
                                    break
                                }
                            }
                        } else {
                            val partial = VoskResultParser.extractPartial(guardRecognizer.partialResult)
                            if (partial.isNotEmpty()) {
                                voskHeardAnySpeechThisUtterance = true
                            }
                            if (StreamingAudioGate.shouldEmitPartial(partial, lastPartial)) {
                                lastPartial = partial
                                if (VoiceCommandClassifier.classify(partial) is VoiceClassification.EmergencyStop) {
                                    stopConsumedForUtterance = true
                                    vadSegmenter?.reset()
                                    onPartialTranscript(partial)
                                    session.stopRequested.set(true)
                                    break
                                }
                            }
                        }
                    }

                    val seg = vadSegmenter ?: continue
                    // Keep one additional recognition frame only if the optional speech
                    // gate is waiting for words. Stop handling always runs before VAD.
                    val waitingForWords = guardRecognizer != null &&
                        voskSpeechGateEnabled && !voskHeardAnySpeechThisUtterance
                    val utterancePcm = seg.processChunk(
                        pcmBuffer,
                        bytesRead,
                        extraSilenceMs = if (waitingForWords) READ_CHUNK_MS else 0L,
                        hasSpeechEvidence = voskHeardAnySpeechThisUtterance,
                    )
                    val chunkRms = seg.lastChunkRms
                    if (chunkRms > windowPeakRms) {
                        windowPeakRms = chunkRms
                    }
                    if (nowMs - lastVadLogMs >= VAD_LOG_INTERVAL_MS) {
                        val thr = seg.getSpeechRmsThreshold()
                        val peakSnapshot = windowPeakRms
                        windowPeakRms = 0.0
                        lastVadLogMs = nowMs
                        Log.d(
                            TAG,
                            "CLOUD_VAD rms=${"%.1f".format(chunkRms)} peak=${"%.1f".format(peakSnapshot)} thr=${"%.1f".format(thr)} speaking=${seg.isSpeaking} voskSawWords=$voskHeardAnySpeechThisUtterance",
                        )
                        onVadLevelUpdated(chunkRms, peakSnapshot, thr)
                    }
                    if (seg.isSpeaking != lastVadSpeaking) {
                        lastVadSpeaking = seg.isSpeaking
                        onVadSpeakingChanged(lastVadSpeaking)
                    }
                    if (utterancePcm != null && !stopConsumedForUtterance && !session.stopRequested.get()) {
                        val forward = shouldForwardCloudUtterance(
                            guardActive = guardRecognizer != null,
                            voskSawWords = voskHeardAnySpeechThisUtterance,
                            gateEnabled = voskSpeechGateEnabled,
                        )
                        voskHeardAnySpeechThisUtterance = false
                        if (forward) {
                            onUtteranceCaptured(utterancePcm)
                        } else {
                            Log.d(TAG, "CLOUD_VAD skipped non-speech noise (voskSawWords=false, gateEnabled=true, pcmBytes=${utterancePcm.size})")
                        }
                    }
                    continue
                }

                // StreamMode.VOSK_FULL
                val activeRecognizer = recognizer ?: continue
                val utteranceComplete = activeRecognizer.acceptWaveForm(pcmBuffer, bytesRead)
                if (utteranceComplete) {
                    val text = VoskResultParser.extractText(activeRecognizer.result)
                    lastPartial = ""
                    if (stopConsumedForUtterance) {
                        stopConsumedForUtterance = false
                        continue
                    }
                    if (text.isNotEmpty()) {
                        Log.d(TAG, "Vosk result received, stream kept open")
                        onFinalTranscript(text)
                    }
                } else {
                    if (stopConsumedForUtterance) continue
                    val partial = VoskResultParser.extractPartial(activeRecognizer.partialResult)
                    if (StreamingAudioGate.shouldEmitPartial(partial, lastPartial)) {
                        lastPartial = partial
                        val consumedAsStop = onPartialTranscript(partial)
                        if (consumedAsStop) {
                            stopConsumedForUtterance = true
                            session.stopRequested.set(true)
                            break
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            if (!session.stopRequested.get()) {
                fatalErrorMessage = "Vosk streaming error: ${t.message ?: t::class.java.simpleName}"
                Log.e(TAG, fatalErrorMessage, t)
            }
        } finally {
            // Audio thread exclusively owns and closes Recognizer.
            closeRecognizerSafely(recognizer)
            recognizer = null
            if (activeVadSegmenter === vadSegmenter) {
                activeVadSegmenter = null
            }
            releaseAudioRecordOnce(session)
            if (activeSession === session) {
                activeSession = null
            }
            if (lastVadSpeaking) {
                onVadSpeakingChanged(false)
            }
            onStopGuardStateChanged(false)
            if (lastReportedGate) {
                onTtsGateChanged(false)
            }
            onStreamStateChanged(false)
            Log.d(TAG, "AudioRecord CLOSED cleanly (gen=${session.generation}, mode=${session.mode})")
            session.exited.countDown()
            if (fatalErrorMessage != null && !destroyed.get()) {
                onFatalError(fatalErrorMessage)
            }
        }
    }

    private fun signalSessionStop(session: ActiveSession, reason: String) {
        val firstSignal = session.stopRequested.compareAndSet(false, true)
        if (firstSignal) {
            Log.d(TAG, "Stopping Vosk AudioRecord stream (gen=${session.generation}): $reason")
        }
        synchronized(session.recordLock) {
            if (!session.recordReleased.get()) {
                try {
                    if (session.audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        session.audioRecord.stop()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "audioRecord.stop() ignored: ${e.message}")
                }
            }
        }
    }

    private fun stopAndJoinCurrentSession(reason: String): Boolean {
        val current = activeSession ?: return true
        signalSessionStop(current, reason)
        val exited = try {
            current.exited.await(JOIN_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!exited) {
            Log.w(TAG, "Timed out waiting for Vosk audio thread (gen=${current.generation}) to exit")
        }
        return exited
    }

    private fun releaseAudioRecordOnce(session: ActiveSession) {
        synchronized(session.recordLock) {
            if (!session.recordReleased.compareAndSet(false, true)) return
            try {
                if (session.audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    session.audioRecord.stop()
                }
            } catch (_: Exception) {
            }
            try {
                session.audioRecord.release()
            } catch (e: Exception) {
                Log.w(TAG, "audioRecord.release() ignored: ${e.message}")
            }
        }
    }

    private fun loadOrReuseModel(modelDir: File): Model = synchronized(modelLock) {
        if (!logLevelConfigured) {
            logLevelConfigured = true
            try {
                LibVosk.setLogLevel(LogLevel.WARNINGS)
            } catch (t: Throwable) {
                Log.w(TAG, "LibVosk.setLogLevel ignored: ${t.message}")
            }
        }
        val existing = loadedModel
        if (existing != null && loadedModelPath == modelDir.absolutePath) {
            return existing
        }
        if (existing != null) {
            try {
                existing.close()
            } catch (_: Exception) {
            }
            loadedModel = null
            loadedModelPath = null
        }
        Log.d(TAG, "Loading Vosk Model from ${modelDir.absolutePath}")
        val fresh = Model(modelDir.absolutePath)
        loadedModel = fresh
        loadedModelPath = modelDir.absolutePath
        fresh
    }

    private fun closeModelSafely() {
        synchronized(modelLock) {
            val model = loadedModel ?: return
            loadedModel = null
            loadedModelPath = null
            try {
                model.close()
                Log.d(TAG, "Vosk Model closed cleanly")
            } catch (e: Exception) {
                Log.w(TAG, "Model.close() ignored: ${e.message}")
            }
        }
    }

    private fun closeRecognizerSafely(recognizer: Recognizer?) {
        if (recognizer == null) return
        try {
            recognizer.close()
        } catch (e: Exception) {
            Log.w(TAG, "Recognizer.close() ignored: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "VoskVoice"
        const val SAMPLE_RATE_HZ = 16000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_ENCODING = AudioFormat.ENCODING_PCM_16BIT
        const val READ_CHUNK_BYTES = 3200 // 100 ms of 16 kHz mono 16-bit PCM
        private const val READ_CHUNK_MS = READ_CHUNK_BYTES * 1000L / (SAMPLE_RATE_HZ * 2)
        private const val VAD_LOG_INTERVAL_MS = 1000L
        private const val JOIN_TIMEOUT_MS = 2500L

        fun shouldForwardCloudUtterance(
            guardActive: Boolean,
            voskSawWords: Boolean,
            gateEnabled: Boolean = true,
        ): Boolean = !guardActive || !gateEnabled || voskSawWords
    }
}
