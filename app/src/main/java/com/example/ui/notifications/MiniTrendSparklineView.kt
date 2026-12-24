package com.example.ui.notifications

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/**
 * Compact dark-glass telemetry sparkline widget matching the Notification Center reference top-right block:
 * label + delta/metric row above a dashed baseline, soft vertical gradient area fill, and crisp white polyline.
 */
class MiniTrendSparklineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var metricLabel = "MEM FREE"
    private var metricValue = "4.2 GB"
    private var trendingDown = false
    private var samples: List<Float> = listOf(0.55f, 0.53f, 0.54f, 0.51f, 0.52f, 0.50f, 0.56f)

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xE6FFFFFF.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFAFFFFFF.toInt()
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    private val baselinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x80FFFFFF.toInt()
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val endDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF38BDF8.toInt()
    }

    private val linePath = Path()
    private val areaPath = Path()

    fun setMetric(
        label: String,
        valueText: String,
        dataSamples: List<Float>,
        isAlert: Boolean = false
    ) {
        metricLabel = label
        metricValue = valueText
        trendingDown = isAlert
        samples = if (dataSamples.size >= 2) dataSamples else listOf(0.5f, 0.5f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        labelPaint.textSize = 11.5f * density
        valuePaint.textSize = 11.5f * density
        baselinePaint.strokeWidth = 1f * density
        baselinePaint.pathEffect = DashPathEffect(floatArrayOf(3.5f * density, 2.5f * density), 0f)
        linePaint.strokeWidth = 1.8f * density

        val padX = 2f * density
        val headerY = 12f * density
        canvas.drawText(metricLabel, padX, headerY, labelPaint)
        val prefix = if (trendingDown) "▼ " else "▲ "
        canvas.drawText("$prefix$metricValue", w - padX, headerY, valuePaint)

        val chartTop = 19f * density
        val chartBottom = h - 3f * density
        if (chartBottom <= chartTop + 6f * density) return

        val midY = (chartTop + chartBottom) * 0.58f
        canvas.drawLine(padX, midY, w - padX, midY, baselinePaint)

        val minVal = samples.minOrNull() ?: 0f
        val maxVal = samples.maxOrNull() ?: 1f
        val span = (maxVal - minVal).coerceAtLeast(0.08f)

        linePath.reset()
        areaPath.reset()

        val chartW = (w - padX * 2f).coerceAtLeast(1f)
        val chartH = (chartBottom - chartTop).coerceAtLeast(1f)
        var lastX = padX
        var lastY = midY

        samples.forEachIndexed { index, raw ->
            val t = index.toFloat() / (samples.size - 1).coerceAtLeast(1).toFloat()
            val norm = ((raw - minVal) / span).coerceIn(0f, 1f)
            val x = padX + t * chartW
            val y = chartBottom - norm * chartH * 0.82f - chartH * 0.08f
            if (index == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, midY)
                areaPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                areaPath.lineTo(x, y)
            }
            lastX = x
            lastY = y
        }
        areaPath.lineTo(lastX, midY)
        areaPath.close()

        fillPaint.shader = LinearGradient(
            0f, chartTop, 0f, chartBottom,
            intArrayOf(0x4DFFFFFF, 0x05FFFFFF),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(areaPath, fillPaint)
        canvas.drawPath(linePath, linePaint)

        endDotPaint.color = if (trendingDown) 0xFFFB7185.toInt() else 0xFFFFFFFF.toInt()
        canvas.drawCircle(lastX, lastY, 2.4f * density, endDotPaint)
    }
}
