package com.example.ui.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.example.R
import kotlin.math.roundToInt

/**
 * Lightweight right-edge A–Z index rail for hold-to-spotlight scrubbing inside the App Drawer.
 * Consumes touches only within its narrow vertical strip so normal grid scrolling stays smooth.
 */
class AlphabetIndexRailView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onLetterSpotlight: ((letter: Char?, centerYInParent: Float) -> Unit)? = null

    private val letters: List<Char> = ('A'..'Z').toList()
    private var activeIndex: Int = -1
    private var availableLetters: Set<Char> = emptySet()

    private val density = resources.displayMetrics.density
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FFFFFF
    }

    init {
        contentDescription = ContextCompat.getString(context, R.string.drawer_alphabet_rail_cd)
        isClickable = true
        isFocusable = false
    }

    fun setAvailableLetters(lettersPresent: Set<Char>) {
        if (availableLetters != lettersPresent) {
            availableLetters = lettersPresent
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val count = letters.size
        if (count == 0) return

        val topPad = 6f * density
        val bottomPad = 6f * density
        val usableH = (height - topPad - bottomPad).coerceAtLeast(1f)
        val step = usableH / count.toFloat()
        val cx = width * 0.5f

        val fm = textPaint.fontMetrics
        val baselineOffset = -(fm.ascent + fm.descent) * 0.5f

        for (i in 0 until count) {
            val ch = letters[i]
            val cy = topPad + step * (i + 0.5f)
            val isActive = i == activeIndex
            val hasApps = availableLetters.isEmpty() || ch in availableLetters

            if (isActive) {
                val r = (minOf(width * 0.42f, step * 0.62f)).coerceAtLeast(7f * density)
                canvas.drawCircle(cx, cy, r, highlightPaint)
                textPaint.color = 0xFFFFFFFF.toInt()
                textPaint.textSize = 11f * density
            } else {
                textPaint.color = if (hasApps) 0xE6FFFFFF.toInt() else 0x5CFFFFFF
                textPaint.textSize = 9.5f * density
            }
            canvas.drawText(ch.toString(), cx, cy + baselineOffset, textPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                updateLetterForY(event.y, emitHaptic = true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                updateLetterForY(event.y, emitHaptic = true)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (activeIndex != -1) {
                    activeIndex = -1
                    invalidate()
                }
                onLetterSpotlight?.invoke(null, 0f)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateLetterForY(y: Float, emitHaptic: Boolean) {
        val topPad = 6f * density
        val bottomPad = 6f * density
        val usableH = (height - topPad - bottomPad).coerceAtLeast(1f)
        val fraction = ((y - topPad) / usableH).coerceIn(0f, 0.9999f)
        val idx = (fraction * letters.size).toInt().coerceIn(0, letters.lastIndex)
        val letter = letters[idx]
        if (idx != activeIndex) {
            activeIndex = idx
            if (emitHaptic) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            invalidate()
        }
        val step = usableH / letters.size.toFloat()
        val centerYInParent = top + topPad + step * (idx + 0.5f)
        onLetterSpotlight?.invoke(letter, centerYInParent)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredW = (28f * density).roundToInt()
        val w = resolveSize(desiredW, widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
    }
}
