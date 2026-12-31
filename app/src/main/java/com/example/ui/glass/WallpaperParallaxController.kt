package com.example.ui.glass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

/**
 * Hardware-accelerated GPU parallax controller driving three independent wallpaper depth layers
 * (far, mid, fore) with overscan scaling while keeping Home icons, clock, and Dock locked in place.
 */
class WallpaperParallaxController(
    context: Context,
    private val farLayer: View,
    private val midLayer: View,
    private val foreLayer: View
) : SensorEventListener {

    data class LayerOffsets(
        val farX: Float,
        val farY: Float,
        val midX: Float,
        val midY: Float,
        val foreX: Float,
        val foreY: Float
    )

    private val sensorManager = try {
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    } catch (_: Throwable) {
        null
    }
    private val motionSensor: Sensor? = try {
        sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    } catch (_: Throwable) {
        null
    }

    private val density = context.resources.displayMetrics.density
    private var parallaxEnabled = true
    private var intensity = 0.78f
    private var isPaused = false
    private var isSensorRegistered = false

    private var tiltBaseX = 0f
    private var tiltBaseY = 0f
    private var hasBaseline = false
    private var tiltNormX = 0f
    private var tiltNormY = 0f
    private var lastSensorDispatchMs = 0L

    private var dragNormX = 0f
    private var dragNormY = 0f
    private var pageScrollNormX = 0f

    init {
        applyOverscanScale(OVERSCAN_SCALE)
    }

    fun setConfig(enabled: Boolean, intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        val changed = parallaxEnabled != enabled || abs(this.intensity - clamped) > 0.005f
        parallaxEnabled = enabled
        this.intensity = clamped

        if (!enabled) {
            unregisterSensor()
            resetImmediate()
        } else if (changed) {
            if (!isPaused) registerSensor()
            applyOffsets()
        }
    }

    fun setPaused(paused: Boolean) {
        if (isPaused == paused) return
        isPaused = paused
        if (paused) {
            unregisterSensor()
            onTouchEnd()
        } else if (parallaxEnabled) {
            registerSensor()
        }
    }

    fun onHostResume() {
        if (parallaxEnabled && !isPaused) {
            registerSensor()
        }
    }

    fun onHostPause() {
        unregisterSensor()
    }

    fun onHomeTouchDelta(dxPx: Float, dyPx: Float) {
        if (!parallaxEnabled || isPaused) return
        val maxSpanPx = (140f * density).coerceAtLeast(1f)
        dragNormX = (dxPx / maxSpanPx).coerceIn(-1f, 1f)
        dragNormY = (dyPx / maxSpanPx).coerceIn(-1f, 1f)
        applyOffsets()
    }

    /**
     * Drives subtle horizontal page-scroll parallax across Background vs Subject layers.
     * Passing `pageOffsetNorm` in [-1f, 1f] shifts far/mid/fore smoothly without touching icons.
     */
    fun onPageScrollOffset(pageOffsetNorm: Float, animate: Boolean = false) {
        if (!parallaxEnabled || !pageOffsetNorm.isFinite()) return
        val next = pageOffsetNorm.coerceIn(-1f, 1f)
        if (abs(next - pageScrollNormX) < 0.002f && !animate) return
        pageScrollNormX = next
        if (animate) {
            val target = computeCurrentOffsets()
            animateLayerTo(farLayer, target.farX, target.farY)
            animateLayerTo(midLayer, target.midX, target.midY)
            animateLayerTo(foreLayer, target.foreX, target.foreY)
        } else {
            applyOffsets()
        }
    }

    fun onTouchEnd() {
        if (dragNormX == 0f && dragNormY == 0f) return
        dragNormX = 0f
        dragNormY = 0f
        if (!parallaxEnabled) {
            resetImmediate()
            return
        }
        val target = computeCurrentOffsets()
        animateLayerTo(farLayer, target.farX, target.farY)
        animateLayerTo(midLayer, target.midX, target.midY)
        animateLayerTo(foreLayer, target.foreX, target.foreY)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!parallaxEnabled || isPaused || event == null || event.values.size < 2) return
        val nowMs = SystemClock.uptimeMillis()
        if (nowMs - lastSensorDispatchMs < MIN_SENSOR_INTERVAL_MS) return
        lastSensorDispatchMs = nowMs

        try {
            val rawX: Float
            val rawY: Float
            when (event.sensor.type) {
                Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                    rawX = event.values[1] * 3.4f
                    rawY = event.values[0] * 3.4f
                }
                else -> {
                    rawX = -event.values[0] / 4.5f
                    rawY = (event.values[1] - 4.5f) / 4.5f
                }
            }

            if (!rawX.isFinite() || !rawY.isFinite()) return

            if (!hasBaseline) {
                tiltBaseX = rawX
                tiltBaseY = rawY
                hasBaseline = true
            } else {
                // Very slow baseline drift keeps center neutral during sustained posture shifts
                tiltBaseX += (rawX - tiltBaseX) * 0.015f
                tiltBaseY += (rawY - tiltBaseY) * 0.015f
            }

            val targetX = (rawX - tiltBaseX).coerceIn(-1f, 1f)
            val targetY = (rawY - tiltBaseY).coerceIn(-1f, 1f)
            val nextX = tiltNormX + (targetX - tiltNormX) * 0.14f
            val nextY = tiltNormY + (targetY - tiltNormY) * 0.14f
            if (abs(nextX - tiltNormX) < SENSOR_EPSILON && abs(nextY - tiltNormY) < SENSOR_EPSILON) {
                return
            }
            tiltNormX = nextX
            tiltNormY = nextY
            applyOffsets()
        } catch (_: Throwable) {
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun registerSensor() {
        if (isSensorRegistered || motionSensor == null) return
        hasBaseline = false
        lastSensorDispatchMs = 0L
        try {
            sensorManager?.registerListener(this, motionSensor, SensorManager.SENSOR_DELAY_UI)
            isSensorRegistered = true
        } catch (_: Throwable) {
        }
    }

    private fun unregisterSensor() {
        if (!isSensorRegistered) return
        try {
            sensorManager?.unregisterListener(this)
        } catch (_: Throwable) {
        }
        isSensorRegistered = false
    }

    private fun applyOverscanScale(scale: Float) {
        listOf(farLayer, midLayer, foreLayer).forEach { layer ->
            layer.scaleX = scale
            layer.scaleY = scale
        }
    }

    private fun computeCurrentOffsets(): LayerOffsets {
        val combinedX = (tiltNormX * 0.65f + dragNormX * 0.70f + pageScrollNormX * 0.45f).coerceIn(-1f, 1f)
        val combinedY = (tiltNormY * 0.65f + dragNormY * 0.55f).coerceIn(-1f, 1f)
        return computeLayerOffsetsPx(
            normalizedX = combinedX,
            normalizedY = combinedY,
            intensity = if (parallaxEnabled) intensity else 0f,
            density = density
        )
    }

    private fun applyOffsets() {
        val offsets = computeCurrentOffsets()
        farLayer.animate().cancel()
        midLayer.animate().cancel()
        foreLayer.animate().cancel()

        farLayer.translationX = offsets.farX
        farLayer.translationY = offsets.farY
        midLayer.translationX = offsets.midX
        midLayer.translationY = offsets.midY
        foreLayer.translationX = offsets.foreX
        foreLayer.translationY = offsets.foreY
    }

    private fun animateLayerTo(view: View, tx: Float, ty: Float) {
        view.animate().cancel()
        view.animate()
            .translationX(tx)
            .translationY(ty)
            .setDuration(240L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun resetImmediate() {
        dragNormX = 0f
        dragNormY = 0f
        tiltNormX = 0f
        tiltNormY = 0f
        pageScrollNormX = 0f
        listOf(farLayer, midLayer, foreLayer).forEach { layer ->
            layer.animate().cancel()
            layer.animate()
                .translationX(0f)
                .translationY(0f)
                .setDuration(200L)
                .start()
        }
    }

    companion object {
        const val OVERSCAN_SCALE = 1.07f
        const val FAR_MAX_DP = 4.5f
        const val MID_MAX_DP = 11.5f
        const val FORE_MAX_DP = 20.0f
        const val MIN_SENSOR_INTERVAL_MS = 28L
        const val SENSOR_EPSILON = 0.004f

        fun computePageScrollNorm(currentPage: Int, maxPage: Int): Float {
            if (maxPage <= 0) return 0f
            val ratio = (currentPage.toFloat() / maxPage.toFloat()).coerceIn(0f, 1f)
            return ((0.5f - ratio) * 2f).coerceIn(-1f, 1f)
        }

        fun computeLayerOffsetsPx(
            normalizedX: Float,
            normalizedY: Float,
            intensity: Float,
            density: Float
        ): LayerOffsets {
            val nx = normalizedX.coerceIn(-1f, 1f)
            val ny = normalizedY.coerceIn(-1f, 1f)
            val gain = intensity.coerceIn(0f, 1f)
            return LayerOffsets(
                farX = nx * FAR_MAX_DP * density * gain,
                farY = ny * FAR_MAX_DP * density * gain,
                midX = nx * MID_MAX_DP * density * gain,
                midY = ny * MID_MAX_DP * density * gain,
                foreX = nx * FORE_MAX_DP * density * gain,
                foreY = ny * FORE_MAX_DP * density * gain
            )
        }
    }
}
