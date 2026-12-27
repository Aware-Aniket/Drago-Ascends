package com.drago.ascends.orchestrator

import android.util.Log
import com.drago.ascends.accessibility.GestureResult
import com.drago.ascends.audio.VoiceReplyFormatter
import com.drago.ascends.brain.BrainEvent
import com.drago.ascends.capture.VisualSettleEvaluator
import com.drago.ascends.capture.VisualSettleOutcome
import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.AnnotationShape
import com.drago.ascends.core.model.GlobalActionType
import com.drago.ascends.core.model.SafetyDecision
import com.drago.ascends.core.model.ScreenObservation
import com.drago.ascends.overlay.OverlayVisualState
import com.drago.ascends.safety.GateExecutionResult
import com.drago.ascends.safety.SafetyContext
import com.drago.ascends.safety.SafetyGateEngine
import com.drago.ascends.safety.TouchOverrideDetector
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * End-to-end agent orchestrator connecting Hybrid Perception, LaptopOllamaBrain, LocalVoiceEngine,
 * SafetyGateEngine, GestureExecutor, Dual-Window Overlays, and metadata-only JSONL trace logging.
 */
class MobileUseOrchestrator(
    private val scope: CoroutineScope,
    private val perceptionProvider: PerceptionProvider,
    private val brainPort: OrchestratorBrainPort,
    private val actionRunner: OrchestratorActionRunner,
    private val overlayBridge: OrchestratorOverlayBridge,
    private val voiceBridge: OrchestratorVoiceBridge,
    private val traceLogger: TraceLogger,
    private val visualSettlePort: VisualSettlePort? = null,
    private val onTaskCompletedHaptic: () -> Unit = {},
    private val logger: (String) -> Unit = { Log.d(TAG, it) },
) {
    private val _state = MutableStateFlow(OrchestratorSnapshot())
    val state: StateFlow<OrchestratorSnapshot> = _state.asStateFlow()

    @Volatile
    private var taskJob: Job? = null

    @Volatile
    private var userOverrideJob: Job? = null

    @Volatile
    private var activeTurnJob: Job? = null

    @Volatile
    private var pacingSignal: CompletableDeferred<Boolean>? = null

    @Volatile
    private var pendingSteeringGoal: String? = null

    @Volatile
    private var steeringGeneration: Long = 0L

    private val stopJobLock = Any()

    @Volatile
    private var pendingStopSessionJob: Job? = null

    @Volatile
    private var activeConfig: OrchestratorConfig = OrchestratorConfig()

    @Volatile
    private var currentSessionId: String = ""

    @Volatile
    private var currentStep: Int = 0

    @Volatile
    private var brainSessionActive: Boolean = false

    private val queueLock = Any()
    private val commandQueue = ArrayDeque<String>()

    // Per-turn brain collection buffers reset before each turn.
    @Volatile
    private var turnAction: AgentAction? = null

    @Volatile
    private var turnAssistantText: String? = null

    @Volatile
    private var turnError: String? = null

    @Volatile
    private var turnTelemetry: BrainEvent.TurnTelemetry? = null

    private var brainCollectorJob: Job? = null

    init {
        // Subscribe immediately and synchronously so SharedFlow events emitted during runTurn()
        // are always recorded into the per-turn buffers before turnJob.join() returns.
        brainCollectorJob = scope.launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            brainPort.events.collect { event ->
                when (event) {
                    is BrainEvent.ActionProposed -> turnAction = event.action
                    is BrainEvent.AssistantMessage -> if (!event.isPartial) {
                        turnAssistantText = event.text
                    }
                    is BrainEvent.TurnTelemetry -> {
                        turnTelemetry = event
                        _state.update { it.copy(lastTelemetry = event) }
                    }
                    is BrainEvent.Error -> turnError = event.message
                    else -> Unit
                }
            }
        }
    }

    /**
     * Routes a voice or text command: starts a new task if idle/errored, or steers mid-task.
     */
    fun onUserCommand(text: String, config: OrchestratorConfig) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (_state.value.isRunning) {
            steerTask(clean)
        } else {
            startTask(clean, config)
        }
    }

    fun onListeningStarted() {
        overlayBridge.showCaptionIfAttached("Listening…")
        if (!_state.value.isRunning) {
            transitionTo(OrchestratorState.LISTENING)
        } else {
            overlayBridge.setVisualState(OverlayVisualState.LISTENING)
        }
    }

    fun onListeningStopped() {
        if (_state.value.state == OrchestratorState.LISTENING) {
            transitionTo(OrchestratorState.IDLE)
        } else if (_state.value.isRunning) {
            overlayBridge.setVisualState(_state.value.state.toOverlayVisualState())
        }
    }

    fun onConfirmationModalVisibilityChanged(awaiting: Boolean) {
        if (!_state.value.isRunning) return
        if (awaiting) {
            transitionTo(OrchestratorState.AWAITING_CONFIRMATION)
        } else if (_state.value.state == OrchestratorState.AWAITING_CONFIRMATION) {
            transitionTo(OrchestratorState.EXECUTING)
        }
    }

    fun enqueueOrStartCommand(text: String, config: OrchestratorConfig) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (!_state.value.isRunning) {
            startTask(clean, config)
            return
        }
        val queueSize: Int
        val preview: List<String>
        synchronized(queueLock) {
            commandQueue.addLast(clean)
            queueSize = commandQueue.size
            preview = commandQueue.toList()
        }
        _state.update {
            it.copy(
                commandQueueCount = queueSize,
                commandQueuePreview = preview,
            )
        }
        recordTrace(
            eventType = "COMMAND_QUEUED",
            state = _state.value.state.name,
            detail = "pos=$queueSize cmd=\"$clean\"",
        )
        overlayBridge.showCaption("Queued (#$queueSize): $clean")
        logger("Orchestrator queued command #$queueSize")
    }

    fun clearQueue(reason: String = "Queue cleared") {
        clearCommandQueue(reason)
    }

    fun startTask(goal: String, config: OrchestratorConfig) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return

        userOverrideJob?.cancel()
        userOverrideJob = null
        stopInternal(
            reason = "Replaced by new task",
            emitStoppedOverlay = false,
            clearQueue = true,
            preserveContinuousVoice = true,
        )
        activeConfig = config
        beginSessionState(cleanGoal, config)

        taskJob = scope.launch {
            runQueueLoop(initialGoal = cleanGoal, config = config)
        }
    }

    private fun beginSessionState(cleanGoal: String, config: OrchestratorConfig) {
        val sessionId = UUID.randomUUID().toString().take(8)
        currentSessionId = sessionId
        currentStep = 0
        pendingSteeringGoal = null

        val (queueCount, queuePreview) = snapshotQueue()
        val traceFile = traceLogger.startSession(sessionId)
        _state.value = OrchestratorSnapshot(
            state = OrchestratorState.OBSERVING,
            sessionId = sessionId,
            activeGoal = cleanGoal,
            stepIndex = 0,
            maxSteps = config.maxSteps.coerceAtLeast(1),
            traceFileName = traceFile.name,
            traceFilePath = traceFile.absolutePath,
            traceEventsWritten = 0,
            steeringCount = 0,
            commandQueueCount = queueCount,
            commandQueuePreview = queuePreview,
        )

        recordTrace(
            eventType = "SESSION_START",
            state = OrchestratorState.OBSERVING.name,
            detail = "model=${config.modelId} pacingMs=${config.pacingMs} maxSteps=${config.maxSteps}",
        )
        recordTrace(eventType = "GOAL_RECEIVED", detail = cleanGoal)
        logger("Orchestrator startTask id=$sessionId maxSteps=${config.maxSteps} pacing=${config.pacingMs}ms queue=$queueCount")
    }

    /**
     * Mid-task steering / barge-in: immediately cancels any active pacing delay, silences TTS,
     * dismisses open confirmation modals (fail-closed), and redirects the next step to [newGoal].
     */
    fun steerTask(newGoal: String) {
        val clean = newGoal.trim()
        if (clean.isEmpty()) return
        if (!_state.value.isRunning) {
            startTask(clean, activeConfig)
            return
        }

        pendingSteeringGoal = clean
        steeringGeneration += 1L
        if (voiceBridge.isContinuousVoiceActive()) {
            voiceBridge.stopSpeakingOnly("Mid-task steering")
        } else {
            voiceBridge.stopAll("Mid-task steering")
        }
        overlayBridge.dismissConfirmation("Superseded by mid-task steering (fail-closed)")
        overlayBridge.clearAnnotations()

        // Immediately wake/cancel any active pacing delay so steering takes effect with zero wait.
        val wokenPacing = pacingSignal?.complete(true) == true

        // If currently waiting on the LLM, cancel the in-flight turn immediately and track stopSession()
        // so the loop awaits it before restarting the session for the steered goal.
        val inFlightTurn = activeTurnJob
        val interruptedThinking = _state.value.state == OrchestratorState.THINKING && inFlightTurn?.isActive == true
        if (interruptedThinking) {
            inFlightTurn?.cancel()
            scheduleStopSession()
        }

        _state.update {
            it.copy(
                activeGoal = clean,
                steeringCount = it.steeringCount + 1,
            )
        }
        recordTrace(
            eventType = "STEERING",
            state = _state.value.state.name,
            detail = "goal=\"$clean\" cancelledPacing=$wokenPacing cancelledTurn=$interruptedThinking",
        )
        overlayBridge.showCaption("Steered: $clean")
        logger("Orchestrator steerTask (cancelledPacing=$wokenPacing, cancelledTurn=$interruptedThinking)")
    }

    /**
     * User-Always-Wins touch override: when the user physically touches the screen mid-run
     * (outside GestureExecutor's +-150 ms dispatch window), immediately pause/cancel the task,
     * clear the queue, show "You have control" for 2.5 seconds, then yield cleanly to IDLE.
     */
    fun onExternalUserTouch(
        source: String = "Physical touch",
        holdDurationMs: Long = TouchOverrideDetector.DEFAULT_OVERRIDE_HOLD_MS,
    ) {
        if (!_state.value.isRunning) return
        logger("USER OVERRIDE triggered by $source -> PAUSED_USER_OVERRIDE (${holdDurationMs}ms)")
        stopInternal(
            reason = "User touch override: $source",
            emitStoppedOverlay = false,
            clearQueue = true,
            preserveContinuousVoice = true,
        )
        recordTrace(
            eventType = "USER_OVERRIDE_PAUSE",
            state = OrchestratorState.PAUSED_USER_OVERRIDE.name,
            detail = "$source -> hold=${holdDurationMs}ms",
        )
        _state.update {
            it.copy(
                state = OrchestratorState.PAUSED_USER_OVERRIDE,
                lastActionSummary = USER_OVERRIDE_MESSAGE,
                errorMessage = null,
            )
        }
        overlayBridge.setVisualState(OverlayVisualState.PAUSED)
        overlayBridge.showCaption(USER_OVERRIDE_MESSAGE)
        userOverrideJob?.cancel()
        userOverrideJob = scope.launch {
            delay(holdDurationMs.coerceAtLeast(0L))
            if (_state.value.state == OrchestratorState.PAUSED_USER_OVERRIDE) {
                transitionTo(OrchestratorState.IDLE)
                logger("USER OVERRIDE hold elapsed -> yielded cleanly to IDLE")
            }
        }
    }

    fun stopTask(reason: String = "Stopped by user") {
        userOverrideJob?.cancel()
        userOverrideJob = null
        stopInternal(reason = reason, emitStoppedOverlay = true, clearQueue = true)
    }

    fun destroy() {
        userOverrideJob?.cancel()
        userOverrideJob = null
        stopInternal(reason = "Orchestrator destroyed", emitStoppedOverlay = false, clearQueue = true)
        brainCollectorJob?.cancel()
        brainCollectorJob = null
    }

    private suspend fun runQueueLoop(initialGoal: String, config: OrchestratorConfig) {
        var nextGoal: String? = initialGoal
        var first = true
        while (nextGoal != null) {
            if (!first) {
                overlayBridge.clearAnnotations()
                beginSessionState(nextGoal, config)
            }
            first = false
            val completedNormally = runSingleTask(initialGoal = nextGoal, config = config)
            if (!completedNormally) return
            nextGoal = pollNextQueuedCommand()
            if (nextGoal != null) {
                logger("Orchestrator auto-starting queued command")
            }
        }
    }

    private suspend fun runSingleTask(initialGoal: String, config: OrchestratorConfig): Boolean {
        var activeGoal = initialGoal
        var previousPackage: String? = null
        var lastExecutedActionWasAnnotate = false
        var prevAction: AgentAction? = null
        var prevFingerprint: Long? = null
        var sameActionNoChangeCount = 0
        var consecutiveNoOpCount = 0
        val maxSteps = config.maxSteps.coerceAtLeast(1)

        try {
            awaitPendingStopSession()
            brainPort.startSession(config)
            brainSessionActive = true

            var step = 1
            while (step <= maxSteps) {
                currentStep = step
                consumePendingSteering()?.let { steered ->
                    activeGoal = steered
                    lastExecutedActionWasAnnotate = false
                    prevAction = null
                    prevFingerprint = null
                    sameActionNoChangeCount = 0
                    consecutiveNoOpCount = 0
                    // Wait for any in-flight stopSession() triggered by steerTask() so it cannot
                    // clobber the newly restarted session.
                    awaitPendingStopSession()
                    brainPort.startSession(config)
                    brainSessionActive = true
                }

                // 1. OBSERVING
                transitionTo(OrchestratorState.OBSERVING, stepIndex = step)
                val basePerception = perceptionProvider.capture(
                    visionModeEnabled = config.visionModeEnabled,
                    sparseNodeThreshold = config.sparseNodeThreshold,
                )
                val perception = perceptionProvider.enrichWithSom(
                    captured = basePerception,
                    visionModeEnabled = config.visionModeEnabled,
                    sparseNodeThreshold = config.sparseNodeThreshold,
                )
                val obs = perception.observation
                val screenFingerprint = computeScreenFingerprint(obs)
                _state.update { it.copy(lastPackage = obs.packageName) }
                recordTrace(
                    eventType = "OBSERVATION_META",
                    state = OrchestratorState.OBSERVING.name,
                    packageName = obs.packageName,
                    nodeCount = obs.nodes.size,
                    keyboardVisible = obs.keyboardVisible,
                    imageAttached = perception.imageAttached,
                    imageSizeBytes = perception.imageSizeBytes,
                )

                // 2. THINKING
                transitionTo(OrchestratorState.THINKING, stepIndex = step)
                if (obs.packageName != SafetyGateEngine.DASHBOARD_PACKAGE) {
                    overlayBridge.showCaptionIfAttached("Thinking…")
                }
                resetTurnBuffers()
                val turnSteeringGen = steeringGeneration
                val turnJob = scope.launch {
                    brainPort.runTurn(userText = activeGoal, observation = obs)
                }
                activeTurnJob = turnJob
                try {
                    turnJob.join()
                } finally {
                    if (activeTurnJob === turnJob) activeTurnJob = null
                }

                currentCoroutineContext().ensureActive()

                // Guard against steering-induced cancellation even when stopSession() causes
                // runTurn() to catch IOException/CancellationException and return normally without
                // emitting an action (or with turnJob.isCancelled == false).
                val turnCancelledForSteering = turnJob.isCancelled ||
                    pendingSteeringGoal != null ||
                    steeringGeneration != turnSteeringGen
                if (turnCancelledForSteering) {
                    logger("In-flight turn interrupted by mid-task steering; continuing loop with steered goal")
                    continue
                }

                val telemetry = turnTelemetry
                if (telemetry != null) {
                    recordTrace(
                        eventType = "TELEMETRY",
                        state = OrchestratorState.THINKING.name,
                        ttftMs = telemetry.ttftMs,
                        totalMs = telemetry.totalMs,
                        evalTokPerSec = telemetry.evalTokPerSec,
                        imageAttached = telemetry.usedImage,
                        nodeCount = telemetry.nodeCount,
                    )
                }

                val errorMsg = turnError
                if (errorMsg != null) {
                    failTask("Brain error: $errorMsg", config.speakReplies)
                    return false
                }

                val action = turnAction
                if (action == null) {
                    failTask("No action proposed by brain.", config.speakReplies)
                    return false
                }

                val actionSummary = SafetyGateEngine.summarizeAction(action)
                _state.update { it.copy(lastActionSummary = actionSummary) }
                recordTrace(
                    eventType = "ACTION_PROPOSED",
                    state = OrchestratorState.THINKING.name,
                    packageName = obs.packageName,
                    actionSummary = actionSummary,
                )

                // Show non-touchable visual annotation cues before running.
                showPreExecutionOverlayHint(action, obs)

                // 3. SAFETY GATE + PRE-DISPATCH RIPPLE + EXECUTION
                val safetyContext = SafetyContext(
                    observation = obs,
                    isCaptureSecureOrHidden = perception.isCaptureSecureOrHidden,
                    previousPackageName = previousPackage,
                    userGoalText = activeGoal,
                )
                // Show high-contrast touch ripple right BEFORE dispatch so HyperOS transitions cannot swallow it.
                if (SafetyGateEngine.evaluate(action, safetyContext) !is SafetyDecision.Block) {
                    showPreDispatchRipple(action, obs)
                }
                transitionTo(OrchestratorState.EXECUTING, stepIndex = step)
                val execResult = actionRunner.executeChecked(action = action, context = safetyContext)

                when (execResult) {
                    is GateExecutionResult.Blocked -> {
                        val msg = "Blocked: ${execResult.decision.reason}"
                        _state.update { it.copy(lastSafetyVerdict = "BLOCK (${execResult.decision.ruleId})") }
                        recordTrace(
                            eventType = "SAFETY_VERDICT",
                            state = OrchestratorState.ERROR.name,
                            actionSummary = actionSummary,
                            safetyVerdict = "BLOCK",
                            safetyRuleId = execResult.decision.ruleId,
                            detail = execResult.decision.reason,
                        )
                        failTask(msg, config.speakReplies, spokenOverride = "Blocked for safety. ${execResult.decision.reason}")
                        return false
                    }

                    is GateExecutionResult.Denied -> {
                        clearCommandQueue("Confirmation denied")
                        _state.update { it.copy(lastSafetyVerdict = "DENIED") }
                        recordTrace(
                            eventType = "SAFETY_VERDICT",
                            state = OrchestratorState.IDLE.name,
                            actionSummary = actionSummary,
                            safetyVerdict = "DENIED",
                            detail = execResult.reason,
                        )
                        overlayBridge.showCaption("Denied: ${execResult.reason}")
                        if (config.speakReplies) {
                            voiceBridge.speak("Action cancelled.")
                        }
                        finishSession("Denied: ${execResult.reason}")
                        return false
                    }

                    is GateExecutionResult.Executed -> {
                        val verdictLabel = if (execResult.decision is SafetyDecision.RequireConfirmation) {
                            "APPROVED"
                        } else {
                            "ALLOW"
                        }
                        _state.update { it.copy(lastSafetyVerdict = verdictLabel) }
                        recordTrace(
                            eventType = "SAFETY_VERDICT",
                            state = OrchestratorState.EXECUTING.name,
                            actionSummary = actionSummary,
                            safetyVerdict = verdictLabel,
                        )
                        recordTrace(
                            eventType = "EXECUTION_RESULT",
                            state = OrchestratorState.EXECUTING.name,
                            actionSummary = actionSummary,
                            executionMethod = execResult.gestureResult?.method,
                            detail = execResult.gestureResult?.let {
                                if (it is com.drago.ascends.accessibility.GestureResult.Failure) "FAILED: ${it.reason}" else "OK"
                            },
                        )

                        if (execResult.gestureResult is GestureResult.Failure) {
                            failTask(execResult.gestureResult.reason, config.speakReplies)
                            return false
                        }

                        if (action is AgentAction.AnnotateScreen) {
                            val reply = VoiceReplyFormatter.formatSpokenReply(turnAssistantText, action)
                            val labelHint = action.annotations.firstOrNull()?.label?.trim()?.takeIf { it.isNotEmpty() }
                            _state.update { it.copy(lastSpokenReply = reply) }
                            overlayBridge.showCaption(labelHint?.let { "Highlighted: $it" } ?: reply)
                            onTaskCompletedHaptic()
                            if (config.speakReplies) {
                                voiceBridge.speak(reply)
                            }
                            finishSession(
                                reason = "Highlighted element",
                                preserveAnnotations = !hasQueuedCommands(),
                            )
                            return true
                        }

                        if (action is AgentAction.Done) {
                            val reply = VoiceReplyFormatter.formatSpokenReply(turnAssistantText, action)
                            _state.update { it.copy(lastSpokenReply = reply) }
                            overlayBridge.showCaption(reply)
                            onTaskCompletedHaptic()
                            if (config.speakReplies) {
                                voiceBridge.speak(reply)
                            }
                            val hasMoreQueued = hasQueuedCommands()
                            finishSession(
                                reason = "Done: ${action.summary}",
                                preserveAnnotations = lastExecutedActionWasAnnotate && !hasMoreQueued,
                            )
                            return true
                        }

                        // For a simple launch, avoid sending the newly opened app's contents to the model.
                        val navDone = when {
                            action is AgentAction.OpenApp && execResult.gestureResult is GestureResult.Success &&
                                isSingleLaunchGoal(activeGoal, action.appName) -> "Opening ${action.appName}"
                            action is AgentAction.GlobalAction && isSingleGlobalActionGoal(activeGoal, action.actionType) ->
                                formatCompletedGlobalAction(action.actionType)
                            else -> null
                        }
                        if (navDone != null) {
                            _state.update {
                                it.copy(
                                    lastActionSummary = navDone,
                                    lastSpokenReply = navDone,
                                )
                            }
                            overlayBridge.showCaption(navDone)
                            onTaskCompletedHaptic()
                            if (config.speakReplies) {
                                voiceBridge.speak(navDone)
                            }
                            finishSession(reason = navDone)
                            return true
                        }

                        // Anti-loop circuit breaker: stop cleanly after 2 consecutive identical actions on unchanged screen.
                        if (action == prevAction && screenFingerprint == prevFingerprint) {
                            sameActionNoChangeCount += 1
                        } else {
                            prevAction = action
                            prevFingerprint = screenFingerprint
                            sameActionNoChangeCount = 1
                        }
                        if (sameActionNoChangeCount >= MAX_IDENTICAL_NO_CHANGE_ACTIONS) {
                            _state.update { it.copy(lastActionSummary = LOOP_BREAKER_MESSAGE) }
                            recordTrace(
                                eventType = "LOOP_BREAKER",
                                state = OrchestratorState.IDLE.name,
                                packageName = obs.packageName,
                                actionSummary = actionSummary,
                                detail = LOOP_BREAKER_MESSAGE,
                            )
                            overlayBridge.showCaption(LOOP_BREAKER_MESSAGE)
                            if (config.speakReplies) {
                                voiceBridge.speak(LOOP_BREAKER_MESSAGE)
                            }
                            finishSession(reason = LOOP_BREAKER_MESSAGE)
                            return true
                        }

                        lastExecutedActionWasAnnotate = false
                        val stepCaption = formatStepCaption(action, obs)
                        overlayBridge.showCaptionIfAttached(stepCaption)

                        val reply = VoiceReplyFormatter.formatSpokenReply(turnAssistantText, action)
                        _state.update { it.copy(lastSpokenReply = reply) }
                        if (config.speakReplies && !config.silentActionNarration) {
                            voiceBridge.speak(reply)
                        }

                        previousPackage = obs.packageName

                        // 4. Closed-loop visual settle (when ScreenCaptureService is active) or pacing fallback.
                        if (consumePendingSteering() != null) {
                            continue
                        }
                        val tapPoint = extractTapNormPoint(action, obs)
                        val settlePort = visualSettlePort
                        val signal = CompletableDeferred<Boolean>()
                        pacingSignal = signal
                        val settleResult = try {
                            if (settlePort != null) {
                                settlePort.awaitVisualSettle(
                                    tapNormX = tapPoint?.first,
                                    tapNormY = tapPoint?.second,
                                    baselineFingerprint = screenFingerprint,
                                    timeoutMs = VisualSettleEvaluator.DEFAULT_MAX_TIMEOUT_MS,
                                    cancelSignal = signal,
                                )
                            } else {
                                null
                            }
                        } finally {
                            if (pacingSignal === signal) pacingSignal = null
                        }

                        if (signal.isCompleted || consumePendingSteering() != null) {
                            logger("Visual settle / pacing cancelled immediately by mid-task steering")
                            continue
                        }

                        if (settleResult != null) {
                            if (settleResult.outcome == VisualSettleOutcome.POST_ACTION_NO_OP) {
                                consecutiveNoOpCount += 1
                                logger("Visual settle POST_ACTION_NO_OP #$consecutiveNoOpCount (${settleResult.elapsedMs}ms): ${settleResult.reason}")
                                if (consecutiveNoOpCount >= MAX_CONSECUTIVE_NO_OPS) {
                                    consecutiveNoOpCount = 0
                                    val modalActive = _state.value.state == OrchestratorState.AWAITING_CONFIRMATION
                                    val latestPerception = perceptionProvider.capture(
                                        visionModeEnabled = false,
                                        sparseNodeThreshold = config.sparseNodeThreshold,
                                    )
                                    val resetContext = SafetyContext(
                                        observation = latestPerception.observation,
                                        isCaptureSecureOrHidden = latestPerception.isCaptureSecureOrHidden ||
                                            perception.isCaptureSecureOrHidden,
                                        previousPackageName = previousPackage,
                                        userGoalText = activeGoal,
                                    )
                                    val canAutoReset = !modalActive &&
                                        SafetyGateEngine.canAutoResetStuckTouch(safetyContext) &&
                                        SafetyGateEngine.canAutoResetStuckTouch(resetContext)
                                    if (!canAutoReset) {
                                        val skipDetail = if (modalActive) {
                                            "Skipped auto resetStuckTouch: confirmation modal active"
                                        } else {
                                            "Skipped auto resetStuckTouch: FLAG_SECURE or blocked package/activity"
                                        }
                                        recordTrace(
                                            eventType = "STUCK_TOUCH_RESET_SKIPPED_SAFETY",
                                            state = OrchestratorState.IDLE.name,
                                            packageName = latestPerception.observation.packageName ?: obs.packageName,
                                            actionSummary = actionSummary,
                                            detail = skipDetail,
                                        )
                                        _state.update { it.copy(lastActionSummary = STUCK_TOUCH_RESET_SKIPPED_MESSAGE) }
                                        overlayBridge.showCaption(STUCK_TOUCH_RESET_SKIPPED_MESSAGE)
                                        if (config.speakReplies) {
                                            voiceBridge.speak(STUCK_TOUCH_RESET_SKIPPED_MESSAGE)
                                        }
                                        finishSession(reason = STUCK_TOUCH_RESET_SKIPPED_MESSAGE)
                                        return true
                                    }
                                    val resetResult = actionRunner.resetStuckTouch()
                                    val detail = "2 consecutive POST_ACTION_NO_OP -> resetStuckTouch (${resetResult.method})"
                                    recordTrace(
                                        eventType = "STUCK_TOUCH_RESET",
                                        state = OrchestratorState.IDLE.name,
                                        packageName = obs.packageName,
                                        actionSummary = actionSummary,
                                        executionMethod = resetResult.method,
                                        detail = detail,
                                    )
                                    _state.update { it.copy(lastActionSummary = STUCK_TOUCH_RESET_MESSAGE) }
                                    overlayBridge.showCaption("Screen unresponsive — reset touch")
                                    if (config.speakReplies) {
                                        voiceBridge.speak(STUCK_TOUCH_RESET_MESSAGE)
                                    }
                                    finishSession(reason = STUCK_TOUCH_RESET_MESSAGE)
                                    return true
                                }
                            } else {
                                consecutiveNoOpCount = 0
                                logger("Visual settle SETTLED in ${settleResult.elapsedMs}ms: ${settleResult.reason}")
                            }
                            step += 1
                            continue
                        }
                    }
                }

                // Fallback cancellable pacing delay when ScreenCaptureService is inactive.
                if (consumePendingSteering() != null) {
                    continue
                }
                if (config.pacingMs > 0L) {
                    val signal = CompletableDeferred<Boolean>()
                    pacingSignal = signal
                    try {
                        val steered = withTimeoutOrNull(config.pacingMs) { signal.await() } == true
                        if (steered) {
                            logger("Pacing delay cancelled immediately by mid-task steering")
                            continue
                        }
                    } finally {
                        if (pacingSignal === signal) pacingSignal = null
                    }
                }

                step += 1
            }

            // Reached maxSteps ceiling without Done.
            if (config.speakReplies) {
                voiceBridge.speak("Step limit reached.")
            }
            overlayBridge.showCaption("Stopped: max steps ($maxSteps) reached")
            finishSession("Reached maxSteps ($maxSteps)")
            return true
        } catch (_: CancellationException) {
            logger("Orchestrator task cancelled cleanly")
            return false
        } catch (e: Exception) {
            failTask("Orchestrator error: ${e.message ?: "unexpected error"}", config.speakReplies)
            return false
        }
    }

    private fun stopInternal(
        reason: String,
        emitStoppedOverlay: Boolean,
        clearQueue: Boolean = true,
        preserveContinuousVoice: Boolean = false,
    ) {
        val wasRunning = _state.value.isRunning || taskJob?.isActive == true
        val hadActiveBrain = brainSessionActive
        brainSessionActive = false
        if (clearQueue) {
            clearCommandQueue(reason)
        }
        pacingSignal?.complete(true)
        pacingSignal = null
        activeTurnJob?.cancel()
        activeTurnJob = null
        taskJob?.cancel()
        taskJob = null
        pendingSteeringGoal = null

        if (hadActiveBrain) {
            scheduleStopSession()
        }
        if (preserveContinuousVoice && voiceBridge.isContinuousVoiceActive()) {
            voiceBridge.stopSpeakingOnly(reason)
        } else {
            voiceBridge.stopAll(reason)
        }
        overlayBridge.dismissConfirmation(reason)
        overlayBridge.clearAnnotations()
        overlayBridge.setVisualState(if (emitStoppedOverlay) OverlayVisualState.STOPPED else OverlayVisualState.IDLE)

        if (wasRunning && currentSessionId.isNotEmpty()) {
            recordTrace(eventType = "INTERRUPTED", state = OrchestratorState.IDLE.name, detail = reason)
            recordTrace(eventType = "SESSION_END", state = OrchestratorState.IDLE.name, detail = reason)
        }
        _state.update {
            it.copy(
                state = OrchestratorState.IDLE,
                errorMessage = null,
            )
        }
    }

    private suspend fun finishSession(reason: String, preserveAnnotations: Boolean = false) {
        if (!preserveAnnotations) {
            overlayBridge.clearAnnotations()
        }
        recordTrace(eventType = "SESSION_END", state = OrchestratorState.IDLE.name, detail = reason)
        if (brainSessionActive) {
            brainSessionActive = false
            scheduleStopSession().join()
        }
        transitionTo(OrchestratorState.IDLE)
        logger("Orchestrator finished (preserveAnnotations=$preserveAnnotations)")
    }

    private fun scheduleStopSession(): Job = synchronized(stopJobLock) {
        val prev = pendingStopSessionJob
        val next = scope.launch(start = CoroutineStart.LAZY) {
            prev?.join()
            brainPort.stopSession()
        }
        pendingStopSessionJob = next
        next.invokeOnCompletion {
            synchronized(stopJobLock) {
                if (pendingStopSessionJob === next) {
                    pendingStopSessionJob = null
                }
            }
        }
        next.start()
        next
    }

    private suspend fun awaitPendingStopSession() {
        while (true) {
            val job = synchronized(stopJobLock) { pendingStopSessionJob } ?: return
            job.join()
            val cleared = synchronized(stopJobLock) {
                if (pendingStopSessionJob === job) {
                    pendingStopSessionJob = null
                    true
                } else {
                    false
                }
            }
            if (cleared) return
        }
    }

    private fun failTask(
        message: String,
        speakWarning: Boolean,
        spokenOverride: String? = null,
    ) {
        clearCommandQueue("Task error: $message")
        logger("Orchestrator stopped after an error")
        recordTrace(eventType = "ERROR", state = OrchestratorState.ERROR.name, detail = message)
        recordTrace(eventType = "SESSION_END", state = OrchestratorState.ERROR.name, detail = message)
        overlayBridge.clearAnnotations()
        overlayBridge.showCaption(message)
        if (speakWarning) {
            voiceBridge.speak(spokenOverride ?: message)
        }
        if (brainSessionActive) {
            brainSessionActive = false
            scheduleStopSession()
        }
        _state.update {
            it.copy(
                state = OrchestratorState.ERROR,
                errorMessage = message,
            )
        }
        overlayBridge.setVisualState(OrchestratorState.ERROR.toOverlayVisualState())
    }

    private fun transitionTo(newState: OrchestratorState, stepIndex: Int = currentStep) {
        _state.update {
            it.copy(
                state = newState,
                stepIndex = stepIndex,
                errorMessage = if (newState == OrchestratorState.ERROR) it.errorMessage else null,
            )
        }
        overlayBridge.setVisualState(newState.toOverlayVisualState())
        if (currentSessionId.isNotEmpty()) {
            recordTrace(eventType = "STATE_CHANGE", state = newState.name)
        }
    }

    private fun showPreExecutionOverlayHint(action: AgentAction, obs: ScreenObservation) {
        when (action) {
            is AgentAction.AnnotateScreen -> {
                val ann = action.annotations.firstOrNull() ?: return
                if (ann.shape == AnnotationShape.CIRCLE) {
                    val cx = (ann.startX + ann.endX) / 2f
                    val cy = (ann.startY + ann.endY) / 2f
                    overlayBridge.showCircle(cx, cy, ann.label)
                }
            }
            else -> Unit
        }
    }

    private fun showPreDispatchRipple(action: AgentAction, obs: ScreenObservation) {
        when (action) {
            is AgentAction.TapNode -> {
                val node = obs.nodes.firstOrNull { it.id == action.nodeId } ?: return
                val cx = (node.boundsLeft + node.boundsRight) / 2f
                val cy = (node.boundsTop + node.boundsBottom) / 2f
                overlayBridge.showTapRipple(cx, cy)
            }
            is AgentAction.TapSom -> {
                val mark = SafetyGateEngine.resolveSomMark(action.markId, obs) ?: return
                overlayBridge.showTapRipple(mark.centerX, mark.centerY)
            }
            is AgentAction.TapXY -> {
                val x = if (action.normalized || obs.screenWidthPx <= 0) {
                    action.x
                } else {
                    (action.x / obs.screenWidthPx.toFloat()) * 1000f
                }
                val y = if (action.normalized || obs.screenHeightPx <= 0) {
                    action.y
                } else {
                    (action.y / obs.screenHeightPx.toFloat()) * 1000f
                }
                overlayBridge.showTapRipple(x, y)
            }
            is AgentAction.TypeText -> {
                val target = if (action.nodeId != null) {
                    obs.nodes.firstOrNull { it.id == action.nodeId }
                } else {
                    obs.nodes.firstOrNull { it.isFocused }
                } ?: return
                val cx = (target.boundsLeft + target.boundsRight) / 2f
                val cy = (target.boundsTop + target.boundsBottom) / 2f
                overlayBridge.showTapRipple(cx, cy)
            }
            else -> Unit
        }
    }

    private fun formatStepCaption(action: AgentAction, obs: ScreenObservation): String = when (action) {
        is AgentAction.TapNode -> {
            val label = action.label?.trim()?.takeIf { it.isNotEmpty() }
                ?: obs.nodes.firstOrNull { it.id == action.nodeId }?.text?.trim()?.takeIf { it.isNotEmpty() }
            if (label != null) "Tapping $label" else "Tapping item ${action.nodeId}"
        }
        is AgentAction.TapSom -> {
            val label = action.label?.trim()?.takeIf { it.isNotEmpty() }
                ?: SafetyGateEngine.resolveSomMark(action.markId, obs)?.text?.trim()?.takeIf { it.isNotEmpty() }
            if (label != null) "Tapping $label" else "Tapping mark ${action.markId}"
        }
        is AgentAction.TapXY -> "Tapping (${action.x.toInt()}, ${action.y.toInt()})"
        is AgentAction.TypeText -> "Typing text"
        is AgentAction.Swipe -> "Swiping"
        is AgentAction.Scroll -> "Scrolling ${action.direction.name.lowercase()}"
        is AgentAction.OpenApp -> "Opening ${action.appName}"
        is AgentAction.GlobalAction -> "Pressing ${action.actionType.name.lowercase().replace('_', ' ')}"
        is AgentAction.Wait -> "Waiting"
        else -> "Acting…"
    }

    private fun snapshotQueue(): Pair<Int, List<String>> = synchronized(queueLock) {
        commandQueue.size to commandQueue.toList()
    }

    private fun hasQueuedCommands(): Boolean = synchronized(queueLock) {
        commandQueue.isNotEmpty()
    }

    private fun pollNextQueuedCommand(): String? {
        val next: String?
        val count: Int
        val preview: List<String>
        synchronized(queueLock) {
            next = commandQueue.removeFirstOrNull()
            count = commandQueue.size
            preview = commandQueue.toList()
        }
        _state.update {
            it.copy(
                commandQueueCount = count,
                commandQueuePreview = preview,
            )
        }
        return next
    }

    private fun clearCommandQueue(reason: String) {
        val dropped = synchronized(queueLock) {
            val size = commandQueue.size
            commandQueue.clear()
            size
        }
        if (dropped > 0) {
            logger("Orchestrator cleared $dropped queued command(s): $reason")
        }
        _state.update {
            it.copy(
                commandQueueCount = 0,
                commandQueuePreview = emptyList(),
            )
        }
    }

    private fun consumePendingSteering(): String? {
        val next = pendingSteeringGoal
        pendingSteeringGoal = null
        return next
    }

    private fun resetTurnBuffers() {
        turnAction = null
        turnAssistantText = null
        turnError = null
        turnTelemetry = null
    }

    private fun recordTrace(
        eventType: String,
        state: String? = null,
        packageName: String? = null,
        nodeCount: Int? = null,
        keyboardVisible: Boolean? = null,
        imageAttached: Boolean? = null,
        imageSizeBytes: Int? = null,
        actionSummary: String? = null,
        safetyVerdict: String? = null,
        safetyRuleId: String? = null,
        executionMethod: String? = null,
        ttftMs: Long? = null,
        totalMs: Long? = null,
        evalTokPerSec: Double? = null,
        detail: String? = null,
    ) {
        if (currentSessionId.isEmpty()) return
        val count = traceLogger.append(
            TraceEntry(
                tsMs = System.currentTimeMillis(),
                sessionId = currentSessionId,
                step = currentStep,
                eventType = eventType,
                state = state,
                packageName = packageName,
                nodeCount = nodeCount,
                keyboardVisible = keyboardVisible,
                imageAttached = imageAttached,
                imageSizeBytes = imageSizeBytes,
                actionSummary = actionSummary,
                safetyVerdict = safetyVerdict,
                safetyRuleId = safetyRuleId,
                executionMethod = executionMethod,
                ttftMs = ttftMs,
                totalMs = totalMs,
                evalTokPerSec = evalTokPerSec,
                detail = detail,
            ),
        )
        _state.update { it.copy(traceEventsWritten = count) }
    }

    companion object {
        private const val TAG = "MobileUse"
        const val MAX_IDENTICAL_NO_CHANGE_ACTIONS = 2
        const val MAX_CONSECUTIVE_NO_OPS = 2
        const val LOOP_BREAKER_MESSAGE = "Stopped repeating same action (no screen change)"
        const val STUCK_TOUCH_RESET_MESSAGE = "Stopped: screen unresponsive after 2 no-op actions (touch reset)"
        const val STUCK_TOUCH_RESET_SKIPPED_MESSAGE = "Screen unresponsive — stopped safely"
        const val USER_OVERRIDE_MESSAGE = "You have control"

        private fun extractTapNormPoint(action: AgentAction, obs: ScreenObservation): Pair<Float, Float>? = when (action) {
            is AgentAction.TapNode -> {
                val node = obs.nodes.firstOrNull { it.id == action.nodeId } ?: return null
                ((node.boundsLeft + node.boundsRight) / 2f) to ((node.boundsTop + node.boundsBottom) / 2f)
            }
            is AgentAction.TapSom -> {
                val mark = SafetyGateEngine.resolveSomMark(action.markId, obs) ?: return null
                mark.centerX to mark.centerY
            }
            is AgentAction.TapXY -> {
                val x = if (action.normalized || obs.screenWidthPx <= 0) {
                    action.x
                } else {
                    (action.x / obs.screenWidthPx.toFloat()) * 1000f
                }
                val y = if (action.normalized || obs.screenHeightPx <= 0) {
                    action.y
                } else {
                    (action.y / obs.screenHeightPx.toFloat()) * 1000f
                }
                x to y
            }
            else -> null
        }

        // ICU-safe regexes (zero braces).
        private val NAV_PUNCT_REGEX = Regex("[.,!?;:\"'`()\\-—]+")
        private val NAV_WS_REGEX = Regex("\\s+")
        private val NAV_FILLER_REGEX = Regex("^(?:(?:ok|okay|hey|please|just|can\\s+you|could\\s+you)\\s+)+")

        private val SINGLE_GLOBAL_GOAL_PHRASES: Map<GlobalActionType, Set<String>> = mapOf(
            GlobalActionType.BACK to setOf("back", "go back", "press back", "navigate back"),
            GlobalActionType.HOME to setOf("home", "go home", "press home", "go to home", "home screen", "go to home screen"),
            GlobalActionType.RECENTS to setOf("recents", "recent apps", "open recents", "show recents", "app switcher"),
            GlobalActionType.NOTIFICATIONS to setOf("notifications", "open notifications", "show notifications", "notification shade"),
            GlobalActionType.QUICK_SETTINGS to setOf("quick settings", "open quick settings", "show quick settings"),
        )

        fun computeScreenFingerprint(obs: ScreenObservation): Long {
            var hash = -0x340d631b7bdddcdbL // FNV-1a 64-bit offset basis
            fun mixLong(value: Long) {
                hash = hash xor value
                hash *= 0x100000001b3L // FNV-1a 64-bit prime
            }
            fun mixString(value: String?) {
                if (value == null) {
                    mixLong(-1L)
                    return
                }
                for (ch in value) {
                    mixLong(ch.code.toLong())
                }
                mixLong(0xFFL)
            }
            mixString(obs.packageName)
            mixString(obs.activityName)
            mixLong(if (obs.keyboardVisible) 1L else 0L)
            mixLong(obs.nodes.size.toLong())
            for (node in obs.nodes) {
                mixString(node.text)
                mixString(node.contentDescription)
                mixLong(node.boundsLeft.toLong())
                mixLong(node.boundsTop.toLong())
                mixLong(node.boundsRight.toLong())
                mixLong(node.boundsBottom.toLong())
                mixLong(if (node.isFocused) 1L else 0L)
                mixLong(if (node.isEnabled) 1L else 0L)
                mixLong(if (node.isCheckable) 1L else 0L)
            }
            return hash
        }

        internal fun isSingleLaunchGoal(goal: String, appName: String): Boolean {
            val command = NAV_WS_REGEX.replace(goal.trim().trimEnd('.', '!', '?').lowercase(), " ")
            val name = appName.trim().lowercase()
            return name.isNotBlank() && (command == "open $name" || command == "launch $name")
        }

        fun isSingleGlobalActionGoal(goal: String, actionType: GlobalActionType): Boolean {
            val cleaned = NAV_WS_REGEX.replace(NAV_PUNCT_REGEX.replace(goal.lowercase(), " "), " ").trim()
            val stripped = NAV_FILLER_REGEX.replace(cleaned, "").trim()
            val allowed = SINGLE_GLOBAL_GOAL_PHRASES[actionType] ?: return false
            return stripped in allowed
        }

        private fun formatCompletedGlobalAction(actionType: GlobalActionType): String = when (actionType) {
            GlobalActionType.BACK -> "Went back"
            GlobalActionType.HOME -> "Went home"
            GlobalActionType.RECENTS -> "Opened recents"
            GlobalActionType.NOTIFICATIONS -> "Opened notifications"
            GlobalActionType.QUICK_SETTINGS -> "Opened quick settings"
        }
    }
}
