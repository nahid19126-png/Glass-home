package com.example.ui.recents

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import com.example.model.RecentsLayoutMode

/**
 * Custom schematic vector-style drawable matching the blue frosted glass layout thumbnails
 * on the "Arrange items in Recents" selection screen.
 */
class RecentsPreviewArtDrawable(
    context: Context,
    private val mode: RecentsLayoutMode,
    private val isSelected: Boolean
) : Drawable() {

    private val density = context.resources.displayMetrics.density
    private val outerRect = RectF()
    private val cardRect = RectF()
    private val dotRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val miniCardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val miniCardStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.8f * density
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xE6FFFFFF.toInt()
    }
    private val selectionBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
        color = 0xFF60A5FA.toInt()
    }
    private val unselectedBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
        color = 0x45FFFFFF
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return

        val pad = 2.5f * density
        outerRect.set(pad, pad, w - pad, h - pad)
        val radius = 15f * density

        bgPaint.shader = LinearGradient(
            0f,
            outerRect.top,
            0f,
            outerRect.bottom,
            intArrayOf(0xFF4F7CFF.toInt(), 0xFF60A5FA.toInt(), 0xFF93C5FD.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(outerRect, radius, radius, bgPaint)

        canvas.save()
        val clipPath = android.graphics.Path().apply {
            addRoundRect(outerRect, radius, radius, android.graphics.Path.Direction.CW)
        }
        canvas.clipPath(clipPath)

        val innerW = outerRect.width()
        val innerH = outerRect.height()

        when (mode) {
            RecentsLayoutMode.VERTICALLY -> drawVerticalGridPreview(canvas, outerRect.left, outerRect.top, innerW, innerH)
            RecentsLayoutMode.HORIZONTALLY -> drawHorizontalPreview(canvas, outerRect.left, outerRect.top, innerW, innerH)
            RecentsLayoutMode.STACK -> drawStackPreview(canvas, outerRect.left, outerRect.top, innerW, innerH)
            RecentsLayoutMode.SLIDE -> drawSlidePreview(canvas, outerRect.left, outerRect.top, innerW, innerH)
        }

        canvas.restore()

        if (isSelected) {
            val outerGlow = RectF(
                outerRect.left - 1f * density,
                outerRect.top - 1f * density,
                outerRect.right + 1f * density,
                outerRect.bottom + 1f * density
            )
            canvas.drawRoundRect(outerGlow, radius + density, radius + density, selectionBorderPaint)
        } else {
            canvas.drawRoundRect(outerRect, radius, radius, unselectedBorderPaint)
        }
    }

    private fun drawVerticalGridPreview(canvas: Canvas, ox: Float, oy: Float, w: Float, h: Float) {
        val marginX = w * 0.11f
        val gapX = w * 0.07f
        val cardW = (w - marginX * 2f - gapX) / 2f
        val cardH = h * 0.34f
        val topY = oy + h * 0.18f
        val gapY = h * 0.11f

        for (row in 0..1) {
            for (col in 0..1) {
                val left = ox + marginX + col * (cardW + gapX)
                val top = topY + row * (cardH + gapY)
                drawMiniAppBlock(canvas, left, top, cardW, cardH, alpha = 158)
            }
        }
    }

    private fun drawHorizontalPreview(canvas: Canvas, ox: Float, oy: Float, w: Float, h: Float) {
        val centerW = w * 0.50f
        val centerH = h * 0.56f
        val centerLeft = ox + (w - centerW) / 2f
        val top = oy + h * 0.24f
        val sideGap = w * 0.08f

        // Left & right peeking cards
        drawMiniAppBlock(canvas, centerLeft - sideGap - centerW, top + centerH * 0.06f, centerW, centerH * 0.88f, alpha = 115)
        drawMiniAppBlock(canvas, centerLeft + centerW + sideGap, top + centerH * 0.06f, centerW, centerH * 0.88f, alpha = 115)
        // Center card
        drawMiniAppBlock(canvas, centerLeft, top, centerW, centerH, alpha = 175)
    }

    private fun drawStackPreview(canvas: Canvas, ox: Float, oy: Float, w: Float, h: Float) {
        val frontW = w * 0.54f
        val frontH = h * 0.56f
        val frontLeft = ox + w * 0.34f
        val frontTop = oy + h * 0.24f

        // Back card (furthest left)
        drawMiniAppBlock(
            canvas,
            frontLeft - w * 0.22f,
            frontTop + h * 0.045f,
            frontW * 0.86f,
            frontH * 0.84f,
            alpha = 85
        )
        // Middle stacked card
        drawMiniAppBlock(
            canvas,
            frontLeft - w * 0.11f,
            frontTop + h * 0.022f,
            frontW * 0.93f,
            frontH * 0.92f,
            alpha = 128
        )
        // Front active card
        drawMiniAppBlock(canvas, frontLeft, frontTop, frontW, frontH, alpha = 185)
    }

    private fun drawSlidePreview(canvas: Canvas, ox: Float, oy: Float, w: Float, h: Float) {
        val cardW = w * 0.56f
        val cardH = h * 0.58f
        val top = oy + h * 0.22f
        val centerLeft = ox + (w - cardW) * 0.5f

        drawMiniAppBlock(canvas, centerLeft - w * 0.24f, top + h * 0.04f, cardW * 0.90f, cardH * 0.90f, alpha = 105)
        drawMiniAppBlock(canvas, centerLeft + w * 0.24f + cardW * 0.10f, top + h * 0.04f, cardW * 0.90f, cardH * 0.90f, alpha = 105)
        drawMiniAppBlock(canvas, centerLeft, top, cardW, cardH, alpha = 190)
    }

    private fun drawMiniAppBlock(
        canvas: Canvas,
        left: Float,
        top: Float,
        w: Float,
        h: Float,
        alpha: Int
    ) {
        val r = 5.5f * density
        val dotSize = (3.4f * density).coerceAtLeast(3f)
        dotPaint.alpha = (alpha + 55).coerceAtMost(245)
        dotRect.set(left + 1.5f * density, top - dotSize - 2.5f * density, left + 1.5f * density + dotSize, top - 2.5f * density)
        canvas.drawRoundRect(dotRect, 1.2f * density, 1.2f * density, dotPaint)

        miniCardPaint.color = Color.argb(alpha, 238, 246, 255)
        miniCardStrokePaint.color = Color.argb((alpha + 40).coerceAtMost(230), 255, 255, 255)
        cardRect.set(left, top, left + w, top + h)
        canvas.drawRoundRect(cardRect, r, r, miniCardPaint)
        canvas.drawRoundRect(cardRect, r, r, miniCardStrokePaint)
    }

    override fun setAlpha(alpha: Int) {
        bgPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bgPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
