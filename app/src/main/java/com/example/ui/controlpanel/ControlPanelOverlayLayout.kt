package com.example.ui.controlpanel

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.SeekBar
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.example.ui.glass.LiquidGlassHorizontalSliderView
import com.example.ui.glass.LiquidGlassVerticalSliderView
import com.google.android.material.slider.Slider
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Root container for the Control Panel + Notification Center overlay.
 * Supports smooth interactive swipe-up-to-dismiss anywhere across Page 0 & Page 1
 * while yielding to vertical list scrolling, interactive sliders, Edit Mode drag/resize,
 * and Android system navigation/side-back edge gesture zones.
 */
class ControlPanelOverlayLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    interface OverlayDismissCallbacks {
        fun canSwipeUpDismiss(): Boolean
        fun onDismissRequested()
    }

    var dismissCallbacks: OverlayDismissCallbacks? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val density = context.resources.displayMetrics.density
    private val sideEdgeGuardPx = (18f * density).roundToInt()
    private val dismissThresholdPx = (72f * density)

    private var downX = 0f
    private var downY = 0f
    private var isDraggingUp = false
    private var gestureIgnored = false
    private var velocityTracker: VelocityTracker? = null
    private var springBackAnim: SpringAnimation? = null

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val cb = dismissCallbacks ?: return super.onInterceptTouchEvent(ev)
        if (!cb.canSwipeUpDismiss()) {
            resetTracking()
            return false
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                springBackAnim?.cancel()
                animate().cancel()
                downX = ev.x
                downY = ev.y
                isDraggingUp = false
                gestureIgnored = shouldIgnoreGestureOrigin(ev.x, ev.y) ||
                    isTouchInsideSlider(this, ev.x, ev.y)
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
            }

            MotionEvent.ACTION_MOVE -> {
                if (gestureIgnored) return false
                velocityTracker?.addMovement(ev)
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (dy < -touchSlop && abs(dy) > abs(dx) * 1.15f) {
                    if (canAnyChildScrollDownForSwipeUp(this, downX, downY)) {
                        gestureIgnored = true
                        return false
                    }
                    isDraggingUp = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    applyDragOffset(dy)
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                resetTracking()
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cb = dismissCallbacks ?: return super.onTouchEvent(event)
        velocityTracker?.addMovement(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                springBackAnim?.cancel()
                animate().cancel()
                downX = event.x
                downY = event.y
                isDraggingUp = false
                gestureIgnored = shouldIgnoreGestureOrigin(event.x, event.y) ||
                    isTouchInsideSlider(this, event.x, event.y)
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                super.onTouchEvent(event)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!cb.canSwipeUpDismiss() || gestureIgnored) {
                    return super.onTouchEvent(event)
                }
                val dx = event.x - downX
                val dy = event.y - downY
                if (!isDraggingUp && dy < -touchSlop && abs(dy) > abs(dx) * 1.15f) {
                    if (canAnyChildScrollDownForSwipeUp(this, downX, downY)) {
                        gestureIgnored = true
                        return super.onTouchEvent(event)
                    }
                    isDraggingUp = true
                }
                if (isDraggingUp) {
                    applyDragOffset(dy)
                    return true
                }
            }

            MotionEvent.ACTION_UP -> {
                if (isDraggingUp) {
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vy = velocityTracker?.yVelocity ?: 0f
                    val totalDy = event.y - downY
                    resetTracking()
                    if (totalDy < -dismissThresholdPx || vy < -900f) {
                        cb.onDismissRequested()
                    } else {
                        animateBackToRest()
                    }
                    return true
                }
                resetTracking()
            }

            MotionEvent.ACTION_CANCEL -> {
                if (isDraggingUp) {
                    resetTracking()
                    animateBackToRest()
                    return true
                }
                resetTracking()
            }
        }
        return super.onTouchEvent(event)
    }

    private fun applyDragOffset(dy: Float) {
        val clampedY = dy.coerceAtMost(0f)
        val fadeDist = (height.takeIf { it > 0 } ?: 1600) * 0.42f
        translationY = clampedY
        alpha = (1f - (abs(clampedY) / fadeDist.coerceAtLeast(1f))).coerceIn(0.35f, 1f)
    }

    private fun animateBackToRest() {
        animate().alpha(1f).setDuration(160L).start()
        springBackAnim = SpringAnimation(this, DynamicAnimation.TRANSLATION_Y, 0f).apply {
            spring.stiffness = 440f
            spring.dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
            start()
        }
    }

    private fun shouldIgnoreGestureOrigin(x: Float, y: Float): Boolean {
        if (width <= 0 || height <= 0) return false
        if (x < sideEdgeGuardPx || x > width - sideEdgeGuardPx) return true
        // Preserve the system bottom navigation gesture region inside paddingBottom
        val bottomGuardPx = paddingBottom + (6f * density).roundToInt()
        if (paddingBottom > 0 && y > height - bottomGuardPx) return true
        return false
    }

    private fun isTouchInsideSlider(view: View, x: Float, y: Float): Boolean {
        if (view is LiquidGlassVerticalSliderView ||
            view is LiquidGlassHorizontalSliderView ||
            view is Slider ||
            view is SeekBar
        ) {
            return view.isEnabled && view.visibility == View.VISIBLE
        }
        if (view !is ViewGroup) return false
        for (i in view.childCount - 1 downTo 0) {
            val child = view.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            val localX = x - child.left + view.scrollX - child.translationX
            val localY = y - child.top + view.scrollY - child.translationY
            if (localX >= 0f && localX <= child.width && localY >= 0f && localY <= child.height) {
                if (isTouchInsideSlider(child, localX, localY)) return true
            }
        }
        return false
    }

    private fun canAnyChildScrollDownForSwipeUp(view: View, x: Float, y: Float): Boolean {
        if (view !== this && view.canScrollVertically(1)) {
            return true
        }
        if (view !is ViewGroup) return false
        for (i in view.childCount - 1 downTo 0) {
            val child = view.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            val localX = x - child.left + view.scrollX - child.translationX
            val localY = y - child.top + view.scrollY - child.translationY
            if (localX >= 0f && localX <= child.width && localY >= 0f && localY <= child.height) {
                if (canAnyChildScrollDownForSwipeUp(child, localX, localY)) return true
            }
        }
        return false
    }

    private fun resetTracking() {
        isDraggingUp = false
        gestureIgnored = false
        velocityTracker?.recycle()
        velocityTracker = null
    }
}
