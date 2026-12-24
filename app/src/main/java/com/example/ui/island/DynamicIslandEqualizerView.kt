package com.example.ui.island

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.sin

/**
 * 60/120 FPS Canvas equalizer bars for the Dynamic Island Music compact and expanded states.
 */
class DynamicIslandEqualizerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF22C55E.toInt()
        style = Paint.Style.FILL
    }
    private val rect = RectF()
    private var phase = 0f
    private var isPlaying = true
    private var animator: ValueAnimator? = null

    fun setBarColor(color: Int) {
        if (barPaint.color != color) {
            barPaint.color = color
            invalidate()
        }
    }

    fun setPlaying(playing: Boolean) {
        if (isPlaying == playing) return
        isPlaying = playing
        if (playing && isAttachedToWindow && visibility == VISIBLE) {
            startAnim()
        } else {
            stopAnim()
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isPlaying && visibility == VISIBLE) startAnim()
    }

    override fun onDetachedFromWindow() {
        stopAnim()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isPlaying && isAttachedToWindow) {
            startAnim()
        } else {
            stopAnim()
        }
    }

    private fun startAnim() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
            duration = 1100L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopAnim() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barCount = 4
        val gap = w * 0.12f
        val totalGaps = gap * (barCount - 1)
        val barWidth = ((w - totalGaps) / barCount).coerceAtLeast(2f)
        val corner = barWidth / 2f

        for (i in 0 until barCount) {
            val fraction = if (isPlaying) {
                val offset = i * 1.35f
                0.30f + 0.70f * ((sin((phase + offset).toDouble()).toFloat() + 1f) * 0.5f)
            } else {
                when (i) {
                    0 -> 0.34f
                    1 -> 0.58f
                    2 -> 0.42f
                    else -> 0.28f
                }
            }
            val barH = (h * fraction).coerceIn(barWidth, h)
            val left = i * (barWidth + gap)
            val top = h - barH
            rect.set(left, top, left + barWidth, h)
            canvas.drawRoundRect(rect, corner, corner, barPaint)
        }
    }
}
