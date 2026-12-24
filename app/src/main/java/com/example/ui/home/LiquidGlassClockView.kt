package com.example.ui.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.roundToInt

/**
 * Tall crystal Liquid Glass home clock digits (e.g., "7:34"):
 * - Renders condensed rounded-sans digits with translucent frosted glass interior so wallpaper shows through.
 * - Draws crisp specular water-drop rim highlights and inner bevel edge reflection.
 * - Pre-caches text Path & gradient shaders off the hot draw path (no per-frame allocations).
 */
class LiquidGlassClockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle
) : AppCompatTextView(context, attrs, defStyleAttr) {

    private var clockScale: Float = 1.0f
    private var clockHeightScale: Float = 1.0f
    private var baseTextSizePx: Float = textSize

    private val digitPath = Path()
    private val pathBounds = RectF()
    private val pathMatrix = Matrix()

    private val textShapePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    private val glassFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val innerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val rimHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val dropShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x3A020617
        strokeJoin = Paint.Join.ROUND
    }

    private var cachedText: String = ""
    private var cachedTextSizePx: Float = -1f
    private var cachedHeightScale: Float = -1f
    private var cachedW: Int = -1
    private var cachedH: Int = -1

    init {
        if (baseTextSizePx <= 0f) {
            baseTextSizePx = 72f * resources.displayMetrics.scaledDensity
        }
        setWillNotDraw(false)
    }

    fun setClockScale(scale: Float) {
        val clamped = scale.coerceIn(0.72f, 1.55f)
        if (kotlin.math.abs(clamped - clockScale) < 0.005f) return
        clockScale = clamped
        cachedTextSizePx = -1f
        requestLayout()
        invalidate()
    }

    fun getClockScale(): Float = clockScale

    fun setClockHeightScale(scale: Float) {
        val clamped = scale.coerceIn(0.65f, 1.85f)
        if (kotlin.math.abs(clamped - clockHeightScale) < 0.005f) return
        clockHeightScale = clamped
        cachedHeightScale = -1f
        requestLayout()
        invalidate()
    }

    fun getClockHeightScale(): Float = clockHeightScale

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val scaledPx = (baseTextSizePx * clockScale).coerceIn(44f * density, 164f * density)
        textShapePaint.textSize = scaledPx
        val displayStr = text?.toString().orEmpty().ifEmpty { "7:34" }
        val textW = textShapePaint.measureText(displayStr)
        val verticalStretch = (1.24f * clockHeightScale).coerceIn(0.78f, 2.25f)
        val fm = textShapePaint.fontMetrics
        val textH = (fm.descent - fm.ascent) * verticalStretch

        val padH = (16f * density).roundToInt()
        val padV = (8f * density).roundToInt()
        val desiredW = (textW + padH * 2).roundToInt().coerceAtLeast((140f * density).roundToInt())
        val desiredH = (textH + padV * 2).roundToInt().coerceAtLeast((72f * density).roundToInt())

        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    private fun rebuildPathAndShadersIfNeeded(w: Int, h: Int) {
        val displayStr = text?.toString().orEmpty().ifEmpty { "7:34" }
        val density = resources.displayMetrics.density
        val targetSizePx = (baseTextSizePx * clockScale).coerceIn(44f * density, 164f * density)
        if (displayStr == cachedText &&
            targetSizePx == cachedTextSizePx &&
            clockHeightScale == cachedHeightScale &&
            w == cachedW &&
            h == cachedH
        ) {
            return
        }
        cachedText = displayStr
        cachedTextSizePx = targetSizePx
        cachedHeightScale = clockHeightScale
        cachedW = w
        cachedH = h

        textShapePaint.textSize = targetSizePx
        digitPath.reset()
        textShapePaint.getTextPath(displayStr, 0, displayStr.length, 0f, 0f, digitPath)
        digitPath.computeBounds(pathBounds, true)

        if (!pathBounds.isEmpty) {
            val stretchY = (1.24f * clockHeightScale).coerceIn(0.78f, 2.25f)
            val targetMaxW = (w - 16f * density).coerceAtLeast(32f)
            val targetMaxH = (h - 10f * density).coerceAtLeast(32f)
            val fitScale = minOf(
                targetMaxW / pathBounds.width().coerceAtLeast(1f),
                targetMaxH / (pathBounds.height() * stretchY).coerceAtLeast(1f),
                1.0f
            )
            pathMatrix.reset()
            pathMatrix.setTranslate(-pathBounds.centerX(), -pathBounds.centerY())
            pathMatrix.postScale(fitScale, fitScale * stretchY)
            pathMatrix.postTranslate(w * 0.5f, h * 0.5f)
            digitPath.transform(pathMatrix)
            digitPath.computeBounds(pathBounds, true)
        }

        val topY = pathBounds.top
        val botY = pathBounds.bottom.coerceAtLeast(topY + 1f)
        val leftX = pathBounds.left
        val rightX = pathBounds.right.coerceAtLeast(leftX + 1f)

        glassFillPaint.shader = LinearGradient(
            leftX,
            topY,
            rightX * 0.4f + leftX * 0.6f,
            botY,
            intArrayOf(
                0x56FFFFFF,
                0x24BAE6FD,
                0x1AFFFFFF,
                0x46E0F2FE
            ),
            floatArrayOf(0f, 0.38f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        val strokePx = (1.65f * density * clockScale.coerceIn(0.85f, 1.25f)).coerceAtLeast(1.6f)
        rimHighlightPaint.strokeWidth = strokePx
        rimHighlightPaint.shader = LinearGradient(
            leftX,
            topY,
            rightX,
            botY,
            intArrayOf(
                0xF8FFFFFF.toInt(),
                0x78BAE6FD,
                0x52FFFFFF,
                0xEBFFFFFF.toInt()
            ),
            floatArrayOf(0f, 0.36f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )

        innerGlowPaint.strokeWidth = strokePx * 2.4f
        innerGlowPaint.shader = LinearGradient(
            0f,
            topY,
            0f,
            botY,
            intArrayOf(0x46FFFFFF, Color.TRANSPARENT, 0x34BAE6FD),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        dropShadowPaint.strokeWidth = strokePx * 2.6f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        rebuildPathAndShadersIfNeeded(w, h)
        if (digitPath.isEmpty) return

        val density = resources.displayMetrics.density
        canvas.save()
        canvas.translate(0f, 2f * density)
        canvas.drawPath(digitPath, dropShadowPaint)
        canvas.restore()

        canvas.drawPath(digitPath, glassFillPaint)
        canvas.drawPath(digitPath, innerGlowPaint)
        canvas.drawPath(digitPath, rimHighlightPaint)
    }
}
