package com.example.ui.notifications

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import java.util.Calendar
import java.util.Locale

/**
 * Geometric stencil-segmented translucent digital clock matching the Notification Center reference ("20:11"):
 * heavy rounded tabular digits carved cleanly with diagonal/vertical stencil channels and metallic silver glass fill.
 */
class NotificationStencilClockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var customHour: Int? = null
    private var customMinute: Int? = null

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        color = 0x80FFFFFF.toInt()
    }

    private val stencilCutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.FILL
    }

    private val slashPath = Path()
    private val glyphRect = RectF()
    private var formattedTime = formatCurrentTime()
    private var cachedHeight = -1

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun updateTimeNow() {
        customHour = null
        customMinute = null
        formattedTime = formatCurrentTime()
        invalidate()
    }

    fun setCustomTime(hour24: Int, minute: Int) {
        customHour = hour24.coerceIn(0, 23)
        customMinute = minute.coerceIn(0, 59)
        formattedTime = String.format(Locale.US, "%02d:%02d", customHour, customMinute)
        invalidate()
    }

    fun getDisplayedTime(): String = formattedTime

    private fun formatCurrentTime(): String {
        val h = customHour
        val m = customMinute
        if (h != null && m != null) {
            return String.format(Locale.US, "%02d:%02d", h, m)
        }
        val cal = Calendar.getInstance()
        return String.format(
            Locale.US,
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val desiredH = (84f * density).toInt()
        val desiredW = (268f * density).toInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        val textSize = (h * 0.90f).coerceAtLeast(36f * density)
        textPaint.textSize = textSize
        strokePaint.textSize = textSize
        strokePaint.strokeWidth = 1.4f * density

        if (cachedHeight != height) {
            cachedHeight = height
            textPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    0xB8F1F5F9.toInt(),
                    0x8CCBD5E1.toInt(),
                    0x9E94A3B8.toInt()
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        val timeText = formattedTime
        val fm = textPaint.fontMetrics
        val baselineY = (h / 2f) - ((fm.ascent + fm.descent) / 2f)
        val centerX = w / 2f

        val saveCount = canvas.saveLayer(0f, 0f, w, h, null)

        canvas.drawText(timeText, centerX, baselineY, textPaint)
        canvas.drawText(timeText, centerX, baselineY, strokePaint)

        // Carve crisp stencil channels across digits matching the 20:11 reference geometry
        val measuredWidth = textPaint.measureText(timeText)
        val startX = centerX - measuredWidth / 2f
        val cutWidth = (2.6f * density).coerceAtLeast(2f)
        val topY = h * 0.08f
        val bottomY = h * 0.92f
        val midY = h * 0.52f

        var cursorX = startX
        for (i in timeText.indices) {
            val ch = timeText[i]
            val charW = textPaint.measureText(timeText, i, i + 1)
            val cx = cursorX + charW * 0.5f
            when (ch) {
                '0', '6', '8', '9' -> {
                    // Vertical top+bottom split like '0' in reference
                    glyphRect.set(cx - cutWidth * 0.55f, topY, cx + cutWidth * 0.55f, h * 0.34f)
                    canvas.drawRect(glyphRect, stencilCutPaint)
                    glyphRect.set(cx - cutWidth * 0.55f, h * 0.66f, cx + cutWidth * 0.55f, bottomY)
                    canvas.drawRect(glyphRect, stencilCutPaint)
                }
                '1' -> {
                    // Horizontal serif/stem stencil split like '11' in reference
                    slashPath.reset()
                    slashPath.moveTo(cx - charW * 0.38f, h * 0.36f)
                    slashPath.lineTo(cx + charW * 0.32f, h * 0.24f)
                    slashPath.lineTo(cx + charW * 0.32f, h * 0.24f + cutWidth)
                    slashPath.lineTo(cx - charW * 0.38f, h * 0.36f + cutWidth)
                    slashPath.close()
                    canvas.drawPath(slashPath, stencilCutPaint)
                }
                '2', '3', '4', '5', '7' -> {
                    // Angled horizontal stencil gap through upper/lower stems
                    slashPath.reset()
                    slashPath.moveTo(cursorX + charW * 0.14f, midY - cutWidth * 0.5f)
                    slashPath.lineTo(cursorX + charW * 0.88f, midY - cutWidth * 1.4f)
                    slashPath.lineTo(cursorX + charW * 0.88f, midY - cutWidth * 0.2f)
                    slashPath.lineTo(cursorX + charW * 0.14f, midY + cutWidth * 0.7f)
                    slashPath.close()
                    canvas.drawPath(slashPath, stencilCutPaint)
                }
            }
            cursorX += charW
        }

        canvas.restoreToCount(saveCount)
    }
}
