package com.example.ui.island

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/**
 * Dual vertical precision tick ruler with red horizon needle and zoom text (0.5× / 1× / 2×)
 * matching the expanded Camera Recording Dynamic Island design.
 */
class DynamicIslandZoomRulerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x7AFFFFFF
        strokeCap = Paint.Cap.ROUND
    }
    private val activeRedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEF4444.toInt()
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private var zoomText = "1×"

    fun setZoomLabel(label: String) {
        if (zoomText != label) {
            zoomText = label
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        tickPaint.strokeWidth = 1.1f * density
        activeRedPaint.strokeWidth = 1.5f * density
        textPaint.textSize = 15f * resources.displayMetrics.scaledDensity

        val leftX = w * 0.14f
        val rightX = w * 0.86f
        val tickHalf = 4.5f * density
        val redHalf = 7.5f * density

        val tickCount = 9
        val topPad = h * 0.14f
        val usableH = h * 0.72f
        val stepY = usableH / (tickCount - 1)
        val centerIdx = tickCount / 2

        for (i in 0 until tickCount) {
            val y = topPad + i * stepY
            if (i == centerIdx) {
                canvas.drawLine(leftX - redHalf, y, leftX + redHalf, y, activeRedPaint)
                canvas.drawLine(rightX - redHalf, y, rightX + redHalf, y, activeRedPaint)
            } else {
                val alphaFactor = 1f - (kotlin.math.abs(i - centerIdx).toFloat() / centerIdx) * 0.55f
                tickPaint.alpha = (160 * alphaFactor).toInt().coerceIn(45, 190)
                canvas.drawLine(leftX - tickHalf, y, leftX + tickHalf, y, tickPaint)
                canvas.drawLine(rightX - tickHalf, y, rightX + tickHalf, y, tickPaint)
            }
        }

        val fm = textPaint.fontMetrics
        val textY = h * 0.5f - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(zoomText, w * 0.5f, textY, textPaint)
    }
}
