package com.example.ui.glass

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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
 * Dark Smoky Liquid Glass horizontal slider capsule matching the Control Panel modular bars:
 * - Bulletproof activePointerId touch tracking + ancestor requestDisallowInterceptTouchEvent(true)
 *   so swiping right never steals touch or snaps/resets to 0 on ACTION_CANCEL or secondary pointers.
 * - One-tap quick action on the start icon (Mute/Unmute for Volume; Auto/Manual for Brightness)
 *   without interfering with smooth horizontal track dragging.
 */
class LiquidGlassHorizontalSliderView @JvmOverloads constructor(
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
    private var glassOpacity: Float = 0.65f
    private var glowIntensity: Float = 0.78f

    private val trackRect = RectF()
    private val fillRect = RectF()
    private val clipPath = Path()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val meniscusPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }
    private val readoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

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
        minimumHeight = (54 * resources.displayMetrics.density).toInt()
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
        glassOpacity = (0.28f + config.panelOpacity * 0.45f).coerceIn(0.26f, 0.72f)
        glowIntensity = config.panelGlowIntensity.coerceAtLeast(0.78f)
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
        val inset = 1.5f * resources.displayMetrics.density
        trackRect.set(inset, inset, (w - inset).coerceAtLeast(inset + 1f), (h - inset).coerceAtLeast(inset + 1f))
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!ensureTrackBounds()) return

        val density = resources.displayMetrics.density
        val cornerRadius = trackRect.height() / 2f

        clipPath.reset()
        clipPath.addRoundRect(trackRect, cornerRadius, cornerRadius, Path.Direction.CW)

        // 1. Soft translucent frosted glass capsule housing
        val topAlpha = (glassOpacity * 158).toInt().coerceIn(48, 152)
        val botAlpha = (glassOpacity * 116).toInt().coerceIn(36, 128)
        bgPaint.shader = LinearGradient(
            trackRect.left,
            trackRect.top,
            trackRect.right,
            trackRect.bottom,
            intArrayOf(
                ColorUtils.setAlphaComponent(0xFFDCE8FA.toInt(), topAlpha),
                ColorUtils.setAlphaComponent(0xFF0F172A.toInt(), botAlpha)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(trackRect, cornerRadius, cornerRadius, bgPaint)

        val saveCount = canvas.save()
        canvas.clipPath(clipPath)

        // 2. Proportional luminous frosted pearl fill from left
        val minTipX = (trackRect.left + trackRect.height() * 0.92f).coerceAtMost(trackRect.right)
        val fillRight = if (progress <= 0.005f) {
            trackRect.left
        } else {
            (trackRect.left + trackRect.width() * progress).coerceIn(minTipX, trackRect.right)
        }
        val fillWidth = (fillRight - trackRect.left).coerceAtLeast(0f)
        fillRect.set(trackRect.left, trackRect.top, fillRight, trackRect.bottom)

        if (fillWidth > 4f) {
            val boost = if (isDragging) 24 else 0
            fillPaint.shader = when (sliderStyle) {
                SliderStylePreset.LUMINOUS_WHITE -> LinearGradient(
                    fillRect.left, fillRect.top, fillRect.right, fillRect.bottom,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(0xFFF1F5F9.toInt(), (182 + boost).coerceAtMost(228)),
                        ColorUtils.setAlphaComponent(0xFFFFFFFF.toInt(), (164 + boost).coerceAtMost(218))
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                SliderStylePreset.TINTED_GLASS -> LinearGradient(
                    fillRect.left, fillRect.top, fillRect.right, fillRect.bottom,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(0xFFBAE6FD.toInt(), (172 + boost).coerceAtMost(218)),
                        ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), (192 + boost).coerceAtMost(234))
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                SliderStylePreset.SMOKED_MINIMAL -> LinearGradient(
                    fillRect.left, fillRect.top, fillRect.right, fillRect.bottom,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(0xFF94A3B8.toInt(), (135 + boost).coerceAtMost(185)),
                        ColorUtils.setAlphaComponent(0xFFCBD5E1.toInt(), (165 + boost).coerceAtMost(210))
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(fillRect, cornerRadius, cornerRadius, fillPaint)

            // Soft glowing circular lens thumb at tip matching 38794_2.png
            val knobRad = (trackRect.height() * 0.21f).coerceIn(7f * density, 13f * density)
            val knobCx = (fillRight - cornerRadius * 0.42f).coerceIn(trackRect.left + cornerRadius, trackRect.right - knobRad - 4f * density)
            meniscusPaint.shader = null
            meniscusPaint.color = if (isDragging) 0xFAFFFFFF.toInt() else 0xD4FFFFFF.toInt()
            canvas.drawCircle(knobCx, trackRect.centerY(), knobRad, meniscusPaint)
        }

        // 3. Subtle graduated ticks
        if (showTicks && trackRect.width() > 140f * density) {
            val cy = trackRect.centerY()
            val startX = trackRect.left + 52f * density
            val endX = trackRect.right - 46f * density
            val span = (endX - startX).coerceAtLeast(1f)
            val tickCount = 6
            for (i in 0..tickCount) {
                val x = startX + span * (i / tickCount.toFloat())
                val halfH = if (i % 2 == 0) 5f * density else 3f * density
                val covered = x <= fillRight
                tickPaint.strokeWidth = 1.2f * density
                tickPaint.color = if (covered) 0x320F172A else 0x36FFFFFF
                canvas.drawLine(x, cy - halfH, x, cy + halfH, tickPaint)
            }
        }

        // 4. Left luminous circular quick-action badge holding the dark glyph
        val badgeRad = (trackRect.height() * 0.43f).coerceIn(16f * density, 24f * density)
        val iconCx = trackRect.left + badgeRad + 3.5f * density
        val iconCy = trackRect.centerY()
        val hasBrightBadge = quickToggleActive || fillWidth > badgeRad * 1.4f
        iconBadgePaint.color = when {
            quickToggleActive -> 0xFFE0F2FE.toInt()
            hasBrightBadge -> 0xF5FFFFFF.toInt()
            else -> 0x4A1E293B
        }
        canvas.drawCircle(iconCx, iconCy, badgeRad, iconBadgePaint)

        iconDrawable?.let { icon ->
            val iconSize = (badgeRad * 1.05f).roundToInt()
            icon.setTint(
                when {
                    quickToggleActive -> 0xFF0284C7.toInt()
                    hasBrightBadge -> 0xFF0F172A.toInt()
                    else -> Color.WHITE
                }
            )
            icon.setBounds(
                (iconCx - iconSize / 2f).roundToInt(),
                (iconCy - iconSize / 2f).roundToInt(),
                (iconCx + iconSize / 2f).roundToInt(),
                (iconCy + iconSize / 2f).roundToInt()
            )
            icon.draw(canvas)
        }

        // 5. Right readout percentage
        if (showReadout) {
            val pct = (progress * 100f).roundToInt().coerceIn(0, 100)
            readoutPaint.textSize = 11.5f * density
            val rightCovered = fillWidth > trackRect.width() - 36f * density
            readoutPaint.color = if (rightCovered) 0xCC0F172A.toInt() else 0xDCFFFFFF.toInt()
            val textY = trackRect.centerY() - (readoutPaint.descent() + readoutPaint.ascent()) / 2f
            canvas.drawText("$pct%", trackRect.right - 14f * density, textY, readoutPaint)
        }

        canvas.restoreToCount(saveCount)

        // 6. Luminous outer glass rim
        val rimAlpha = ((if (isDragging) 155 else 118) + glowIntensity * 110).toInt().coerceIn(108, 245)
        borderPaint.strokeWidth = (if (isDragging) 1.7f else 1.25f) * density
        borderPaint.shader = LinearGradient(
            trackRect.left, trackRect.top, trackRect.right, trackRect.bottom,
            intArrayOf(
                ColorUtils.setAlphaComponent(Color.WHITE, rimAlpha),
                ColorUtils.setAlphaComponent(0xFFBAE6FD.toInt(), (rimAlpha * 0.62f).toInt()),
                ColorUtils.setAlphaComponent(Color.WHITE, (rimAlpha * 0.88f).toInt())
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
        val iconHitMaxX = trackRect.left + (44f * density).coerceAtMost(trackRect.width() * 0.34f)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestDisallowInterceptAncestors(true)
                val idx = event.actionIndex
                activePointerId = event.getPointerId(idx)
                downX = event.getX(idx)
                downY = event.getY(idx)
                downEventTime = event.eventTime
                startedInIconZone = onIconClickListener != null && downX <= iconHitMaxX

                if (!startedInIconZone) {
                    setDraggingState(true)
                    updateFromTouch(downX)
                } else {
                    setDraggingState(false)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // Keep tracking primary pointer smoothly; ignore stray secondary fingers
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return false
                requestDisallowInterceptAncestors(true)
                val x = event.getX(idx)
                if (!isDragging) {
                    val movedDist = abs(x - downX)
                    if (movedDist >= touchSlop) {
                        setDraggingState(true)
                        updateFromTouch(x)
                    }
                } else {
                    updateFromTouch(x)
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
                val upX = if (idx >= 0) event.getX(idx) else downX
                val wasIconTap = startedInIconZone &&
                    !isDragging &&
                    abs(upX - downX) < touchSlop &&
                    (event.eventTime - downEventTime) < 420L

                if (wasIconTap) {
                    finishDragWithoutReset()
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onIconClickListener?.invoke()
                } else {
                    if (isDragging && idx >= 0) {
                        updateFromTouch(upX)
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
                // CRITICAL FIX: Never read event.x on ACTION_CANCEL (often 0f),
                // preventing sudden mid-swipe snap-to-zero!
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

    private fun updateFromTouch(rawX: Float) {
        if (!ensureTrackBounds()) return
        val w = trackRect.width().coerceAtLeast(1f)
        val clampedX = rawX.coerceIn(trackRect.left, trackRect.right)
        val next = ((clampedX - trackRect.left) / w).coerceIn(0f, 1f)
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
