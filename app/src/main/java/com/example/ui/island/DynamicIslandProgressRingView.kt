package com.example.ui.island

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * Circular live progress arc used by Dynamic Island timers and Bluetooth device battery alerts.
 */
class DynamicIslandProgressRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF383A40.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF97316.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcBounds = RectF()
    private var displayedProgress = 0.75f
    private var targetProgress = 0.75f
    private var strokeFraction = 0.12f
    private var animator: ValueAnimator? = null

    fun configure(
        progress: Float,
        accentColor: Int,
        trackColor: Int = 0xFF383A40.toInt(),
        animate: Boolean = true
    ) {
        val clamped = progress.coerceIn(0f, 1f)
        progressPaint.color = accentColor
        trackPaint.color = trackColor
        if (!animate) {
            animator?.cancel()
            targetProgress = clamped
            displayedProgress = clamped
            invalidate()
            return
        }
        if (kotlin.math.abs(targetProgress - clamped) < 0.002f) {
            invalidate()
            return
        }
        targetProgress = clamped
        animator?.cancel()
        animator = ValueAnimator.ofFloat(displayedProgress, clamped).apply {
            duration = 280L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                displayedProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return

        val strokeW = (size * strokeFraction).coerceIn(2.5f * resources.displayMetrics.density, 5.5f * resources.displayMetrics.density)
        trackPaint.strokeWidth = strokeW
        progressPaint.strokeWidth = strokeW

        val halfStroke = strokeW * 0.5f
        val left = (width - size) * 0.5f + halfStroke
        val top = (height - size) * 0.5f + halfStroke
        val right = left + size - strokeW
        val bottom = top + size - strokeW
        arcBounds.set(left, top, right, bottom)

        canvas.drawOval(arcBounds, trackPaint)
        canvas.drawArc(arcBounds, -90f, 360f * displayedProgress, false, progressPaint)
    }
}
