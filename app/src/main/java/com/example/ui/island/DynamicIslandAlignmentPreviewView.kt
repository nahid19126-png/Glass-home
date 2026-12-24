package com.example.ui.island

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.example.model.DynamicIslandConfig

/**
 * Live camera-cutout alignment preview rendered inside Dynamic Island Launcher Settings.
 */
class DynamicIslandAlignmentPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0A1224.toInt()
        style = Paint.Style.FILL
    }
    private val frameStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x4D93C5FD
        style = Paint.Style.STROKE
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF050608.toInt()
        style = Paint.Style.FILL
    }
    private val pillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FFFFFF
        style = Paint.Style.STROKE
    }
    private val cameraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1E293B.toInt()
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF22C55E.toInt()
        style = Paint.Style.FILL
    }
    private val frameRect = RectF()
    private val pillRect = RectF()

    private var config = DynamicIslandConfig()

    fun setConfig(next: DynamicIslandConfig) {
        config = next
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        frameStrokePaint.strokeWidth = 1.5f * density
        pillStrokePaint.strokeWidth = 1.1f * density

        val pad = 4f * density
        frameRect.set(pad, pad, w - pad, h - pad)
        val outerR = 20f * density
        canvas.drawRoundRect(frameRect, outerR, outerR, framePaint)
        canvas.drawRoundRect(frameRect, outerR, outerR, frameStrokePaint)

        // Subtle reference front camera punch-hole near center top
        val camCenterX = w * 0.5f
        val camCenterY = frameRect.top + 20f * density
        val camR = 6.5f * density
        canvas.drawCircle(camCenterX, camCenterY, camR, cameraPaint)

        if (!config.enabled) return

        val pillW = 136f * density
        val pillH = 26f * density
        val scaledOffsetX = (config.offsetXDp * 0.85f) * density
        val scaledOffsetY = (config.offsetYDp * 0.85f) * density

        val centerX = (camCenterX + scaledOffsetX).coerceIn(
            frameRect.left + pillW * 0.5f + 8f * density,
            frameRect.right - pillW * 0.5f - 8f * density
        )
        val topY = (frameRect.top + 8f * density + scaledOffsetY).coerceIn(
            frameRect.top + 3f * density,
            frameRect.bottom - pillH - 4f * density
        )

        pillRect.set(centerX - pillW * 0.5f, topY, centerX + pillW * 0.5f, topY + pillH)
        canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, pillPaint)
        canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, pillStrokePaint)

        // Camera lens halo inside pill + active emerald status indicator
        canvas.drawCircle(pillRect.left + 14f * density, pillRect.centerY(), 4.5f * density, cameraPaint)
        canvas.drawCircle(pillRect.right - 13f * density, pillRect.centerY(), 3.6f * density, dotPaint)
    }
}
