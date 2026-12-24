package com.example.ui.island

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Crisp horizontal rounded battery meter matching Dynamic Island Low Battery / Charging pills.
 */
class DynamicIslandBatteryView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33FFFFFF
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x70FFFFFF
        style = Paint.Style.STROKE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEF4444.toInt()
        style = Paint.Style.FILL
    }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x80FFFFFF.toInt()
        style = Paint.Style.FILL
    }
    private val bodyRect = RectF()
    private val fillRect = RectF()
    private val capRect = RectF()

    private var percent = 20
    private var fillColor = 0xFFEF4444.toInt()

    fun setBatteryState(levelPercent: Int, accentColor: Int) {
        percent = levelPercent.coerceIn(0, 100)
        fillColor = accentColor
        fillPaint.color = accentColor
        bodyPaint.color = (accentColor and 0x00FFFFFF) or 0x33000000
        strokePaint.color = (accentColor and 0x00FFFFFF) or 0x78000000
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        val strokeW = 1.2f * density
        strokePaint.strokeWidth = strokeW

        val capW = 2.2f * density
        val capGap = 1.4f * density
        val bodyRight = w - capW - capGap
        val radius = h * 0.28f

        bodyRect.set(strokeW * 0.5f, strokeW * 0.5f, bodyRight - strokeW * 0.5f, h - strokeW * 0.5f)
        canvas.drawRoundRect(bodyRect, radius, radius, bodyPaint)
        canvas.drawRoundRect(bodyRect, radius, radius, strokePaint)

        val pad = strokeW * 1.15f
        val innerW = (bodyRect.width() - pad * 2f).coerceAtLeast(2f)
        val filledW = (innerW * (percent / 100f)).coerceIn(innerW * 0.14f, innerW)
        fillRect.set(bodyRect.left + pad, bodyRect.top + pad, bodyRect.left + pad + filledW, bodyRect.bottom - pad)
        canvas.drawRoundRect(fillRect, radius * 0.65f, radius * 0.65f, fillPaint)

        val capH = h * 0.42f
        val capTop = (h - capH) * 0.5f
        capRect.set(bodyRight + capGap, capTop, w, capTop + capH)
        canvas.drawRoundRect(capRect, capW, capW, capPaint)
    }
}
