package com.example.ui.glass

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewParent
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.example.R
import com.example.model.GlassThemeConfig
import com.example.model.SliderStylePreset
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Translucent Liquid Glass vertical slider (Portrait "P" mode):
 * - Bulletproof activePointerId tracking & parent.requestDisallowInterceptTouchEvent(true)
 * - Clamped vertical coordinates with zero ACTION_CANCEL reset-to-zero bug
 * - One-tap quick action on bottom circular icon (Mute/Unmute or Auto/Manual Brightness)
 */
class LiquidGlassVerticalSliderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface OnSliderChangeListener {
        fun onProgressChanged(progress: Float, fromUser: Boolean)
        fun onSliderReleased(progress: Float) {}
        fun onDragStateChanged(isDragging: Boolean) {}
    }

    private var progress: Float = 0.5f
    private var iconDrawable: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_sun_brightness)
    private var listener: OnSliderChangeListener? = null
    private var onIconClickListener: (() -> Unit)? = null
    private var quickToggleActive: Boolean = false
    private var lastHapticStep = -1

    private var sliderStyle: SliderStylePreset = SliderStylePreset.LUMINOUS_WHITE
    private var showTicks: Boolean = true
    private var showReadout: Boolean = true
    private var glassOpacity: Float = 0.24f
    private var glassTintColor: Int = Color.WHITE
    private var glowIntensity: Float = 0.65f

    private val trackRect = RectF()
    private val fillRect = RectF()
    private val clipPath = Path()
    private val badgeRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val meniscusPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val circleBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var downEventTime = 0L
    private var startedInIconZone = false
    private var isDragging = false

    init {
        isClickable = true
        isFocusable = true
        minimumWidth = (56 * resources.displayMetrics.density).toInt()
        minimumHeight = (130 * resources.displayMetrics.density).toInt()
    }

    fun setIconResource(@DrawableRes iconRes: Int) {
        iconDrawable = ContextCompat.getDrawable(context, iconRes)?.mutate()
        invalidate()
    }

    fun setQuickToggleActive(active: Boolean) {
        if (quickToggleActive != active) {
            quickToggleActive = active
            invalidate()
        }
    }

    fun setOnIconClickListener(listener: (() -> Unit)?) {
        onIconClickListener = listener
    }

    fun applyThemeConfig(config: GlassThemeConfig) {
        sliderStyle = config.sliderStyle
        showTicks = config.showSliderTicks
        showReadout = config.showSliderReadout
        glassOpacity = config.panelOpacity
        glassTintColor = config.panelTintColor
        glowIntensity = config.panelGlowIntensity
        invalidate()
    }

    fun setProgress(value: Float, notifyListener: Boolean = false) {
        if (isDragging) return
        val clamped = value.coerceIn(0f, 1f)
        if (abs(progress - clamped) < 0.002f && !notifyListener) return
        progress = clamped
        if (notifyListener) {
            listener?.onProgressChanged(progress, false)
        }
        invalidate()
    }

    fun getProgress(): Float = progress

    fun isActivelyDragging(): Boolean = isDragging

    fun setOnSliderChangeListener(listener: OnSliderChangeListener?) {
        this.listener = listener
    }

    private fun ensureTrackBounds(): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return false
        val inset = 2f * resources.displayMetrics.density
        trackRect.set(inset, inset, (w - inset).coerceAtLeast(inset + 1f), (h - inset).coerceAtLeast(inset + 1f))
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!ensureTrackBounds()) return

        val density = resources.displayMetrics.density
        val cornerRadius = (trackRect.width() * 0.48f).coerceAtMost(32f * density)

        clipPath.reset()
        clipPath.addRoundRect(trackRect, cornerRadius, cornerRadius, Path.Direction.CW)

        val trackTopAlpha = (30 + glassOpacity * 75).toInt().coerceIn(28, 110)
        val trackBottomAlpha = (20 + glassOpacity * 55).toInt().coerceIn(18, 85)
        bgPaint.shader = LinearGradient(
            trackRect.left,
            trackRect.top,
            trackRect.right,
            trackRect.bottom,
            intArrayOf(
                ColorUtils.setAlphaComponent(glassTintColor, trackTopAlpha),
                ColorUtils.setAlphaComponent(0xFF0C1426.toInt(), (95 - trackBottomAlpha / 3).coerceIn(45, 110)),
                ColorUtils.setAlphaComponent(glassTintColor, trackBottomAlpha)
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(trackRect, cornerRadius, cornerRadius, bgPaint)

        val saveCount = canvas.save()
        canvas.clipPath(clipPath)

        val fillHeight = (trackRect.height() * progress).coerceIn(0f, trackRect.height())
        val fillTop = (trackRect.bottom - fillHeight).coerceAtLeast(trackRect.top)
        fillRect.set(trackRect.left, fillTop, trackRect.right, trackRect.bottom)

        if (fillHeight > 2f) {
            val pressBoost = if (isDragging) 28 else 0
            fillPaint.shader = when (sliderStyle) {
                SliderStylePreset.LUMINOUS_WHITE -> LinearGradient(
                    fillRect.left,
                    fillRect.top,
                    fillRect.right,
                    fillRect.bottom,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(Color.WHITE, (165 + pressBoost).coerceAtMost(218)),
                        ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), (135 + pressBoost).coerceAtMost(190)),
                        ColorUtils.setAlphaComponent(Color.WHITE, (175 + pressBoost).coerceAtMost(224))
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                SliderStylePreset.TINTED_GLASS -> LinearGradient(
                    fillRect.left,
                    fillRect.top,
                    fillRect.right,
                    fillRect.bottom,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(0xFF7CE8FF.toInt(), (158 + pressBoost).coerceAtMost(210)),
                        ColorUtils.setAlphaComponent(glassTintColor, (124 + pressBoost).coerceAtMost(175)),
                        ColorUtils.setAlphaComponent(0xFF4D8BFF.toInt(), (142 + pressBoost).coerceAtMost(195))
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                SliderStylePreset.SMOKED_MINIMAL -> LinearGradient(
                    fillRect.centerX(),
                    fillRect.top,
                    fillRect.centerX(),
                    fillRect.bottom,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(Color.WHITE, (112 + pressBoost).coerceAtMost(155)),
                        ColorUtils.setAlphaComponent(0xFF94A3B8.toInt(), (82 + pressBoost).coerceAtMost(120))
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(fillRect, cornerRadius, cornerRadius, fillPaint)

            val knobRad = (trackRect.width() * 0.16f).coerceIn(6f * density, 11f * density)
            val knobCy = (fillTop + knobRad + 4f * density).coerceIn(trackRect.top + knobRad + 4f * density, trackRect.bottom - 52f * density)
            meniscusPaint.shader = null
            meniscusPaint.color = if (isDragging) 0xFAFFFFFF.toInt() else 0xD4FFFFFF.toInt()
            canvas.drawCircle(trackRect.centerX(), knobCy, knobRad, meniscusPaint)
        }

        if (showTicks) {
            val tickCount = 10
            val centerX = trackRect.centerX()
            for (i in 1..tickCount) {
                val fraction = i / (tickCount + 1f)
                val y = trackRect.bottom - trackRect.height() * fraction
                if (y > trackRect.bottom - 64f * density) continue
                val isMajor = i % 2 == 0
                val halfLen = if (isMajor) trackRect.width() * 0.21f else trackRect.width() * 0.12f
                val isCovered = y >= fillTop

                tickPaint.strokeWidth = if (isMajor) 1.7f * density else 1.15f * density
                tickPaint.color = if (isCovered) 0x85FFFFFF.toInt() else 0x48FFFFFF
                canvas.drawLine(centerX - halfLen, y, centerX + halfLen, y, tickPaint)
            }
        }

        val circleRadius = (trackRect.width() * 0.34f).coerceIn(16f * density, 22f * density)
        val circleCx = trackRect.centerX()
        val circleCy = trackRect.bottom - circleRadius - 8f * density

        circleBadgePaint.shader = RadialGradient(
            circleCx - circleRadius * 0.22f,
            circleCy - circleRadius * 0.28f,
            circleRadius * 1.25f,
            if (quickToggleActive) {
                intArrayOf(0xFFBAE6FD.toInt(), 0xFF7DD3FC.toInt(), 0xFF38BDF8.toInt())
            } else {
                intArrayOf(0xFFFFFFFF.toInt(), 0xFFE2F1FF.toInt(), 0xFFC7E0FA.toInt())
            },
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(circleCx, circleCy, circleRadius, circleBadgePaint)

        badgeBorderPaint.strokeWidth = 1.2f * density
        badgeBorderPaint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(circleCx, circleCy, circleRadius, badgeBorderPaint)

        iconDrawable?.let { icon ->
            val iconSize = (circleRadius * 1.05f).toInt()
            val iconLeft = (circleCx - iconSize / 2f).toInt()
            val iconTop = (circleCy - iconSize / 2f).toInt()
            icon.setTint(0xFF0F172A.toInt())
            icon.setBounds(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
            icon.draw(canvas)
        }

        val pct = (progress * 100f).roundToInt().coerceIn(0, 100)
        if (showReadout) {
            val pillW = (trackRect.width() * 0.62f).coerceAtLeast(32f * density)
            val pillH = 20f * density
            val pillBottom = circleCy - circleRadius - 6f * density
            badgeRect.set(
                trackRect.centerX() - pillW / 2f,
                pillBottom - pillH,
                trackRect.centerX() + pillW / 2f,
                pillBottom
            )
            badgePaint.color = 0xEEFFFFFF.toInt()
            canvas.drawRoundRect(badgeRect, pillH / 2f, pillH / 2f, badgePaint)
            badgeBorderPaint.strokeWidth = 1f * density
            badgeBorderPaint.color = 0x807CE8FF.toInt()
            canvas.drawRoundRect(badgeRect, pillH / 2f, pillH / 2f, badgeBorderPaint)

            badgeTextPaint.textSize = 11f * density
            badgeTextPaint.color = 0xFF0F172A.toInt()
            val textY = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
            canvas.drawText(pct.toString(), badgeRect.centerX(), textY, badgeTextPaint)
        }

        canvas.restoreToCount(saveCount)

        val borderAlpha = ((if (isDragging) 145 else 95) + glowIntensity * 125).toInt().coerceIn(85, 245)
        borderPaint.strokeWidth = (if (isDragging) 1.8f else 1.35f) * density
        borderPaint.shader = LinearGradient(
            trackRect.left,
            trackRect.top,
            trackRect.right,
            trackRect.bottom,
            intArrayOf(
                ColorUtils.setAlphaComponent(Color.WHITE, borderAlpha),
                ColorUtils.setAlphaComponent(0xFF7CE8FF.toInt(), (borderAlpha * 0.55f).toInt()),
                ColorUtils.setAlphaComponent(Color.WHITE, (borderAlpha * 0.85f).toInt())
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(trackRect, cornerRadius, cornerRadius, borderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        ensureTrackBounds()
        val density = resources.displayMetrics.density
        val iconHitMinY = trackRect.bottom - (52f * density).coerceAtMost(trackRect.height() * 0.36f)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestDisallowInterceptAncestors(true)
                val idx = event.actionIndex
                activePointerId = event.getPointerId(idx)
                downX = event.getX(idx)
                downY = event.getY(idx)
                downEventTime = event.eventTime
                startedInIconZone = onIconClickListener != null && downY >= iconHitMinY

                if (!startedInIconZone) {
                    setDraggingState(true)
                    updateFromTouch(downY)
                } else {
                    setDraggingState(false)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> return true

            MotionEvent.ACTION_MOVE -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return false
                requestDisallowInterceptAncestors(true)
                val y = event.getY(idx)
                if (!isDragging) {
                    if (abs(y - downY) >= touchSlop) {
                        setDraggingState(true)
                        updateFromTouch(y)
                    }
                } else {
                    updateFromTouch(y)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val upIdx = event.actionIndex
                val upId = event.getPointerId(upIdx)
                if (upId == activePointerId) {
                    val newIdx = if (upIdx == 0) 1 else 0
                    if (newIdx < event.pointerCount) {
                        activePointerId = event.getPointerId(newIdx)
                        downX = event.getX(newIdx)
                        downY = event.getY(newIdx)
                    } else {
                        finishDragWithoutReset()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                val idx = if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                    event.findPointerIndex(activePointerId)
                } else -1
                val upY = if (idx >= 0) event.getY(idx) else downY
                val wasIconTap = startedInIconZone &&
                    !isDragging &&
                    abs(upY - downY) < touchSlop &&
                    (event.eventTime - downEventTime) < 420L

                if (wasIconTap) {
                    finishDragWithoutReset()
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onIconClickListener?.invoke()
                } else {
                    if (isDragging && idx >= 0) {
                        updateFromTouch(upY)
                    }
                    val finalProgress = progress
                    val hadDrag = isDragging
                    finishDragWithoutReset()
                    if (hadDrag) {
                        listener?.onSliderReleased(finalProgress)
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                val finalProgress = progress
                val hadDrag = isDragging
                finishDragWithoutReset()
                if (hadDrag) {
                    listener?.onSliderReleased(finalProgress)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun finishDragWithoutReset() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        startedInIconZone = false
        setDraggingState(false)
        requestDisallowInterceptAncestors(false)
        invalidate()
    }

    private fun setDraggingState(dragging: Boolean) {
        if (isDragging == dragging) return
        isDragging = dragging
        listener?.onDragStateChanged(dragging)
        invalidate()
    }

    private fun requestDisallowInterceptAncestors(disallow: Boolean) {
        var p: ViewParent? = parent
        while (p != null) {
            p.requestDisallowInterceptTouchEvent(disallow)
            p = p.parent
        }
    }

    private fun updateFromTouch(rawY: Float) {
        if (!ensureTrackBounds()) return
        val h = trackRect.height().coerceAtLeast(1f)
        val clampedY = rawY.coerceIn(trackRect.top, trackRect.bottom)
        val next = ((trackRect.bottom - clampedY) / h).coerceIn(0f, 1f)
        progress = next
        val step = (progress * 20f).roundToInt()
        if (step != lastHapticStep) {
            lastHapticStep = step
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        listener?.onProgressChanged(progress, true)
        invalidate()
    }
}
