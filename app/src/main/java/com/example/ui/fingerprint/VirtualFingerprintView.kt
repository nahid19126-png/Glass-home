package com.example.ui.fingerprint

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import com.example.model.FingerprintAnimationPreset

/**
 * Interactive Virtual In-Display Fingerprint Scanner View.
 * Renders at 60/120 FPS via custom [FingerprintEffectRenderer] strategies and handles
 * touch-and-hold authentication progression cleanly on any device.
 */
class VirtualFingerprintView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class ScanPhase {
        IDLE,
        SCANNING,
        UNLOCKED
    }

    private var preset: FingerprintAnimationPreset = FingerprintAnimationPreset.NEON_PULSE_GLOW
    private var renderer: FingerprintEffectRenderer = FingerprintEffectRendererRegistry.create(preset)

    private var isHolding = false
    private var unlockedTriggered = false
    private var scanProgress = 0f
    private var unlockBurst = 0f
    private var halfTickHapticFired = false

    private var lastFrameMs = 0L
    private var elapsedSec = 0f

    private var onUnlockCompleteListener: (() -> Unit)? = null
    private var onScanStateListener: ((phase: ScanPhase, progress: Float) -> Unit)? = null

    private val frameTicker = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            advanceSimulationAndInvalidate()
        }
    }

    init {
        isClickable = true
        isFocusable = true
    }

    fun setPreset(newPreset: FingerprintAnimationPreset) {
        if (preset == newPreset) return
        preset = newPreset
        renderer = FingerprintEffectRendererRegistry.create(newPreset)
        invalidate()
    }

    fun getPreset(): FingerprintAnimationPreset = preset

    fun getScanProgress(): Float = scanProgress

    fun isScanCompleted(): Boolean = unlockedTriggered

    fun setOnUnlockCompleteListener(listener: (() -> Unit)?) {
        onUnlockCompleteListener = listener
    }

    fun setOnScanStateListener(listener: ((phase: ScanPhase, progress: Float) -> Unit)?) {
        onScanStateListener = listener
    }

    fun resetState() {
        isHolding = false
        unlockedTriggered = false
        scanProgress = 0f
        unlockBurst = 0f
        halfTickHapticFired = false
        lastFrameMs = SystemClock.uptimeMillis()
        onScanStateListener?.invoke(ScanPhase.IDLE, 0f)
        invalidate()
    }

    /**
     * Advances simulation deterministically if needed (e.g. during Robolectric tests after idling Looper).
     */
    fun stepClockNow() {
        advanceSimulationAndInvalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrameMs = SystemClock.uptimeMillis()
        updateTickerPlayback()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateTickerPlayback()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        frameTicker.cancel()
    }

    private fun updateTickerPlayback() {
        if (isAttachedToWindow && isShown) {
            if (!frameTicker.isStarted) {
                lastFrameMs = SystemClock.uptimeMillis()
                frameTicker.start()
            }
        } else {
            frameTicker.cancel()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                isHolding = true
                unlockedTriggered = false
                unlockBurst = 0f
                halfTickHapticFired = false
                lastFrameMs = SystemClock.uptimeMillis()
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onScanStateListener?.invoke(ScanPhase.SCANNING, scanProgress)
                updateTickerPlayback()
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                advanceSimulationAndInvalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                advanceSimulationAndInvalidate()
                if (!unlockedTriggered) {
                    isHolding = false
                    onScanStateListener?.invoke(ScanPhase.IDLE, scanProgress)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun advanceSimulationAndInvalidate() {
        val now = SystemClock.uptimeMillis()
        val dtSec = if (lastFrameMs <= 0L) 0.016f else ((now - lastFrameMs).coerceIn(0L, 120L) / 1000f)
        lastFrameMs = now
        elapsedSec += dtSec

        if (isHolding && !unlockedTriggered) {
            scanProgress = (scanProgress + dtSec / SCAN_HOLD_SECONDS).coerceIn(0f, 1f)
            if (!halfTickHapticFired && scanProgress >= 0.50f) {
                halfTickHapticFired = true
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            onScanStateListener?.invoke(ScanPhase.SCANNING, scanProgress)
            if (scanProgress >= 1f) {
                unlockedTriggered = true
                isHolding = false
                unlockBurst = 0.01f
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onScanStateListener?.invoke(ScanPhase.UNLOCKED, 1f)
                onUnlockCompleteListener?.invoke()
            }
        } else if (unlockedTriggered && unlockBurst > 0f) {
            unlockBurst = (unlockBurst + dtSec / UNLOCK_BURST_SECONDS).coerceIn(0f, 1f)
            if (unlockBurst >= 1f) {
                unlockBurst = 0f
            }
        } else if (!isHolding && scanProgress > 0f) {
            scanProgress = (scanProgress - dtSec / REWIND_SECONDS).coerceAtLeast(0f)
        }

        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        val cx = w * 0.5f
        val cy = h * 0.5f
        val sensorRadius = minOf(w, h).coerceAtLeast(96f * density) * 0.21f
        renderer.draw(
            canvas = canvas,
            width = w,
            height = h,
            cx = cx,
            cy = cy,
            sensorRadius = sensorRadius,
            scanProgress = scanProgress,
            unlockBurst = unlockBurst,
            timeSec = elapsedSec,
            density = density
        )
    }

    companion object {
        private const val SCAN_HOLD_SECONDS = 0.42f
        private const val UNLOCK_BURST_SECONDS = 0.48f
        private const val REWIND_SECONDS = 0.22f
    }
}
