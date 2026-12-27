package com.drago.ascends.safety

import android.util.Log
import com.drago.ascends.accessibility.GestureExecutor
import com.drago.ascends.accessibility.GestureResult
import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.SafetyDecision
import com.drago.ascends.core.model.ScreenObservation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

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
    private val currentObservation: () -> ScreenObservation?,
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
        when (decision) {
            is SafetyDecision.Block -> {
                logger("BLOCK [${decision.ruleId}] action=${action.javaClass.simpleName}")
                return GateExecutionResult.Blocked(decision)
            }

            is SafetyDecision.RequireConfirmation -> {
                logger("CONFIRM [${decision.riskLevel}] action=${action.javaClass.simpleName}")
                val outcome = try {
                    confirmationPrompter(decision)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ConfirmationOutcome.Denied("Confirmation error (fail-closed): ${e.message ?: "error"}")
                }
                when (outcome) {
                    is ConfirmationOutcome.Approved -> {
                        logger("APPROVED action=${action.javaClass.simpleName}")
                    }
                    is ConfirmationOutcome.Denied -> {
                        logger("DENIED action=${action.javaClass.simpleName}")
                        return GateExecutionResult.Denied(decision, outcome.reason)
                    }
                }
            }

            is SafetyDecision.Allow -> {
                logger("ALLOW action=${action.javaClass.simpleName} dryRun=$dryRun")
            }
        }
        if (dryRun) return GateExecutionResult.Executed(decision, null, dryRun = true)

        // Inference and confirmation take time. Re-sample only after approval so a changed
        // foreground app or recycled node ID never inherits the original screen's verdict.
        currentCoroutineContext().ensureActive()
        if (!SafetyGateEngine.isEscapeHatchAction(action) && action !is AgentAction.AnnotateScreen) {
            val live = try {
                currentObservation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            SafetyGateEngine.recheck(action, effectiveContext, decision, live)?.let { block ->
                logger("BLOCK [${block.ruleId}] after screen refresh")
                return GateExecutionResult.Blocked(block)
            }
        }
        val gestureResult = dispatch(action, resolvedPkg, effectiveContext.observation)
        return GateExecutionResult.Executed(decision, gestureResult)
    }

    private suspend fun dispatch(
        action: AgentAction,
        resolvedOpenAppPackage: String?,
        observation: ScreenObservation?,
    ): GestureResult {
        currentCoroutineContext().ensureActive()
        val executor = gestureExecutorProvider()
        return when (action) {
            is AgentAction.TapNode -> executor.tapNode(action.nodeId)
            is AgentAction.TapSom -> {
                val mark = SafetyGateEngine.resolveSomMark(action.markId, observation)
                    ?: return GestureResult.Failure("TAP_SOM", "Unknown SoM mark id=${action.markId}")
                executor.tapNormalizedXY(mark.centerX, mark.centerY)
            }
            is AgentAction.TapXY -> {
                val (x, y) = SafetyGateEngine.toNormalizedPoint(action, observation)
                executor.tapNormalizedXY(x, y)
            }
            is AgentAction.TypeText -> executor.typeText(action.text, action.nodeId, action.clearExisting)
            is AgentAction.Swipe -> {
                val swipe = SafetyGateEngine.normalizedSwipe(action, observation)
                    ?: return GestureResult.Failure("SWIPE", "Screen bounds unavailable")
                executor.swipeNormalized(swipe.startX, swipe.startY, swipe.endX, swipe.endY, swipe.durationMs)
            }
            is AgentAction.Scroll -> {
                val (sx, sy, ex, ey) = when (action.direction) {
                    com.drago.ascends.core.model.ScrollDirection.DOWN -> listOf(500f, 750f, 500f, 250f)
                    com.drago.ascends.core.model.ScrollDirection.UP -> listOf(500f, 250f, 500f, 750f)
                    com.drago.ascends.core.model.ScrollDirection.LEFT -> listOf(800f, 500f, 200f, 500f)
                    com.drago.ascends.core.model.ScrollDirection.RIGHT -> listOf(200f, 500f, 800f, 500f)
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
