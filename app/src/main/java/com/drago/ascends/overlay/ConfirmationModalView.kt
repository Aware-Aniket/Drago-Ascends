package com.drago.ascends.overlay

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.CountDownTimer
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.drago.ascends.R
import com.drago.ascends.core.model.RiskLevel
import com.drago.ascends.core.model.SafetyDecision
import kotlin.math.ceil

/**
 * Fail-closed 5-second Chamfered Amber SafetyGate Confirmation Modal rendered inside a
 * trusted TYPE_ACCESSIBILITY_OVERLAY window (FLAG_NOT_FOCUSABLE so Back/IME stay safe).
 * Automatically denies when countdown expires or when detached.
 */
class ConfirmationModalView(
    context: Context,
    decision: SafetyDecision.RequireConfirmation,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val onDecision: (approved: Boolean, reason: String) -> Unit,
) : FrameLayout(context) {

    private val density = context.resources.displayMetrics.density
    private var resolved = false
    private var timer: CountDownTimer? = null

    private val countdownChip: TextView
    private val progressBar: ProgressBar

    init {
        isClickable = true
        isFocusable = false
        setBackgroundColor(Color.argb(185, 8, 10, 15))
        setPadding(dp(20), dp(20), dp(20), dp(20))

        val card = ChamferedSafetyCard(context).apply {
            orientation = LinearLayout.VERTICAL
            elevation = 16f * density
            setPadding(dp(22), dp(20), dp(22), dp(20))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val lockIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_drago_lock)
            imageTintList = ColorStateList.valueOf(Color.parseColor("#F59E0B"))
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                marginEnd = dp(8)
            }
        }
        headerRow.addView(lockIcon)

        val riskLabelColor = when (decision.riskLevel) {
            RiskLevel.HIGH -> "#F87171"
            RiskLevel.MEDIUM -> "#F59E0B"
            RiskLevel.LOW -> "#22D3EE"
        }
        val titleText = TextView(context).apply {
            text = context.getString(R.string.risk_label, decision.riskLevel.name)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(riskLabelColor))
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(titleText)

        countdownChip = TextView(context).apply {
            val initialSec = ceil(timeoutMs / 1000.0).toInt().coerceAtLeast(1)
            text = context.getString(R.string.seconds_remaining, initialSec)
            fontFeatureSettings = "tnum"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#080A0F"))
            setPadding(dp(11), dp(4), dp(11), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(Color.parseColor("#FBBF24"))
            }
        }
        headerRow.addView(countdownChip)
        card.addView(headerRow)

        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = timeoutMs.coerceAtLeast(1L).toInt()
            progress = max
            progressTintList = ColorStateList.valueOf(Color.parseColor("#F59E0B"))
            progressBackgroundTintList = ColorStateList.valueOf(Color.argb(65, 245, 158, 11))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(5),
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(16)
            }
        }
        card.addView(progressBar)

        card.addView(
            TextView(context).apply {
                text = decision.summary
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#F8FAFC"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            },
        )

        card.addView(
            TextView(context).apply {
                text = decision.reason
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setLineSpacing(2f * density, 1f)
                setTextColor(Color.parseColor("#CBD5E1"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(8)
                    bottomMargin = dp(8)
                }
            },
        )

        card.addView(
            TextView(context).apply {
                setText(R.string.confirmation_timeout)
                fontFeatureSettings = "tnum"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(Color.parseColor("#94A3B8"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = dp(18)
                }
            },
        )

        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val denyButton = TextView(context).apply {
            setText(R.string.deny)
            minHeight = dp(48)
            contentDescription = "Deny action"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F8FAFC"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f * density
                setColor(Color.parseColor("#181D27"))
                setStroke(dp(1), Color.parseColor("#3B445A"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
            setOnClickListener { resolveOnce(approved = false, reason = "Denied by user") }
        }
        buttonRow.addView(denyButton)

        val allowButton = TextView(context).apply {
            setText(R.string.allow_once)
            minHeight = dp(48)
            contentDescription = "Allow action once"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#080A0F"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#FBBF24"), Color.parseColor("#F59E0B")),
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f * density
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { resolveOnce(approved = true, reason = "Approved once by user") }
        }
        buttonRow.addView(allowButton)

        card.addView(buttonRow)
        addView(card)

        startCountdown()
    }

    fun cancelAsDenied(reason: String) {
        resolveOnce(approved = false, reason = reason)
    }

    private fun startCountdown() {
        timer = object : CountDownTimer(timeoutMs.coerceAtLeast(1000L), 50L) {
            override fun onTick(millisUntilFinished: Long) {
                val secsLeft = ceil(millisUntilFinished / 1000.0).toInt().coerceAtLeast(1)
                countdownChip.text = context.getString(R.string.seconds_remaining, secsLeft)
                progressBar.progress = millisUntilFinished.toInt().coerceIn(0, progressBar.max)
            }

            override fun onFinish() {
                countdownChip.text = context.getString(R.string.seconds_remaining, 0)
                progressBar.progress = 0
                resolveOnce(approved = false, reason = "Timed out after ${timeoutMs / 1000L}s (fail-closed)")
            }
        }.start()
    }

    private fun resolveOnce(approved: Boolean, reason: String) {
        if (resolved) return
        resolved = true
        timer?.cancel()
        timer = null
        onDecision(approved, reason)
    }

    override fun onDetachedFromWindow() {
        timer?.cancel()
        timer = null
        if (!resolved) {
            resolved = true
            onDecision(false, "Modal detached (fail-closed)")
        }
        super.onDetachedFromWindow()
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    /**
     * Custom chamfered/beveled Glass Surface frame with subtle diagonal scale texture,
     * Molten Amber border (#F59E0B), soft outer amber halo, and corner armor ticks.
     */
    private class ChamferedSafetyCard(context: Context) : LinearLayout(context) {
        private val density = context.resources.displayMetrics.density
        private val chamferPath = Path()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#10131B")
        }
        private val texturePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.9f * density
            color = Color.argb(26, 245, 158, 11)
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f * density
            color = Color.argb(58, 245, 158, 11)
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.8f * density
            color = Color.parseColor("#F59E0B")
        }
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
            strokeCap = Paint.Cap.ROUND
            color = Color.parseColor("#FBBF24")
        }

        init {
            setWillNotDraw(false)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val inset = 3f * density
            val cut = 18f * density
            chamferPath.reset()
            chamferPath.moveTo(inset + cut, inset)
            chamferPath.lineTo(w - inset - cut, inset)
            chamferPath.lineTo(w - inset, inset + cut)
            chamferPath.lineTo(w - inset, h - inset - cut)
            chamferPath.lineTo(w - inset - cut, h - inset)
            chamferPath.lineTo(inset + cut, h - inset)
            chamferPath.lineTo(inset, h - inset - cut)
            chamferPath.lineTo(inset, inset + cut)
            chamferPath.close()

            canvas.drawPath(chamferPath, fillPaint)

            // Subtle diagonal dragon-scale mesh clipped inside card.
            canvas.save()
            canvas.clipPath(chamferPath)
            val step = 18f * density
            var x = -h
            while (x < w + h) {
                canvas.drawLine(x, 0f, x + h, h, texturePaint)
                canvas.drawLine(x, h, x + h, 0f, texturePaint)
                x += step
            }
            canvas.restore()

            canvas.drawPath(chamferPath, glowPaint)
            canvas.drawPath(chamferPath, borderPaint)

            // Highlighted beveled corner armor accents.
            val t = 22f * density
            // Top-left
            canvas.drawLine(inset, inset + cut, inset + cut, inset, tickPaint)
            canvas.drawLine(inset + cut, inset, inset + cut + t, inset, tickPaint)
            // Top-right
            canvas.drawLine(w - inset - cut, inset, w - inset, inset + cut, tickPaint)
            canvas.drawLine(w - inset - cut - t, inset, w - inset - cut, inset, tickPaint)
            // Bottom-left
            canvas.drawLine(inset, h - inset - cut, inset + cut, h - inset, tickPaint)
            canvas.drawLine(inset + cut, h - inset, inset + cut + t, h - inset, tickPaint)
            // Bottom-right
            canvas.drawLine(w - inset, h - inset - cut, w - inset - cut, h - inset, tickPaint)
            canvas.drawLine(w - inset - cut - t, h - inset, w - inset - cut, h - inset, tickPaint)
            super.onDraw(canvas)
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5000L
    }
}
