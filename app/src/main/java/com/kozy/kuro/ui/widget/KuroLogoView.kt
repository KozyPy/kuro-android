package com.kozy.kuro.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.min

/**
 * The Kuro mark: a camera-shutter style ring with a gap + dot, wrapped around a K.
 * Drawn on a 108x108 viewport so it matches `ic_launcher_foreground` and `ic_logo_mark`.
 */
class KuroLogoView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /** 0 = empty ring, 1 = fully drawn mark. */
    var progress: Float = 1f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    private val ink = Color.parseColor("#F5F5F4")

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        style = Paint.Style.FILL
    }

    private val oval = RectF()
    private var animator: ValueAnimator? = null

    /** Animates the mark in (ring draws, K fades in, dot pulses). */
    fun playIntro(durationMs: Long = 900L) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = durationMs
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { progress = it.animatedValue as Float }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val size = min(w, h)
        val s = size / 108f
        val cx = w / 2f
        val cy = h / 2f
        val p = progress

        // Ring arc: centre (54,54), r=30, gap at 3 o'clock (18° each side).
        stroke.strokeWidth = 7f * s
        val r = 30f * s
        oval.set(cx - r, cy - r, cx + r, cy + r)
        val ringProgress = (p / 0.72f).coerceIn(0f, 1f)
        canvas.drawArc(oval, 18f, 324f * ringProgress, false, stroke)

        // K strokes fade in once the ring is mostly done.
        val kAlpha = ((p - 0.42f) / 0.36f).coerceIn(0f, 1f)
        if (kAlpha > 0f) {
            stroke.strokeWidth = 6.2f * s
            stroke.alpha = (255 * kAlpha).toInt()
            fun x(v: Float) = cx + (v - 54f) * s
            fun y(v: Float) = cy + (v - 54f) * s
            canvas.drawLine(x(45f), y(37f), x(45f), y(71f), stroke)
            canvas.drawLine(x(48f), y(54f), x(64f), y(38f), stroke)
            canvas.drawLine(x(48f), y(54f), x(64f), y(70f), stroke)
            stroke.alpha = 255

            // Dot in the ring gap.
            dot.alpha = (255 * kAlpha).toInt()
            canvas.drawCircle(x(78.5f), y(54f), 2.8f * s, dot)
            dot.alpha = 255
        }
    }
}
