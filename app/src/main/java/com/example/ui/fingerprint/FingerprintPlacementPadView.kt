package com.example.ui.fingerprint

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import com.example.R
import com.example.model.LockFingerprintPlacementMath

/**
 * Interactive safe-zone fingerprint placement pad used in Launcher Settings.
 * Renders the top Clock exclusion band, bottom Shortcuts & Nav Bar exclusion band,
 * and allows dragging the glowing fingerprint ring strictly within the safe zone.
 */
class FingerprintPlacementPadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var normX: Float = 0.50f
    private var normY: Float = 0.86f
    private var accentColor: Int = 0xFF38BDF8.toInt()
    private var onPositionChanged: ((normX: Float, normY: Float) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val outerRect = RectF()
    private val clockZoneRect = RectF()
    private val bottomZoneRect = RectF()
    private val safeZoneRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val exclusionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x48EF4444
    }
    private val safeZoneBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = 0x7793C5FD
        pathEffect = DashPathEffect(floatArrayOf(8f * density, 6f * density), 0f)
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
        color = 0x66FFFFFF
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 11f * density
    }
    private val fpHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fpRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
    }
    private val fpArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 1.8f * density
    }

    private val clockLabel = context.getString(R.string.fp_placement_pad_clock_zone)
    private val navLabel = context.getString(R.string.fp_placement_pad_nav_zone)

    private var lastGradientH = -1f

    fun setPlacement(x: Float, y: Float, primaryColor: Int = accentColor) {
        normX = x.coerceIn(0f, 1f)
        normY = y.coerceIn(0f, 1f)
        accentColor = primaryColor
        invalidate()
    }

    fun setOnPositionChangedListener(listener: ((Float, Float) -> Unit)?) {
        onPositionChanged = listener
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                updateFromTouch(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                updateFromTouch(event.x, event.y)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateFromTouch(touchX: Float, touchY: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val clockBottom = h * CLOCK_ZONE_FRACTION
        val bottomTop = h * (1f - BOTTOM_ZONE_FRACTION)
        val scannerSize = 34f * density
        val horizontalPad = 14f * density

        val minX = horizontalPad + scannerSize * 0.5f
        val maxX = (w - horizontalPad - scannerSize * 0.5f).coerceAtLeast(minX + 1f)
        val minY = clockBottom + 8f * density + scannerSize * 0.5f
        val maxY = (bottomTop - 8f * density - scannerSize * 0.5f).coerceAtLeast(minY + 1f)

        val nx = ((touchX - minX) / (maxX - minX)).coerceIn(0f, 1f)
        val ny = ((touchY - minY) / (maxY - minY)).coerceIn(0f, 1f)
        normX = nx
        normY = ny
        invalidate()
        onPositionChanged?.invoke(nx, ny)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val corner = 20f * density
        outerRect.set(1f * density, 1f * density, w - 1f * density, h - 1f * density)
        if (lastGradientH != h) {
            lastGradientH = h
            bgPaint.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(0xCC0D2859.toInt(), 0xCC164691.toInt(), 0xCC091836.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(outerRect, corner, corner, bgPaint)

        val clockBottom = h * CLOCK_ZONE_FRACTION
        val bottomTop = h * (1f - BOTTOM_ZONE_FRACTION)

        clockZoneRect.set(outerRect.left, outerRect.top, outerRect.right, clockBottom)
        canvas.drawRoundRect(clockZoneRect, corner, corner, exclusionPaint)
        canvas.drawText(clockLabel, w * 0.5f, clockBottom * 0.56f, labelPaint)

        bottomZoneRect.set(outerRect.left, bottomTop, outerRect.right, outerRect.bottom)
        canvas.drawRoundRect(bottomZoneRect, corner, corner, exclusionPaint)
        canvas.drawText(navLabel, w * 0.5f, (bottomTop + outerRect.bottom) * 0.54f, labelPaint)

        val scannerSize = 34f * density
        val placement = LockFingerprintPlacementMath.computeClampedCenterPx(
            containerWidthPx = w,
            containerHeightPx = h,
            clockBottomPx = clockBottom,
            bottomBarTopPx = bottomTop,
            scannerWidthPx = scannerSize,
            scannerHeightPx = scannerSize,
            normX = normX,
            normY = normY,
            horizontalPaddingPx = 14f * density,
            topGapPx = 8f * density,
            bottomGapPx = 8f * density
        )

        safeZoneRect.set(
            placement.minCenterX - scannerSize * 0.5f,
            placement.minCenterY - scannerSize * 0.5f,
            placement.maxCenterX + scannerSize * 0.5f,
            placement.maxCenterY + scannerSize * 0.5f
        )
        canvas.drawRoundRect(safeZoneRect, 12f * density, 12f * density, safeZoneBorderPaint)

        val r = scannerSize * 0.44f
        fpHaloPaint.color = ColorUtils.setAlphaComponent(accentColor, 68)
        canvas.drawCircle(placement.centerX, placement.centerY, r * 1.45f, fpHaloPaint)

        fpRingPaint.color = ColorUtils.blendARGB(accentColor, 0xFFFFFFFF.toInt(), 0.45f)
        canvas.drawCircle(placement.centerX, placement.centerY, r, fpRingPaint)

        fpArcPaint.color = 0xE6FFFFFF.toInt()
        for (i in 0..2) {
            val ar = r * (0.35f + i * 0.22f)
            canvas.drawArc(
                placement.centerX - ar,
                placement.centerY - ar,
                placement.centerX + ar,
                placement.centerY + ar,
                210f,
                140f,
                false,
                fpArcPaint
            )
        }

        canvas.drawRoundRect(outerRect, corner, corner, outlinePaint)
    }

    companion object {
        private const val CLOCK_ZONE_FRACTION = 0.28f
        private const val BOTTOM_ZONE_FRACTION = 0.17f
    }
}
