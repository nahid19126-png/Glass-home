package com.example.ui.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import com.example.model.GlassThemeConfig
import com.example.model.IconStylePreset

class LiquidGlassIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var renderedBitmap: Bitmap? = null
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pressedSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val destRect = RectF()
    private val pressedRect = RectF()

    private var currentKey: String = ""
    private var currentDrawable: Drawable? = null
    private var currentStyle: IconStylePreset = IconStylePreset.BLACK_3D
    private var currentTint: Int? = null
    private var currentScale: Float = 0.68f
    private var currentThemeConfig: GlassThemeConfig = GlassThemeConfig()
    private var isPressedGlow: Boolean = false

    fun bindIcon(
        key: String,
        drawable: Drawable?,
        style: IconStylePreset,
        tintOverride: Int?,
        iconScale: Float,
        themeConfig: GlassThemeConfig
    ) {
        currentKey = key
        currentDrawable = drawable
        currentStyle = style
        currentTint = tintOverride
        currentScale = iconScale
        currentThemeConfig = themeConfig
        rebuildBitmapIfSized()
        invalidate()
    }

    fun setPressedVisualState(pressed: Boolean) {
        if (isPressedGlow == pressed) return
        isPressedGlow = pressed
        animate().cancel()
        if (pressed) {
            animate()
                .scaleX(0.95f)
                .scaleY(0.95f)
                .setDuration(75L)
                .start()
        } else {
            animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(200L)
                .setInterpolator(OvershootInterpolator(1.45f))
                .start()
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildBitmapIfSized()
    }

    private fun rebuildBitmapIfSized() {
        val size = minOf(width, height)
        if (size <= 0 || currentKey.isEmpty()) return
        renderedBitmap = LiquidGlassIconEngine.getOrCreateLiquidGlassIcon(
            cacheKey = currentKey,
            sourceDrawable = currentDrawable,
            sizePx = size,
            style = currentStyle,
            tintColorOverride = currentTint,
            iconScale = currentScale,
            themeConfig = currentThemeConfig
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = renderedBitmap ?: return
        if (bmp.isRecycled) return
        val size = minOf(width, height).toFloat()
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        destRect.set(left, top, left + size, top + size)
        canvas.drawBitmap(bmp, null, destRect, bitmapPaint)

        if (isPressedGlow) {
            val pad = size * 0.085f
            pressedRect.set(left + pad, top + pad, left + size - pad, top + size - pad)
            val corner = pressedRect.width() * 0.28f
            pressedSheenPaint.shader = LinearGradient(
                pressedRect.left,
                pressedRect.top,
                pressedRect.right,
                pressedRect.bottom,
                intArrayOf(0x52FFFFFF, 0x247CE8FF, 0x3DFFFFFF),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(pressedRect, corner, corner, pressedSheenPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                setPressedVisualState(true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                setPressedVisualState(false)
            }
        }
        return super.onTouchEvent(event)
    }
}
