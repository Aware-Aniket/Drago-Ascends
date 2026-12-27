package com.drago.ascends

import com.drago.ascends.accessibility.GestureResult
import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.SafetyDecision
import com.drago.ascends.core.model.ScreenObservation
import com.drago.ascends.core.model.UiNodeSnapshot
import com.drago.ascends.safety.ConfirmationOutcome
import com.drago.ascends.safety.GateExecutionResult
import com.drago.ascends.safety.SafetyActionExecutor
import com.drago.ascends.safety.SafetyContext
import com.drago.ascends.safety.SafetyGateEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyActionExecutorTest {
    private val button = UiNodeSnapshot(
        id = 1, text = "Delete", isClickable = true,
        boundsLeft = 200, boundsTop = 400, boundsRight = 800, boundsBottom = 500,
    )
    private val screen = ScreenObservation(
        timestampMs = 100, packageName = "com.example.notes", screenWidthPx = 1080,
        screenHeightPx = 1920, nodes = listOf(button),
    )
    private val context = SafetyContext(observation = screen)

    @Test
    fun dryRunUsesNoDeviceApisAndNeverRecaptures() = runTest {
        var captures = 0
        val executor = SafetyActionExecutor(
            gestureExecutorProvider = { error("Unexpected gesture") },
            confirmationPrompter = { ConfirmationOutcome.Approved },
            currentObservation = { captures++; screen },
            logger = {},
        )
        val result = executor.executeChecked(AgentAction.TapNode(1), context, dryRun = true)
        assertTrue(result is GateExecutionResult.Executed && result.dryRun)
        assertEquals(0, captures)
    }

    @Test
    fun approvalDoesNotTransferToADifferentAppOrRecycledButton() = runTest {
        listOf(
            null,
            screen.copy(packageName = "com.example.other"),
            screen.copy(screenWidthPx = 1920, screenHeightPx = 1080),
            screen.copy(nodes = listOf(button.copy(text = "Delete account"))),
            screen.copy(nodes = listOf(button.copy(isPassword = true))),
            screen.copy(isContentSecureOrHidden = true),
        ).forEach { changed ->
            val events = mutableListOf<String>()
            val executor = SafetyActionExecutor(
                gestureExecutorProvider = { error("Unexpected gesture") },
                confirmationPrompter = { events.add("confirm"); ConfirmationOutcome.Approved },
                currentObservation = { events.add("recapture"); changed },
                logger = {},
            )
            val result = executor.executeChecked(AgentAction.TapNode(1), context)
            assertTrue(result is GateExecutionResult.Blocked)
            assertEquals(listOf("confirm", "recapture"), events)
        }
    }

    @Test
    fun unchangedTargetsSurviveTimestampOrUnrelatedUpdatesButNewlySensitiveTargetsStop() {
        val changedTime = screen.copy(timestampMs = 200, nodes = listOf(button, UiNodeSnapshot(2, text = "Other")))
        val tap = AgentAction.TapNode(1)
        val decision = SafetyGateEngine.evaluate(tap, context)
        assertNull(SafetyGateEngine.recheck(tap, context, decision, changedTime))

        val safe = SafetyContext(observation = screen.copy(nodes = listOf(button.copy(text = "Next"))))
        val point = AgentAction.TapXY(500f, 450f, normalized = true)
        val initial = SafetyGateEngine.evaluate(point, safe)
        assertTrue(initial is SafetyDecision.Allow)
        val result = SafetyGateEngine.recheck(point, safe, initial, screen)
        assertEquals(SafetyGateEngine.RULE_SCREEN_CHANGED, result?.ruleId)
    }

    @Test
    fun failedRefreshCancelsLaunchWithoutSendingAnAction() = runTest {
        val executor = SafetyActionExecutor(
            gestureExecutorProvider = { error("Unexpected gesture") },
            confirmationPrompter = { error("Unexpected prompt") },
            appPackageResolver = { "com.example.calculator" },
            appLauncher = { GestureResult.Success("launch") },
            currentObservation = { throw IllegalStateException("Service disconnected") },
            logger = {},
        )
        val result = executor.executeChecked(AgentAction.OpenApp("Calculator"), context)
        assertTrue(result is GateExecutionResult.Blocked)
        assertEquals(SafetyGateEngine.RULE_SCREEN_CHANGED, (result as GateExecutionResult.Blocked).decision.ruleId)
    }
}
