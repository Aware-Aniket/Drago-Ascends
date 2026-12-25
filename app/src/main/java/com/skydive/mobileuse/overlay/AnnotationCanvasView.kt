package com.skydive.mobileuse.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.view.WindowInsets
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import com.skydive.mobileuse.accessibility.CoordinateMapper
import com.skydive.mobileuse.capture.NormalizedRect

/**
 * Window 1: Full-screen transparent, non-touchable, non-focusable canvas for visual guidance.
 * Coordinates are supplied in normalized 0..1000 space aligned with [CoordinateMapper].
 */
class AnnotationCanvasView(
    context: Context,
    private val onStateChanged: (activeCount: Int, captionVisible: Boolean) -> Unit = { _, _ -> },
) : View(context) {

    private data class CircleItem(
        val id: Int,
        val normX: Float,
        val normY: Float,
        val radiusNorm: Float,
        val label: String?,
        val colorArgb: Int,
    )

    private data class ArrowItem(
        val id: Int,
        val startNormX: Float,
        val startNormY: Float,
        val endNormX: Float,
        val endNormY: Float,
        val label: String?,
        val colorArgb: Int,
    )

    private data class RippleItem(
        val id: Int,
        val normX: Float,
        val normY: Float,
        val colorArgb: Int,
        var progress: Float = 0f,
    )

    private data class CaptionItem(
        val text: String,
        val position: CaptionPosition,
        var alpha: Float = 1f,
    )

    private data class GhostCursorState(
        val start: CursorPoint,
        val control: CursorPoint,
        val end: CursorPoint,
        var progress: Float = 0f,
    )

    private val density = context.resources.displayMetrics.density
    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, context.resources.displayMetrics)

    private var nextId = 1
    private val circles = mutableListOf<CircleItem>()
    private val arrows = mutableListOf<ArrowItem>()
    private val ripples = mutableListOf<RippleItem>()
    private val activeAnimators = mutableListOf<ValueAnimator>()
    private val scheduledRunnables = mutableMapOf<Int, Runnable>()
    private var caption: CaptionItem? = null
    private var captionClearRunnable: Runnable? = null
    private var captionFadeAnimator: ValueAnimator? = null
    private var ghostCursor: GhostCursorState? = null
    private var ghostCursorAnimator: ValueAnimator? = null
    private var ghostCursorBoundsCallback: ((NormalizedRect?) -> Unit)? = null
    private var lastReportedCursorRect: NormalizedRect? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(170, 0, 0, 0)
    }
    private val chipBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(230, 18, 22, 28)
    }
    private val labelTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sp(13f)
        isFakeBoldText = true
    }
    private val captionTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sp(14f)
        isFakeBoldText = false
    }
    private val arrowPath = Path()
    private val tempRect = RectF()

    init {
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
        setWillNotDraw(false)
    }

    fun showCircle(
        normX: Float,
        normY: Float,
        radiusNorm: Float = 52f,
        label: String? = null,
        colorArgb: Int = DEFAULT_ACCENT_COLOR,
        durationMs: Long = 2400L,
    ) {
        val id = nextId++
        circles += CircleItem(
            id = id,
            normX = normX,
            normY = normY,
            radiusNorm = radiusNorm.coerceIn(12f, 250f),
            label = label?.trim()?.takeIf { it.isNotEmpty() },
            colorArgb = colorArgb,
        )
        scheduleAutoRemove(id, durationMs) { circles.removeAll { it.id == id } }
        notifyAndInvalidate()
    }

    fun showArrow(
        startNormX: Float,
        startNormY: Float,
        endNormX: Float,
        endNormY: Float,
        label: String? = null,
        colorArgb: Int = DEFAULT_ACCENT_COLOR,
        durationMs: Long = 2400L,
    ) {
        val id = nextId++
        arrows += ArrowItem(
            id = id,
            startNormX = startNormX,
            startNormY = startNormY,
            endNormX = endNormX,
            endNormY = endNormY,
            label = label?.trim()?.takeIf { it.isNotEmpty() },
            colorArgb = colorArgb,
        )
        scheduleAutoRemove(id, durationMs) { arrows.removeAll { it.id == id } }
        notifyAndInvalidate()
    }

    fun showTapRipple(
        normX: Float,
        normY: Float,
        colorArgb: Int = DEFAULT_RIPPLE_COLOR,
        durationMs: Long = DEFAULT_RIPPLE_DURATION_MS,
    ) {
        val id = nextId++
        val item = RippleItem(id = id, normX = normX, normY = normY, colorArgb = colorArgb)
        ripples += item

        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs.coerceIn(200L, 2000L)
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                item.progress = anim.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    activeAnimators.remove(animation)
                    ripples.removeAll { it.id == id }
                    notifyAndInvalidate()
                }

                override fun onAnimationCancel(animation: Animator) {
                    activeAnimators.remove(animation)
                    ripples.removeAll { it.id == id }
                }
            })
        }
        activeAnimators += animator
        animator.start()
        notifyAndInvalidate()
    }

    fun showCaptionBanner(
        text: String,
        position: CaptionPosition = CaptionPosition.BOTTOM,
        durationMs: Long = 2600L,
    ) {
        captionClearRunnable?.let { removeCallbacks(it) }
        captionFadeAnimator?.cancel()
        captionFadeAnimator = null
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            caption = null
            notifyAndInvalidate()
            return
        }
        val item = CaptionItem(text = trimmed, position = position, alpha = 1f)
        caption = item
        val totalMs = durationMs.coerceAtLeast(600L)
        val fadeMs = 260L.coerceAtMost(totalMs / 2L)
        val runnable = Runnable {
            captionClearRunnable = null
            val active = caption ?: return@Runnable
            val fadeAnim = ValueAnimator.ofFloat(active.alpha, 0f).apply {
                duration = fadeMs
                addUpdateListener { anim ->
                    active.alpha = anim.animatedValue as Float
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (captionFadeAnimator === animation) captionFadeAnimator = null
                        if (caption === active) caption = null
                        notifyAndInvalidate()
                    }
                })
            }
            captionFadeAnimator = fadeAnim
            fadeAnim.start()
        }
        captionClearRunnable = runnable
        postDelayed(runnable, (totalMs - fadeMs).coerceAtLeast(250L))
        notifyAndInvalidate()
    }

    fun animateGhostCursor(
        startNormX: Float,
        startNormY: Float,
        endNormX: Float,
        endNormY: Float,
        durationMs: Long,
        onBoundsUpdated: (NormalizedRect?) -> Unit = {},
        onComplete: () -> Unit = {},
    ) {
        ghostCursorAnimator?.cancel()
        ghostCursorAnimator = null
        val start = CursorPoint(startNormX.coerceIn(0f, 1000f), startNormY.coerceIn(0f, 1000f))
        val end = CursorPoint(endNormX.coerceIn(0f, 1000f), endNormY.coerceIn(0f, 1000f))
        val control = BezierCursorMath.computeControlPoint(start, end)
        val state = GhostCursorState(start = start, control = control, end = end, progress = 0f)
        ghostCursor = state
        ghostCursorBoundsCallback = onBoundsUpdated
        reportCursorBounds(start.x, start.y)

        val safeDuration = durationMs.coerceIn(20L, 1000L)
        var completed = false
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = safeDuration
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                state.progress = t
                val pt = BezierCursorMath.evaluateQuadraticBezier(start, control, end, t)
                reportCursorBounds(pt.x, pt.y)
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (ghostCursorAnimator === animation) ghostCursorAnimator = null
                    if (ghostCursor === state) ghostCursor = null
                    lastReportedCursorRect = null
                    ghostCursorBoundsCallback?.invoke(null)
                    ghostCursorBoundsCallback = null
                    notifyAndInvalidate()
                    if (!completed) {
                        completed = true
                        onComplete()
                    }
                }

                override fun onAnimationCancel(animation: Animator) {
                    if (ghostCursorAnimator === animation) ghostCursorAnimator = null
                    if (ghostCursor === state) ghostCursor = null
                    lastReportedCursorRect = null
                    ghostCursorBoundsCallback?.invoke(null)
                    ghostCursorBoundsCallback = null
                    if (!completed) {
                        completed = true
                        onComplete()
                    }
                }
            })
        }
        ghostCursorAnimator = animator
        animator.start()
        notifyAndInvalidate()
    }

    private fun reportCursorBounds(centerNormX: Float, centerNormY: Float) {
        val next = BezierCursorMath.computeCursorExclusionRect(centerNormX, centerNormY)
        val prev = lastReportedCursorRect
        if (prev == null ||
            kotlin.math.abs(next.left - prev.left) >= 8f ||
            kotlin.math.abs(next.top - prev.top) >= 8f
        ) {
            lastReportedCursorRect = next
            ghostCursorBoundsCallback?.invoke(next)
        }
    }

    fun clearAnnotations() {
        val animCopy = activeAnimators.toList()
        activeAnimators.clear()
        animCopy.forEach { it.cancel() }

        ghostCursorAnimator?.cancel()
        ghostCursorAnimator = null
        ghostCursor = null
        lastReportedCursorRect = null
        ghostCursorBoundsCallback?.invoke(null)
        ghostCursorBoundsCallback = null

        scheduledRunnables.values.forEach { removeCallbacks(it) }
        scheduledRunnables.clear()

        captionClearRunnable?.let { removeCallbacks(it) }
        captionClearRunnable = null
        captionFadeAnimator?.cancel()
        captionFadeAnimator = null

        circles.clear()
        arrows.clear()
        ripples.clear()
        caption = null
        notifyAndInvalidate()
    }

    override fun onDetachedFromWindow() {
        clearAnnotations()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        circles.forEach { drawCircleItem(canvas, it, w, h) }
        arrows.forEach { drawArrowItem(canvas, it, w, h) }
        ripples.forEach { drawRippleItem(canvas, it, w, h) }
        ghostCursor?.let { drawGhostCursor(canvas, it, w, h) }
        caption?.let { drawCaption(canvas, it, w, h) }
    }

    private fun drawCircleItem(canvas: Canvas, item: CircleItem, w: Int, h: Int) {
        val cx = CoordinateMapper.denormalizeX(item.normX, w)
        val cy = CoordinateMapper.denormalizeY(item.normY, h)
        val radiusPx = ((item.radiusNorm / 1000f) * w.coerceAtMost(h).toFloat()).coerceAtLeast(18f * density)

        fillPaint.color = withAlpha(item.colorArgb, 42)
        canvas.drawCircle(cx, cy, radiusPx, fillPaint)

        haloPaint.color = Color.argb(170, 0, 0, 0)
        haloPaint.strokeWidth = 6f * density
        canvas.drawCircle(cx, cy, radiusPx, haloPaint)

        strokePaint.color = item.colorArgb
        strokePaint.strokeWidth = 3.2f * density
        canvas.drawCircle(cx, cy, radiusPx, strokePaint)

        item.label?.let { label ->
            val preferredY = cy - radiusPx - 14f * density
            val labelCenterY = if (preferredY < 48f * density) cy + radiusPx + 18f * density else preferredY
            drawLabelChip(canvas, label, cx, labelCenterY, w)
        }
    }

    private fun drawArrowItem(canvas: Canvas, item: ArrowItem, w: Int, h: Int) {
        val sx = CoordinateMapper.denormalizeX(item.startNormX, w)
        val sy = CoordinateMapper.denormalizeY(item.startNormY, h)
        val ex = CoordinateMapper.denormalizeX(item.endNormX, w)
        val ey = CoordinateMapper.denormalizeY(item.endNormY, h)

        val headLen = 18f * density
        val head = OverlayGeometry.computeArrowHead(sx, sy, ex, ey, headLen)

        haloPaint.color = Color.argb(170, 0, 0, 0)
        haloPaint.strokeWidth = 7f * density
        canvas.drawLine(sx, sy, ex, ey, haloPaint)
        strokePaint.color = item.colorArgb
        strokePaint.strokeWidth = 4f * density
        canvas.drawLine(sx, sy, ex, ey, strokePaint)

        // Start dot anchor
        fillPaint.color = item.colorArgb
        canvas.drawCircle(sx, sy, 5f * density, fillPaint)

        if (head != null) {
            arrowPath.reset()
            arrowPath.moveTo(ex, ey)
            arrowPath.lineTo(head.leftX, head.leftY)
            arrowPath.lineTo(head.rightX, head.rightY)
            arrowPath.close()
            fillPaint.color = item.colorArgb
            canvas.drawPath(arrowPath, fillPaint)
            haloPaint.strokeWidth = 2f * density
            canvas.drawPath(arrowPath, haloPaint)
        }

        item.label?.let { label ->
            val midX = (sx + ex) / 2f
            val midY = (sy + ey) / 2f - 18f * density
            drawLabelChip(canvas, label, midX, midY, w)
        }
    }

    private fun drawRippleItem(canvas: Canvas, item: RippleItem, w: Int, h: Int) {
        val cx = CoordinateMapper.denormalizeX(item.normX, w)
        val cy = CoordinateMapper.denormalizeY(item.normY, h)
        val p = item.progress.coerceIn(0f, 1f)
        val alpha = ((1f - p) * 255f).toInt().coerceIn(0, 255)
        val outerRadius = (14f + 42f * p) * density

        // Soft tinted interior pulse.
        fillPaint.color = withAlpha(item.colorArgb, (alpha * 0.26f).toInt())
        canvas.drawCircle(cx, cy, outerRadius, fillPaint)

        // Subtle dark halo for high contrast on both light and dark apps.
        haloPaint.color = Color.argb((alpha * 0.55f).toInt(), 0, 0, 0)
        haloPaint.strokeWidth = (6.8f - 2.2f * p) * density
        canvas.drawCircle(cx, cy, outerRadius, haloPaint)

        // Bright expanding cyan/emerald outer ring.
        strokePaint.color = withAlpha(item.colorArgb, alpha)
        strokePaint.strokeWidth = (4.2f - 1.8f * p) * density
        canvas.drawCircle(cx, cy, outerRadius, strokePaint)

        // Bright fading center dot with subtle dark rim.
        val innerAlpha = ((1f - p * 1.15f).coerceIn(0f, 1f) * 245f).toInt()
        val dotRadius = (7.2f - 3f * p) * density
        fillPaint.color = Color.argb((innerAlpha * 0.5f).toInt(), 0, 0, 0)
        canvas.drawCircle(cx, cy, dotRadius + 1.8f * density, fillPaint)
        fillPaint.color = withAlpha(Color.WHITE, innerAlpha)
        canvas.drawCircle(cx, cy, dotRadius, fillPaint)
    }

    private fun drawGhostCursor(canvas: Canvas, state: GhostCursorState, w: Int, h: Int) {
        val t = state.progress.coerceIn(0f, 1f)
        val cur = BezierCursorMath.evaluateQuadraticBezier(state.start, state.control, state.end, t)
        val cx = CoordinateMapper.denormalizeX(cur.x, w)
        val cy = CoordinateMapper.denormalizeY(cur.y, h)

        // Subtle trailing curve segment showing direction of travel.
        val tailStart = (t - 0.28f).coerceAtLeast(0f)
        if (t > tailStart + 0.01f) {
            arrowPath.reset()
            val steps = 8
            for (i in 0..steps) {
                val st = tailStart + (t - tailStart) * (i.toFloat() / steps.toFloat())
                val pt = BezierCursorMath.evaluateQuadraticBezier(state.start, state.control, state.end, st)
                val px = CoordinateMapper.denormalizeX(pt.x, w)
                val py = CoordinateMapper.denormalizeY(pt.y, h)
                if (i == 0) arrowPath.moveTo(px, py) else arrowPath.lineTo(px, py)
            }
            haloPaint.color = Color.argb(95, 0, 0, 0)
            haloPaint.strokeWidth = 6f * density
            canvas.drawPath(arrowPath, haloPaint)
            strokePaint.color = Color.argb(150, 56, 189, 248)
            strokePaint.strokeWidth = 3f * density
            canvas.drawPath(arrowPath, strokePaint)
        }

        // Translucent glowing halo + dark rim + bright white pointer core.
        fillPaint.color = Color.argb(72, 56, 189, 248)
        canvas.drawCircle(cx, cy, 20f * density, fillPaint)

        haloPaint.color = Color.argb(165, 0, 0, 0)
        haloPaint.strokeWidth = 3.5f * density
        canvas.drawCircle(cx, cy, 12f * density, haloPaint)

        strokePaint.color = Color.argb(235, 52, 211, 153)
        strokePaint.strokeWidth = 2.4f * density
        canvas.drawCircle(cx, cy, 12f * density, strokePaint)

        fillPaint.color = Color.argb(245, 255, 255, 255)
        canvas.drawCircle(cx, cy, 5.2f * density, fillPaint)
    }

    private fun drawLabelChip(canvas: Canvas, text: String, centerX: Float, centerY: Float, canvasWidth: Int) {
        val padH = 10f * density
        val padV = 5f * density
        val textWidth = labelTextPaint.measureText(text)
        val fm = labelTextPaint.fontMetrics
        val chipW = textWidth + padH * 2f
        val chipH = (fm.descent - fm.ascent) + padV * 2f
        val left = (centerX - chipW / 2f).coerceIn(8f * density, (canvasWidth - chipW - 8f * density).coerceAtLeast(8f * density))
        val top = (centerY - chipH / 2f).coerceAtLeast(8f * density)
        tempRect.set(left, top, left + chipW, top + chipH)

        chipBgPaint.color = Color.argb(232, 16, 22, 30)
        canvas.drawRoundRect(tempRect, 999f, 999f, chipBgPaint)
        strokePaint.color = Color.argb(90, 255, 255, 255)
        strokePaint.strokeWidth = 1f * density
        canvas.drawRoundRect(tempRect, 999f, 999f, strokePaint)

        val baseline = top + padV - fm.ascent
        canvas.drawText(text, left + padH, baseline, labelTextPaint)
    }

    private fun drawCaption(canvas: Canvas, item: CaptionItem, w: Int, h: Int) {
        val insets = rootWindowInsets?.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        val topInset = insets?.top ?: (28f * density).toInt()
        val bottomInset = insets?.bottom ?: (24f * density).toInt()

        val outerMargin = (18f * density).toInt()
        val padH = (16f * density).toInt()
        val padV = (9f * density).toInt()
        val maxTextWidth = (w - outerMargin * 2 - padH * 2).coerceAtLeast(100)

        val a = item.alpha.coerceIn(0f, 1f)
        captionTextPaint.alpha = (255 * a).toInt()

        val layout = StaticLayout.Builder
            .obtain(item.text, 0, item.text.length, captionTextPaint, maxTextWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

        val boxW = (layout.width + padH * 2).coerceAtMost(w - outerMargin * 2)
        val boxH = layout.height + padV * 2
        val left = (w - boxW) / 2f
        val top = when (item.position) {
            CaptionPosition.TOP -> topInset + 14f * density
            CaptionPosition.BOTTOM -> h - bottomInset - boxH - 20f * density
        }
        val corner = if (layout.lineCount <= 1) 999f else 20f * density
        tempRect.set(left, top, left + boxW, top + boxH)

        chipBgPaint.color = Color.argb((228 * a).toInt(), 15, 23, 42)
        canvas.drawRoundRect(tempRect, corner, corner, chipBgPaint)
        strokePaint.color = Color.argb((125 * a).toInt(), 56, 189, 248)
        strokePaint.strokeWidth = 1.2f * density
        canvas.drawRoundRect(tempRect, corner, corner, strokePaint)

        canvas.save()
        canvas.translate(left + padH, top + padV)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun scheduleAutoRemove(id: Int, durationMs: Long, removeBlock: () -> Unit) {
        val runnable = Runnable {
            scheduledRunnables.remove(id)
            removeBlock()
            notifyAndInvalidate()
        }
        scheduledRunnables[id] = runnable
        postDelayed(runnable, durationMs.coerceAtLeast(250L))
    }

    private fun notifyAndInvalidate() {
        val activeCount = circles.size + arrows.size + ripples.size
        onStateChanged(activeCount, caption != null)
        invalidate()
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    companion object {
        const val DEFAULT_ACCENT_COLOR = 0xFF38BDF8.toInt()
        const val DEFAULT_RIPPLE_COLOR = 0xFF34D399.toInt()
        const val DEFAULT_RIPPLE_DURATION_MS = 600L
        const val DEFAULT_CIRCLE_DURATION_MS = 3500L
    }
}
