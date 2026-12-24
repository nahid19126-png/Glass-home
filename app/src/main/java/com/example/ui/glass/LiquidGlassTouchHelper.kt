package com.example.ui.glass

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.OvershootInterpolator
import androidx.core.graphics.ColorUtils
import java.util.WeakHashMap
import kotlin.math.hypot

/**
 * Attaches authentic Liquid Glass interactive states (Default / Pressed / Released)
 * with tactile specular highlight bloom, subtle refraction border, spring bounce,
 * and deterministic 450ms press-and-hold handling that cancels single-tap triggers.
 */
object LiquidGlassTouchHelper {

    private class HoldTouchState {
        var holdTriggered = false
        var suppressNextClick = false
        var cancelledByMove = false
        var downRawX = 0f
        var downRawY = 0f
        var holdRunnable: Runnable? = null
        var attachListenerAdded = false
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchStates = WeakHashMap<View, HoldTouchState>()

    @SuppressLint("ClickableViewAccessibility")
    fun attachPressEffect(
        view: View,
        cornerRadiusDp: Float = 26f,
        isCircle: Boolean = false,
        pressedScale: Float = 0.95f
    ) {
        val highlightOverlay = ensureHighlightOverlay(view, cornerRadiusDp, isCircle)
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    v.animate().cancel()
                    v.animate()
                        .scaleX(pressedScale)
                        .scaleY(pressedScale)
                        .setDuration(70L)
                        .start()
                    highlightOverlay.alpha = 255
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(OvershootInterpolator(1.45f))
                        .start()
                    highlightOverlay.alpha = 0
                }
            }
            false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachTapAndHoldEffect(
        view: View,
        cornerRadiusDp: Float = 26f,
        isCircle: Boolean = false,
        pressedScale: Float = 0.95f,
        holdDurationMs: Long = 450L,
        enabled: Boolean = true,
        onTap: (() -> Unit)? = null,
        onHold: (() -> Unit)? = null
    ) {
        val highlightOverlay = ensureHighlightOverlay(view, cornerRadiusDp, isCircle)
        val state = touchStates.getOrPut(view) { HoldTouchState() }
        if (!state.attachListenerAdded) {
            state.attachListenerAdded = true
            view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    state.holdRunnable?.let { mainHandler.removeCallbacks(it) }
                    state.holdRunnable = null
                    state.holdTriggered = false
                    state.suppressNextClick = false
                }
            })
        }
        state.holdRunnable?.let { mainHandler.removeCallbacks(it) }
        state.holdRunnable = null
        state.holdTriggered = false
        state.suppressNextClick = false
        state.cancelledByMove = false

        if (!enabled) {
            view.setOnTouchListener(null)
            view.setOnClickListener(null)
            view.setOnLongClickListener(null)
            view.isClickable = false
            view.isLongClickable = false
            view.animate().cancel()
            view.scaleX = 1f
            view.scaleY = 1f
            highlightOverlay.alpha = 0
            return
        }

        view.isClickable = onTap != null
        view.isLongClickable = onHold != null

        view.setOnClickListener {
            if (state.suppressNextClick) {
                state.suppressNextClick = false
            } else {
                onTap?.invoke()
            }
        }
        if (onHold != null) {
            view.setOnLongClickListener {
                onHold.invoke()
                true
            }
        } else {
            view.setOnLongClickListener(null)
        }

        val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    state.holdTriggered = false
                    state.suppressNextClick = false
                    state.cancelledByMove = false
                    state.downRawX = event.rawX
                    state.downRawY = event.rawY

                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    v.animate().cancel()
                    v.animate()
                        .scaleX(pressedScale)
                        .scaleY(pressedScale)
                        .setDuration(70L)
                        .start()
                    highlightOverlay.alpha = 255

                    state.holdRunnable?.let { mainHandler.removeCallbacks(it) }
                    if (onHold != null) {
                        val runnable = Runnable {
                            state.holdRunnable = null
                            state.holdTriggered = true
                            state.suppressNextClick = true
                            v.animate().cancel()
                            v.animate()
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(180L)
                                .setInterpolator(OvershootInterpolator(1.35f))
                                .start()
                            highlightOverlay.alpha = 0
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onHold.invoke()
                        }
                        state.holdRunnable = runnable
                        mainHandler.postDelayed(runnable, holdDurationMs)
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (!state.cancelledByMove && !state.holdTriggered) {
                        val movedDist = hypot(event.rawX - state.downRawX, event.rawY - state.downRawY)
                        if (movedDist > touchSlop) {
                            state.cancelledByMove = true
                            state.holdRunnable?.let { mainHandler.removeCallbacks(it) }
                            state.holdRunnable = null
                            v.animate().cancel()
                            v.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                            highlightOverlay.alpha = 0
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    state.holdRunnable?.let { mainHandler.removeCallbacks(it) }
                    state.holdRunnable = null
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(OvershootInterpolator(1.45f))
                        .start()
                    highlightOverlay.alpha = 0

                    if (!state.holdTriggered && !state.cancelledByMove) {
                        v.performClick()
                    }
                    state.holdTriggered = false
                    state.suppressNextClick = false
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    state.holdRunnable?.let { mainHandler.removeCallbacks(it) }
                    state.holdRunnable = null
                    state.holdTriggered = false
                    state.suppressNextClick = false
                    state.cancelledByMove = true
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(160L)
                        .start()
                    highlightOverlay.alpha = 0
                    false
                }

                else -> false
            }
        }
    }

    private fun ensureHighlightOverlay(
        view: View,
        cornerRadiusDp: Float,
        isCircle: Boolean
    ): GradientDrawable {
        val existing = view.foreground as? GradientDrawable
        if (existing != null) {
            val density = view.resources.displayMetrics.density
            if (isCircle) {
                existing.shape = GradientDrawable.OVAL
            } else {
                existing.shape = GradientDrawable.RECTANGLE
                existing.cornerRadius = cornerRadiusDp * density
            }
            return existing
        }
        val density = view.resources.displayMetrics.density
        val highlightOverlay = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                ColorUtils.setAlphaComponent(Color.WHITE, 128),
                ColorUtils.setAlphaComponent(0xFFBAE6FD.toInt(), 58),
                ColorUtils.setAlphaComponent(0xFFC4B5FD.toInt(), 42),
                ColorUtils.setAlphaComponent(Color.WHITE, 88)
            )
        ).apply {
            if (isCircle) {
                shape = GradientDrawable.OVAL
            } else {
                cornerRadius = cornerRadiusDp * density
            }
            setStroke(
                (1.8f * density).toInt().coerceAtLeast(1),
                ColorUtils.setAlphaComponent(Color.WHITE, 240)
            )
            alpha = 0
        }
        view.foreground = highlightOverlay
        return highlightOverlay
    }
}
