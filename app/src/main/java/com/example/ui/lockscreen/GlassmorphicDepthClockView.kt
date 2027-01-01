package com.example.ui.lockscreen

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import com.example.model.LockClockFontPreset
import com.example.model.LockClockStyle
import com.example.model.LockScreenCollectionPreset

/**
 * Custom Canvas digital clock replicating the sculptural frosted-glass depth-effect lock clock:
 * - Supports 5 LockClockFontPreset font families & Glass vs Solid style
 * - Supports color tinting, opacity/depth intensity, and zero-allocation shader caching
 * - Layers cleanly BEHIND the foreground wallpaper crest
 */
class GlassmorphicDepthClockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var timeText: String = "8:37"
    private var fontPreset: LockClockFontPreset = LockClockFontPreset.CONDENSED
    private var clockStyle: LockClockStyle = LockClockStyle.GLASS
    private var tintColor: Int = LockScreenCollectionPreset.AUTO_GLASS_COLOR
    private var depthOpacity: Float = 0.90f
    private var heightStretch: Float = 1.0f
    private var outlineEnabled: Boolean = true

    private val textBounds = Rect()
    private val typefaceCache = mutableMapOf<LockClockFontPreset, Typeface>()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = 0x3A0A1324
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private val rimStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }

    private val innerSheenStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }

    private var lastGradientTop = -1f
    private var lastGradientBottom = -1f
    private var shaderDirty = true

    init {
        applyFontToPaints(fontPreset)
    }

    fun setTimeText(value: String) {
        val clean = value.trim().ifEmpty { "8:37" }
        if (clean != timeText) {
            val prevLength = timeText.length
            timeText = clean
            contentDescription = clean
            shaderDirty = true
            lastFittedText = ""
            if (prevLength != clean.length || layoutParams?.width == android.view.ViewGroup.LayoutParams.WRAP_CONTENT) {
                requestLayout()
            }
            invalidate()
        }
    }

    fun getTimeText(): String = timeText

    fun setClockAppearance(
        font: LockClockFontPreset,
        style: LockClockStyle,
        color: Int,
        opacity: Float,
        heightStretch: Float = this.heightStretch,
        outlineEnabled: Boolean = this.outlineEnabled
    ) {
        val clampedOpacity = opacity.coerceIn(0.30f, 1.0f)
        val clampedStretch = (if (heightStretch.isFinite()) heightStretch else 1.0f)
            .coerceIn(
                LockScreenCollectionPreset.MIN_CLOCK_HEIGHT_STRETCH,
                LockScreenCollectionPreset.MAX_CLOCK_HEIGHT_STRETCH
            )
        val fontChanged = font != fontPreset
        val changed = fontChanged ||
            style != clockStyle ||
            color != tintColor ||
            clampedOpacity != depthOpacity ||
            clampedStretch != this.heightStretch ||
            outlineEnabled != this.outlineEnabled
        if (!changed) return

        fontPreset = font
        clockStyle = style
        tintColor = color
        depthOpacity = clampedOpacity
        this.heightStretch = clampedStretch
        this.outlineEnabled = outlineEnabled
        applyFontToPaints(font)
        shaderDirty = true
        if (fontChanged) {
            lastFittedScaleX = -1f
            requestLayout()
        }
        invalidate()
    }

    fun getHeightStretch(): Float = heightStretch

    fun isOutlineEnabled(): Boolean = outlineEnabled

    private fun typefaceFor(preset: LockClockFontPreset): Typeface {
        return typefaceCache.getOrPut(preset) {
            try {
                Typeface.create(preset.fontFamily, Typeface.BOLD)
            } catch (_: Throwable) {
                Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
        }
    }

    private fun applyFontToPaints(preset: LockClockFontPreset) {
        val tf = typefaceFor(preset)
        shadowPaint.typeface = tf
        fillPaint.typeface = tf
        rimStrokePaint.typeface = tf
        innerSheenStrokePaint.typeface = tf
    }

    private var lastFittedText: String = ""
    private var lastFittedW: Float = -1f
    private var lastFittedH: Float = -1f
    private var lastFittedScaleX: Float = -1f
    private var cachedTextSizePx: Float = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val desiredH = (224 * density).toInt()
        val resolvedH = resolveSize(desiredH, heightMeasureSpec)
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val resolvedW = if (wMode == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(widthMeasureSpec)
        } else {
            val probeSize = (resolvedH.coerceAtLeast((56 * density).toInt()) * 0.90f)
            fillPaint.textSize = probeSize
            fillPaint.textScaleX = fontPreset.scaleX
            fillPaint.letterSpacing = -0.04f
            fillPaint.getTextBounds(timeText, 0, timeText.length, textBounds)
            val advanceW = fillPaint.measureText(timeText)
            val tightGlyphW = maxOf(textBounds.width().toFloat(), advanceW * 0.94f)
            val padHoriz = 16f * density
            val tightDesiredW = (tightGlyphW + padHoriz).toInt().coerceAtLeast((48f * density).toInt())
            resolveSize(tightDesiredW, widthMeasureSpec)
        }
        setMeasuredDimension(resolvedW, resolvedH)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        val scaleXFactor = fontPreset.scaleX

        if (w != lastFittedW || h != lastFittedH || timeText != lastFittedText || scaleXFactor != lastFittedScaleX) {
            lastFittedW = w
            lastFittedH = h
            lastFittedText = timeText
            lastFittedScaleX = scaleXFactor

            // Compute tall sculptural text size targeting ~90% height while fitting tight bounding width
            val probeSize = h * 0.94f
            fillPaint.textSize = probeSize
            fillPaint.textScaleX = scaleXFactor
            fillPaint.letterSpacing = -0.04f
            fillPaint.getTextBounds(timeText, 0, timeText.length, textBounds)
            val measuredW = textBounds.width().toFloat().coerceAtLeast(1f)
            val measuredH = textBounds.height().toFloat().coerceAtLeast(1f)
            val availW = (w - 10f * density).coerceAtLeast(w * 0.78f)
            val fitW = availW / measuredW
            val fitH = (h * 0.90f) / measuredH
            val ratio = minOf(fitW, fitH)
            cachedTextSizePx = (probeSize * ratio).coerceAtLeast(24f * density)
            shaderDirty = true
        }

        val textSizePx = cachedTextSizePx
        shadowPaint.textSize = textSizePx
        fillPaint.textSize = textSizePx
        rimStrokePaint.textSize = textSizePx
        innerSheenStrokePaint.textSize = textSizePx

        fillPaint.textScaleX = scaleXFactor
        shadowPaint.textScaleX = scaleXFactor
        rimStrokePaint.textScaleX = scaleXFactor
        innerSheenStrokePaint.textScaleX = scaleXFactor

        fillPaint.letterSpacing = -0.04f
        shadowPaint.letterSpacing = -0.04f
        rimStrokePaint.letterSpacing = -0.04f
        innerSheenStrokePaint.letterSpacing = -0.04f

        fillPaint.getTextBounds(timeText, 0, timeText.length, textBounds)
        val cx = w * 0.5f
        val baselineY = h * 0.52f + textBounds.height() * 0.5f - textBounds.bottom

        val gradTop = baselineY - textBounds.height()
        val gradBottom = baselineY
        if (shaderDirty || gradTop != lastGradientTop || gradBottom != lastGradientBottom) {
            shaderDirty = false
            lastGradientTop = gradTop
            lastGradientBottom = gradBottom

            val topTint = ColorUtils.blendARGB(0xFFFFFFFF.toInt(), tintColor, 0.35f)
            val midTint = tintColor
            val deepTint = ColorUtils.blendARGB(tintColor, 0xFF0F172A.toInt(), 0.18f)

            if (clockStyle == LockClockStyle.GLASS) {
                val aTop = (232 * depthOpacity).toInt().coerceIn(85, 245)
                val aMid1 = (118 * depthOpacity).toInt().coerceIn(38, 170)
                val aMid2 = (78 * depthOpacity).toInt().coerceIn(26, 130)
                val aBot = (196 * depthOpacity).toInt().coerceIn(70, 225)
                fillPaint.shader = LinearGradient(
                    cx, gradTop, cx, gradBottom,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(topTint, aTop),
                        ColorUtils.setAlphaComponent(midTint, aMid1),
                        ColorUtils.setAlphaComponent(deepTint, aMid2),
                        ColorUtils.setAlphaComponent(topTint, aBot)
                    ),
                    floatArrayOf(0f, 0.42f, 0.72f, 1f),
                    Shader.TileMode.CLAMP
                )
                rimStrokePaint.shader = LinearGradient(
                    cx, gradTop, cx, gradBottom,
                    intArrayOf(
                        0xFAFFFFFF.toInt(),
                        ColorUtils.setAlphaComponent(midTint, 150),
                        ColorUtils.setAlphaComponent(topTint, 195),
                        0xF2FFFFFF.toInt()
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                innerSheenStrokePaint.color = 0x84FFFFFF.toInt()
            } else {
                val solidAlpha = (255 * depthOpacity.coerceAtLeast(0.60f)).toInt().coerceIn(150, 255)
                fillPaint.shader = LinearGradient(
                    cx, gradTop, cx, gradBottom,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(topTint, solidAlpha),
                        ColorUtils.setAlphaComponent(midTint, solidAlpha),
                        ColorUtils.setAlphaComponent(deepTint, solidAlpha)
                    ),
                    floatArrayOf(0f, 0.50f, 1f),
                    Shader.TileMode.CLAMP
                )
                rimStrokePaint.shader = LinearGradient(
                    cx, gradTop, cx, gradBottom,
                    intArrayOf(0x99FFFFFF.toInt(), 0x33FFFFFF, 0x77FFFFFF),
                    null,
                    Shader.TileMode.CLAMP
                )
                innerSheenStrokePaint.color = 0x44FFFFFF
            }
        }

        try {
            // Crisp vector vertical stretch around glyph center (zero bitmap blur/pixelation)
            val savedCount = canvas.save()
            if (kotlin.math.abs(heightStretch - 1f) > 0.005f) {
                val pivotY = (h * 0.50f)
                // Fit stretched glyphs cleanly inside view height so tops/bottoms never clip
                val safeVerticalGain = heightStretch.coerceIn(
                    LockScreenCollectionPreset.MIN_CLOCK_HEIGHT_STRETCH,
                    LockScreenCollectionPreset.MAX_CLOCK_HEIGHT_STRETCH
                )
                val compScaleX = if (safeVerticalGain > 1.05f) {
                    (1f / (1f + (safeVerticalGain - 1f) * 0.24f)).coerceIn(0.76f, 1f)
                } else {
                    1f
                }
                canvas.scale(compScaleX, safeVerticalGain, cx, pivotY)
            }

            shadowPaint.setShadowLayer(12f * density, 0f, 4f * density, 0x420A1428)
            canvas.drawText(timeText, cx, baselineY + 2.5f * density, shadowPaint)
            canvas.drawText(timeText, cx, baselineY, fillPaint)

            if (outlineEnabled) {
                innerSheenStrokePaint.strokeWidth = (1.1f * density).coerceAtLeast(1f)
                canvas.drawText(timeText, cx, baselineY - 0.6f * density, innerSheenStrokePaint)

                rimStrokePaint.strokeWidth = if (clockStyle == LockClockStyle.GLASS) {
                    (2.3f * density).coerceAtLeast(1.8f)
                } else {
                    (1.1f * density).coerceAtLeast(1f)
                }
                canvas.drawText(timeText, cx, baselineY, rimStrokePaint)
            }
            canvas.restoreToCount(savedCount)
        } catch (_: Throwable) {
        }
    }
}
