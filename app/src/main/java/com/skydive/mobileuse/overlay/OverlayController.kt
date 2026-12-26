package com.skydive.mobileuse.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import com.skydive.mobileuse.MainActivity
import com.skydive.mobileuse.accessibility.GestureExecutor
import com.skydive.mobileuse.accessibility.GestureResult
import com.skydive.mobileuse.core.model.SafetyDecision
import com.skydive.mobileuse.capture.NormalizedRect
import com.skydive.mobileuse.safety.ConfirmationOutcome
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Owns the dual trusted TYPE_ACCESSIBILITY_OVERLAY windows for [AccessibilityService]:
 *  - Window 1: Full-screen transparent non-touchable, non-focusable [AnnotationCanvasView].
 *  - Window 2: Edge-docked collapsible [ControlPillView] with FLAG_NOT_FOCUSABLE.
 *
 * All WindowManager and View mutations are marshaled safely onto the main thread.
 */
class OverlayController(
    private val service: AccessibilityService,
    private val gestureExecutorProvider: () -> GestureExecutor,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var annotationCanvas: AnnotationCanvasView? = null
    private var annotationParams: WindowManager.LayoutParams? = null
    private var controlPill: ControlPillView? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var confirmationModal: ConfirmationModalView? = null
    private var confirmationResolver: ((ConfirmationOutcome) -> Unit)? = null
    private var touchWatcherView: View? = null
    private var touchWatcherDesired: Boolean = false

    private var dragOriginX = 0
    private var dragOriginY = 0
    private var dragStartEdge: DockEdge = DockEdge.RIGHT
    private var dockEdge: DockEdge = DockEdge.RIGHT
    private var dockMode: PillDockMode = PillDockMode.COLLAPSED
    private var savedDockedY: Int? = null

    private val autoCollapseRunnable = Runnable {
        setDockStateInternal(dockEdge, PillDockMode.COLLAPSED, reason = "Auto-collapsed to edge")
    }

    private val _state = MutableStateFlow(OverlaySnapshotState())
    val state: StateFlow<OverlaySnapshotState> = _state.asStateFlow()

    var onStopCallback: ((source: String) -> Unit)? = null
    var onMicTapCallback: (() -> Unit)? = null
    var onMicMuteCallback: ((muted: Boolean) -> Unit)? = null
    var onConfirmationStateCallback: ((awaiting: Boolean) -> Unit)? = null
    var onExternalTouchDownCallback: ((eventTimeMs: Long, source: String) -> Unit)? = null
    var onOwnOverlayTouchCallback: ((eventTimeMs: Long) -> Unit)? = null

    fun showOverlays(): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showOverlaysInternal() }
            return true
        }
        return showOverlaysInternal()
    }

    fun hideOverlays() {
        runOnMain {
            cancelAutoCollapse()
            touchWatcherDesired = false
            detachWindowsInternal()
            _state.update {
                it.copy(
                    isAttached = false,
                    activeAnnotationCount = 0,
                    captionVisible = false,
                    lastEvent = "Overlays detached",
                )
            }
        }
    }

    /**
     * Attaches or removes a 1x1 transparent FLAG_WATCH_OUTSIDE_TOUCH overlay so physical
     * taps/drags anywhere on screen report MotionEvent.ACTION_OUTSIDE even without TalkBack.
     * Always keeps FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE so soft keyboard and Back work normally.
     */
    fun setExternalTouchWatchEnabled(enabled: Boolean) {
        runOnMain {
            touchWatcherDesired = enabled
            syncTouchWatcherInternal()
        }
    }

    fun expandPill() {
        runOnMain {
            setDockStateInternal(dockEdge, PillDockMode.EXPANDED, reason = "Expanded controls")
            scheduleAutoCollapse()
        }
    }

    fun collapsePill() {
        runOnMain {
            setDockStateInternal(dockEdge, PillDockMode.COLLAPSED, reason = "Tucked to edge")
        }
    }

    fun destroy() {
        cancelAutoCollapse()
        controllerScope.cancel()
        hideOverlays()
    }

    fun onConfigurationChanged() {
        runOnMain {
            val pill = controlPill ?: return@runOnMain
            val params = pillParams ?: return@runOnMain
            val (screenW, screenH, safeInsets) = readPillDisplayMetricsAndInsets()
            val (pillW, pillH) = measurePillSize(pill)
            val targetX = OverlayGeometry.computeDockedX(dockEdge, pillW, screenW, safeInsets)
            val targetY = OverlayGeometry.clampDockedY(
                y = savedDockedY ?: params.y,
                viewHeightPx = pillH,
                screenHeightPx = screenH,
                safeInsets = safeInsets,
            )
            params.x = targetX
            params.y = targetY
            savedDockedY = targetY
            try {
                windowManager.updateViewLayout(pill, params)
                publishPillExclusionRect(targetX, targetY, pillW, pillH, screenW, screenH)
                Log.d(TAG, "Overlay pill re-docked after config change ($dockEdge $dockMode at $targetX,$targetY)")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to update pill layout on config change: ${e.message}")
            }
        }
    }

    fun showCircle(
        normX: Float,
        normY: Float,
        radiusNorm: Float = 52f,
        label: String? = null,
        colorArgb: Int = AnnotationCanvasView.DEFAULT_ACCENT_COLOR,
        durationMs: Long = AnnotationCanvasView.DEFAULT_CIRCLE_DURATION_MS,
    ) {
        runOnMain {
            if (!ensureAttachedInternal()) return@runOnMain
            annotationCanvas?.showCircle(normX, normY, radiusNorm, label, colorArgb, durationMs)
            updateLastEvent("showCircle($normX, $normY)${label?.let { " \"$it\"" }.orEmpty()}")
            Log.d(TAG, "Overlay showCircle norm=($normX,$normY) label=$label")
        }
    }

    fun showArrow(
        startNormX: Float,
        startNormY: Float,
        endNormX: Float,
        endNormY: Float,
        label: String? = null,
        colorArgb: Int = AnnotationCanvasView.DEFAULT_ACCENT_COLOR,
        durationMs: Long = 2400L,
    ) {
        runOnMain {
            if (!ensureAttachedInternal()) return@runOnMain
            annotationCanvas?.showArrow(startNormX, startNormY, endNormX, endNormY, label, colorArgb, durationMs)
            updateLastEvent("showArrow($startNormX,$startNormY → $endNormX,$endNormY)")
            Log.d(TAG, "Overlay showArrow ($startNormX,$startNormY)->($endNormX,$endNormY) label=$label")
        }
    }

    fun showTapRipple(
        normX: Float,
        normY: Float,
        colorArgb: Int = AnnotationCanvasView.DEFAULT_RIPPLE_COLOR,
        durationMs: Long = AnnotationCanvasView.DEFAULT_RIPPLE_DURATION_MS,
    ) {
        runOnMain {
            if (!ensureAttachedInternal()) return@runOnMain
            annotationCanvas?.showTapRipple(normX, normY, colorArgb, durationMs)
            updateLastEvent("showTapRipple($normX, $normY)")
            Log.d(TAG, "Overlay showTapRipple norm=($normX,$normY)")
        }
    }

    fun showCaptionBanner(
        text: String,
        position: CaptionPosition = CaptionPosition.BOTTOM,
        durationMs: Long = 2600L,
    ) {
        runOnMain {
            if (!ensureAttachedInternal()) return@runOnMain
            annotationCanvas?.showCaptionBanner(text, position, durationMs)
            updateLastEvent("Caption: \"$text\"")
            Log.d(TAG, "Overlay showCaptionBanner pos=$position len=${text.length}")
        }
    }

    fun showCaptionIfAttached(
        text: String,
        position: CaptionPosition = CaptionPosition.BOTTOM,
        durationMs: Long = 2200L,
    ) {
        runOnMain {
            if (annotationCanvas == null || controlPill == null) return@runOnMain
            annotationCanvas?.showCaptionBanner(text, position, durationMs)
            updateLastEvent("Caption: \"$text\"")
        }
    }

    fun clearAnnotations() {
        runOnMain {
            annotationCanvas?.clearAnnotations()
            _state.update {
                it.copy(
                    activeAnnotationCount = 0,
                    captionVisible = false,
                    lastEvent = "Cleared annotations",
                )
            }
            Log.d(TAG, "Overlay clearAnnotations")
        }
    }

    fun setVisualState(newState: OverlayVisualState) {
        runOnMain {
            _state.update {
                it.copy(
                    visualState = newState,
                    lastEvent = "Pill state → ${newState.shortLabel}",
                )
            }
            controlPill?.renderState(newState, _state.value.micMuted)
            if (dockMode == PillDockMode.EXPANDED &&
                (newState == OverlayVisualState.THINKING || newState == OverlayVisualState.ACTING)
            ) {
                setDockStateInternal(dockEdge, PillDockMode.COLLAPSED, reason = "Auto-tucked during ${newState.shortLabel}")
            }
            Log.d(TAG, "Overlay visualState=${newState.name}")
        }
    }

    /**
     * Displays the fail-closed 5-second Amber Confirmation Modal inside a trusted
     * TYPE_ACCESSIBILITY_OVERLAY window. Any failure, timeout, STOP, or kill switch returns Denied.
     */
    suspend fun requestConfirmation(
        decision: SafetyDecision.RequireConfirmation,
        timeoutMs: Long = ConfirmationModalView.DEFAULT_TIMEOUT_MS,
    ): ConfirmationOutcome = suspendCancellableCoroutine { cont ->
        runOnMain {
            dismissConfirmationModalInternal("Replaced by new confirmation")

            val resolver: (ConfirmationOutcome) -> Unit = { outcome ->
                removeConfirmationViewOnly()
                confirmationResolver = null
                onConfirmationStateCallback?.invoke(false)
                if (cont.isActive) {
                    cont.resume(outcome)
                }
            }
            confirmationResolver = resolver

            val modal = ConfirmationModalView(
                context = service,
                decision = decision,
                timeoutMs = timeoutMs,
                onDecision = { approved, reason ->
                    val outcome = if (approved) {
                        ConfirmationOutcome.Approved
                    } else {
                        ConfirmationOutcome.Denied(reason)
                    }
                    resolver(outcome)
                },
            )
            val modalParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.CENTER
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }

            try {
                // Pause outside-touch watcher while confirmation modal is open so tapping Approve/Deny
                // never triggers an external user touch override.
                removeTouchWatcherOnly()
                windowManager.addView(modal, modalParams)
                confirmationModal = modal
                onConfirmationStateCallback?.invoke(true)
                updateLastEvent("Amber confirmation modal active (${timeoutMs / 1000L}s)")
                Log.d("SafetyGate", "Displayed ConfirmationModalView (${timeoutMs}ms, risk=${decision.riskLevel})")
            } catch (e: Exception) {
                Log.w("SafetyGate", "Failed to attach ConfirmationModalView (fail-closed): ${e.message}")
                confirmationModal = null
                confirmationResolver = null
                syncTouchWatcherInternal()
                onConfirmationStateCallback?.invoke(false)
                if (cont.isActive) {
                    cont.resume(ConfirmationOutcome.Denied("Modal unavailable (fail-closed): ${e.message}"))
                }
            }
        }

        cont.invokeOnCancellation {
            runOnMain {
                dismissConfirmationModalInternal("Cancelled (fail-closed)")
            }
        }
    }

    fun dismissConfirmationModal(reason: String = "Dismissed (fail-closed)") {
        runOnMain {
            dismissConfirmationModalInternal(reason)
        }
    }

    fun triggerEmergencyStopFromKillSwitch(source: String) {
        runOnMain {
            dismissConfirmationModalInternal("Emergency stop: $source")
            handleStopClickInternal(source)
        }
    }

    fun toggleMicMuted() {
        runOnMain {
            val nextMuted = !_state.value.micMuted
            _state.update {
                it.copy(
                    micMuted = nextMuted,
                    lastEvent = if (nextMuted) "Mic muted" else "Mic unmuted",
                )
            }
            controlPill?.renderState(_state.value.visualState, nextMuted)
            if (annotationCanvas != null && controlPill != null) {
                annotationCanvas?.showCaptionBanner(
                    text = if (nextMuted) "Mic muted" else "Mic unmuted",
                    position = CaptionPosition.BOTTOM,
                    durationMs = 1200L,
                )
            }
            Log.d(TAG, "Overlay micMuted=$nextMuted")
            onMicMuteCallback?.invoke(nextMuted)
        }
    }

    fun launchMainForVoiceCommand() {
        val intent = Intent(service, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_START_VOICE_COMMAND, true)
        }
        try {
            service.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to launch MainActivity for voice command: ${e.message}")
        }
    }

    private fun ensureAttachedInternal(): Boolean {
        if (annotationCanvas != null && controlPill != null) return true
        return showOverlaysInternal()
    }

    private fun showOverlaysInternal(): Boolean {
        if (annotationCanvas != null && controlPill != null) {
            return true
        }
        detachWindowsInternal()

        val canvas = AnnotationCanvasView(service) { activeCount, captionVisible ->
            _state.update {
                it.copy(
                    activeAnnotationCount = activeCount,
                    captionVisible = captionVisible,
                )
            }
        }
        val canvasParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSPARENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

        val pill = ControlPillView(
            context = service,
            onMicClick = ::handleMicClick,
            onMicLongClick = ::toggleMicMuted,
            onTextCommandClick = ::handleTextCommandClick,
            onStopClick = ::handleStopClick,
            onExpandClick = {
                setDockStateInternal(dockEdge, PillDockMode.EXPANDED, reason = "Expanded controls")
                scheduleAutoCollapse()
            },
            onCollapseClick = {
                setDockStateInternal(dockEdge, PillDockMode.COLLAPSED, reason = "Tucked to edge")
            },
            onHandleLongPressStop = {
                handleStopClickInternal("Edge handle long-press")
            },
            onUserInteraction = {
                if (dockMode == PillDockMode.EXPANDED) {
                    scheduleAutoCollapse()
                }
            },
            onDragStart = { _, _ ->
                cancelAutoCollapse()
                val params = pillParams ?: return@ControlPillView
                dragOriginX = params.x
                dragOriginY = params.y
                dragStartEdge = dockEdge
            },
            onDragMove = { dx, dy, _, _ ->
                val activePill = controlPill ?: return@ControlPillView
                val params = pillParams ?: return@ControlPillView
                val (screenW, screenH, safeInsets) = readPillDisplayMetricsAndInsets()
                val (pillW, pillH) = measurePillSize(activePill)
                val targetX = if (dockMode == PillDockMode.COLLAPSED) {
                    dragOriginX + dx.toInt()
                } else {
                    // While expanded, keep docked flush vertically so users can slide it up/down easily.
                    OverlayGeometry.computeDockedX(dockEdge, pillW, screenW, safeInsets)
                }
                val clamped = OverlayGeometry.clampPillPosition(
                    x = targetX,
                    y = dragOriginY + dy.toInt(),
                    pillWidthPx = pillW,
                    pillHeightPx = pillH,
                    screenWidthPx = screenW,
                    screenHeightPx = screenH,
                    safeInsets = safeInsets,
                )
                if (params.x != clamped.x || params.y != clamped.y) {
                    params.x = clamped.x
                    params.y = clamped.y
                    savedDockedY = clamped.y
                    try {
                        windowManager.updateViewLayout(activePill, params)
                        publishPillExclusionRect(clamped.x, clamped.y, pillW, pillH, screenW, screenH)
                    } catch (e: Exception) {
                        Log.w(TAG, "updateViewLayout during pill drag failed: ${e.message}")
                    }
                }
            },
            onDragEnd = { dx, dy, _, _, fromExpanded ->
                handleDragEnd(dx, dy, fromExpanded)
            },
        )
        pill.onOverlayTouchDown = { eventTimeMs ->
            onOwnOverlayTouchCallback?.invoke(eventTimeMs)
        }
        pill.setDockState(dockEdge, dockMode)
        pill.renderState(_state.value.visualState, _state.value.micMuted)
        val initialOffset = computeInitialPillOffset(pill)
        val pParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialOffset.x
            y = initialOffset.y
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

        return try {
            windowManager.addView(canvas, canvasParams)
            annotationCanvas = canvas
            annotationParams = canvasParams

            // Add ControlPillView second so it always renders above AnnotationCanvasView.
            windowManager.addView(pill, pParams)
            controlPill = pill
            pillParams = pParams
            savedDockedY = initialOffset.y
            val (attachScreenW, attachScreenH, _) = readPillDisplayMetricsAndInsets()
            val (attachPillW, attachPillH) = measurePillSize(pill)
            publishPillExclusionRect(initialOffset.x, initialOffset.y, attachPillW, attachPillH, attachScreenW, attachScreenH)

            _state.update {
                it.copy(
                    isAttached = true,
                    dockEdge = dockEdge,
                    dockMode = dockMode,
                    lastEvent = "Overlays attached ($dockEdge $dockMode)",
                )
            }
            if (dockMode == PillDockMode.EXPANDED) {
                scheduleAutoCollapse()
            }
            syncTouchWatcherInternal()
            Log.d(
                TAG,
                "Dual TYPE_ACCESSIBILITY_OVERLAY attached ($dockEdge $dockMode at ${initialOffset.x},${initialOffset.y})",
            )
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach overlays: ${e.message}", e)
            detachWindowsInternal()
            _state.update {
                it.copy(
                    isAttached = false,
                    lastEvent = "Attach failed: ${e.message}",
                )
            }
            false
        }
    }

    private fun handleDragEnd(dx: Float, dy: Float, fromExpanded: Boolean) {
        val pill = controlPill ?: return
        val params = pillParams ?: return
        val (screenW, screenH, safeInsets) = readPillDisplayMetricsAndInsets()
        val (pillW, pillH) = measurePillSize(pill)
        val swipeThresholdPx = dp(SWIPE_THRESHOLD_DP).toFloat()

        if (fromExpanded) {
            if (OverlayGeometry.isOutwardCollapseSwipe(dockEdge, dx, dy, swipeThresholdPx)) {
                setDockStateInternal(dockEdge, PillDockMode.COLLAPSED, reason = "Swiped to edge")
                return
            }
            val targetX = OverlayGeometry.computeDockedX(dockEdge, pillW, screenW, safeInsets)
            val targetY = OverlayGeometry.clampDockedY(params.y, pillH, screenH, safeInsets)
            params.x = targetX
            params.y = targetY
            savedDockedY = targetY
            try {
                windowManager.updateViewLayout(pill, params)
                publishPillExclusionRect(targetX, targetY, pillW, pillH, screenW, screenH)
            } catch (e: Exception) {
                Log.w(TAG, "updateViewLayout after expanded drag failed: ${e.message}")
            }
            scheduleAutoCollapse()
            return
        }

        val releaseCenterX = params.x + (pillW / 2f)
        when (
            OverlayGeometry.resolveHandleReleaseAction(
                startEdge = dragStartEdge,
                totalDx = dx,
                totalDy = dy,
                releaseCenterX = releaseCenterX,
                screenWidthPx = screenW,
                expandSwipeThresholdPx = swipeThresholdPx,
            )
        ) {
            HandleReleaseAction.SWITCH_EDGE -> {
                val targetEdge = if (dragStartEdge == DockEdge.LEFT) DockEdge.RIGHT else DockEdge.LEFT
                setDockStateInternal(targetEdge, PillDockMode.COLLAPSED, reason = "Docked to $targetEdge edge")
            }
            HandleReleaseAction.EXPAND -> {
                setDockStateInternal(dragStartEdge, PillDockMode.EXPANDED, reason = "Swiped open controls")
                scheduleAutoCollapse()
            }
            HandleReleaseAction.STAY_DOCKED -> {
                val targetX = OverlayGeometry.computeDockedX(dragStartEdge, pillW, screenW, safeInsets)
                val targetY = OverlayGeometry.clampDockedY(params.y, pillH, screenH, safeInsets)
                params.x = targetX
                params.y = targetY
                savedDockedY = targetY
                try {
                    windowManager.updateViewLayout(pill, params)
                    publishPillExclusionRect(targetX, targetY, pillW, pillH, screenW, screenH)
                } catch (e: Exception) {
                    Log.w(TAG, "updateViewLayout after handle drag failed: ${e.message}")
                }
            }
        }
    }

    private fun setDockStateInternal(
        targetEdge: DockEdge,
        targetMode: PillDockMode,
        reason: String,
    ) {
        val edgeChanged = dockEdge != targetEdge
        val modeChanged = dockMode != targetMode
        dockEdge = targetEdge
        dockMode = targetMode
        if (targetMode == PillDockMode.COLLAPSED) {
            cancelAutoCollapse()
        }

        val pill = controlPill
        val params = pillParams
        if (pill != null && params != null) {
            val previousTopY = savedDockedY ?: params.y
            val previousH = if (pill.height > 0) pill.height else pill.measuredHeight.coerceAtLeast(1)

            pill.setDockState(targetEdge, targetMode)
            val (screenW, screenH, safeInsets) = readPillDisplayMetricsAndInsets()
            val (newW, newH) = measurePillSize(pill)
            val newX = OverlayGeometry.computeDockedX(targetEdge, newW, screenW, safeInsets)
            val newY = OverlayGeometry.alignTopYToCenter(
                previousTopY = previousTopY,
                previousHeightPx = previousH,
                newHeightPx = newH,
                screenHeightPx = screenH,
                safeInsets = safeInsets,
            )
            params.x = newX
            params.y = newY
            savedDockedY = newY
            try {
                windowManager.updateViewLayout(pill, params)
                publishPillExclusionRect(newX, newY, newW, newH, screenW, screenH)
            } catch (e: Exception) {
                Log.w(TAG, "updateViewLayout($targetEdge,$targetMode) failed: ${e.message}")
            }
        }

        if (edgeChanged || modeChanged) {
            _state.update {
                it.copy(
                    dockEdge = targetEdge,
                    dockMode = targetMode,
                    lastEvent = reason,
                )
            }
            Log.d(TAG, "Overlay pill dock state -> $targetEdge/$targetMode ($reason)")
        }
    }

    private fun scheduleAutoCollapse(delayMs: Long = AUTO_COLLAPSE_DELAY_MS) {
        cancelAutoCollapse()
        if (dockMode == PillDockMode.EXPANDED && controlPill != null) {
            mainHandler.postDelayed(autoCollapseRunnable, delayMs)
        }
    }

    private fun cancelAutoCollapse() {
        mainHandler.removeCallbacks(autoCollapseRunnable)
    }

    private fun handleMicClick() {
        val wasMuted = _state.value.micMuted
        val nextCount = _state.value.micTapCount + 1
        _state.update {
            it.copy(
                micMuted = false,
                micTapCount = nextCount,
                lastEvent = if (wasMuted) {
                    "Mic tap #$nextCount (auto-unmuted)"
                } else {
                    "Mic tap #$nextCount (speak/steer)"
                },
            )
        }
        if (wasMuted) {
            controlPill?.renderState(_state.value.visualState, micMuted = false)
            onMicMuteCallback?.invoke(false)
        }
        if (dockMode == PillDockMode.EXPANDED) {
            scheduleAutoCollapse()
        }
        val callback = onMicTapCallback
        if (callback != null) {
            Log.d(TAG, "Overlay pill Mic single-tap (#$nextCount, wasMuted=$wasMuted) -> callback")
            callback.invoke()
        } else {
            Log.w(TAG, "Overlay pill Mic single-tap (#$nextCount): callback unbound, launching MainActivity")
            if (annotationCanvas != null && controlPill != null) {
                annotationCanvas?.showCaptionBanner(
                    text = "Open Drago Ascends to arm voice",
                    position = CaptionPosition.BOTTOM,
                    durationMs = 1800L,
                )
            }
            launchMainForVoiceCommand()
        }
    }

    private fun handleTextCommandClick() {
        setDockStateInternal(dockEdge, PillDockMode.COLLAPSED, reason = "Tucked for text command")
        _state.update {
            it.copy(
                textCommandCount = it.textCommandCount + 1,
                lastEvent = "Text-Command sheet requested",
            )
        }
        Log.d(TAG, "Overlay pill Text-Command clicked (count=${_state.value.textCommandCount})")
        val intent = Intent(service, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_OPEN_TEXT_COMMAND_SHEET, true)
        }
        try {
            service.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to launch MainActivity for text command sheet: ${e.message}")
        }
    }

    private fun handleStopClick() {
        handleStopClickInternal("Control pill STOP")
    }

    private fun handleStopClickInternal(source: String) {
        dismissConfirmationModalInternal(source)
        annotationCanvas?.clearAnnotations()
        val nextCount = _state.value.stopCount + 1
        _state.update {
            it.copy(
                visualState = OverlayVisualState.STOPPED,
                stopCount = nextCount,
                activeAnnotationCount = 0,
                captionVisible = false,
                lastEvent = "STOP #$nextCount ($source) · cleared overlays · resetting touch",
            )
        }
        controlPill?.renderState(OverlayVisualState.STOPPED, _state.value.micMuted)
        if (dockMode == PillDockMode.EXPANDED) {
            scheduleAutoCollapse(delayMs = STOP_COLLAPSE_DELAY_MS)
        }
        Log.w("SafetyGate", "EMERGENCY STOP (#$nextCount) from $source: cleared annotations, set STOPPED, resetting touch")
        Log.d(TAG, "ControlPill STOP dispatched -> source=$source")
        onStopCallback?.invoke(source)

        controllerScope.launch {
            val result = gestureExecutorProvider().resetStuckTouch()
            when (result) {
                is GestureResult.Success -> {
                    Log.d(TAG, "STOP resetStuckTouch succeeded via ${result.method}")
                    updateLastEvent("STOP #$nextCount ($source) · reset OK")
                }
                is GestureResult.Failure -> {
                    Log.w(TAG, "STOP resetStuckTouch failed: ${result.reason}")
                    updateLastEvent("STOP #$nextCount ($source) · reset failed: ${result.reason}")
                }
            }
        }
    }

    private fun dismissConfirmationModalInternal(reason: String) {
        val resolver = confirmationResolver
        val modal = confirmationModal
        confirmationResolver = null
        if (modal != null) {
            modal.cancelAsDenied(reason)
            removeConfirmationViewOnly()
        } else {
            onConfirmationStateCallback?.invoke(false)
            resolver?.invoke(ConfirmationOutcome.Denied(reason))
        }
    }

    private fun removeConfirmationViewOnly() {
        confirmationModal?.let { modal ->
            try {
                windowManager.removeViewImmediate(modal)
            } catch (e: Exception) {
                Log.w(TAG, "removeViewImmediate(confirmationModal) ignored: ${e.message}")
            }
        }
        confirmationModal = null
        syncTouchWatcherInternal()
    }

    private fun syncTouchWatcherInternal() {
        val shouldAttach = touchWatcherDesired && confirmationModal == null
        if (!shouldAttach) {
            removeTouchWatcherOnly()
            return
        }
        if (touchWatcherView != null) return
        lateinit var watcher: View
        watcher = View(service).apply {
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    val eventTimeMs = event.eventTime
                    // Defer briefly so a simultaneous ACTION_DOWN on ControlPillView records
                    // lastOwnOverlayTouchMs before we evaluate ACTION_OUTSIDE.
                    mainHandler.postDelayed({
                        if (touchWatcherView === watcher && touchWatcherDesired && confirmationModal == null) {
                            onExternalTouchDownCallback?.invoke(eventTimeMs, "FLAG_WATCH_OUTSIDE_TOUCH")
                        }
                    }, OUTSIDE_TOUCH_DEBOUNCE_MS)
                }
                false
            }
        }
        val params = WindowManager.LayoutParams(
            1,
            1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSPARENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        try {
            windowManager.addView(watcher, params)
            touchWatcherView = watcher
            Log.d(TAG, "Attached 1x1 FLAG_WATCH_OUTSIDE_TOUCH watcher")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to attach FLAG_WATCH_OUTSIDE_TOUCH watcher: ${e.message}")
        }
    }

    private fun removeTouchWatcherOnly() {
        touchWatcherView?.let { watcher ->
            try {
                windowManager.removeViewImmediate(watcher)
                Log.d(TAG, "Removed 1x1 FLAG_WATCH_OUTSIDE_TOUCH watcher")
            } catch (e: Exception) {
                Log.w(TAG, "removeViewImmediate(touchWatcher) ignored: ${e.message}")
            }
        }
        touchWatcherView = null
    }

    private fun computeInitialPillOffset(pill: View): PillOffset {
        val (screenW, screenH, safeInsets) = readPillDisplayMetricsAndInsets()
        val (pillW, pillH) = measurePillSize(pill)
        val initialX = OverlayGeometry.computeDockedX(dockEdge, pillW, screenW, safeInsets)
        val savedY = savedDockedY
        val initialY = if (savedY != null) {
            OverlayGeometry.clampDockedY(savedY, pillH, screenH, safeInsets)
        } else {
            OverlayGeometry.computeDefaultDockedY(pillH, screenH, safeInsets)
        }
        return PillOffset(x = initialX, y = initialY)
    }

    private fun measurePillSize(pill: View): Pair<Int, Int> {
        pill.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        return pill.measuredWidth.coerceAtLeast(1) to pill.measuredHeight.coerceAtLeast(1)
    }

    private fun readPillDisplayMetricsAndInsets(): Triple<Int, Int, SafeInsetsPx> {
        val metrics = windowManager.currentWindowMetrics
        val bounds = metrics.bounds
        val sysInsets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        // Zero extra horizontal margin so the collapsed handle hugs the physical screen edge flush.
        val safeInsets = SafeInsetsPx(
            left = sysInsets.left,
            top = sysInsets.top + dp(8),
            right = sysInsets.right,
            bottom = sysInsets.bottom + dp(16),
        )
        return Triple(bounds.width(), bounds.height(), safeInsets)
    }

    private fun detachWindowsInternal() {
        cancelAutoCollapse()
        removeTouchWatcherOnly()
        dismissConfirmationModalInternal("Overlays detached (fail-closed)")
        controlPill?.let { pill ->
            try {
                windowManager.removeViewImmediate(pill)
            } catch (e: Exception) {
                Log.w(TAG, "removeViewImmediate(pill) ignored: ${e.message}")
            }
        }
        controlPill = null
        pillParams = null

        annotationCanvas?.let { canvas ->
            canvas.clearAnnotations()
            try {
                windowManager.removeViewImmediate(canvas)
            } catch (e: Exception) {
                Log.w(TAG, "removeViewImmediate(canvas) ignored: ${e.message}")
            }
        }
        annotationCanvas = null
        annotationParams = null
        _exclusionRects.value = emptyList()
    }

    private fun publishPillExclusionRect(
        xPx: Int,
        yPx: Int,
        widthPx: Int,
        heightPx: Int,
        screenWidthPx: Int,
        screenHeightPx: Int,
    ) {
        if (screenWidthPx <= 0 || screenHeightPx <= 0 || widthPx <= 0 || heightPx <= 0) {
            _exclusionRects.value = emptyList()
            return
        }
        val left = (xPx.toFloat() / screenWidthPx.toFloat() * 1000f).coerceIn(0f, 1000f)
        val top = (yPx.toFloat() / screenHeightPx.toFloat() * 1000f).coerceIn(0f, 1000f)
        val right = ((xPx + widthPx).toFloat() / screenWidthPx.toFloat() * 1000f).coerceIn(left, 1000f)
        val bottom = ((yPx + heightPx).toFloat() / screenHeightPx.toFloat() * 1000f).coerceIn(top, 1000f)
        _exclusionRects.value = listOf(NormalizedRect(left, top, right, bottom))
    }

    private fun updateLastEvent(message: String) {
        _state.update { it.copy(lastEvent = message) }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun dp(value: Int): Int = (value * service.resources.displayMetrics.density).toInt()

    companion object {
        private const val TAG = "AccessibilityCore"
        private const val AUTO_COLLAPSE_DELAY_MS = 4000L
        private const val STOP_COLLAPSE_DELAY_MS = 900L
        private const val OUTSIDE_TOUCH_DEBOUNCE_MS = 35L
        private const val SWIPE_THRESHOLD_DP = 28
        const val EXTRA_OPEN_TEXT_COMMAND_SHEET = "com.skydive.mobileuse.EXTRA_OPEN_TEXT_COMMAND_SHEET"
        const val EXTRA_START_VOICE_COMMAND = "com.skydive.mobileuse.EXTRA_START_VOICE_COMMAND"

        private val _exclusionRects = MutableStateFlow<List<NormalizedRect>>(emptyList())
        val exclusionRects: StateFlow<List<NormalizedRect>> = _exclusionRects.asStateFlow()
    }
}
