package com.drago.ascends.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.drago.ascends.R

/**
 * Window 2: Collapsible, edge-docked Draconic floating control hosted under TYPE_ACCESSIBILITY_OVERLAY
 * with FLAG_NOT_FOCUSABLE so the soft keyboard and Back navigation remain unaffected.
 *
 * - COLLAPSED: Slim flush vertical handle with 4 segmented neon status bars (Cyan/Amethyst/Emerald/Amber).
 *   Tap/swipe to expand · drag vertically · switch edge · long-press for instant emergency STOP.
 * - EXPANDED: Glass Surface (#10131B) bar with colored top accent rail, state dot/label, Mic,
 *   Text Command, STOP, and collapse chevron matching all 6 Drago Pill states.
 */
class ControlPillView(
    context: Context,
    private val onMicClick: () -> Unit,
    private val onMicLongClick: () -> Unit,
    private val onTextCommandClick: () -> Unit,
    private val onStopClick: () -> Unit,
    private val onExpandClick: () -> Unit,
    private val onCollapseClick: () -> Unit,
    private val onHandleLongPressStop: () -> Unit,
    private val onUserInteraction: () -> Unit,
    private val onDragStart: (rawX: Float, rawY: Float) -> Unit,
    private val onDragMove: (dx: Float, dy: Float, rawX: Float, rawY: Float) -> Unit,
    private val onDragEnd: (dx: Float, dy: Float, rawX: Float, rawY: Float, fromExpanded: Boolean) -> Unit,
) : FrameLayout(context) {

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentState: OverlayVisualState = OverlayVisualState.IDLE
    private var currentMicMuted: Boolean = false
    private var currentDockEdge: DockEdge = DockEdge.RIGHT
    private var currentDockMode: PillDockMode = PillDockMode.COLLAPSED

    private var downRawX = 0f
    private var downRawY = 0f
    private var isDragging = false
    private var longPressTriggered = false
    private var activeTouchFromExpanded = false

    private val handleLongPressRunnable = Runnable {
        if (!isDragging && currentDockMode == PillDockMode.COLLAPSED) {
            longPressTriggered = true
            edgeHandleView.performLongClick()
        }
    }

    private lateinit var edgeHandleView: FrameLayout
    private val handleStatusBars: SegmentedEdgeBarsView
    private val expandedContainer: FrameLayout
    private val accentRail: View
    private val expandedBarView: LinearLayout
    private val statusDot: View
    private val stateLabel: TextView
    private val micButton: ImageButton
    private val textCommandButton: ImageButton
    private val stopButton: TextView
    private val collapseButton: TextView
    private var pulseAnimator: ValueAnimator? = null

    var onOverlayTouchDown: ((eventTimeMs: Long) -> Unit)? = null

    init {
        clipChildren = false
        clipToPadding = false
        elevation = 12f * density

        // --- Collapsed slim edge handle with 4 segmented neon status bars ---
        handleStatusBars = SegmentedEdgeBarsView(context).apply {
            layoutParams = LayoutParams(dp(5), dp(54), Gravity.CENTER)
        }
        edgeHandleView = FrameLayout(context).apply {
            layoutParams = LayoutParams(dp(HANDLE_WIDTH_DP), dp(HANDLE_HEIGHT_DP))
            isClickable = true
            isFocusable = true
            addView(handleStatusBars)
            setOnClickListener { onExpandClick() }
            setOnLongClickListener {
                onHandleLongPressStop()
                true
            }
            setOnTouchListener { _, ev -> handleCollapsedTouch(ev) }
        }
        addView(edgeHandleView)

        // --- Expanded Draconic glass pill with top accent rail ---
        expandedContainer = FrameLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        accentRail = View(context).apply {
            layoutParams = LayoutParams(dp(74), dp(2), Gravity.TOP or Gravity.START).apply {
                leftMargin = dp(18)
            }
        }

        expandedBarView = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(6), dp(6))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        statusDot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                marginEnd = dp(6)
            }
        }

        stateLabel = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F8FAFC"))
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(8)
            }
        }

        micButton = createIconButton(
            iconRes = R.drawable.ic_mic_on,
            description = "Tap to speak or steer; long-press to mute microphone",
        ) {
            onUserInteraction()
            onMicClick()
        }.apply {
            isLongClickable = true
            setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onUserInteraction()
                onMicLongClick()
                true
            }
        }

        textCommandButton = createIconButton(
            iconRes = R.drawable.ic_text_command,
            description = "Open text command sheet",
        ) {
            onUserInteraction()
            onTextCommandClick()
        }

        stopButton = TextView(context).apply {
            setText(R.string.stop)
            contentDescription = "Stop agent and clear overlays"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
            setTextColor(Color.parseColor("#FCA5A5"))
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(11), dp(4), dp(11), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = dp(5)
            }
            setOnClickListener {
                onUserInteraction()
                onStopClick()
            }
        }

        collapseButton = TextView(context).apply {
            text = "›"
            contentDescription = "Tuck floating controls to screen edge"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            minWidth = dp(32)
            minHeight = dp(44)
            setPadding(dp(5), dp(0), dp(5), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            setOnClickListener { onCollapseClick() }
        }

        expandedContainer.addView(expandedBarView)
        expandedContainer.addView(accentRail)
        addView(expandedContainer)
        applyDockChrome()
        renderState(OverlayVisualState.IDLE, micMuted = false)
    }

    fun getDockEdge(): DockEdge = currentDockEdge

    fun getDockMode(): PillDockMode = currentDockMode

    fun setDockState(edge: DockEdge, mode: PillDockMode) {
        val changed = currentDockEdge != edge || currentDockMode != mode
        currentDockEdge = edge
        currentDockMode = mode
        cancelHandleLongPress()
        isDragging = false
        applyDockChrome()
        renderState(currentState, currentMicMuted)
        if (changed) {
            requestLayout()
            invalidate()
        }
        post { updateSystemGestureExclusion() }
    }

    fun renderState(state: OverlayVisualState, micMuted: Boolean) {
        currentState = state
        currentMicMuted = micMuted
        val accent = state.colorArgb
        val isIdle = state == OverlayVisualState.IDLE
        val isListeningHot = !micMuted && state == OverlayVisualState.LISTENING
        val isStopped = state == OverlayVisualState.STOPPED

        // Collapsed segmented handle.
        handleStatusBars.render(state, micMuted)
        edgeHandleView.background = buildEdgeBackground(
            fillColor = Color.argb(226, 16, 19, 27), // GlassSurface #10131B
            strokeColor = if (micMuted) {
                Color.argb(190, 245, 158, 11)
            } else {
                withAlpha(if (isIdle) Color.parseColor("#252B3B") else accent, if (isIdle) 220 else 150)
            },
            inwardRadiusPx = 12f * density,
            edgeRadiusPx = 0f,
        )
        edgeHandleView.contentDescription =
            "Expand Drago controls (${state.shortLabel}${if (micMuted) ", mic muted" else ""}). Long-press to stop."

        // Expanded glass pill chrome with subtle active rim + top accent rail.
        expandedContainer.background = buildEdgeBackground(
            fillColor = Color.argb(244, 16, 19, 27),
            strokeColor = if (isIdle) {
                Color.parseColor("#252B3B")
            } else {
                withAlpha(accent, 145)
            },
            inwardRadiusPx = 16f * density,
            edgeRadiusPx = 4f * density,
        )
        accentRail.visibility = if (isIdle) INVISIBLE else VISIBLE
        accentRail.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(accent)
        }
        (accentRail.layoutParams as LayoutParams).apply {
            gravity = Gravity.TOP or if (currentDockEdge == DockEdge.RIGHT) Gravity.START else Gravity.END
            leftMargin = if (currentDockEdge == DockEdge.RIGHT) dp(18) else 0
            rightMargin = if (currentDockEdge == DockEdge.LEFT) dp(18) else 0
        }

        // Status dot & label.
        statusDot.background = GradientDrawable().apply {
            shape = if (isIdle) GradientDrawable.RECTANGLE else GradientDrawable.OVAL
            cornerRadius = if (isIdle) 2f * density else 999f
            setColor(accent)
        }
        stateLabel.text = state.shortLabel
        stateLabel.setTextColor(
            when {
                isIdle -> Color.parseColor("#94A3B8")
                else -> Color.parseColor("#F8FAFC")
            },
        )

        // Mic button styling.
        micButton.setImageResource(if (micMuted) R.drawable.ic_mic_off else R.drawable.ic_mic_on)
        micButton.imageTintList = ColorStateList.valueOf(
            when {
                micMuted || state == OverlayVisualState.PAUSED -> Color.parseColor("#F59E0B")
                isListeningHot -> Color.parseColor("#22D3EE")
                else -> Color.parseColor("#CBD5E1")
            },
        )
        micButton.contentDescription = if (micMuted) {
            "Mic muted. Tap to speak or steer; long-press to unmute"
        } else {
            "Tap to speak or steer; long-press to mute microphone"
        }
        micButton.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(
                when {
                    micMuted || state == OverlayVisualState.PAUSED -> Color.argb(46, 245, 158, 11)
                    isListeningHot -> Color.argb(56, 34, 211, 238)
                    else -> Color.argb(24, 255, 255, 255)
                },
            )
            setStroke(
                dp(1),
                when {
                    micMuted || state == OverlayVisualState.PAUSED -> Color.parseColor("#F59E0B")
                    isListeningHot -> Color.parseColor("#22D3EE")
                    else -> Color.parseColor("#252B3B")
                },
            )
        }

        textCommandButton.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(20, 255, 255, 255))
            setStroke(dp(1), Color.parseColor("#252B3B"))
        }
        textCommandButton.imageTintList = ColorStateList.valueOf(Color.parseColor("#CBD5E1"))

        val isActive = state == OverlayVisualState.LISTENING ||
            state == OverlayVisualState.THINKING ||
            state == OverlayVisualState.ACTING ||
            state == OverlayVisualState.PAUSED
        stopButton.setText(R.string.stop)
        stopButton.setTextColor(
            when {
                isStopped -> Color.parseColor("#94A3B8")
                isActive -> Color.parseColor("#FCA5A5")
                else -> Color.parseColor("#F87171")
            },
        )
        stopButton.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = if (isStopped) 8f * density else 999f
            setColor(
                when {
                    isStopped -> Color.parseColor("#181E2B")
                    isActive -> Color.argb(85, 239, 68, 68)
                    else -> Color.argb(48, 239, 68, 68)
                },
            )
            setStroke(
                dp(1),
                if (isStopped) Color.parseColor("#252B3B") else Color.parseColor("#EF4444"),
            )
        }
        stopButton.setPadding(if (isStopped) dp(12) else dp(11), dp(4), if (isStopped) dp(12) else dp(11), dp(4))

        updateStatusPulse(
            shouldPulse = state == OverlayVisualState.LISTENING ||
                state == OverlayVisualState.THINKING ||
                state == OverlayVisualState.ACTING,
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateSystemGestureExclusion()
    }

    override fun onDetachedFromWindow() {
        cancelHandleLongPress()
        pulseAnimator?.cancel()
        pulseAnimator = null
        statusDot.alpha = 1f
        handleStatusBars.alpha = 1f
        super.onDetachedFromWindow()
    }

    private fun applyDockChrome() {
        val isCollapsed = currentDockMode == PillDockMode.COLLAPSED
        edgeHandleView.visibility = if (isCollapsed) VISIBLE else GONE
        expandedContainer.visibility = if (isCollapsed) GONE else VISIBLE

        expandedBarView.removeAllViews()
        if (currentDockEdge == DockEdge.RIGHT) {
            collapseButton.text = "›"
            (collapseButton.layoutParams as LinearLayout.LayoutParams).apply {
                marginStart = dp(3)
                marginEnd = 0
            }
            expandedBarView.setPadding(dp(12), dp(6), dp(5), dp(6))
            expandedBarView.addView(statusDot)
            expandedBarView.addView(stateLabel)
            expandedBarView.addView(micButton)
            expandedBarView.addView(textCommandButton)
            expandedBarView.addView(stopButton)
            expandedBarView.addView(collapseButton)
        } else {
            collapseButton.text = "‹"
            (collapseButton.layoutParams as LinearLayout.LayoutParams).apply {
                marginStart = 0
                marginEnd = dp(3)
            }
            expandedBarView.setPadding(dp(5), dp(6), dp(12), dp(6))
            expandedBarView.addView(collapseButton)
            expandedBarView.addView(statusDot)
            expandedBarView.addView(stateLabel)
            expandedBarView.addView(micButton)
            expandedBarView.addView(textCommandButton)
            expandedBarView.addView(stopButton)
        }
    }

    private fun buildEdgeBackground(
        fillColor: Int,
        strokeColor: Int,
        inwardRadiusPx: Float,
        edgeRadiusPx: Float,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadii = when (currentDockEdge) {
            DockEdge.RIGHT -> floatArrayOf(
                inwardRadiusPx, inwardRadiusPx,
                edgeRadiusPx, edgeRadiusPx,
                edgeRadiusPx, edgeRadiusPx,
                inwardRadiusPx, inwardRadiusPx,
            )
            DockEdge.LEFT -> floatArrayOf(
                edgeRadiusPx, edgeRadiusPx,
                inwardRadiusPx, inwardRadiusPx,
                inwardRadiusPx, inwardRadiusPx,
                edgeRadiusPx, edgeRadiusPx,
            )
        }
        setColor(fillColor)
        setStroke(dp(1), strokeColor)
    }

    private fun updateSystemGestureExclusion() {
        if (width <= 0 || height <= 0) return
        systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
    }

    private fun updateStatusPulse(shouldPulse: Boolean) {
        if (!shouldPulse) {
            pulseAnimator?.cancel()
            pulseAnimator = null
            statusDot.alpha = 1f
            handleStatusBars.alpha = 1f
            return
        }
        if (pulseAnimator?.isRunning == true) return
        pulseAnimator = ValueAnimator.ofFloat(0.55f, 1f).apply {
            duration = 720L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { anim ->
                val alpha = anim.animatedValue as Float
                statusDot.alpha = alpha
                handleStatusBars.alpha = alpha
            }
            start()
        }
    }

    private fun handleCollapsedTouch(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                isDragging = false
                longPressTriggered = false
                activeTouchFromExpanded = false
                cancelHandleLongPress()
                mainHandler.postDelayed(handleLongPressRunnable, longPressTimeoutMs)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!isDragging && OverlayGeometry.shouldStartDrag(dx, dy, touchSlop)) {
                    isDragging = true
                    cancelHandleLongPress()
                    onDragStart(ev.rawX, ev.rawY)
                }
                if (isDragging) {
                    onDragMove(dx, dy, ev.rawX, ev.rawY)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                cancelHandleLongPress()
                if (longPressTriggered) {
                    longPressTriggered = false
                    return true
                }
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (isDragging) {
                    isDragging = false
                    onDragEnd(dx, dy, ev.rawX, ev.rawY, false)
                } else {
                    edgeHandleView.performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelHandleLongPress()
                isDragging = false
                longPressTriggered = false
                return true
            }
        }
        return false
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            onOverlayTouchDown?.invoke(ev.eventTime)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (currentDockMode == PillDockMode.COLLAPSED) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                isDragging = false
                activeTouchFromExpanded = true
                onUserInteraction()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!isDragging && OverlayGeometry.shouldStartDrag(dx, dy, touchSlop)) {
                    isDragging = true
                    onDragStart(ev.rawX, ev.rawY)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (currentDockMode == PillDockMode.COLLAPSED) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                isDragging = false
                activeTouchFromExpanded = true
                onUserInteraction()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!isDragging && OverlayGeometry.shouldStartDrag(dx, dy, touchSlop)) {
                    isDragging = true
                    onDragStart(event.rawX, event.rawY)
                }
                if (isDragging) {
                    onDragMove(dx, dy, event.rawX, event.rawY)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (isDragging) {
                    isDragging = false
                    onDragEnd(event.rawX - downRawX, event.rawY - downRawY, event.rawX, event.rawY, activeTouchFromExpanded)
                }
                activeTouchFromExpanded = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                activeTouchFromExpanded = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun createIconButton(
        iconRes: Int,
        description: String,
        onClick: () -> Unit,
    ): ImageButton = ImageButton(context).apply {
        setImageResource(iconRes)
        contentDescription = description
        imageTintList = ColorStateList.valueOf(Color.parseColor("#CBD5E1"))
        setPadding(dp(10), dp(10), dp(10), dp(10))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(24, 255, 255, 255))
            setStroke(dp(1), Color.parseColor("#252B3B"))
        }
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply {
            marginStart = dp(4)
        }
        setOnClickListener { onClick() }
    }

    private fun cancelHandleLongPress() {
        mainHandler.removeCallbacks(handleLongPressRunnable)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(value: Int): Int = (value * density).toInt()

    /**
     * Draws 4 stacked segmented neon vertical bars inside the collapsed edge handle:
     * Astral Cyan (LISTEN), Amethyst (THINK), Emerald (ACT), Molten Amber (PAUSED).
     */
    private class SegmentedEdgeBarsView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private var activeState: OverlayVisualState = OverlayVisualState.IDLE
        private var muted: Boolean = false

        private val segments = listOf(
            OverlayVisualState.LISTENING to 0xFF22D3EE.toInt(),
            OverlayVisualState.THINKING to 0xFFA78BFA.toInt(),
            OverlayVisualState.ACTING to 0xFF34D399.toInt(),
            OverlayVisualState.PAUSED to 0xFFF59E0B.toInt(),
        )

        fun render(state: OverlayVisualState, micMuted: Boolean) {
            activeState = state
            muted = micMuted
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val gap = 4f * density
            val segH = ((h - gap * (segments.size - 1)) / segments.size).coerceAtLeast(4f * density)
            val r = w / 2f

            segments.forEachIndexed { idx, (segState, color) ->
                val top = idx * (segH + gap)
                rect.set(0f, top, w, top + segH)
                val isStop = activeState == OverlayVisualState.STOPPED
                val isHighlighted = when {
                    isStop -> true
                    muted && segState == OverlayVisualState.PAUSED -> true
                    activeState == OverlayVisualState.IDLE -> true
                    else -> activeState == segState
                }
                val drawColor = if (isStop) 0xFFEF4444.toInt() else color
                val alpha = when {
                    isStop -> 235
                    activeState == OverlayVisualState.IDLE -> 150
                    isHighlighted -> 255
                    else -> 85
                }
                paint.color = Color.argb(alpha, Color.red(drawColor), Color.green(drawColor), Color.blue(drawColor))
                canvas.drawRoundRect(rect, r, r, paint)
            }
        }
    }

    companion object {
        private const val HANDLE_WIDTH_DP = 22
        private const val HANDLE_HEIGHT_DP = 76
    }
}
