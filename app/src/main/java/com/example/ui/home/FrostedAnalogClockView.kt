package com.example.ui.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Frosted Liquid Glass Analog Clock Widget:
 * - Translucent frosted rounded-square outer glass tile
 * - Bright frosted circular clock dial with 12/3/6/9 numerals, subtle ticks, dark hands, and red second hand
 */
class FrostedAnalogClockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val tileRect = RectF()
    private val textBounds = Rect()

    private val tileFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tileRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val dialFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dialRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xAAFFFFFF.toInt()
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }
    private val numeralPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        color = 0xFAFFFFFF.toInt()
    }
    private val hourHandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFAFFFFFF.toInt()
        strokeCap = Paint.Cap.ROUND
    }
    private val minuteHandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF0E2E8F0.toInt()
        strokeCap = Paint.Cap.ROUND
    }
    private val secondHandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFB7185.toInt()
        strokeCap = Paint.Cap.ROUND
    }
    private val centerPinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }

    private var lastW = -1f
    private var lastH = -1f

    private val tickRunnable = object : Runnable {
        override fun run() {
            invalidate()
            if (isAttachedToWindow && visibility == VISIBLE) {
                postDelayed(this, 1000L)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(tickRunnable)
        post(tickRunnable)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        removeCallbacks(tickRunnable)
        if (isAttachedToWindow && visibility == VISIBLE) {
            post(tickRunnable)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(tickRunnable)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        val pad = 1.5f * density
        tileRect.set(pad, pad, w - pad, h - pad)
        val corner = 24f * density

        if (w != lastW || h != lastH) {
            lastW = w
            lastH = h
            tileFillPaint.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(0x36FFFFFF, 0x1AE2E8F0, 0x2AE0F2FE),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            tileRimPaint.strokeWidth = (1.35f * density).coerceAtLeast(1.3f)
            tileRimPaint.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(0xFAFFFFFF.toInt(), 0x52BAE6FD, 0xE6FFFFFF.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            dialFillPaint.shader = LinearGradient(
                0f, tileRect.top, 0f, tileRect.bottom,
                intArrayOf(0x46FFFFFF, 0x24DBEAFE),
                null,
                Shader.TileMode.CLAMP
            )
        }

        // Outer translucent frosted tile
        canvas.drawRoundRect(tileRect, corner, corner, tileFillPaint)
        canvas.drawRoundRect(tileRect, corner, corner, tileRimPaint)

        // Inner circular transparent frosted watch dial
        val cx = w * 0.5f
        val cy = h * 0.5f
        val dialR = (minOf(w, h) * 0.42f).coerceAtLeast(24f)
        canvas.drawCircle(cx, cy, dialR, dialFillPaint)
        dialRimPaint.strokeWidth = 1.15f * density
        canvas.drawCircle(cx, cy, dialR, dialRimPaint)

        // 60 minute ticks
        for (m in 0 until 60) {
            val angle = (m / 60.0) * 2.0 * PI - PI / 2.0
            val isHour = m % 5 == 0
            val outer = dialR * 0.90f
            val inner = dialR * if (isHour) 0.79f else 0.84f
            tickPaint.color = if (isHour) 0xEEFFFFFF.toInt() else 0x70FFFFFF
            tickPaint.strokeWidth = (if (isHour) 1.7f else 0.9f) * density
            canvas.drawLine(
                cx + (cos(angle) * inner).toFloat(),
                cy + (sin(angle) * inner).toFloat(),
                cx + (cos(angle) * outer).toFloat(),
                cy + (sin(angle) * outer).toFloat(),
                tickPaint
            )
        }

        // Cardinal numerals (12, 3, 6, 9)
        numeralPaint.textSize = (dialR * 0.25f).coerceAtLeast(10f)
        val numR = dialR * 0.62f
        val cardinals = arrayOf("12" to -PI / 2.0, "3" to 0.0, "6" to PI / 2.0, "9" to PI)
        for ((label, ang) in cardinals) {
            numeralPaint.getTextBounds(label, 0, label.length, textBounds)
            val tx = cx + (cos(ang) * numR).toFloat()
            val ty = cy + (sin(ang) * numR).toFloat() + textBounds.height() * 0.48f
            canvas.drawText(label, tx, ty, numeralPaint)
        }

        val cal = Calendar.getInstance()
        val sec = cal.get(Calendar.SECOND)
        val min = cal.get(Calendar.MINUTE) + sec / 60f
        val hour = (cal.get(Calendar.HOUR) % 12) + min / 60f

        val hourAngle = (hour / 12.0) * 2.0 * PI - PI / 2.0
        val minAngle = (min / 60.0) * 2.0 * PI - PI / 2.0
        val secAngle = (sec / 60.0) * 2.0 * PI - PI / 2.0

        hourHandPaint.strokeWidth = (3.4f * density).coerceAtLeast(2.2f)
        canvas.drawLine(
            cx,
            cy,
            cx + (cos(hourAngle) * dialR * 0.48f).toFloat(),
            cy + (sin(hourAngle) * dialR * 0.48f).toFloat(),
            hourHandPaint
        )

        minuteHandPaint.strokeWidth = (2.4f * density).coerceAtLeast(1.8f)
        canvas.drawLine(
            cx,
            cy,
            cx + (cos(minAngle) * dialR * 0.72f).toFloat(),
            cy + (sin(minAngle) * dialR * 0.72f).toFloat(),
            minuteHandPaint
        )

        secondHandPaint.strokeWidth = (1.3f * density).coerceAtLeast(1.1f)
        canvas.drawLine(
            cx - (cos(secAngle) * dialR * 0.16f).toFloat(),
            cy - (sin(secAngle) * dialR * 0.16f).toFloat(),
            cx + (cos(secAngle) * dialR * 0.78f).toFloat(),
            cy + (sin(secAngle) * dialR * 0.78f).toFloat(),
            secondHandPaint
        )

        // Center pin (no per-frame Paint allocation)
        canvas.drawCircle(cx, cy, 3.0f * density, secondHandPaint)
        canvas.drawCircle(cx, cy, 1.3f * density, centerPinPaint)
    }
}
