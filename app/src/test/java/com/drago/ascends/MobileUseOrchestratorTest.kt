package com.drago.ascends

import com.drago.ascends.accessibility.GestureResult
import com.drago.ascends.brain.BrainEvent
import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.AnnotationShape
import com.drago.ascends.core.model.GlobalActionType
import com.drago.ascends.core.model.RiskLevel
import com.drago.ascends.core.model.SafetyDecision
import com.drago.ascends.core.model.ScreenAnnotation
import com.drago.ascends.core.model.ScreenObservation
import com.drago.ascends.core.model.UiNodeSnapshot
import com.drago.ascends.orchestrator.CapturedPerception
import com.drago.ascends.orchestrator.MobileUseOrchestrator
import com.drago.ascends.orchestrator.OrchestratorActionRunner
import com.drago.ascends.orchestrator.OrchestratorBrainPort
import com.drago.ascends.orchestrator.OrchestratorConfig
import com.drago.ascends.orchestrator.OrchestratorOverlayBridge
import com.drago.ascends.orchestrator.OrchestratorState
import com.drago.ascends.orchestrator.OrchestratorVoiceBridge
import com.drago.ascends.orchestrator.PerceptionProvider
import com.drago.ascends.orchestrator.TraceLogger
import com.drago.ascends.overlay.OverlayVisualState
import com.drago.ascends.safety.GateExecutionResult
import com.drago.ascends.safety.SafetyContext
import com.drago.ascends.safety.SafetyGateEngine
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class MobileUseOrchestratorTest {
    @Test fun simpleLaunchDoesNotConsumeMultistepCommands() {
        assertTrue(MobileUseOrchestrator.isSingleLaunchGoal("Open Clock", "clock"))
        assertTrue(MobileUseOrchestrator.isSingleLaunchGoal(" Launch   Calendar! ", "Calendar"))
        assertFalse(MobileUseOrchestrator.isSingleLaunchGoal("Open Clock and set a timer", "Clock"))
        assertFalse(MobileUseOrchestrator.isSingleLaunchGoal("Open Calculator", "Clock"))
    }

    private class FakeBrain(
        private val script: (turnIndex: Int, userText: String) -> List<BrainEvent>,
    ) : OrchestratorBrainPort {
        override val events = MutableSharedFlow<BrainEvent>(extraBufferCapacity = 32)
        var turnIndex = 0
        val receivedGoals = mutableListOf<String>()

        override suspend fun startSession(config: OrchestratorConfig) = Unit
        override suspend fun runTurn(userText: String, observation: ScreenObservation) {
            receivedGoals += userText
            val idx = turnIndex++
            script(idx, userText).forEach { events.emit(it) }
        }
        override suspend fun stopSession() = Unit
    }

    private class FakeOverlay : OrchestratorOverlayBridge {
        val visualStates = mutableListOf<OverlayVisualState>()
        var ripples = 0
        var cleared = 0
        override fun setVisualState(state: OverlayVisualState) { visualStates += state }
        override fun showCircle(normX: Float, normY: Float, label: String?) = Unit
        override fun showTapRipple(normX: Float, normY: Float) { ripples += 1 }
        override fun showCaption(text: String) = Unit
        override fun clearAnnotations() { cleared += 1 }
        override fun dismissConfirmation(reason: String) = Unit
    }

    private class FakeVoice : OrchestratorVoiceBridge {
        val spoken = mutableListOf<String>()
        var stops = 0
        override fun speak(text: String) { spoken += text }
        override fun stopAll(reason: String) { stops += 1 }
    }

    private fun obs(pkg: String = "com.android.settings") = CapturedPerception(
        observation = ScreenObservation(
            timestampMs = 1000L,
            packageName = pkg,
            nodes = listOf(
                UiNodeSnapshot(id = 1, text = "Wi-Fi", boundsLeft = 100, boundsTop = 200, boundsRight = 900, boundsBottom = 300, isClickable = true),
            ),
        ),
    )

    private suspend fun awaitState(
        orchestrator: MobileUseOrchestrator,
        target: OrchestratorState,
        timeoutMs: Long = 3000L,
    ) {
        withTimeout(timeoutMs) {
            while (orchestrator.state.value.state != target) {
                kotlinx.coroutines.delay(10)
            }
        }
    }

    @Test
    fun happyPathExecutesThenFinishesAndWritesJsonlTrace() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_happy").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val brain = FakeBrain { idx, _ ->
                if (idx == 0) {
                    listOf(
                        BrainEvent.ActionProposed(AgentAction.TapNode(1, "Wi-Fi")),
                        BrainEvent.TurnTelemetry(50, 120, 45.0, 100, 12, false, false, 1),
                    )
                } else {
                    listOf(BrainEvent.ActionProposed(AgentAction.Done("Opened Wi-Fi")))
                }
            }
            val overlay = FakeOverlay()
            val voice = FakeVoice()
            val seenPrevPkgs = mutableListOf<String?>()
            val trace = TraceLogger(tempDir)
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) =
                        obs(if (brain.turnIndex == 0) "com.android.settings" else "com.example.next")
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult {
                        seenPrevPkgs += context.previousPackageName
                        return GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("ACTION_CLICK"))
                    }
                },
                overlayBridge = overlay,
                voiceBridge = voice,
                traceLogger = trace,
                logger = {},
            )

            orch.startTask("Open Wi-Fi", OrchestratorConfig(pacingMs = 20L, maxSteps = 5, speakReplies = true))
            awaitState(orch, OrchestratorState.IDLE)
            // Wait briefly for final state & trace flush
            kotlinx.coroutines.delay(40)

            assertEquals(listOf(null, "com.android.settings"), seenPrevPkgs)
            assertEquals(1, overlay.ripples)
            assertTrue(voice.spoken.any { it.contains("Opened Wi-Fi") })
            val traceLines = trace.currentTraceFile()!!.readLines()
            assertTrue(traceLines.any { it.contains("\"SESSION_START\"") })
            assertTrue(traceLines.any { it.contains("\"EXECUTION_RESULT\"") })
            assertTrue(traceLines.any { it.contains("\"SESSION_END\"") })
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun midTaskSteeringCancelsLongPacingDelayImmediately() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_steer").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val firstStepDone = CompletableDeferred<Unit>()
            var continuousStops = 0
            val continuousVoice = object : OrchestratorVoiceBridge {
                override fun isContinuousVoiceActive() = true
                override fun stopSpeakingOnly(reason: String) = Unit
                override fun speak(text: String) = Unit
                override fun stopAll(reason: String) { continuousStops++ }
            }
            val brain = FakeBrain { idx, goal ->
                if (idx == 0) {
                    listOf(BrainEvent.ActionProposed(AgentAction.TapNode(1, "Wi-Fi")))
                } else {
                    listOf(BrainEvent.ActionProposed(AgentAction.Done("Switched to $goal")))
                }
            }
            val trace = TraceLogger(tempDir)
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult {
                        firstStepDone.complete(Unit)
                        return GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("ACTION_CLICK"))
                    }
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = continuousVoice,
                traceLogger = trace,
                logger = {},
            )

            val startMs = System.currentTimeMillis()
            // 10-second pacing delay MUST be cancelled immediately by steerTask().
            orch.startTask("Original goal", OrchestratorConfig(pacingMs = 10_000L, maxSteps = 5))
            withTimeout(3000L) { firstStepDone.await() }
            kotlinx.coroutines.delay(30)
            orch.steerTask("New steered goal")
            awaitState(orch, OrchestratorState.IDLE, timeoutMs = 2000L)
            val elapsedMs = System.currentTimeMillis() - startMs

            assertTrue("Expected pacing delay to cancel immediately, took ${elapsedMs}ms", elapsedMs < 2000L)
            assertEquals(listOf("Original goal", "New steered goal"), brain.receivedGoals)
            assertEquals("Steering should not turn off continuous listening", 0, continuousStops)
            assertEquals(1, orch.state.value.steeringCount)
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun safetyBlockHaltsImmediatelyInErrorStateAndSpeaksWarning() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_block").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val brain = FakeBrain { _, _ ->
                listOf(BrainEvent.ActionProposed(AgentAction.TypeText("1234", nodeId = 0)))
            }
            val voice = FakeVoice()
            val trace = TraceLogger(tempDir)
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs("com.phonepe.app")
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Blocked(SafetyDecision.Block("Blocked UPI app", "RULE_BLOCKED_PACKAGE"))
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = voice,
                traceLogger = trace,
                logger = {},
            )

            orch.startTask("Pay friend", OrchestratorConfig(pacingMs = 20L, speakReplies = true))
            awaitState(orch, OrchestratorState.ERROR)

            assertEquals(1, brain.turnIndex) // Never retried after hard block!
            assertTrue(voice.spoken.any { it.contains("Blocked for safety", ignoreCase = true) })
            assertTrue(orch.state.value.errorMessage!!.contains("Blocked UPI app"))
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun deniedConfirmationAndMaxStepsStopCleanly() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_limits").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            // Part 1: Denied confirmation -> IDLE
            val denyBrain = FakeBrain { _, _ -> listOf(BrainEvent.ActionProposed(AgentAction.TapNode(1, "Pay"))) }
            val orchDeny = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = denyBrain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Denied(
                            SafetyDecision.RequireConfirmation("High risk", "Pay?", RiskLevel.HIGH),
                            "Timed out (fail-closed)",
                        )
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = FakeVoice(),
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )
            orchDeny.startTask("Pay", OrchestratorConfig(pacingMs = 10L, maxSteps = 5))
            awaitState(orchDeny, OrchestratorState.IDLE)
            assertEquals("DENIED", orchDeny.state.value.lastSafetyVerdict)
            orchDeny.destroy()

            // Part 2: maxSteps ceiling stops runaway non-Done loop even while screen keeps changing
            val loopBrain = FakeBrain { _, _ -> listOf(BrainEvent.ActionProposed(AgentAction.Wait(10L))) }
            val orchLoop = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) =
                        obs("com.example.step${loopBrain.turnIndex}")
                },
                brainPort = loopBrain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("wait"))
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = FakeVoice(),
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )
            orchLoop.startTask("Keep waiting", OrchestratorConfig(pacingMs = 5L, maxSteps = 3, speakReplies = false))
            awaitState(orchLoop, OrchestratorState.IDLE)
            assertEquals(3, loopBrain.turnIndex)
            orchLoop.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun steeringDuringInFlightBrainTurnDoesNotEmitNoActionErrorOrStoppedPill() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_steer_inflight").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val turn0Entered = CompletableDeferred<Unit>()
            val turn0HttpCanceled = CompletableDeferred<Unit>()
            val observedStates = java.util.Collections.synchronizedList(mutableListOf<OrchestratorState>())
            val overlay = FakeOverlay()
            val voice = FakeVoice()
            val receivedGoals = mutableListOf<String>()

            // Mimics LaptopOllamaBrain: stopSession() cancels the blocking HTTP call, causing
            // runTurn() to swallow the IOException and return normally with NO action and NO error.
            val brain = object : OrchestratorBrainPort {
                override val events = MutableSharedFlow<BrainEvent>(extraBufferCapacity = 32)
                @Volatile
                var sessionActive = false
                var turnIndex = 0

                override suspend fun startSession(config: OrchestratorConfig) {
                    sessionActive = true
                }

                override suspend fun runTurn(userText: String, observation: ScreenObservation) {
                    receivedGoals += userText
                    val idx = turnIndex++
                    if (idx == 0) {
                        turn0Entered.complete(Unit)
                        // Intentionally await stopSession() cancellation instead of throwing on Job cancel,
                        // simulating call.execute() catching IOException and returning normally.
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            withTimeout(3000L) { turn0HttpCanceled.await() }
                        }
                        return
                    }
                    if (!sessionActive) {
                        events.emit(BrainEvent.Error("Brain session is not active. Call startSession() first."))
                        return
                    }
                    events.emit(BrainEvent.ActionProposed(AgentAction.Done("Finished $userText")))
                }

                override suspend fun stopSession() {
                    // Brief delay ensures a race would clobber startSession() if the loop didn't join.
                    kotlinx.coroutines.delay(40)
                    sessionActive = false
                    turn0HttpCanceled.complete(Unit)
                }
            }

            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("done"))
                },
                overlayBridge = overlay,
                voiceBridge = voice,
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )

            val stateCollector = scope.launch(kotlinx.coroutines.Dispatchers.Unconfined, start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                orch.state.collect { observedStates += it.state }
            }

            orch.startTask("Slow initial goal", OrchestratorConfig(pacingMs = 20L, maxSteps = 5, speakReplies = true))
            withTimeout(3000L) { turn0Entered.await() }
            awaitState(orch, OrchestratorState.THINKING)

            orch.steerTask("Steered goal")
            awaitState(orch, OrchestratorState.IDLE, timeoutMs = 3000L)
            kotlinx.coroutines.delay(40)
            stateCollector.cancel()

            assertEquals(listOf("Slow initial goal", "Steered goal"), receivedGoals)
            assertEquals(1, orch.state.value.steeringCount)
            assertTrue("Should never enter ERROR during steering, saw $observedStates", OrchestratorState.ERROR !in observedStates)
            assertTrue("Pill should never flash STOPPED during steering, saw ${overlay.visualStates}", OverlayVisualState.STOPPED !in overlay.visualStates)
            assertTrue("Should not speak an error message, spoke ${voice.spoken}", voice.spoken.none { it.contains("No action", ignoreCase = true) || it.contains("error", ignoreCase = true) })
            assertTrue("Expected spoken completion for steered goal, spoke ${voice.spoken}", voice.spoken.any { it.contains("Finished Steered goal") })
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun doneAfterAnnotateScreenPreservesHighlightWhileErrorClearsImmediately() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_tutor").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val circleAction = AgentAction.AnnotateScreen(
                annotations = listOf(
                    ScreenAnnotation(AnnotationShape.CIRCLE, 400f, 300f, 500f, 400f, label = "Wi-Fi"),
                ),
            )

            // Part 1: AnnotateScreen finishes immediately in 1 turn and preserves highlight.
            val tutorOverlay = FakeOverlay()
            val tutorBrain = FakeBrain { idx, _ ->
                if (idx == 0) {
                    tutorOverlay.cleared = 0 // Ignore startTask()'s initial stale-overlay clear.
                    listOf(BrainEvent.ActionProposed(circleAction))
                } else {
                    listOf(BrainEvent.ActionProposed(AgentAction.Done("Should not reach turn 2")))
                }
            }
            val orchTutor = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = tutorBrain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("annotate"))
                },
                overlayBridge = tutorOverlay,
                voiceBridge = FakeVoice(),
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )
            orchTutor.startTask("Where is Wi-Fi?", OrchestratorConfig(pacingMs = 10L, maxSteps = 5, speakReplies = false))
            awaitState(orchTutor, OrchestratorState.IDLE)
            kotlinx.coroutines.delay(30)
            assertEquals("Expected deterministic 1-turn Tutor finish", 1, tutorBrain.turnIndex)
            assertEquals("Expected Tutor highlight to remain visible after AnnotateScreen", 0, tutorOverlay.cleared)
            orchTutor.destroy()

            // Part 2: TapNode -> Done still clears annotations normally.
            val tapOverlay = FakeOverlay()
            val tapBrain = FakeBrain { idx, _ ->
                if (idx == 0) {
                    tapOverlay.cleared = 0
                    listOf(BrainEvent.ActionProposed(AgentAction.TapNode(1, "Wi-Fi")))
                } else {
                    listOf(BrainEvent.ActionProposed(AgentAction.Done("Opened Wi-Fi")))
                }
            }
            val orchTap = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = tapBrain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("ACTION_CLICK"))
                },
                overlayBridge = tapOverlay,
                voiceBridge = FakeVoice(),
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )
            orchTap.startTask("Open Wi-Fi", OrchestratorConfig(pacingMs = 10L, maxSteps = 5, speakReplies = false))
            awaitState(orchTap, OrchestratorState.IDLE)
            kotlinx.coroutines.delay(30)
            assertEquals("Expected non-tutor Done to clear annotations", 1, tapOverlay.cleared)
            orchTap.destroy()

            // Part 3: ERROR (safety block) clears annotations immediately.
            val errOverlay = FakeOverlay()
            val errBrain = FakeBrain { _, _ ->
                errOverlay.cleared = 0
                listOf(BrainEvent.ActionProposed(AgentAction.TypeText("1234", nodeId = 0)))
            }
            val orchErr = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = errBrain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Blocked(SafetyDecision.Block("Password field blocked", "RULE_PASSWORD"))
                },
                overlayBridge = errOverlay,
                voiceBridge = FakeVoice(),
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )
            orchErr.startTask("Type password", OrchestratorConfig(pacingMs = 10L, maxSteps = 5, speakReplies = false))
            awaitState(orchErr, OrchestratorState.ERROR)
            kotlinx.coroutines.delay(30)
            assertEquals("Expected ERROR to clear annotations immediately", 1, errOverlay.cleared)
            orchErr.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun commandQueueRunsFifoAfterDoneAndClearsOnStopOrError() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_queue").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            // Part 1: FIFO ordering across Done completions.
            val firstTurnEntered = CompletableDeferred<Unit>()
            val releaseFirstTurn = CompletableDeferred<Unit>()
            val executedGoals = java.util.Collections.synchronizedList(mutableListOf<String>())
            val brain = object : OrchestratorBrainPort {
                override val events = MutableSharedFlow<BrainEvent>(extraBufferCapacity = 32)
                override suspend fun startSession(config: OrchestratorConfig) = Unit
                override suspend fun runTurn(userText: String, observation: ScreenObservation) {
                    executedGoals += userText
                    if (userText == "First") {
                        firstTurnEntered.complete(Unit)
                        releaseFirstTurn.await()
                    }
                    events.emit(BrainEvent.ActionProposed(AgentAction.Done("Done $userText")))
                }
                override suspend fun stopSession() = Unit
            }
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("done"))
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = FakeVoice(),
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )

            val cfg = OrchestratorConfig(pacingMs = 10L, maxSteps = 3, speakReplies = false)
            orch.enqueueOrStartCommand("First", cfg)
            withTimeout(3000L) { firstTurnEntered.await() }
            orch.enqueueOrStartCommand("Second", cfg)
            orch.enqueueOrStartCommand("Third", cfg)
            assertEquals(2, orch.state.value.commandQueueCount)
            assertEquals(listOf("Second", "Third"), orch.state.value.commandQueuePreview)

            releaseFirstTurn.complete(Unit)
            withTimeout(3000L) {
                while (executedGoals.size < 3 || orch.state.value.state != OrchestratorState.IDLE) {
                    kotlinx.coroutines.delay(10)
                }
            }
            assertEquals(listOf("First", "Second", "Third"), executedGoals)
            assertEquals(0, orch.state.value.commandQueueCount)

            // Part 2: stopTask clears pending queued commands immediately.
            val stopEntered = CompletableDeferred<Unit>()
            val stopGate = CompletableDeferred<Unit>()
            val stopBrain = object : OrchestratorBrainPort {
                override val events = MutableSharedFlow<BrainEvent>(extraBufferCapacity = 32)
                override suspend fun startSession(config: OrchestratorConfig) = Unit
                override suspend fun runTurn(userText: String, observation: ScreenObservation) {
                    stopEntered.complete(Unit)
                    stopGate.await()
                    events.emit(BrainEvent.ActionProposed(AgentAction.Done("Done $userText")))
                }
                override suspend fun stopSession() = Unit
            }
            val orchStop = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = stopBrain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("done"))
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = FakeVoice(),
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )
            orchStop.enqueueOrStartCommand("Running", cfg)
            withTimeout(3000L) { stopEntered.await() }
            orchStop.enqueueOrStartCommand("ShouldBeCleared", cfg)
            assertEquals(1, orchStop.state.value.commandQueueCount)
            orchStop.stopTask("Voice stop: stop")
            assertEquals(0, orchStop.state.value.commandQueueCount)
            assertTrue(orchStop.state.value.commandQueuePreview.isEmpty())

            // Part 3: ERROR (safety block) clears pending queued commands immediately.
            val errEntered = CompletableDeferred<Unit>()
            val errGate = CompletableDeferred<Unit>()
            val errBrain = object : OrchestratorBrainPort {
                override val events = MutableSharedFlow<BrainEvent>(extraBufferCapacity = 32)
                override suspend fun startSession(config: OrchestratorConfig) = Unit
                override suspend fun runTurn(userText: String, observation: ScreenObservation) {
                    errEntered.complete(Unit)
                    errGate.await()
                    events.emit(BrainEvent.ActionProposed(AgentAction.OpenApp("PhonePe")))
                }
                override suspend fun stopSession() = Unit
            }
            val orchErr = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = errBrain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Blocked(SafetyDecision.Block("Blocked UPI", "RULE_BLOCKED_PACKAGE"))
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = FakeVoice(),
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )
            orchErr.enqueueOrStartCommand("Open PhonePe", cfg)
            withTimeout(3000L) { errEntered.await() }
            orchErr.enqueueOrStartCommand("AfterError", cfg)
            assertEquals(1, orchErr.state.value.commandQueueCount)
            errGate.complete(Unit)
            awaitState(orchErr, OrchestratorState.ERROR)
            assertEquals(0, orchErr.state.value.commandQueueCount)

            orch.destroy()
            orchStop.destroy()
            orchErr.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun preDispatchRippleFiresBeforeExecuteForTapNodeTapXYAndTypeText() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_ripple").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val timeline = java.util.Collections.synchronizedList(mutableListOf<String>())
            val obsWithFocused = CapturedPerception(
                observation = ScreenObservation(
                    timestampMs = 1000L,
                    packageName = "com.android.settings",
                    nodes = listOf(
                        UiNodeSnapshot(id = 1, text = "Wi-Fi", boundsLeft = 100, boundsTop = 200, boundsRight = 900, boundsBottom = 300, isClickable = true),
                        UiNodeSnapshot(id = 2, text = "Search", boundsLeft = 100, boundsTop = 400, boundsRight = 900, boundsBottom = 500, isEditable = true, isFocused = true),
                    ),
                ),
            )
            val brain = FakeBrain { idx, _ ->
                when (idx) {
                    0 -> listOf(BrainEvent.ActionProposed(AgentAction.TapNode(1, "Wi-Fi")))
                    1 -> listOf(BrainEvent.ActionProposed(AgentAction.TapXY(300f, 600f, normalized = true)))
                    2 -> listOf(BrainEvent.ActionProposed(AgentAction.TypeText("hello", nodeId = null)))
                    else -> listOf(BrainEvent.ActionProposed(AgentAction.Done("All done")))
                }
            }
            val overlay = object : OrchestratorOverlayBridge {
                var rippleCount = 0
                override fun setVisualState(state: OverlayVisualState) = Unit
                override fun showCircle(normX: Float, normY: Float, label: String?) = Unit
                override fun showTapRipple(normX: Float, normY: Float) {
                    rippleCount += 1
                    timeline += "ripple:${normX.toInt()},${normY.toInt()}"
                }
                override fun showCaption(text: String) = Unit
                override fun clearAnnotations() = Unit
                override fun dismissConfirmation(reason: String) = Unit
            }
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obsWithFocused
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult {
                        timeline += "exec:${action::class.simpleName}"
                        return GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("ok"))
                    }
                },
                overlayBridge = overlay,
                voiceBridge = FakeVoice(),
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )

            orch.startTask("Test ripples", OrchestratorConfig(pacingMs = 5L, maxSteps = 6, speakReplies = false))
            awaitState(orch, OrchestratorState.IDLE)
            kotlinx.coroutines.delay(30)

            assertEquals(3, overlay.rippleCount)
            assertEquals(
                listOf(
                    "ripple:500,250", "exec:TapNode",
                    "ripple:300,600", "exec:TapXY",
                    "ripple:500,450", "exec:TypeText",
                    "exec:Done",
                ),
                timeline,
            )
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun startTaskPreservesContinuousVoiceSilentNarrationAndDedupsStopSession() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_cont").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var stopAllCalls = 0
            var stopSpeakingOnlyCalls = 0
            val spoken = mutableListOf<String>()
            val voice = object : OrchestratorVoiceBridge {
                override fun speak(text: String) { spoken += text }
                override fun stopAll(reason: String) { stopAllCalls += 1 }
                override fun stopSpeakingOnly(reason: String) { stopSpeakingOnlyCalls += 1 }
                override fun isContinuousVoiceActive(): Boolean = true
            }
            var brainStopCalls = 0
            val brain = object : OrchestratorBrainPort {
                override val events = MutableSharedFlow<BrainEvent>(extraBufferCapacity = 32)
                var idx = 0
                override suspend fun startSession(config: OrchestratorConfig) = Unit
                override suspend fun runTurn(userText: String, observation: ScreenObservation) {
                    val step = idx++
                    if (step == 0) {
                        events.emit(BrainEvent.ActionProposed(AgentAction.TapNode(1, "Wi-Fi")))
                    } else {
                        events.emit(BrainEvent.ActionProposed(AgentAction.Done("Finished cleanly.")))
                    }
                }
                override suspend fun stopSession() { brainStopCalls += 1 }
            }
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("ACTION_CLICK"))
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = voice,
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )

            orch.startTask(
                "Open Wi-Fi",
                OrchestratorConfig(pacingMs = 5L, maxSteps = 4, speakReplies = true, silentActionNarration = true),
            )
            awaitState(orch, OrchestratorState.IDLE)
            kotlinx.coroutines.delay(40)

            assertEquals("Continuous mode must NOT call stopAll on startTask()", 0, stopAllCalls)
            assertEquals("startTask() should silence stale TTS only", 1, stopSpeakingOnlyCalls)
            assertEquals("Silent narration must skip intermediate step TTS and only speak Done", listOf("Finished cleanly."), spoken)

            // Duplicate stopTask() calls after session already ended must NOT invoke brain.stopSession() again.
            val stopsAfterFinish = brainStopCalls
            assertEquals(1, stopsAfterFinish)
            orch.stopTask("Redundant STOP #1")
            orch.stopTask("Redundant STOP #2")
            kotlinx.coroutines.delay(30)
            assertEquals("Expected brain.stopSession() to stay deduplicated at 1", 1, brainStopCalls)
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun sameActionOnUnchangedScreenTripsCircuitBreakerAfterTwoRepeats() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_loop_break").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val brain = FakeBrain { _, _ ->
                listOf(BrainEvent.ActionProposed(AgentAction.GlobalAction(GlobalActionType.BACK)))
            }
            val voice = FakeVoice()
            val trace = TraceLogger(tempDir)
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs("com.android.launcher")
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("GLOBAL_ACTION_BACK"))
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = voice,
                traceLogger = trace,
                logger = {},
            )

            // Vague goal so single-navigation 1-turn rule does NOT fire — tests the 2-repeat breaker.
            orch.startTask(
                "Close the popup and check settings",
                OrchestratorConfig(pacingMs = 5L, maxSteps = 12, speakReplies = true, silentActionNarration = true),
            )
            awaitState(orch, OrchestratorState.IDLE)
            kotlinx.coroutines.delay(40)

            assertEquals("Expected circuit breaker after 2 identical no-change actions", 2, brain.turnIndex)
            assertEquals(MobileUseOrchestrator.LOOP_BREAKER_MESSAGE, orch.state.value.lastActionSummary)
            assertTrue(
                "Intermediate GlobalAction must stay silent when silentActionNarration=true, spoke=${voice.spoken}",
                voice.spoken.none { it.contains("Pressing back", ignoreCase = true) },
            )
            assertEquals(listOf(MobileUseOrchestrator.LOOP_BREAKER_MESSAGE), voice.spoken)
            val traceLines = trace.currentTraceFile()!!.readLines()
            assertTrue(traceLines.any { it.contains("\"LOOP_BREAKER\"") })
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun singleGlobalActionGoalFinishesInOneTurnAndFingerprintsDetectChanges() = runBlocking {
        // Pure helper checks
        assertTrue(MobileUseOrchestrator.isSingleGlobalActionGoal("please go back!", GlobalActionType.BACK))
        assertTrue(MobileUseOrchestrator.isSingleGlobalActionGoal("go home", GlobalActionType.HOME))
        assertTrue(MobileUseOrchestrator.isSingleGlobalActionGoal("open notifications", GlobalActionType.NOTIFICATIONS))
        assertTrue(MobileUseOrchestrator.isSingleGlobalActionGoal("quick settings", GlobalActionType.QUICK_SETTINGS))
        assertTrue(MobileUseOrchestrator.isSingleGlobalActionGoal("recents", GlobalActionType.RECENTS))
        assertTrue(!MobileUseOrchestrator.isSingleGlobalActionGoal("go back and open Wi-Fi", GlobalActionType.BACK))

        val obs1 = obs("com.android.settings").observation
        val fp1 = MobileUseOrchestrator.computeScreenFingerprint(obs1)
        val fpSame = MobileUseOrchestrator.computeScreenFingerprint(obs1.copy(timestampMs = 9999L))
        val fpDiffText = MobileUseOrchestrator.computeScreenFingerprint(
            obs1.copy(nodes = listOf(obs1.nodes[0].copy(text = "Bluetooth"))),
        )
        val fpDiffFocus = MobileUseOrchestrator.computeScreenFingerprint(
            obs1.copy(nodes = listOf(obs1.nodes[0].copy(isFocused = true))),
        )
        assertEquals(fp1, fpSame)
        assertTrue(fp1 != fpDiffText)
        assertTrue(fp1 != fpDiffFocus)

        // End-to-end 1-turn finish for "go back"
        val tempDir: File = Files.createTempDirectory("orch_single_nav").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val brain = FakeBrain { _, _ ->
                listOf(BrainEvent.ActionProposed(AgentAction.GlobalAction(GlobalActionType.BACK)))
            }
            val voice = FakeVoice()
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs("com.android.settings")
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("GLOBAL_ACTION_BACK"))
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = voice,
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )

            orch.startTask("please go back", OrchestratorConfig(pacingMs = 5L, maxSteps = 12, speakReplies = true, silentActionNarration = true))
            awaitState(orch, OrchestratorState.IDLE)
            kotlinx.coroutines.delay(30)

            assertEquals("Expected single navigation command to finish in 1 turn", 1, brain.turnIndex)
            assertEquals("Went back", orch.state.value.lastActionSummary)
            assertEquals(listOf("Went back"), voice.spoken)
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun defaultSpeakRepliesOffProducesZeroTtsAndFiresHapticOnDone() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_muted_default").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val voice = FakeVoice()
            val captions = mutableListOf<String>()
            var haptics = 0
            val brain = FakeBrain { idx, _ ->
                if (idx == 0) {
                    listOf(BrainEvent.ActionProposed(AgentAction.TapNode(1, "Wi-Fi")))
                } else {
                    listOf(BrainEvent.ActionProposed(AgentAction.Done("Opened Wi-Fi")))
                }
            }
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("ACTION_CLICK"))
                },
                overlayBridge = object : OrchestratorOverlayBridge {
                    override fun setVisualState(state: OverlayVisualState) = Unit
                    override fun showCircle(normX: Float, normY: Float, label: String?) = Unit
                    override fun showTapRipple(normX: Float, normY: Float) = Unit
                    override fun showCaption(text: String) { captions += text }
                    override fun clearAnnotations() = Unit
                    override fun dismissConfirmation(reason: String) = Unit
                },
                voiceBridge = voice,
                traceLogger = TraceLogger(tempDir),
                onTaskCompletedHaptic = { haptics += 1 },
                logger = {},
            )

            // Uses default OrchestratorConfig (speakReplies = false).
            orch.startTask("Open Wi-Fi", OrchestratorConfig(pacingMs = 5L, maxSteps = 5))
            awaitState(orch, OrchestratorState.IDLE)
            kotlinx.coroutines.delay(30)

            assertTrue("Expected zero TTS speak() calls with default speakReplies=false, got ${voice.spoken}", voice.spoken.isEmpty())
            assertEquals("Expected subtle haptic click on Done", 1, haptics)
            assertTrue("Expected visual caption feedback to remain active, got $captions", captions.any { it.contains("Opened Wi-Fi") })
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun twoConsecutivePostActionNoOpsTriggerAutoResetStuckTouchAndStopCleanly() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_stuck_reset").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var resetCalls = 0
            val trace = TraceLogger(tempDir)
            // Vary screen package so the anti-loop fingerprint breaker doesn't mask the visual-settle no-op reset.
            val brain = FakeBrain { idx, _ ->
                listOf(BrainEvent.ActionProposed(AgentAction.TapNode(1, "Submit $idx")))
            }
            val settlePort = object : com.drago.ascends.orchestrator.VisualSettlePort {
                override suspend fun awaitVisualSettle(
                    tapNormX: Float?,
                    tapNormY: Float?,
                    baselineFingerprint: Long,
                    timeoutMs: Long,
                    cancelSignal: CompletableDeferred<Boolean>?,
                ): com.drago.ascends.capture.VisualSettleResult =
                    com.drago.ascends.capture.VisualSettleResult(
                        outcome = com.drago.ascends.capture.VisualSettleOutcome.POST_ACTION_NO_OP,
                        elapsedMs = 600L,
                        reason = "Simulated no visual change",
                    )
            }
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) =
                        obs("com.example.step${brain.turnIndex}")
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("dispatchGesture"))

                    override suspend fun resetStuckTouch(): GestureResult {
                        resetCalls += 1
                        return GestureResult.Success("dispatchGesture (2-finger reset)")
                    }
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = FakeVoice(),
                traceLogger = trace,
                visualSettlePort = settlePort,
                logger = {},
            )

            orch.startTask("Submit form", OrchestratorConfig(pacingMs = 1200L, maxSteps = 10, speakReplies = false))
            awaitState(orch, OrchestratorState.IDLE)
            kotlinx.coroutines.delay(30)

            assertEquals("Expected auto resetStuckTouch after 2 POST_ACTION_NO_OPs", 1, resetCalls)
            assertEquals("Must stop without burning a 3rd LLM call", 2, brain.turnIndex)
            assertEquals(MobileUseOrchestrator.STUCK_TOUCH_RESET_MESSAGE, orch.state.value.lastActionSummary)
            val traceLines = trace.currentTraceFile()!!.readLines()
            assertTrue(traceLines.any { it.contains("\"STUCK_TOUCH_RESET\"") })
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun autoResetStuckTouchIsSkippedOnFlagSecureAndBlockedPackageScreens() = runBlocking {
        // Direct helper check on SafetyGateEngine.
        assertTrue(SafetyGateEngine.canAutoResetStuckTouch(SafetyContext(observation = obs("com.android.settings").observation)))
        assertTrue(!SafetyGateEngine.canAutoResetStuckTouch(SafetyContext(observation = obs("com.android.settings").observation, isCaptureSecureOrHidden = true)))
        assertTrue(!SafetyGateEngine.canAutoResetStuckTouch(SafetyContext(observation = obs("com.phonepe.app").observation)))
        assertTrue(
            !SafetyGateEngine.canAutoResetStuckTouch(
                SafetyContext(
                    observation = obs("com.android.settings").observation.copy(
                        activityName = "com.android.settings.accessibility.AccessibilitySettings",
                    ),
                ),
            ),
        )

        val cases = listOf(
            "FLAG_SECURE" to CapturedPerception(
                observation = obs("com.example.secure").observation.copy(isContentSecureOrHidden = true),
                isCaptureSecureOrHidden = true,
            ),
            "BLOCKED_PACKAGE" to obs("com.phonepe.app"),
        )
        for ((label, unsafePerception) in cases) {
            val tempDir: File = Files.createTempDirectory("orch_stuck_skip_$label").toFile()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                var resetCalls = 0
                val captions = mutableListOf<String>()
                val trace = TraceLogger(tempDir)
                val brain = FakeBrain { idx, _ ->
                    listOf(BrainEvent.ActionProposed(AgentAction.TapNode(1, "Submit $idx")))
                }
                val settlePort = object : com.drago.ascends.orchestrator.VisualSettlePort {
                    override suspend fun awaitVisualSettle(
                        tapNormX: Float?,
                        tapNormY: Float?,
                        baselineFingerprint: Long,
                        timeoutMs: Long,
                        cancelSignal: CompletableDeferred<Boolean>?,
                    ): com.drago.ascends.capture.VisualSettleResult =
                        com.drago.ascends.capture.VisualSettleResult(
                            outcome = com.drago.ascends.capture.VisualSettleOutcome.POST_ACTION_NO_OP,
                            elapsedMs = 600L,
                            reason = "Simulated no visual change",
                        )
                }
                var captureCount = 0
                val orch = MobileUseOrchestrator(
                    scope = scope,
                    perceptionProvider = object : PerceptionProvider {
                        override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int): CapturedPerception {
                            captureCount += 1
                            // First two turns run on distinct normal screens; post-settle check hits unsafe screen.
                            return if (captureCount <= 2) {
                                obs("com.example.step$captureCount")
                            } else {
                                unsafePerception
                            }
                        }
                    },
                    brainPort = brain,
                    actionRunner = object : OrchestratorActionRunner {
                        override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                            GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("dispatchGesture"))

                        override suspend fun resetStuckTouch(): GestureResult {
                            resetCalls += 1
                            return GestureResult.Success("dispatchGesture (2-finger reset)")
                        }
                    },
                    overlayBridge = object : OrchestratorOverlayBridge {
                        override fun setVisualState(state: OverlayVisualState) = Unit
                        override fun showCircle(normX: Float, normY: Float, label: String?) = Unit
                        override fun showTapRipple(normX: Float, normY: Float) = Unit
                        override fun showCaption(text: String) { captions += text }
                        override fun clearAnnotations() = Unit
                        override fun dismissConfirmation(reason: String) = Unit
                    },
                    voiceBridge = FakeVoice(),
                    traceLogger = trace,
                    visualSettlePort = settlePort,
                    logger = {},
                )

                orch.startTask("Submit form", OrchestratorConfig(pacingMs = 1200L, maxSteps = 10, speakReplies = false))
                awaitState(orch, OrchestratorState.IDLE)
                kotlinx.coroutines.delay(30)

                assertEquals("[$label] Expected auto resetStuckTouch to be skipped", 0, resetCalls)
                assertEquals("[$label] Must stop cleanly without a 3rd LLM call", 2, brain.turnIndex)
                assertEquals(
                    "[$label] Expected safe stop summary",
                    MobileUseOrchestrator.STUCK_TOUCH_RESET_SKIPPED_MESSAGE,
                    orch.state.value.lastActionSummary,
                )
                assertTrue(
                    "[$label] Expected safe stop caption, got $captions",
                    captions.contains(MobileUseOrchestrator.STUCK_TOUCH_RESET_SKIPPED_MESSAGE),
                )
                val traceLines = trace.currentTraceFile()!!.readLines()
                assertTrue(
                    "[$label] Expected STUCK_TOUCH_RESET_SKIPPED_SAFETY trace event",
                    traceLines.any { it.contains("\"STUCK_TOUCH_RESET_SKIPPED_SAFETY\"") },
                )
                assertTrue(
                    "[$label] Must NOT record STUCK_TOUCH_RESET",
                    traceLines.none { it.contains("\"STUCK_TOUCH_RESET\"") },
                )
                orch.destroy()
            } finally {
                scope.cancel()
                tempDir.deleteRecursively()
            }
        }
    }

    @Test
    fun externalUserTouchEntersPausedUserOverrideShowsCaptionAndYieldsToIdle() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_user_override").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val enteredTurn = CompletableDeferred<Unit>()
            val holdTurn = CompletableDeferred<Unit>()
            val captions = java.util.Collections.synchronizedList(mutableListOf<String>())
            val trace = TraceLogger(tempDir)
            val brain = object : OrchestratorBrainPort {
                override val events = MutableSharedFlow<BrainEvent>(extraBufferCapacity = 32)
                override suspend fun startSession(config: OrchestratorConfig) = Unit
                override suspend fun runTurn(userText: String, observation: ScreenObservation) {
                    enteredTurn.complete(Unit)
                    holdTurn.await()
                }
                override suspend fun stopSession() = Unit
            }
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("ok"))
                },
                overlayBridge = object : OrchestratorOverlayBridge {
                    override fun setVisualState(state: OverlayVisualState) = Unit
                    override fun showCircle(normX: Float, normY: Float, label: String?) = Unit
                    override fun showTapRipple(normX: Float, normY: Float) = Unit
                    override fun showCaption(text: String) { captions += text }
                    override fun clearAnnotations() = Unit
                    override fun dismissConfirmation(reason: String) = Unit
                },
                voiceBridge = FakeVoice(),
                traceLogger = trace,
                logger = {},
            )

            // No-op when idle.
            orch.onExternalUserTouch("TYPE_TOUCH_INTERACTION_START", holdDurationMs = 120L)
            assertEquals(OrchestratorState.IDLE, orch.state.value.state)
            assertTrue(captions.isEmpty())

            // Mid-run external touch pauses immediately, clears queue, shows "You have control", then yields to IDLE.
            val cfg = OrchestratorConfig(pacingMs = 50L, maxSteps = 5, speakReplies = false)
            orch.enqueueOrStartCommand("First task", cfg)
            withTimeout(3000L) { enteredTurn.await() }
            orch.enqueueOrStartCommand("Queued task", cfg)
            assertEquals(1, orch.state.value.commandQueueCount)

            orch.onExternalUserTouch("TYPE_TOUCH_INTERACTION_START", holdDurationMs = 120L)
            assertEquals(OrchestratorState.PAUSED_USER_OVERRIDE, orch.state.value.state)
            assertEquals(0, orch.state.value.commandQueueCount)
            assertTrue("Expected 'You have control' caption, got $captions", captions.contains(MobileUseOrchestrator.USER_OVERRIDE_MESSAGE))
            val traceLines = trace.currentTraceFile()!!.readLines()
            assertTrue(traceLines.any { it.contains("\"USER_OVERRIDE_PAUSE\"") })

            awaitState(orch, OrchestratorState.IDLE)
            holdTurn.complete(Unit)
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun queuedTaskWaitsForPreviousStopSessionBeforeStartSession() = runBlocking {
        val tempDir: File = Files.createTempDirectory("orch_queue_stop_race").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val task1TurnEntered = CompletableDeferred<Unit>()
            val releaseTask1 = CompletableDeferred<Unit>()
            val timeline = java.util.Collections.synchronizedList(mutableListOf<String>())
            val observedStates = java.util.Collections.synchronizedList(mutableListOf<OrchestratorState>())
            val voice = FakeVoice()
            val brain = object : OrchestratorBrainPort {
                override val events = MutableSharedFlow<BrainEvent>(extraBufferCapacity = 32)
                @Volatile
                var sessionActive = false
                var startCount = 0
                var stopCount = 0

                override suspend fun startSession(config: OrchestratorConfig) {
                    val id = ++startCount
                    timeline += "start:$id"
                    sessionActive = true
                }

                override suspend fun runTurn(userText: String, observation: ScreenObservation) {
                    if (!sessionActive) {
                        // Reproduces the live bug: stale stopSession() flipped sessionActive=false
                        // right before Task 2 ran, leaving no action proposed.
                        return
                    }
                    timeline += "turn:$userText"
                    if (userText == "Task 1") {
                        task1TurnEntered.complete(Unit)
                        releaseTask1.await()
                    }
                    events.emit(BrainEvent.ActionProposed(AgentAction.Done("Done $userText")))
                }

                override suspend fun stopSession() {
                    val id = ++stopCount
                    timeline += "stop_begin:$id"
                    kotlinx.coroutines.delay(80)
                    sessionActive = false
                    timeline += "stop_end:$id"
                }
            }
            val orch = MobileUseOrchestrator(
                scope = scope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) = obs()
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("done"))
                },
                overlayBridge = FakeOverlay(),
                voiceBridge = voice,
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )

            val stateCollector = scope.launch(Dispatchers.Unconfined, start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                orch.state.collect { observedStates += it.state }
            }

            val cfg = OrchestratorConfig(pacingMs = 10L, maxSteps = 3, speakReplies = true)
            orch.enqueueOrStartCommand("Task 1", cfg)
            withTimeout(3000L) { task1TurnEntered.await() }
            orch.enqueueOrStartCommand("Task 2", cfg)
            releaseTask1.complete(Unit)

            withTimeout(4000L) {
                while (timeline.none { it == "stop_end:2" } || orch.state.value.state != OrchestratorState.IDLE) {
                    kotlinx.coroutines.delay(10)
                }
            }
            stateCollector.cancel()

            val stop1EndIdx = timeline.indexOf("stop_end:1")
            val start2Idx = timeline.indexOf("start:2")
            assertTrue("Expected stop_end:1 before start:2, timeline=$timeline", stop1EndIdx in 0 until start2Idx)
            assertTrue("Task 2 turn must run with active session, timeline=$timeline", timeline.contains("turn:Task 2"))
            assertTrue("Should never enter ERROR during queued handoff, states=$observedStates", OrchestratorState.ERROR !in observedStates)
            assertTrue(
                "Must not emit 'No action proposed by brain.', spoke=${voice.spoken}",
                voice.spoken.none { it.contains("No action", ignoreCase = true) },
            )
            assertTrue("Expected Task 2 completion reply, spoke=${voice.spoken}", voice.spoken.any { it.contains("Done Task 2") })
            orch.destroy()
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }
}
