package com.skydive.mobileuse.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.skydive.mobileuse.core.model.GlobalActionType
import com.skydive.mobileuse.overlay.CursorSpeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

sealed interface GestureResult {
    val method: String

    data class Success(
        override val method: String,
        val detail: String = "",
    ) : GestureResult

    data class Failure(
        override val method: String,
        val reason: String,
        val cancelled: Boolean = false,
    ) : GestureResult
}

/**
 * Executes Accessibility actions and gesture strokes on behalf of [MobileUseAccessibilityService].
 * Serializes dispatches with a [Mutex] and bounds callbacks with timeouts so gestures cannot hang.
 */
class GestureExecutor(
    private val service: AccessibilityService,
    private val displayBoundsProvider: () -> DisplayBounds,
    private val targetLookup: (Int) -> CapturedNodeTarget?,
    private val clockMs: () -> Long = { SystemClock.uptimeMillis() },
    private val onBeforeGestureCursor: (suspend (startNormX: Float, startNormY: Float, endNormX: Float, endNormY: Float, durationMs: Long) -> Unit)? = null,
    private val cursorDurationProvider: () -> Long = { CursorSpeed.DEFAULT.durationMs },
    private val onDispatchWindowChanged: ((startMs: Long, endMs: Long, inFlight: Boolean) -> Unit)? = null,
) {
    private val gestureMutex = Mutex()

    @Volatile
    private var lastTouchNormX: Float = 500f

    @Volatile
    private var lastTouchNormY: Float = 500f

    /**
     * Taps a previously pruned node by [nodeId].
     * Glides the Bezier ghost cursor to the node center first, then attempts live-node
     * `ACTION_CLICK` (checking up to 2 clickable ancestors) with `dispatchGesture` fallback.
     */
    suspend fun tapNode(nodeId: Int): GestureResult = gestureMutex.withLock {
        val target = targetLookup(nodeId)
            ?: return@withLock GestureResult.Failure(
                method = METHOD_TAP_NODE,
                reason = "Node id=$nodeId not found in latest pruned tree snapshot.",
            )

        val normCenterX = ((target.normalizedBounds.left + target.normalizedBounds.right) / 2f).coerceIn(0f, 1000f)
        val normCenterY = ((target.normalizedBounds.top + target.normalizedBounds.bottom) / 2f).coerceIn(0f, 1000f)
        glideCursorTo(normCenterX, normCenterY)

        val actionClickResult = withDispatchWindow { tryPerformActionClick(target) }
        if (actionClickResult != null) {
            return@withLock actionClickResult
        }

        val center = CoordinateMapper.centerOf(target.pixelBounds)
        Log.d(
            TAG,
            "tapNode($nodeId): ACTION_CLICK unavailable/failed; using dispatchGesture fallback at (${center.x}, ${center.y})",
        )
        val fallback = dispatchSingleTapPixel(center.x, center.y, durationMs = DEFAULT_TAP_DURATION_MS)
        return@withLock when (fallback) {
            is GestureResult.Success -> GestureResult.Success(
                method = METHOD_DISPATCH_FALLBACK,
                detail = "nodeId=$nodeId px=(${center.x.toInt()},${center.y.toInt()})",
            )
            is GestureResult.Failure -> GestureResult.Failure(
                method = METHOD_DISPATCH_FALLBACK,
                reason = fallback.reason,
                cancelled = fallback.cancelled,
            )
        }
    }

    /**
     * Dispatches a tap at normalized (0..1000) screen coordinates.
     * Rejects out-of-range coordinates (< 0 or > 1000, NaN, Infinity) before gliding or dispatching.
     */
    suspend fun tapNormalizedXY(
        normX: Float,
        normY: Float,
        durationMs: Long = DEFAULT_TAP_DURATION_MS,
    ): GestureResult = gestureMutex.withLock {
        CoordinateMapper.validateNormalizedTap(normX, normY)?.let { error ->
            Log.w(TAG, "tapNormalizedXY rejected: $error")
            return@withLock GestureResult.Failure(method = METHOD_DISPATCH_GESTURE, reason = error)
        }
        val display = displayBoundsProvider()
        if (display.widthPx <= 0 || display.heightPx <= 0) {
            return@withLock GestureResult.Failure(
                method = METHOD_DISPATCH_GESTURE,
                reason = "Display bounds unavailable (${display.widthPx}x${display.heightPx}).",
            )
        }
        glideCursorTo(normX, normY)
        val px = CoordinateMapper.denormalizeX(normX, display.widthPx)
        val py = CoordinateMapper.denormalizeY(normY, display.heightPx)
        val safeDuration = durationMs.coerceIn(20L, 500L)
        Log.d(TAG, "tapNormalizedXY($normX, $normY) -> px=($px, $py) dur=${safeDuration}ms")
        dispatchSingleTapPixel(px, py, safeDuration)
    }

    /**
     * Sets text on [nodeId] (or the currently input-focused editable node if [nodeId] is null).
     * Never leaks password contents to logs.
     */
    suspend fun typeText(
        text: String,
        nodeId: Int? = null,
        clearExisting: Boolean = false,
    ): GestureResult = gestureMutex.withLock {
        val root = try {
            service.rootInActiveWindow
        } catch (e: Exception) {
            return@withLock GestureResult.Failure(
                method = METHOD_SET_TEXT,
                reason = "Failed to access rootInActiveWindow: ${e.message}",
            )
        } ?: return@withLock GestureResult.Failure(
            method = METHOD_SET_TEXT,
            reason = "rootInActiveWindow is null.",
        )

        var targetNode: AccessibilityNodeInfo? = null
        try {
            targetNode = if (nodeId != null) {
                val target = targetLookup(nodeId)
                    ?: return@withLock GestureResult.Failure(
                        method = METHOD_SET_TEXT,
                        reason = "Node id=$nodeId not found in latest pruned tree snapshot.",
                    )
                AccessibilityNodeAdapter.resolveLiveNode(root, target, requireEditable = true)
            } else {
                root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            }

            val node = targetNode ?: return@withLock GestureResult.Failure(
                method = METHOD_SET_TEXT,
                reason = if (nodeId != null) {
                    "Editable node id=$nodeId could not be resolved live."
                } else {
                    "No focused input node found."
                },
            )

            if (!node.isFocused) {
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            }

            val finalText = if (clearExisting || node.isPassword || node.isShowingHintText) {
                text
            } else {
                val existing = node.text?.toString().orEmpty()
                existing + text
            }

            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
            }
            val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (ok) {
                val logSummary = if (node.isPassword) "pwd len=${text.length}" else "len=${finalText.length}"
                Log.d(TAG, "typeText succeeded via ACTION_SET_TEXT ($logSummary)")
                GestureResult.Success(method = METHOD_SET_TEXT, detail = logSummary)
            } else {
                GestureResult.Failure(
                    method = METHOD_SET_TEXT,
                    reason = "ACTION_SET_TEXT returned false.",
                )
            }
        } catch (e: Exception) {
            GestureResult.Failure(
                method = METHOD_SET_TEXT,
                reason = "typeText error: ${e.message}",
            )
        } finally {
            if (targetNode != null && targetNode !== root) {
                AccessibilityNodeAdapter.recycleIfLegacy(targetNode)
            }
            AccessibilityNodeAdapter.recycleIfLegacy(root)
        }
    }

    /**
     * Dispatches a swipe between normalized (0..1000) endpoints.
     * Rejects out-of-range endpoints (< 0 or > 1000, NaN, Infinity) before gliding or dispatching.
     */
    suspend fun swipeNormalized(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 300L,
    ): GestureResult = gestureMutex.withLock {
        CoordinateMapper.validateNormalizedSwipe(startX, startY, endX, endY)?.let { error ->
            Log.w(TAG, "swipeNormalized rejected: $error")
            return@withLock GestureResult.Failure(method = METHOD_SWIPE, reason = error)
        }
        val display = displayBoundsProvider()
        if (display.widthPx <= 0 || display.heightPx <= 0) {
            return@withLock GestureResult.Failure(
                method = METHOD_SWIPE,
                reason = "Display bounds unavailable (${display.widthPx}x${display.heightPx}).",
            )
        }
        glideCursorTo(startX, startY)
        lastTouchNormX = endX
        lastTouchNormY = endY
        val sx = CoordinateMapper.denormalizeX(startX, display.widthPx)
        val sy = CoordinateMapper.denormalizeY(startY, display.heightPx)
        val ex = CoordinateMapper.denormalizeX(endX, display.widthPx)
        val ey = CoordinateMapper.denormalizeY(endY, display.heightPx)
        val safeDuration = durationMs.coerceIn(50L, 2000L)

        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, safeDuration))
            .build()
        Log.d(TAG, "swipeNormalized ($startX,$startY)->($endX,$endY) px=($sx,$sy)->($ex,$ey) dur=${safeDuration}ms")
        dispatchGestureAwait(gesture, safeDuration, METHOD_SWIPE)
    }

    /**
     * Performs a global Android navigation/system action.
     */
    fun performGlobal(actionType: GlobalActionType): GestureResult {
        val constant = when (actionType) {
            GlobalActionType.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            GlobalActionType.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            GlobalActionType.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
            GlobalActionType.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            GlobalActionType.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
        }
        val startMs = clockMs()
        onDispatchWindowChanged?.invoke(startMs, startMs, true)
        val ok = try {
            service.performGlobalAction(constant)
        } finally {
            onDispatchWindowChanged?.invoke(startMs, clockMs(), false)
        }
        Log.d(TAG, "performGlobal($actionType) -> ok=$ok")
        return if (ok) {
            GestureResult.Success(method = METHOD_GLOBAL_ACTION, detail = actionType.name)
        } else {
            GestureResult.Failure(
                method = METHOD_GLOBAL_ACTION,
                reason = "performGlobalAction($actionType) returned false.",
            )
        }
    }

    /**
     * Dispatches two simultaneous short touch strokes (two-finger reset) with `willContinue = false`
     * to clear any stuck touch pointer state in the input pipeline.
     */
    suspend fun resetStuckTouch(): GestureResult = gestureMutex.withLock {
        val display = displayBoundsProvider()
        if (display.widthPx <= 0 || display.heightPx <= 0) {
            return@withLock GestureResult.Failure(
                method = METHOD_RESET_TOUCH,
                reason = "Display bounds unavailable (${display.widthPx}x${display.heightPx}).",
            )
        }
        val y = CoordinateMapper.denormalizeY(500f, display.heightPx)
        val x1Start = CoordinateMapper.denormalizeX(350f, display.widthPx)
        val x1End = CoordinateMapper.denormalizeX(355f, display.widthPx)
        val x2Start = CoordinateMapper.denormalizeX(650f, display.widthPx)
        val x2End = CoordinateMapper.denormalizeX(645f, display.widthPx)

        val stroke1 = GestureDescription.StrokeDescription(
            Path().apply {
                moveTo(x1Start, y)
                lineTo(x1End, y)
            },
            0L,
            RESET_TOUCH_DURATION_MS,
            false,
        )
        val stroke2 = GestureDescription.StrokeDescription(
            Path().apply {
                moveTo(x2Start, y)
                lineTo(x2End, y)
            },
            0L,
            RESET_TOUCH_DURATION_MS,
            false,
        )

        val gesture = GestureDescription.Builder()
            .addStroke(stroke1)
            .addStroke(stroke2)
            .build()
        Log.d(TAG, "resetStuckTouch: dispatching 2-finger reset at y=$y (x1=$x1Start->$x1End, x2=$x2Start->$x2End)")
        dispatchGestureAwait(gesture, RESET_TOUCH_DURATION_MS, METHOD_RESET_TOUCH)
    }

    private fun tryPerformActionClick(target: CapturedNodeTarget): GestureResult.Success? {
        val root = try {
            service.rootInActiveWindow
        } catch (_: Exception) {
            return null
        } ?: return null

        var resolved: AccessibilityNodeInfo? = null
        try {
            resolved = AccessibilityNodeAdapter.resolveLiveNode(root, target, requireEditable = false)
            var current = resolved
            var hops = 0
            while (current != null && hops <= MAX_CLICKABLE_ANCESTOR_HOPS) {
                val hasClickAction = current.isClickable ||
                    current.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
                if (hasClickAction) {
                    val ok = current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    if (ok) {
                        val method = if (hops == 0) METHOD_ACTION_CLICK else "$METHOD_ACTION_CLICK(parent+$hops)"
                        Log.d(TAG, "tapNode(${target.id}): succeeded via $method")
                        return GestureResult.Success(
                            method = method,
                            detail = "nodeId=${target.id}",
                        )
                    }
                    Log.d(TAG, "tapNode(${target.id}): ACTION_CLICK returned false at hop=$hops")
                }
                val parent = current.parent
                if (current !== resolved && current !== root) {
                    AccessibilityNodeAdapter.recycleIfLegacy(current)
                }
                current = parent
                hops += 1
            }
            if (current != null && current !== resolved && current !== root) {
                AccessibilityNodeAdapter.recycleIfLegacy(current)
            }
            return null
        } catch (e: Exception) {
            Log.w(TAG, "tapNode(${target.id}): ACTION_CLICK path threw ${e.message}")
            return null
        } finally {
            if (resolved != null && resolved !== root) {
                AccessibilityNodeAdapter.recycleIfLegacy(resolved)
            }
            AccessibilityNodeAdapter.recycleIfLegacy(root)
        }
    }

    private suspend fun dispatchSingleTapPixel(
        px: Float,
        py: Float,
        durationMs: Long,
    ): GestureResult {
        val path = Path().apply { moveTo(px, py) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()
        return dispatchGestureAwait(gesture, durationMs, METHOD_DISPATCH_GESTURE)
    }

    private suspend fun glideCursorTo(targetNormX: Float, targetNormY: Float) {
        val fromX = lastTouchNormX
        val fromY = lastTouchNormY
        val cursorHook = onBeforeGestureCursor
        if (cursorHook != null) {
            cursorHook(fromX, fromY, targetNormX, targetNormY, cursorDurationProvider())
        }
        lastTouchNormX = targetNormX
        lastTouchNormY = targetNormY
    }

    private inline fun <T> withDispatchWindow(block: () -> T): T {
        val startMs = clockMs()
        onDispatchWindowChanged?.invoke(startMs, startMs, true)
        return try {
            block()
        } finally {
            onDispatchWindowChanged?.invoke(startMs, clockMs(), false)
        }
    }

    private suspend fun dispatchGestureAwait(
        gesture: GestureDescription,
        expectedDurationMs: Long,
        method: String,
    ): GestureResult {
        val timeoutMs = expectedDurationMs + CALLBACK_TIMEOUT_MARGIN_MS
        val startMs = clockMs()
        onDispatchWindowChanged?.invoke(startMs, startMs, true)
        val result = try {
            withContext(Dispatchers.Main.immediate) {
                withTimeoutOrNull(timeoutMs) {
                    suspendCancellableCoroutine { cont ->
                        val dispatched = service.dispatchGesture(
                            gesture,
                            object : AccessibilityService.GestureResultCallback() {
                                override fun onCompleted(gestureDescription: GestureDescription?) {
                                    if (cont.isActive) {
                                        cont.resume(GestureResult.Success(method = method))
                                    }
                                }

                                override fun onCancelled(gestureDescription: GestureDescription?) {
                                    if (cont.isActive) {
                                        cont.resume(
                                            GestureResult.Failure(
                                                method = method,
                                                reason = "Gesture was cancelled by the system.",
                                                cancelled = true,
                                            ),
                                        )
                                    }
                                }
                            },
                            null,
                        )
                        if (!dispatched && cont.isActive) {
                            cont.resume(
                                GestureResult.Failure(
                                    method = method,
                                    reason = "dispatchGesture returned false (check canPerformGestures).",
                                ),
                            )
                        }
                    }
                }
            }
        } finally {
            onDispatchWindowChanged?.invoke(startMs, clockMs(), false)
        }
        return result ?: GestureResult.Failure(
            method = method,
            reason = "Timed out after ${timeoutMs}ms waiting for gesture callback.",
        )
    }

    companion object {
        private const val TAG = "AccessibilityCore"
        private const val DEFAULT_TAP_DURATION_MS = 50L
        private const val RESET_TOUCH_DURATION_MS = 40L
        private const val CALLBACK_TIMEOUT_MARGIN_MS = 2000L
        private const val MAX_CLICKABLE_ANCESTOR_HOPS = 2

        const val METHOD_ACTION_CLICK = "ACTION_CLICK"
        const val METHOD_DISPATCH_GESTURE = "dispatchGesture"
        const val METHOD_DISPATCH_FALLBACK = "dispatchGesture (fallback)"
        const val METHOD_SET_TEXT = "ACTION_SET_TEXT"
        const val METHOD_SWIPE = "dispatchGesture (swipe)"
        const val METHOD_GLOBAL_ACTION = "performGlobalAction"
        const val METHOD_RESET_TOUCH = "dispatchGesture (2-finger reset)"
        private const val METHOD_TAP_NODE = "tapNode"
    }
}
