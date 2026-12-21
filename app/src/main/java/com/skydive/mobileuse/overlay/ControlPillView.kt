package com.skydive.mobileuse.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.skydive.mobileuse.R

/**
 * Window 2: Compact, draggable floating pill hosted under TYPE_ACCESSIBILITY_OVERLAY with
 * FLAG_NOT_FOCUSABLE so the soft keyboard and Back navigation remain unaffected.
 */
class ControlPillView(
    context: Context,
    private val onMicClick: () -> Unit,
    private val onMicLongClick: () -> Unit,
    private val onTextCommandClick: () -> Unit,
    private val onStopClick: () -> Unit,
    private val onDragStart: () -> Unit,
    private val onDragMove: (dx: Float, dy: Float) -> Unit,
) : LinearLayout(context) {

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private var downRawX = 0f
    private var downRawY = 0f
    private var isDragging = false

    private val statusDot: View
    private val stateLabel: TextView
    private val micButton: ImageButton
    private val textCommandButton: ImageButton
    private val stopButton: TextView
    private var pulseAnimator: ValueAnimator? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        elevation = 10f * density
        setPadding(dp(6), dp(4), dp(5), dp(4))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(Color.argb(238, 15, 20, 28))
            setStroke(dp(1), Color.argb(85, 255, 255, 255))
        }

        val dragHandle = ImageView(context).apply {
            setImageResource(R.drawable.ic_drag_handle)
            contentDescription = "Drag floating controls"
            layoutParams = LayoutParams(dp(16), dp(22)).apply {
                marginEnd = dp(4)
            }
        }
        addView(dragHandle)

        statusDot = View(context).apply {
            layoutParams = LayoutParams(dp(10), dp(10)).apply {
                marginEnd = dp(5)
            }
        }
        addView(statusDot)

        stateLabel = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            letterSpacing = 0.04f
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(6)
            }
        }
        addView(stateLabel)

        micButton = createIconButton(
            iconRes = R.drawable.ic_mic_on,
            description = "Tap to speak or steer; long-press to mute microphone",
        ) {
            onMicClick()
        }.apply {
            isLongClickable = true
            setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onMicLongClick()
                true
            }
        }
        addView(micButton)

        textCommandButton = createIconButton(
            iconRes = R.drawable.ic_text_command,
            description = "Open text command sheet",
        ) {
            onTextCommandClick()
        }
        addView(textCommandButton)

        stopButton = TextView(context).apply {
            text = "STOP"
            contentDescription = "Stop agent and clear overlays"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            minHeight = dp(34)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(Color.parseColor("#D93025"))
            }
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(4)
            }
            setOnClickListener { onStopClick() }
        }
        addView(stopButton)

        renderState(OverlayVisualState.IDLE, micMuted = false)
    }

    fun renderState(state: OverlayVisualState, micMuted: Boolean) {
        statusDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(state.colorArgb)
        }
        stateLabel.text = state.shortLabel

        val isListeningHot = !micMuted && state == OverlayVisualState.LISTENING
        micButton.setImageResource(if (micMuted) R.drawable.ic_mic_off else R.drawable.ic_mic_on)
        micButton.imageTintList = ColorStateList.valueOf(
            when {
                micMuted -> Color.parseColor("#FBBF24")
                isListeningHot -> Color.parseColor("#38BDF8")
                else -> Color.WHITE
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
                    micMuted -> Color.argb(65, 251, 191, 36)
                    isListeningHot -> Color.argb(95, 56, 189, 248)
                    else -> Color.argb(30, 255, 255, 255)
                },
            )
        }
        val isActive = state == OverlayVisualState.LISTENING ||
            state == OverlayVisualState.THINKING ||
            state == OverlayVisualState.ACTING ||
            state == OverlayVisualState.PAUSED
        stopButton.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(if (isActive) Color.parseColor("#D93025") else Color.argb(170, 127, 41, 37))
        }
        stopButton.text = if (isActive) "STOP" else "■"
        stopButton.setPadding(if (isActive) dp(11) else dp(9), dp(6), if (isActive) dp(11) else dp(9), dp(6))
        updateStatusPulse(
            shouldPulse = state == OverlayVisualState.LISTENING ||
                state == OverlayVisualState.THINKING ||
                state == OverlayVisualState.ACTING,
        )
    }

    override fun onDetachedFromWindow() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        statusDot.alpha = 1f
        super.onDetachedFromWindow()
    }

    private fun updateStatusPulse(shouldPulse: Boolean) {
        if (!shouldPulse) {
            pulseAnimator?.cancel()
            pulseAnimator = null
            statusDot.alpha = 1f
            return
        }
        if (pulseAnimator?.isRunning == true) return
        pulseAnimator = ValueAnimator.ofFloat(0.45f, 1f).apply {
            duration = 700L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { anim ->
                statusDot.alpha = anim.animatedValue as Float
            }
            start()
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                isDragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!isDragging && OverlayGeometry.shouldStartDrag(dx, dy, touchSlop)) {
                    isDragging = true
                    onDragStart()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                isDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!isDragging && OverlayGeometry.shouldStartDrag(dx, dy, touchSlop)) {
                    isDragging = true
                    onDragStart()
                }
                if (isDragging) {
                    onDragMove(dx, dy)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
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
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val size = dp(34)
        layoutParams = LayoutParams(size, size).apply {
            marginStart = dp(2)
            marginEnd = dp(2)
        }
        setPadding(dp(7), dp(7), dp(7), dp(7))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(30, 255, 255, 255))
        }
        setOnClickListener { onClick() }
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
