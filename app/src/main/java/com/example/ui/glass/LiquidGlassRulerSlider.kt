package com.example.ui.glass

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.R
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Drop-in Liquid Glass Ruler Slider for Launcher Settings.
 *
 * Combines the attached @layout/view_liquid_glass_slider SeekBar (translucent lens thumb,
 * active/inactive track pill) with:
 * - Left-side rolling odometer counter (prev / current / next while dragging; single settled value when idle)
 * - In-lens ruler ticks and top triangle indicator rendered over the track
 * - Mapped [valueFrom]..[valueTo] scale with optional [stepSize], [value],
 *   [setValueAnimated], and [setOnValueChangedListener].
 */
class LiquidGlassRulerSlider @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private var initialSynced = false
    private var currentValue: Float = 50f
    private var suppressSeekBarCallbacks = false
    private var valueAnimator: ValueAnimator? = null

    private var onValueChangedListener: ((value: Float, fromUser: Boolean) -> Unit)? = null
    private var onTrackingStateChangedListener: ((isTracking: Boolean) -> Unit)? = null

    private val odometerView: RollingOdometerView
    private val sliderRoot: FrameLayout
    private val seekBar: SeekBar
    private val optionalValueLabel: TextView?
    private val rulerOverlay: RulerOverlayView

    var valueFrom: Float = 0f
        set(v) {
            field = v
            if (valueTo < v) valueTo = v + 1f
            if (initialSynced) syncInternalFromValue(value, animateCounter = false)
        }

    var valueTo: Float = 100f
        set(v) {
            field = v.coerceAtLeast(valueFrom + 0.001f)
            if (initialSynced) syncInternalFromValue(value, animateCounter = false)
        }

    var stepSize: Float = 1f
        set(v) {
            field = v.coerceAtLeast(0f)
            if (initialSynced) syncInternalFromValue(value, animateCounter = false)
        }

    var counterMultiplier: Float = 1f
        set(v) {
            field = v
            if (initialSynced) {
                syncInternalFromValue(value, animateCounter = false)
                odometerView.invalidate()
            }
        }

    var value: Float
        get() = currentValue
        set(newVal) {
            val snapped = snapValue(newVal)
            if (!initialSynced || abs(snapped - currentValue) > 0.0001f) {
                val prevDisplay = displayIntFor(currentValue)
                currentValue = snapped
                if (initialSynced) {
                    syncInternalFromValue(snapped, animateCounter = false)
                    odometerView.updateValue(
                        displayInt = displayIntFor(snapped),
                        stepDelta = displayStepDelta(),
                        previousInt = prevDisplay
                    )
                    onValueChangedListener?.invoke(snapped, false)
                }
            }
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false

        val ta = context.obtainStyledAttributes(attrs, R.styleable.LiquidGlassRulerSlider)
        try {
            val attrFrom = ta.getFloat(R.styleable.LiquidGlassRulerSlider_lgValueFrom, 0f)
            val attrTo = ta.getFloat(R.styleable.LiquidGlassRulerSlider_lgValueTo, 100f)
            val attrStep = ta.getFloat(R.styleable.LiquidGlassRulerSlider_lgStepSize, 1f)
            val attrMult = ta.getFloat(R.styleable.LiquidGlassRulerSlider_lgCounterMultiplier, 1f)
            val attrVal = ta.getFloat(
                R.styleable.LiquidGlassRulerSlider_lgValue,
                ((attrFrom + attrTo) * 0.5f)
            )
            valueFrom = attrFrom
            valueTo = attrTo.coerceAtLeast(attrFrom + 0.001f)
            stepSize = attrStep.coerceAtLeast(0f)
            counterMultiplier = attrMult
            currentValue = snapValue(attrVal)
        } finally {
            ta.recycle()
        }

        val density = resources.displayMetrics.density
        odometerView = RollingOdometerView(context).apply {
            layoutParams = LayoutParams(
                (46 * density).roundToInt(),
                (64 * density).roundToInt()
            )
        }
        addView(odometerView)

        val inflated = LayoutInflater.from(context).inflate(
            R.layout.view_liquid_glass_slider,
            this,
            false
        ) as FrameLayout
        inflated.layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        inflated.clipChildren = false
        inflated.clipToPadding = false
        addView(inflated)

        sliderRoot = inflated.findViewById(R.id.liquid_glass_slider_root)
        sliderRoot.clipChildren = false
        sliderRoot.clipToPadding = false
        seekBar = inflated.findViewById(R.id.slider_glass_seekbar)
        optionalValueLabel = inflated.findViewById(R.id.slider_value_label)

        seekBar.max = INTERNAL_MAX
        val thumbHalfPx = ((seekBar.thumb?.intrinsicWidth ?: (120f * density).roundToInt()) / 2f).roundToInt()
        seekBar.thumbOffset = thumbHalfPx
        if (seekBar.paddingLeft < thumbHalfPx || seekBar.paddingRight < thumbHalfPx) {
            seekBar.setPaddingRelative(
                thumbHalfPx.coerceAtLeast(seekBar.paddingStart),
                seekBar.paddingTop,
                thumbHalfPx.coerceAtLeast(seekBar.paddingEnd),
                seekBar.paddingBottom
            )
        }

        rulerOverlay = RulerOverlayView(context, seekBar).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                (64 * density).roundToInt()
            )
            isClickable = false
            isFocusable = false
        }
        sliderRoot.addView(rulerOverlay)

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (suppressSeekBarCallbacks) return
                val mapped = mapProgressToValue(progress)
                val snapped = snapValue(mapped)
                val prevDisplay = displayIntFor(currentValue)
                val changed = abs(snapped - currentValue) > 0.0001f
                currentValue = snapped
                rulerOverlay.fraction = normalizedFraction(snapped)
                rulerOverlay.invalidate()

                val newDisplay = displayIntFor(snapped)
                optionalValueLabel?.text = newDisplay.toString()
                odometerView.updateValue(
                    displayInt = newDisplay,
                    stepDelta = displayStepDelta(),
                    previousInt = prevDisplay
                )
                contentDescription = newDisplay.toString()

                if (changed || fromUser) {
                    onValueChangedListener?.invoke(snapped, fromUser)
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                valueAnimator?.cancel()
                odometerView.setDragging(true)
                rulerOverlay.setDragging(true)
                onTrackingStateChangedListener?.invoke(true)
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                syncInternalFromValue(currentValue, animateCounter = false)
                odometerView.setDragging(false)
                rulerOverlay.setDragging(false)
                onTrackingStateChangedListener?.invoke(false)
            }
        })

        initialSynced = true
        syncInternalFromValue(currentValue, animateCounter = false)
        odometerView.updateValue(
            displayInt = displayIntFor(currentValue),
            stepDelta = displayStepDelta(),
            previousInt = displayIntFor(currentValue),
            immediate = true
        )
    }

    fun getNormalizedFraction(): Float = normalizedFraction(currentValue)

    fun getTrackStartX(): Float = (sliderRoot.left + seekBar.left + seekBar.paddingLeft).toFloat()

    fun getTrackEndX(): Float = (sliderRoot.left + seekBar.left + seekBar.width - seekBar.paddingRight).toFloat()

    fun getPointerCenterX(): Float {
        val start = getTrackStartX()
        val end = getTrackEndX().coerceAtLeast(start)
        return start + getNormalizedFraction() * (end - start)
    }

    fun getThumbCenterX(): Float {
        val bounds = seekBar.thumb?.bounds
        return if (bounds != null && bounds.width() > 0) {
            (sliderRoot.left + seekBar.left + (seekBar.paddingLeft - seekBar.thumbOffset) + bounds.exactCenterX())
        } else {
            getPointerCenterX()
        }
    }

    fun setOnValueChangedListener(listener: ((value: Float, fromUser: Boolean) -> Unit)?) {
        onValueChangedListener = listener
    }

    fun setOnTrackingStateChangedListener(listener: ((isTracking: Boolean) -> Unit)?) {
        onTrackingStateChangedListener = listener
    }

    fun setValueAnimated(targetValue: Float, durationMs: Long = 240L) {
        val target = snapValue(targetValue)
        valueAnimator?.cancel()
        val start = currentValue
        if (abs(target - start) < 0.0001f) {
            value = target
            return
        }
        valueAnimator = ValueAnimator.ofFloat(start, target).apply {
            duration = durationMs.coerceAtLeast(80L)
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val animated = anim.animatedValue as Float
                currentValue = animated
                syncInternalFromValue(animated, animateCounter = true)
            }
            start()
        }
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        seekBar.isEnabled = enabled
        odometerView.isEnabled = enabled
        rulerOverlay.isEnabled = enabled
        alpha = if (enabled) 1f else 0.45f
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        valueAnimator?.cancel()
    }

    private fun syncInternalFromValue(valToSync: Float, animateCounter: Boolean) {
        val clamped = valToSync.coerceIn(valueFrom, valueTo)
        val frac = normalizedFraction(clamped)
        suppressSeekBarCallbacks = true
        seekBar.progress = (frac * INTERNAL_MAX).roundToInt().coerceIn(0, INTERNAL_MAX)
        suppressSeekBarCallbacks = false
        rulerOverlay.fraction = frac
        rulerOverlay.invalidate()
        val displayInt = displayIntFor(clamped)
        optionalValueLabel?.text = displayInt.toString()
        contentDescription = displayInt.toString()
        if (!animateCounter) {
            odometerView.updateValue(
                displayInt = displayInt,
                stepDelta = displayStepDelta(),
                previousInt = displayInt,
                immediate = true
            )
        } else {
            odometerView.updateValue(
                displayInt = displayInt,
                stepDelta = displayStepDelta(),
                previousInt = odometerView.currentDisplayInt
            )
        }
    }

    private fun mapProgressToValue(progress: Int): Float {
        val frac = (progress.toFloat() / INTERNAL_MAX.toFloat()).coerceIn(0f, 1f)
        return valueFrom + frac * (valueTo - valueFrom)
    }

    private fun normalizedFraction(value: Float): Float {
        val span = (valueTo - valueFrom).coerceAtLeast(0.0001f)
        return ((value - valueFrom) / span).coerceIn(0f, 1f)
    }

    private fun snapValue(raw: Float): Float {
        val clamped = raw.coerceIn(valueFrom, valueTo)
        if (stepSize <= 0f) return clamped
        val steps = ((clamped - valueFrom) / stepSize).roundToInt()
        val snapped = valueFrom + steps * stepSize
        val rounded = (snapped * 1000f).roundToInt() / 1000f
        return rounded.coerceIn(valueFrom, valueTo)
    }

    private fun displayIntFor(v: Float): Int = (v * counterMultiplier).roundToInt()

    private fun displayStepDelta(): Int {
        val step = if (stepSize > 0f) (stepSize * counterMultiplier).roundToInt() else 1
        return step.coerceAtLeast(1)
    }

    /**
     * Left-side rolling odometer counter: shows (prev / current / next) stacked numbers while
     * dragging and settles smoothly to a single centered value when idle.
     */
    private class RollingOdometerView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        var currentDisplayInt: Int = 50
            private set
        private var stepDelta: Int = 1
        private var ghostBlend: Float = 0f
        private var rollOffset: Float = 0f

        private var ghostAnimator: ValueAnimator? = null
        private var rollAnimator: ValueAnimator? = null

        private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.lg_counter_active)
            textAlign = Paint.Align.CENTER
            textSize = 18f * density
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
        }

        private val ghostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.lg_counter_ghost)
            textAlign = Paint.Align.CENTER
            textSize = 11.5f * density
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
        }

        fun setDragging(dragging: Boolean) {
            ghostAnimator?.cancel()
            val target = if (dragging) 1f else 0f
            ghostAnimator = ValueAnimator.ofFloat(ghostBlend, target).apply {
                duration = if (dragging) 150L else 220L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    ghostBlend = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun updateValue(
            displayInt: Int,
            stepDelta: Int,
            previousInt: Int,
            immediate: Boolean = false
        ) {
            this.stepDelta = stepDelta.coerceAtLeast(1)
            val changed = displayInt != currentDisplayInt
            currentDisplayInt = displayInt
            if (immediate || !changed) {
                rollOffset = 0f
                invalidate()
                return
            }
            val dir = if (displayInt > previousInt) 1f else -1f
            rollAnimator?.cancel()
            rollOffset = dir * 10f * density
            rollAnimator = ValueAnimator.ofFloat(rollOffset, 0f).apply {
                duration = 120L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    rollOffset = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width * 0.5f
            val cy = height * 0.5f

            val fmActive = activePaint.fontMetrics
            val activeBaselineOffset = -(fmActive.ascent + fmActive.descent) * 0.5f

            val fmGhost = ghostPaint.fontMetrics
            val ghostBaselineOffset = -(fmGhost.ascent + fmGhost.descent) * 0.5f
            val rowSpacing = 17f * density

            if (ghostBlend > 0.01f) {
                ghostPaint.alpha = (ghostBlend * 175f).roundToInt().coerceIn(0, 255)
                val prevText = (currentDisplayInt - stepDelta).toString()
                val nextText = (currentDisplayInt + stepDelta).toString()
                canvas.drawText(
                    prevText,
                    cx,
                    cy - rowSpacing + ghostBaselineOffset + rollOffset * 0.6f,
                    ghostPaint
                )
                canvas.drawText(
                    nextText,
                    cx,
                    cy + rowSpacing + ghostBaselineOffset + rollOffset * 0.6f,
                    ghostPaint
                )
            }

            activePaint.alpha = if (isEnabled) 255 else 150
            canvas.drawText(
                currentDisplayInt.toString(),
                cx,
                cy + activeBaselineOffset + rollOffset,
                activePaint
            )
        }
    }

    /**
     * Draws fine vertical ruler ticks along the track (visible through the translucent glass
     * thumb) and a crisp triangle pointer at the active thumb center.
     */
    private class RulerOverlayView(
        context: Context,
        private val seekBar: SeekBar
    ) : View(context) {
        private val density = resources.displayMetrics.density
        var fraction: Float = 0.5f
        private var pointerScale: Float = 1f
        private var dragAnimator: ValueAnimator? = null

        private val activeTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.lg_ruler_active)
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 1.4f * density
        }

        private val inactiveTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.lg_ruler_inactive)
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 1.2f * density
        }

        private val pointerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.lg_track_active)
            style = Paint.Style.FILL
        }

        private val pointerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.lg_ruler_active)
            style = Paint.Style.STROKE
            strokeWidth = 1.1f * density
        }

        private val pointerPath = Path()

        fun setDragging(dragging: Boolean) {
            dragAnimator?.cancel()
            val target = if (dragging) 1.18f else 1.0f
            dragAnimator = ValueAnimator.ofFloat(pointerScale, target).apply {
                duration = 140L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    pointerScale = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val trackLeft = seekBar.paddingLeft.toFloat()
            val trackRight = (width - seekBar.paddingRight).toFloat().coerceAtLeast(trackLeft + 1f)
            val trackSpan = trackRight - trackLeft
            val cy = height * 0.5f
            val thumbCenterX = trackLeft + fraction * trackSpan

            val tickCount = 36
            val smallHalf = 3.2f * density
            val majorHalf = 5.5f * density
            for (i in 0..tickCount) {
                val tx = trackLeft + (i / tickCount.toFloat()) * trackSpan
                val isMajor = i % 6 == 0
                val half = if (isMajor) majorHalf else smallHalf
                val paint = if (tx <= thumbCenterX + 0.5f) activeTickPaint else inactiveTickPaint
                canvas.drawLine(tx, cy - half, tx, cy + half, paint)
            }

            // Crisp downward triangle indicator aligned over the center of the glass lens thumb
            val triW = 4.6f * density * pointerScale
            val triH = 5.8f * density * pointerScale
            val tipY = cy - 8.5f * density
            val topY = tipY - triH
            pointerPath.reset()
            pointerPath.moveTo(thumbCenterX - triW, topY)
            pointerPath.lineTo(thumbCenterX + triW, topY)
            pointerPath.lineTo(thumbCenterX, tipY)
            pointerPath.close()
            canvas.drawPath(pointerPath, pointerPaint)
            canvas.drawPath(pointerPath, pointerBorderPaint)
        }
    }

    companion object {
        private const val INTERNAL_MAX = 1000
    }
}
