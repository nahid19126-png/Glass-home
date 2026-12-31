package com.example.ui.aod

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.example.model.AodClockLayoutType
import com.example.model.AodClockPreset
import com.example.model.AodClockPresets
import com.example.model.AodConfig
import com.example.model.AodFontFamily
import java.util.Calendar
import java.util.Locale
import kotlin.math.min

/**
 * Lightweight, zero-blur GPU-safe Canvas view for rendering AOD Big Clock Widgets
 * (Minimal Slim, Digital Wide, Script Italic, and Stacked Dual-Tone) with live
 * font family, solid/gradient color tint, and size customization.
 */
class AodClockDisplayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var preset: AodClockPreset = AodClockPresets.byId(AodClockPresets.DEFAULT_PRESET_ID)
    private var customFont: AodFontFamily = AodFontFamily.PRESET_DEFAULT
    private var customColorHex: String = ""
    private var clockSizeScale: Float = 1.0f
    private var hourText: String = "03"
    private var minuteText: String = "18"
    private var subInfoText: String? = null
    private var showCloudGlyph: Boolean = false
    private var compactCardMode: Boolean = false

    private val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
    }
    private val infoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#E5E7EB")
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val bounds = Rect()

    private var cachedGradientKey: String = ""
    private var cachedShader: LinearGradient? = null

    private val slimTypeface: Typeface = Typeface.create("sans-serif-condensed-light", Typeface.NORMAL)
    private val wideTypeface: Typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    private val scriptTypeface: Typeface = Typeface.create("serif", Typeface.BOLD_ITALIC)
    private val stackedTypeface: Typeface = Typeface.create("sans-serif-black", Typeface.BOLD)

    fun setPreset(newPreset: AodClockPreset) {
        if (preset == newPreset) return
        preset = newPreset
        cachedGradientKey = ""
        invalidate()
    }

    fun getPreset(): AodClockPreset = preset

    fun setCustomFont(font: AodFontFamily) {
        if (customFont == font) return
        customFont = font
        invalidate()
    }

    fun setCustomColorHex(hex: String?) {
        val next = hex?.trim().orEmpty()
        if (customColorHex == next) return
        customColorHex = next
        cachedGradientKey = ""
        invalidate()
    }

    fun setClockSizeSp(sizeSp: Float) {
        val scale = (sizeSp / AodConfig.DEFAULT_CLOCK_SIZE_SP).coerceIn(0.55f, 1.55f)
        if (clockSizeScale == scale) return
        clockSizeScale = scale
        invalidate()
    }

    fun setTime(hour: Int, minute: Int, is24Hour: Boolean = false) {
        val displayHour = if (is24Hour) {
            hour.coerceIn(0, 23)
        } else {
            val h12 = hour % 12
            if (h12 == 0) 12 else h12
        }
        val formattedHour = if (preset.usesLeadingZero && displayHour < 10) {
            "0$displayHour"
        } else {
            displayHour.toString()
        }
        val formattedMinute = String.format(Locale.US, "%02d", minute.coerceIn(0, 59))
        if (hourText != formattedHour || minuteText != formattedMinute) {
            hourText = formattedHour
            minuteText = formattedMinute
            invalidate()
        }
    }

    fun setCurrentTime(is24Hour: Boolean) {
        val cal = Calendar.getInstance()
        setTime(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), is24Hour)
    }

    fun setSubInfo(text: String?, showCloud: Boolean) {
        subInfoText = text
        showCloudGlyph = showCloud
        invalidate()
    }

    fun setCompactCardMode(compact: Boolean) {
        if (compactCardMode == compact) return
        compactCardMode = compact
        cachedGradientKey = ""
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cachedGradientKey = ""
    }

    private fun resolveTypeface(defaultFace: Typeface): Typeface = when (customFont) {
        AodFontFamily.PRESET_DEFAULT -> defaultFace
        AodFontFamily.CONDENSED_SLIM -> slimTypeface
        AodFontFamily.SERIF_ITALIC -> scriptTypeface
        AodFontFamily.ROUNDED_BOLD -> stackedTypeface
    }

    private fun resolveColors(): Triple<Int, Int, Int> {
        if (customColorHex.isNotBlank()) {
            val tint = AodConfig.parseHexColorSafe(customColorHex, preset.startColor)
            val softer = Color.argb(
                255,
                (Color.red(tint) * 0.72f + 255 * 0.28f).toInt().coerceIn(0, 255),
                (Color.green(tint) * 0.72f + 255 * 0.28f).toInt().coerceIn(0, 255),
                (Color.blue(tint) * 0.72f + 255 * 0.28f).toInt().coerceIn(0, 255)
            )
            val deeper = Color.argb(
                255,
                (Color.red(tint) * 0.68f).toInt().coerceIn(0, 255),
                (Color.green(tint) * 0.68f).toInt().coerceIn(0, 255),
                (Color.blue(tint) * 0.68f).toInt().coerceIn(0, 255)
            )
            return Triple(softer, tint, deeper)
        }
        return Triple(preset.startColor, preset.midColor, preset.endColor)
    }

    private fun resolveGradient(w: Float, h: Float): LinearGradient {
        val key = "${preset.id}_${customColorHex}_${w.toInt()}_${h.toInt()}"
        val existing = cachedShader
        if (existing != null && cachedGradientKey == key) return existing

        val (c1, c2, c3) = resolveColors()
        val shader = when (preset.layoutType) {
            AodClockLayoutType.MINIMAL_SLIM -> LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(c1, c2, c3),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            AodClockLayoutType.SCRIPT_ITALIC -> LinearGradient(
                0f, h * 0.15f, w, h * 0.85f,
                intArrayOf(c1, c3, c2, c1),
                floatArrayOf(0f, 0.38f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
            else -> LinearGradient(
                w * 0.1f, 0f, w * 0.9f, h,
                intArrayOf(c1, c2, c3),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        cachedGradientKey = key
        cachedShader = shader
        return shader
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        try {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 4f || h <= 4f) return

            val showInfo = !subInfoText.isNullOrBlank()
            val infoBand = if (showInfo) {
                (if (compactCardMode) h * 0.24f else h * 0.18f).coerceAtLeast(18f)
            } else {
                0f
            }
            val clockAreaH = (h - infoBand).coerceAtLeast(h * 0.6f)
            val centerX = w * 0.5f
            val clockCenterY = clockAreaH * 0.52f

            val shader = resolveGradient(w, clockAreaH)

            when (preset.layoutType) {
                AodClockLayoutType.MINIMAL_SLIM -> drawMinimalSlim(canvas, w, clockAreaH, centerX, clockCenterY, shader)
                AodClockLayoutType.DIGITAL_WIDE -> drawDigitalWide(canvas, w, clockAreaH, centerX, clockCenterY, shader)
                AodClockLayoutType.SCRIPT_ITALIC -> drawScriptItalic(canvas, w, clockAreaH, centerX, clockCenterY, shader)
                AodClockLayoutType.STACKED_DUAL -> drawStackedDual(canvas, w, clockAreaH, centerX, clockCenterY)
            }

            if (showInfo) {
                drawSubInfo(canvas, w, h, infoBand)
            }
        } catch (_: Throwable) {
            // Guard against any shader/font rendering glitch on low-RAM devices
        }
    }

    private fun drawMinimalSlim(
        canvas: Canvas,
        w: Float,
        areaH: Float,
        centerX: Float,
        centerY: Float,
        shader: LinearGradient
    ) {
        val text = "$hourText:$minuteText"
        mainPaint.shader = shader
        mainPaint.typeface = resolveTypeface(slimTypeface)
        mainPaint.textSkewX = if (customFont == AodFontFamily.SERIF_ITALIC) -0.18f else 0f
        mainPaint.letterSpacing = 0.04f
        val size = (min(areaH * 0.80f, w * 0.34f) * (if (compactCardMode) 1f else clockSizeScale)).coerceAtLeast(12f)
        mainPaint.textSize = size
        mainPaint.getTextBounds(text, 0, text.length, bounds)

        canvas.save()
        canvas.scale(0.84f, 1.18f, centerX, centerY)
        canvas.drawText(text, centerX, centerY - bounds.exactCenterY(), mainPaint)
        canvas.restore()
    }

    private fun drawDigitalWide(
        canvas: Canvas,
        w: Float,
        areaH: Float,
        centerX: Float,
        centerY: Float,
        shader: LinearGradient
    ) {
        val text = "$hourText:$minuteText"
        mainPaint.shader = shader
        mainPaint.typeface = resolveTypeface(wideTypeface)
        mainPaint.textSkewX = if (customFont == AodFontFamily.SERIF_ITALIC) -0.18f else 0f
        mainPaint.letterSpacing = 0.08f
        val targetSize = (min(areaH * 0.62f, w * 0.25f) * (if (compactCardMode) 1f else clockSizeScale)).coerceAtLeast(12f)
        mainPaint.textSize = targetSize
        mainPaint.getTextBounds(text, 0, text.length, bounds)
        val scaleX = if (bounds.width() > w * 0.82f) (w * 0.82f) / bounds.width() else 1.12f

        canvas.save()
        canvas.scale(scaleX, 0.88f, centerX, centerY)
        canvas.drawText(text, centerX, centerY - bounds.exactCenterY(), mainPaint)
        canvas.restore()
    }

    private fun drawScriptItalic(
        canvas: Canvas,
        w: Float,
        areaH: Float,
        centerX: Float,
        centerY: Float,
        shader: LinearGradient
    ) {
        val text = "$hourText:$minuteText"
        mainPaint.shader = shader
        mainPaint.typeface = resolveTypeface(scriptTypeface)
        mainPaint.textSkewX = if (customFont == AodFontFamily.PRESET_DEFAULT || customFont == AodFontFamily.SERIF_ITALIC) -0.22f else 0f
        mainPaint.letterSpacing = 0.01f
        val targetSize = (min(areaH * 0.78f, w * 0.30f) * (if (compactCardMode) 1f else clockSizeScale)).coerceAtLeast(12f)
        mainPaint.textSize = targetSize
        mainPaint.getTextBounds(text, 0, text.length, bounds)
        val fitScale = min(1f, (w * 0.86f) / bounds.width().coerceAtLeast(1))

        canvas.save()
        canvas.scale(fitScale, fitScale * 1.04f, centerX, centerY)
        canvas.drawText(text, centerX, centerY - bounds.exactCenterY(), mainPaint)
        canvas.restore()
    }

    private fun drawStackedDual(
        canvas: Canvas,
        w: Float,
        areaH: Float,
        centerX: Float,
        centerY: Float
    ) {
        val (c1, c2, c3) = resolveColors()
        accentPaint.typeface = resolveTypeface(stackedTypeface)
        accentPaint.textSkewX = if (customFont == AodFontFamily.SERIF_ITALIC) -0.14f else 0f
        accentPaint.letterSpacing = 0.03f

        if (compactCardMode) {
            val hDigits = hourText.padStart(2, '0')
            val mDigits = minuteText.padStart(2, '0')
            val chars = listOf(hDigits[0], hDigits[1], mDigits[0], mDigits[1])
            val colors = listOf(c1, c2, c3, c1)
            val fontSize = min(areaH * 0.78f, w * 0.25f).coerceAtLeast(12f)
            accentPaint.textSize = fontSize
            accentPaint.getTextBounds("0", 0, 1, bounds)
            val slotW = (w * 0.78f) / 4f
            val startX = centerX - slotW * 1.5f
            chars.forEachIndexed { idx, ch ->
                accentPaint.color = colors[idx]
                canvas.drawText(
                    ch.toString(),
                    startX + idx * slotW,
                    centerY - bounds.exactCenterY(),
                    accentPaint
                )
            }
        } else {
            val hDigits = hourText.padStart(2, '0')
            val mDigits = minuteText.padStart(2, '0')
            val fontSize = (min(areaH * 0.44f, w * 0.36f) * clockSizeScale.coerceIn(0.65f, 1.25f)).coerceAtLeast(14f)
            accentPaint.textSize = fontSize
            accentPaint.getTextBounds("00", 0, 2, bounds)
            val colOffset = fontSize * 0.33f
            val rowOffset = fontSize * 0.46f

            accentPaint.color = c1
            canvas.drawText(hDigits[0].toString(), centerX - colOffset, centerY - rowOffset * 0.45f, accentPaint)
            accentPaint.color = c2
            canvas.drawText(hDigits[1].toString(), centerX + colOffset, centerY - rowOffset * 0.45f, accentPaint)

            accentPaint.color = c3
            canvas.drawText(mDigits[0].toString(), centerX - colOffset, centerY + rowOffset * 1.38f, accentPaint)
            accentPaint.color = c1
            canvas.drawText(mDigits[1].toString(), centerX + colOffset, centerY + rowOffset * 1.38f, accentPaint)
        }
    }

    private fun drawSubInfo(canvas: Canvas, w: Float, h: Float, infoBand: Float) {
        val text = subInfoText ?: return
        infoPaint.textSize = (infoBand * (if (compactCardMode) 0.40f else 0.46f))
            .coerceIn(if (compactCardMode) 9f else 13f, if (compactCardMode) 15f else 22f)
        val textW = infoPaint.measureText(text)
        val cloudW = if (showCloudGlyph) infoPaint.textSize * 1.45f else 0f
        val totalW = textW + cloudW
        val textCenterX = (w - totalW) * 0.5f + textW * 0.5f
        val baseY = h - infoBand * 0.30f

        canvas.drawText(text, textCenterX, baseY, infoPaint)

        if (showCloudGlyph) {
            val cx = (w - totalW) * 0.5f + textW + cloudW * 0.56f
            val cy = baseY - infoPaint.textSize * 0.30f
            val r = infoPaint.textSize * 0.30f
            canvas.drawCircle(cx - r * 0.65f, cy + r * 0.12f, r * 0.72f, cloudPaint)
            canvas.drawCircle(cx, cy - r * 0.20f, r * 0.85f, cloudPaint)
            canvas.drawCircle(cx + r * 0.72f, cy + r * 0.14f, r * 0.66f, cloudPaint)
            canvas.drawRect(cx - r * 0.7f, cy + r * 0.1f, cx + r * 0.72f, cy + r * 0.80f, cloudPaint)
        }
    }
}
