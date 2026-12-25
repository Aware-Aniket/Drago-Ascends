package com.skydive.mobileuse.safety

import android.util.Log
import com.skydive.mobileuse.accessibility.GestureExecutor
import com.skydive.mobileuse.accessibility.GestureResult
import com.skydive.mobileuse.core.model.AgentAction
import com.skydive.mobileuse.core.model.SafetyDecision

sealed interface ConfirmationOutcome {
    data object Approved : ConfirmationOutcome
    data class Denied(val reason: String) : ConfirmationOutcome
}

sealed interface GateExecutionResult {
    val decision: SafetyDecision

    data class Executed(
        override val decision: SafetyDecision,
        val gestureResult: GestureResult?,
        val dryRun: Boolean = false,
    ) : GateExecutionResult

    data class Blocked(
        override val decision: SafetyDecision.Block,
    ) : GateExecutionResult

    data class Denied(
        override val decision: SafetyDecision.RequireConfirmation,
        val reason: String,
    ) : GateExecutionResult
}

/**
 * Mandatory single funnel ensuring every [AgentAction] synchronously passes
 * [SafetyGateEngine.evaluate] before [GestureExecutor] can ever be invoked.
 */
class SafetyActionExecutor(
    private val gestureExecutorProvider: () -> GestureExecutor,
    private val confirmationPrompter: suspend (SafetyDecision.RequireConfirmation) -> ConfirmationOutcome,
    private val appPackageResolver: ((appName: String) -> String?)? = null,
    private val appLauncher: ((packageName: String) -> GestureResult)? = null,
    private val logger: (String) -> Unit = { Log.d(TAG, it) },
) {
    suspend fun executeChecked(
        action: AgentAction,
        context: SafetyContext,
        dryRun: Boolean = false,
    ): GateExecutionResult {
        // Resolve OpenApp target package BEFORE evaluating SafetyGateEngine so blocked apps
        // (UPI/banking/installer/securitycenter) can never bypass package checks.
        val resolvedPkg = if (action is AgentAction.OpenApp) {
            context.resolvedTargetPackage ?: appPackageResolver?.invoke(action.appName)
        } else {
            null
        }
        val effectiveContext = if (resolvedPkg != null && resolvedPkg != context.resolvedTargetPackage) {
            context.copy(resolvedTargetPackage = resolvedPkg)
        } else {
            context
        }
        val decision = SafetyGateEngine.evaluate(action, effectiveContext)
        return when (decision) {
            is SafetyDecision.Block -> {
                logger("BLOCK [${decision.ruleId}] action=${SafetyGateEngine.summarizeAction(action)} reason=${decision.reason}")
                GateExecutionResult.Blocked(decision)
            }

            is SafetyDecision.RequireConfirmation -> {
                logger("CONFIRM [${decision.riskLevel}] action=${SafetyGateEngine.summarizeAction(action)} reason=${decision.reason}")
                val outcome = try {
                    confirmationPrompter(decision)
                } catch (e: Exception) {
                    ConfirmationOutcome.Denied("Confirmation error (fail-closed): ${e.message ?: "error"}")
                }
                when (outcome) {
                    is ConfirmationOutcome.Approved -> {
                        logger("APPROVED action=${SafetyGateEngine.summarizeAction(action)}")
                        val gestureResult = if (dryRun) null else dispatch(action, resolvedPkg, effectiveContext.observation)
                        GateExecutionResult.Executed(decision, gestureResult, dryRun = dryRun)
                    }
                    is ConfirmationOutcome.Denied -> {
                        logger("DENIED action=${SafetyGateEngine.summarizeAction(action)} reason=${outcome.reason}")
                        GateExecutionResult.Denied(decision, outcome.reason)
                    }
                }
            }

            is SafetyDecision.Allow -> {
                logger("ALLOW action=${SafetyGateEngine.summarizeAction(action)} dryRun=$dryRun")
                val gestureResult = if (dryRun) null else dispatch(action, resolvedPkg, effectiveContext.observation)
                GateExecutionResult.Executed(decision, gestureResult, dryRun = dryRun)
            }
        }
    }

    private suspend fun dispatch(
        action: AgentAction,
        resolvedOpenAppPackage: String?,
        observation: com.skydive.mobileuse.core.model.ScreenObservation?,
    ): GestureResult {
        val executor = gestureExecutorProvider()
        return when (action) {
            is AgentAction.TapNode -> executor.tapNode(action.nodeId)
            is AgentAction.TapSom -> {
                val mark = SafetyGateEngine.resolveSomMark(action.markId, observation)
                    ?: return GestureResult.Failure("TAP_SOM", "Unknown SoM mark id=${action.markId}")
                executor.tapNormalizedXY(mark.centerX, mark.centerY)
            }
            is AgentAction.TapXY -> executor.tapNormalizedXY(action.x, action.y)
            is AgentAction.TypeText -> executor.typeText(action.text, action.nodeId, action.clearExisting)
            is AgentAction.Swipe -> executor.swipeNormalized(action.startX, action.startY, action.endX, action.endY, action.durationMs)
            is AgentAction.Scroll -> {
                val (sx, sy, ex, ey) = when (action.direction) {
                    com.skydive.mobileuse.core.model.ScrollDirection.DOWN -> listOf(500f, 750f, 500f, 250f)
                    com.skydive.mobileuse.core.model.ScrollDirection.UP -> listOf(500f, 250f, 500f, 750f)
                    com.skydive.mobileuse.core.model.ScrollDirection.LEFT -> listOf(800f, 500f, 200f, 500f)
                    com.skydive.mobileuse.core.model.ScrollDirection.RIGHT -> listOf(200f, 500f, 800f, 500f)
                }
                executor.swipeNormalized(sx, sy, ex, ey, 350L)
            }
            is AgentAction.GlobalAction -> executor.performGlobal(action.actionType)
            is AgentAction.OpenApp -> {
                val pkg = resolvedOpenAppPackage
                    ?: return GestureResult.Failure("OPEN_APP", "App not found: \"${action.appName}\"")
                val launcher = appLauncher
                    ?: return GestureResult.Failure("OPEN_APP", "App launcher not configured")
                launcher(pkg)
            }
            is AgentAction.AnnotateScreen -> GestureResult.Success("overlay", "Annotation dispatched separately")
            is AgentAction.Wait -> GestureResult.Success("wait", "Wait ${action.durationMs}ms")
            is AgentAction.Done -> GestureResult.Success("done", action.summary)
        }
    }

    companion object {
        private const val TAG = "SafetyGate"
    }
}
