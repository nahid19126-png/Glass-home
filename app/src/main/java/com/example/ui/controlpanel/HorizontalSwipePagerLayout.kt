package com.example.ui.controlpanel

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * 60/120fps horizontal swipe container uniting Page 0 (Control Panel) and Page 1 (Notification Center).
 * Yields cleanly to vertical lists, Edit Mode drag/resize, horizontal sliders, and detail popups.
 */
class HorizontalSwipePagerLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    interface PagerGestureCallbacks {
        fun canSwipeHorizontally(): Boolean
        fun onHorizontalDragDelta(deltaX: Float)
        fun onHorizontalDragEnd(totalDeltaX: Float, velocityX: Float)
    }

    var callbacks: PagerGestureCallbacks? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var isDraggingHorizontally = false
    private var velocityTracker: VelocityTracker? = null

    private var touchStartedInSlider = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val cb = callbacks ?: return false
        if (!cb.canSwipeHorizontally()) {
            touchStartedInSlider = false
            resetTracking()
            return false
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                isDraggingHorizontally = false
                touchStartedInSlider = isTouchInsideSlider(this, ev.x, ev.y)
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (touchStartedInSlider) return false
                velocityTracker?.addMovement(ev)
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.15f) {
                    isDraggingHorizontally = true
                    lastX = ev.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touchStartedInSlider = false
                resetTracking()
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    private fun isTouchInsideSlider(container: android.view.View, x: Float, y: Float): Boolean {
        if (container is com.example.ui.glass.LiquidGlassHorizontalSliderView ||
            container is com.example.ui.glass.LiquidGlassVerticalSliderView
        ) {
            return container.isEnabled && container.visibility == android.view.View.VISIBLE
        }
        if (container !is android.view.ViewGroup) return false
        for (i in container.childCount - 1 downTo 0) {
            val child = container.getChildAt(i)
            if (child.visibility != android.view.View.VISIBLE) continue
            val localX = x - child.left + container.scrollX
            val localY = y - child.top + container.scrollY
            if (localX >= 0f && localX <= child.width && localY >= 0f && localY <= child.height) {
                if (isTouchInsideSlider(child, localX, localY)) return true
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cb = callbacks ?: return super.onTouchEvent(event)
        if (!cb.canSwipeHorizontally()) {
            resetTracking()
            return false
        }

        velocityTracker?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastX = event.x
                isDraggingHorizontally = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (!isDraggingHorizontally && abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.15f) {
                    isDraggingHorizontally = true
                }
                if (isDraggingHorizontally) {
                    val step = event.x - lastX
                    lastX = event.x
                    cb.onHorizontalDragDelta(step)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDraggingHorizontally) {
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vx = velocityTracker?.xVelocity ?: 0f
                    cb.onHorizontalDragEnd(event.x - downX, vx)
                    resetTracking()
                    return true
                }
                resetTracking()
            }
        }
        return super.onTouchEvent(event)
    }

    private fun resetTracking() {
        isDraggingHorizontally = false
        velocityTracker?.recycle()
        velocityTracker = null
    }
}
