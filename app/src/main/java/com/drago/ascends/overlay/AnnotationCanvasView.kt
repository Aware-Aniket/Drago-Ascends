package com.drago.ascends.overlay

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
import android.view.animation.DecelerateInterpolator
import com.drago.ascends.accessibility.CoordinateMapper
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Window 1: Full-screen transparent, non-touchable, non-focusable canvas for Drago visual guidance.
 * - Target highlights: rounded Astral Cyan (#22D3EE) glow outline with compact top pill.
 * - Tap ripples: concentric Emerald Act (#34D399) glowing pulse ripples (NO ghost cursor!).
 * - Guidance arrows: smooth curved cyan bezier arc from glowing amber origin dot to arrowhead.
 * - Captions: translucent Obsidian glass pill (#10131B) with crisp hairline rim.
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

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        color = Color.argb(236, 16, 19, 27) // GlassSurface #10131B
    }
    private val labelTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22D3EE")
        textSize = sp(12.5f)
        isFakeBoldText = true
    }
    private val captionTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textSize = sp(13.5f)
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
        durationMs: Long = DEFAULT_CIRCLE_DURATION_MS,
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

    fun clearAnnotations() {
        val animCopy = activeAnimators.toList()
        activeAnimators.clear()
        animCopy.forEach { it.cancel() }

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

        circles.forEach { drawTargetHighlight(canvas, it, w, h) }
        arrows.forEach { drawCurvedArrow(canvas, it, w, h) }
        ripples.forEach { drawRippleItem(canvas, it, w, h) }
        caption?.let { drawCaption(canvas, it, w, h) }
    }

    private fun drawTargetHighlight(canvas: Canvas, item: CircleItem, w: Int, h: Int) {
        val cx = CoordinateMapper.denormalizeX(item.normX, w)
        val cy = CoordinateMapper.denormalizeY(item.normY, h)
        val radiusPx = ((item.radiusNorm / 1000f) * w.coerceAtMost(h).toFloat()).coerceAtLeast(22f * density)

        val halfW = (radiusPx * 1.35f).coerceAtMost(w * 0.45f)
        val halfH = (radiusPx * 0.72f).coerceAtLeast(24f * density)
        tempRect.set(
            (cx - halfW).coerceAtLeast(10f * density),
            (cy - halfH).coerceAtLeast(10f * density),
            (cx + halfW).coerceAtMost(w - 10f * density),
            (cy + halfH).coerceAtMost(h - 10f * density),
        )
        val corner = 14f * density

        // Subtle cyan interior wash.
        fillPaint.color = withAlpha(item.colorArgb, 28)
        canvas.drawRoundRect(tempRect, corner, corner, fillPaint)

        // Soft outer glow layers (keeps zero blur software-layer overhead).
        glowPaint.color = withAlpha(item.colorArgb, 55)
        glowPaint.strokeWidth = 9f * density
        canvas.drawRoundRect(tempRect, corner, corner, glowPaint)

        glowPaint.color = withAlpha(item.colorArgb, 95)
        glowPaint.strokeWidth = 5f * density
        canvas.drawRoundRect(tempRect, corner, corner, glowPaint)

        // Crisp Astral Cyan border.
        strokePaint.color = item.colorArgb
        strokePaint.strokeWidth = 2.4f * density
        canvas.drawRoundRect(tempRect, corner, corner, strokePaint)

        // Compact top label pill ("● Tap Wi-Fi").
        item.label?.let { label ->
            val preferredY = tempRect.top - 14f * density
            val labelCenterY = if (preferredY < 48f * density) tempRect.bottom + 18f * density else preferredY
            drawLabelChip(canvas, label, cx, labelCenterY, w, item.colorArgb)
        }
    }

    private fun drawCurvedArrow(canvas: Canvas, item: ArrowItem, w: Int, h: Int) {
        val sx = CoordinateMapper.denormalizeX(item.startNormX, w)
        val sy = CoordinateMapper.denormalizeY(item.startNormY, h)
        val ex = CoordinateMapper.denormalizeX(item.endNormX, w)
        val ey = CoordinateMapper.denormalizeY(item.endNormY, h)

        val dx = ex - sx
        val dy = ey - sy
        val dist = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
        // Smooth quadratic bend bowing perpendicular to the segment.
        val perpX = -dy / dist
        val perpY = dx / dist
        val bend = (dist * 0.24f).coerceIn(24f * density, 96f * density)
        val ctrlX = (sx + ex) / 2f + perpX * bend
        val ctrlY = (sy + ey) / 2f + perpY * bend

        arrowPath.reset()
        arrowPath.moveTo(sx, sy)
        arrowPath.quadTo(ctrlX, ctrlY, ex, ey)

        // Soft glow under the bezier arc.
        glowPaint.color = withAlpha(item.colorArgb, 60)
        glowPaint.strokeWidth = 9f * density
        canvas.drawPath(arrowPath, glowPaint)

        haloPaint.color = Color.argb(135, 0, 0, 0)
        haloPaint.strokeWidth = 5.5f * density
        canvas.drawPath(arrowPath, haloPaint)

        strokePaint.color = item.colorArgb
        strokePaint.strokeWidth = 3.2f * density
        canvas.drawPath(arrowPath, strokePaint)

        // Glowing Molten Amber origin dot (#F59E0B).
        fillPaint.color = Color.argb(75, 245, 158, 11)
        canvas.drawCircle(sx, sy, 11f * density, fillPaint)
        fillPaint.color = AMBER_ORIGIN_COLOR
        canvas.drawCircle(sx, sy, 5.5f * density, fillPaint)

        // Tangent arrowhead aligned to the end of the quadratic bezier curve.
        val angle = atan2(ey - ctrlY, ex - ctrlX)
        val headLen = 14f * density
        val spread = 0.58f
        val leftX = ex - headLen * cos(angle - spread)
        val leftY = ey - headLen * sin(angle - spread)
        val rightX = ex - headLen * cos(angle + spread)
        val rightY = ey - headLen * sin(angle + spread)

        arrowPath.reset()
        arrowPath.moveTo(leftX, leftY)
        arrowPath.lineTo(ex, ey)
        arrowPath.lineTo(rightX, rightY)
        strokePaint.color = item.colorArgb
        strokePaint.strokeWidth = 3.4f * density
        canvas.drawPath(arrowPath, strokePaint)

        item.label?.let { label ->
            val midX = 0.25f * sx + 0.5f * ctrlX + 0.25f * ex
            val midY = 0.25f * sy + 0.5f * ctrlY + 0.25f * ey - 18f * density
            drawLabelChip(canvas, label, midX, midY, w, item.colorArgb)
        }
    }

    private fun drawRippleItem(canvas: Canvas, item: RippleItem, w: Int, h: Int) {
        val cx = CoordinateMapper.denormalizeX(item.normX, w)
        val cy = CoordinateMapper.denormalizeY(item.normY, h)
        val p = item.progress.coerceIn(0f, 1f)
        val alpha = ((1f - p) * 255f).toInt().coerceIn(0, 255)
        val outerRadius = (14f + 42f * p) * density
        val midRadius = (10f + 24f * p) * density

        // Concentric glowing Emerald Act (#34D399) ripple rings.
        fillPaint.color = withAlpha(item.colorArgb, (alpha * 0.24f).toInt())
        canvas.drawCircle(cx, cy, outerRadius, fillPaint)

        haloPaint.color = Color.argb((alpha * 0.45f).toInt(), 0, 0, 0)
        haloPaint.strokeWidth = (5.5f - 1.8f * p) * density
        canvas.drawCircle(cx, cy, outerRadius, haloPaint)

        strokePaint.color = withAlpha(item.colorArgb, alpha)
        strokePaint.strokeWidth = (3.6f - 1.6f * p) * density
        canvas.drawCircle(cx, cy, outerRadius, strokePaint)

        strokePaint.color = withAlpha(item.colorArgb, (alpha * 0.8f).toInt())
        strokePaint.strokeWidth = (2.6f - 1.2f * p) * density
        canvas.drawCircle(cx, cy, midRadius, strokePaint)

        // Bright fading center dot.
        val innerAlpha = ((1f - p * 1.15f).coerceIn(0f, 1f) * 250f).toInt()
        val dotRadius = (6.8f - 2.6f * p) * density
        fillPaint.color = Color.argb((innerAlpha * 0.45f).toInt(), 0, 0, 0)
        canvas.drawCircle(cx, cy, dotRadius + 1.8f * density, fillPaint)
        fillPaint.color = withAlpha(Color.WHITE, innerAlpha)
        canvas.drawCircle(cx, cy, dotRadius, fillPaint)
    }

    private fun drawLabelChip(
        canvas: Canvas,
        text: String,
        centerX: Float,
        centerY: Float,
        canvasWidth: Int,
        dotColor: Int,
    ) {
        val padH = 11f * density
        val padV = 5f * density
        val dotSpace = 12f * density
        val textWidth = labelTextPaint.measureText(text)
        val fm = labelTextPaint.fontMetrics
        val chipW = textWidth + dotSpace + padH * 2f
        val chipH = (fm.descent - fm.ascent) + padV * 2f
        val left = (centerX - chipW / 2f).coerceIn(
            8f * density,
            (canvasWidth - chipW - 8f * density).coerceAtLeast(8f * density),
        )
        val top = (centerY - chipH / 2f).coerceAtLeast(8f * density)
        tempRect.set(left, top, left + chipW, top + chipH)

        chipBgPaint.color = Color.argb(238, 16, 19, 27)
        canvas.drawRoundRect(tempRect, 999f, 999f, chipBgPaint)
        strokePaint.color = withAlpha(dotColor, 130)
        strokePaint.strokeWidth = 1.2f * density
        canvas.drawRoundRect(tempRect, 999f, 999f, strokePaint)

        // Leading glowing dot inside chip.
        fillPaint.color = dotColor
        canvas.drawCircle(left + padH + 3f * density, tempRect.centerY(), 3.2f * density, fillPaint)

        labelTextPaint.color = dotColor
        val baseline = top + padV - fm.ascent
        canvas.drawText(text, left + padH + dotSpace, baseline, labelTextPaint)
    }

    private fun drawCaption(canvas: Canvas, item: CaptionItem, w: Int, h: Int) {
        val insets = rootWindowInsets?.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        val topInset = insets?.top ?: (28f * density).toInt()
        val bottomInset = maxOf(insets?.bottom ?: 0, (36f * density).toInt())

        val outerMargin = (18f * density).toInt()
        val padH = (18f * density).toInt()
        val padV = (10f * density).toInt()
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
            CaptionPosition.BOTTOM -> h - bottomInset - boxH - 22f * density
        }
        val corner = if (layout.lineCount <= 1) 999f else 18f * density
        tempRect.set(left, top, left + boxW, top + boxH)

        chipBgPaint.color = Color.argb((232 * a).toInt(), 16, 19, 27)
        canvas.drawRoundRect(tempRect, corner, corner, chipBgPaint)
        strokePaint.color = Color.argb((170 * a).toInt(), 37, 43, 59) // HairlineRim #252B3B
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
        const val DEFAULT_ACCENT_COLOR = 0xFF22D3EE.toInt() // Astral Cyan
        const val DEFAULT_RIPPLE_COLOR = 0xFF34D399.toInt() // Emerald Act
        private const val AMBER_ORIGIN_COLOR = 0xFFF59E0B.toInt() // Molten Amber
        const val DEFAULT_RIPPLE_DURATION_MS = 600L
        const val DEFAULT_CIRCLE_DURATION_MS = 3500L
    }
}
