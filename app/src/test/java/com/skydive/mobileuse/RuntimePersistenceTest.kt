package com.skydive.mobileuse

import com.skydive.mobileuse.accessibility.GestureResult
import com.skydive.mobileuse.brain.BrainEvent
import com.skydive.mobileuse.core.model.AgentAction
import com.skydive.mobileuse.core.model.SafetyDecision
import com.skydive.mobileuse.core.model.ScreenObservation
import com.skydive.mobileuse.core.model.UiNodeSnapshot
import com.skydive.mobileuse.orchestrator.CapturedPerception
import com.skydive.mobileuse.orchestrator.MobileUseOrchestrator
import com.skydive.mobileuse.orchestrator.OrchestratorActionRunner
import com.skydive.mobileuse.orchestrator.OrchestratorBrainPort
import com.skydive.mobileuse.orchestrator.OrchestratorConfig
import com.skydive.mobileuse.orchestrator.OrchestratorOverlayBridge
import com.skydive.mobileuse.orchestrator.OrchestratorState
import com.skydive.mobileuse.orchestrator.OrchestratorVoiceBridge
import com.skydive.mobileuse.orchestrator.PerceptionProvider
import com.skydive.mobileuse.orchestrator.TraceLogger
import com.skydive.mobileuse.overlay.OverlayVisualState
import com.skydive.mobileuse.runtime.RuntimeLifecyclePolicy
import com.skydive.mobileuse.safety.GateExecutionResult
import com.skydive.mobileuse.safety.SafetyContext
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimePersistenceTest {

    @Test
    fun viewModelTeardownDoesNotCancelActiveTaskOrContinuousVoice() = runBlocking {
        assertFalse(RuntimeLifecyclePolicy.shouldTearDownOnViewModelCleared())
        assertTrue(RuntimeLifecyclePolicy.shouldTearDownOnAccessibilityServiceDestroyed())

        val tempDir: File = Files.createTempDirectory("runtime_persist").toFile()
        val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val turnEntered = CompletableDeferred<Unit>()
            val releaseTurn = CompletableDeferred<Unit>()
            var stopAllCalls = 0
            val voice = object : OrchestratorVoiceBridge {
                override fun speak(text: String) = Unit
                override fun stopAll(reason: String) { stopAllCalls += 1 }
                override fun stopSpeakingOnly(reason: String) = Unit
                override fun isContinuousVoiceActive(): Boolean = true
            }
            val brain = object : OrchestratorBrainPort {
                override val events = MutableSharedFlow<BrainEvent>(extraBufferCapacity = 32)
                override suspend fun startSession(config: OrchestratorConfig) = Unit
                override suspend fun runTurn(userText: String, observation: ScreenObservation) {
                    turnEntered.complete(Unit)
                    releaseTurn.await()
                    events.emit(BrainEvent.ActionProposed(AgentAction.Done("Survived minimize")))
                }
                override suspend fun stopSession() = Unit
            }
            val orch = MobileUseOrchestrator(
                scope = runtimeScope,
                perceptionProvider = object : PerceptionProvider {
                    override fun capture(visionModeEnabled: Boolean, sparseNodeThreshold: Int) =
                        CapturedPerception(
                            observation = ScreenObservation(
                                timestampMs = 1000L,
                                packageName = "com.android.settings",
                                nodes = listOf(UiNodeSnapshot(id = 1, text = "Wi-Fi")),
                            ),
                        )
                },
                brainPort = brain,
                actionRunner = object : OrchestratorActionRunner {
                    override suspend fun executeChecked(action: AgentAction, context: SafetyContext): GateExecutionResult =
                        GateExecutionResult.Executed(SafetyDecision.Allow(), GestureResult.Success("done"))
                },
                overlayBridge = object : OrchestratorOverlayBridge {
                    override fun setVisualState(state: OverlayVisualState) = Unit
                    override fun showCircle(normX: Float, normY: Float, label: String?) = Unit
                    override fun showTapRipple(normX: Float, normY: Float) = Unit
                    override fun showCaption(text: String) = Unit
                    override fun clearAnnotations() = Unit
                    override fun dismissConfirmation(reason: String) = Unit
                },
                voiceBridge = voice,
                traceLogger = TraceLogger(tempDir),
                logger = {},
            )

            // UI collector mimics DashboardViewModel observing runtime StateFlow.
            val observed = java.util.Collections.synchronizedList(mutableListOf<OrchestratorState>())
            val uiCollector = uiScope.launch {
                orch.state.collect { observed += it.state }
            }

            orch.startTask("Open Settings", OrchestratorConfig(pacingMs = 5L, maxSteps = 3, speakReplies = false))
            withTimeout(3000L) { turnEntered.await() }

            // Simulate GlobalAction(BACK) / Activity + DashboardViewModel.onCleared() destroying uiScope.
            uiCollector.cancel()
            uiScope.cancel()

            assertTrue("Expected orchestrator to stay running after UI scope teardown", orch.state.value.isRunning)
            assertEquals("Continuous voice must not be torn down on UI detach", 0, stopAllCalls)

            releaseTurn.complete(Unit)
            withTimeout(3000L) {
                while (orch.state.value.state != OrchestratorState.IDLE) {
                    kotlinx.coroutines.delay(10)
                }
            }
            assertEquals("Done: Survived minimize", orch.state.value.lastActionSummary)
            orch.destroy()
        } finally {
            uiScope.cancel()
            runtimeScope.cancel()
            tempDir.deleteRecursively()
        }
    }
}
