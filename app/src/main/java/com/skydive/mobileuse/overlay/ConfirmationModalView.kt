package com.skydive.mobileuse.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.CountDownTimer
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.skydive.mobileuse.core.model.RiskLevel
import com.skydive.mobileuse.core.model.SafetyDecision
import kotlin.math.ceil

/**
 * Fail-closed 5-second Amber Confirmation Modal rendered inside a trusted
 * TYPE_ACCESSIBILITY_OVERLAY window (FLAG_NOT_FOCUSABLE so Back/IME stay safe).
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
        setBackgroundColor(Color.argb(155, 0, 0, 0))
        setPadding(dp(20), dp(20), dp(20), dp(20))

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            elevation = 14f * density
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18f * density
                setColor(Color.parseColor("#1E1A11"))
                setStroke(dp(2), Color.parseColor("#F59E0B"))
            }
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

        val badgeColor = when (decision.riskLevel) {
            RiskLevel.HIGH -> "#DC2626"
            RiskLevel.MEDIUM -> "#D97706"
            RiskLevel.LOW -> "#0284C7"
        }
        val titleText = TextView(context).apply {
            text = "CONFIRM ACTION · ${decision.riskLevel.name}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(badgeColor))
            letterSpacing = 0.05f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(titleText)

        countdownChip = TextView(context).apply {
            val initialSec = ceil(timeoutMs / 1000.0).toInt().coerceAtLeast(1)
            text = "${initialSec}s"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#1E1A11"))
            setPadding(dp(10), dp(4), dp(10), dp(4))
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
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#F59E0B"))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(60, 245, 158, 11))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(6),
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(12)
            }
        }
        card.addView(progressBar)

        card.addView(
            TextView(context).apply {
                text = decision.summary
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            },
        )

        card.addView(
            TextView(context).apply {
                text = decision.reason
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(Color.parseColor("#FDE68A"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(6)
                    bottomMargin = dp(4)
                }
            },
        )

        card.addView(
            TextView(context).apply {
                text = "Defaults to DENY when timer reaches 0s or on Volume Down ×2."
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(Color.parseColor("#94A3B8"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = dp(14)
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
            text = "Deny (Safe)"
            contentDescription = "Deny action"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f * density
                setColor(Color.argb(40, 255, 255, 255))
                setStroke(dp(1), Color.argb(120, 255, 255, 255))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
            setOnClickListener { resolveOnce(approved = false, reason = "Denied by user") }
        }
        buttonRow.addView(denyButton)

        val allowButton = TextView(context).apply {
            text = "Allow Once"
            contentDescription = "Allow action once"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#1E1A11"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f * density
                setColor(Color.parseColor("#F59E0B"))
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
                countdownChip.text = "${secsLeft}s"
                progressBar.progress = millisUntilFinished.toInt().coerceIn(0, progressBar.max)
            }

            override fun onFinish() {
                countdownChip.text = "0s"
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

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5000L
    }
}
