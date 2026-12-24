package com.example.ui.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.random.Random

/**
 * Frosted Cobalt-Slate Liquid Glass Weather Widget replicating the left home card:
 * - Translucent deep frost blue gradient with crisp rim highlight and delicate snow speckles
 * - City + location indicator, crisp large temperature (-8°), snow cloud vector, condition, High/Low
 */
class FrostedWeatherWidgetView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var city: String = "Sapporo"
    private var tempC: Int = -8
    private var condition: String = "Snow Showers"
    private var highC: Int = -3
    private var lowC: Int = -12

    private val rect = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val cityPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFAFFFFFF.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val tempPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val condPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF2FFFFFF.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val hiLoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xD9F8FAFC.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val snowflakes = Array(18) { idx ->
        val rng = Random(31 + idx * 17)
        floatArrayOf(rng.nextFloat(), rng.nextFloat(), 0.7f + rng.nextFloat() * 1.4f, rng.nextInt(45, 130).toFloat())
    }

    private var lastW = -1f
    private var lastH = -1f

    fun bindWeather(city: String, tempC: Int, condition: String, highC: Int, lowC: Int) {
        this.city = city
        this.tempC = tempC
        this.condition = condition
        this.highC = highC
        this.lowC = lowC
        contentDescription = "$city $tempC degrees $condition High $highC Low $lowC"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        val pad = 1.5f * density
        rect.set(pad, pad, w - pad, h - pad)
        val corner = 24f * density

        if (w != lastW || h != lastH) {
            lastW = w
            lastH = h
            bgPaint.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(0x38FFFFFF, 0x1CD8ECFF, 0x2C93C5FD),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            rimPaint.strokeWidth = (1.35f * density).coerceAtLeast(1.3f)
            rimPaint.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(0xFAFFFFFF.toInt(), 0x52BAE6FD, 0xE6FFFFFF.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            glossPaint.shader = LinearGradient(
                0f, rect.top, 0f, rect.top + h * 0.44f,
                intArrayOf(0x4EFFFFFF, Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }

        // Transparent frosted crystal glass + subtle sheen + water-drop rim
        canvas.drawRoundRect(rect, corner, corner, bgPaint)
        canvas.drawRoundRect(rect, corner, corner, glossPaint)
        for (flake in snowflakes) {
            snowPaint.color = Color.argb((flake[3] * 0.72f).toInt(), 255, 255, 255)
            canvas.drawCircle(
                rect.left + w * 0.10f + flake[0] * w * 0.80f,
                rect.top + h * 0.12f + flake[1] * h * 0.76f,
                flake[2] * density,
                snowPaint
            )
        }
        canvas.drawRoundRect(rect, corner, corner, rimPaint)

        val insetX = 14f * density
        val topPad = 14f * density

        // City title
        cityPaint.textSize = (14.5f * density).coerceAtMost(h * 0.13f)
        val cityY = topPad + cityPaint.textSize * 0.9f
        canvas.drawText("$city ↗", insetX, cityY, cityPaint)

        // Large temperature readout (-8°)
        tempPaint.textSize = (42f * density).coerceAtMost(h * 0.34f)
        val tempY = cityY + tempPaint.textSize * 0.96f
        canvas.drawText("${tempC}°", insetX, tempY, tempPaint)

        // Snow cloud glyph
        val cloudY = h - 42f * density
        val cloudR = 6.5f * density
        snowPaint.color = 0xF5FFFFFF.toInt()
        canvas.drawCircle(insetX + cloudR * 0.9f, cloudY, cloudR * 0.75f, snowPaint)
        canvas.drawCircle(insetX + cloudR * 1.75f, cloudY - cloudR * 0.25f, cloudR * 0.92f, snowPaint)
        canvas.drawCircle(insetX + cloudR * 2.55f, cloudY + cloudR * 0.06f, cloudR * 0.65f, snowPaint)
        canvas.drawRect(insetX + cloudR * 0.9f, cloudY, insetX + cloudR * 2.55f, cloudY + cloudR * 0.75f, snowPaint)

        // Tiny falling snow dots under cloud
        for (d in 0..2) {
            canvas.drawCircle(insetX + cloudR * (0.95f + d * 0.78f), cloudY + cloudR * 1.25f, 1.3f * density, snowPaint)
        }

        // Condition & Hi/Lo footer
        condPaint.textSize = (11.8f * density).coerceAtMost(h * 0.10f)
        canvas.drawText(condition, insetX, h - 22f * density, condPaint)

        hiLoPaint.textSize = (11.2f * density).coerceAtMost(h * 0.095f)
        canvas.drawText("H:${highC}°  L:${lowC}°", insetX, h - 9f * density, hiLoPaint)
    }
}
