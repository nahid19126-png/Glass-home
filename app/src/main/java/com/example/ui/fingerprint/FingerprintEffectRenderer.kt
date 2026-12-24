package com.example.ui.fingerprint

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.example.model.FingerprintAnimationPreset

/**
 * Modular high-FPS renderer strategy for virtual in-display fingerprint animations.
 * Implementations should pre-allocate Paints/Paths/Arrays to guarantee zero allocations in [draw].
 */
interface FingerprintEffectRenderer {
    val preset: FingerprintAnimationPreset

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        cx: Float,
        cy: Float,
        sensorRadius: Float,
        scanProgress: Float,
        unlockBurst: Float,
        timeSec: Float,
        density: Float
    )
}

object FingerprintEffectRendererRegistry {

    fun create(preset: FingerprintAnimationPreset): FingerprintEffectRenderer {
        return when (preset) {
            FingerprintAnimationPreset.NEON_PULSE_GLOW -> NeonPulseGlowRenderer()
            FingerprintAnimationPreset.LIQUID_RIPPLE_WAVE -> LiquidRippleWaveRenderer()
            FingerprintAnimationPreset.STARLIGHT_PARTICLE_BURST -> StarlightParticleBurstRenderer()
        }
    }
}

/**
 * Shared procedural vector fingerprint ridge paths scaled cleanly to any sensor size.
 * Pre-computes 7 concentric stylized biometric ridges so renderers never allocate inside onDraw().
 */
internal class FingerprintRidgeGeometry {
    private val paths = Array(7) { Path() }
    private var lastCx = -1f
    private var lastCy = -1f
    private var lastRadius = -1f

    val ridgeCount: Int get() = paths.size

    fun getRidgePath(index: Int): Path = paths[index]

    fun ensureBuilt(cx: Float, cy: Float, radius: Float) {
        if (cx == lastCx && cy == lastCy && radius == lastRadius) return
        lastCx = cx
        lastCy = cy
        lastRadius = radius

        val rect = RectF()
        // 0: inner core loop
        paths[0].apply {
            reset()
            val r = radius * 0.19f
            rect.set(cx - r * 0.72f, cy - r * 1.15f, cx + r * 0.72f, cy + r * 0.95f)
            addArc(rect, -190f, 225f)
        }
        // 1: second loop
        paths[1].apply {
            reset()
            val r = radius * 0.34f
            rect.set(cx - r * 0.78f, cy - r * 1.12f, cx + r * 0.78f, cy + r * 1.04f)
            addArc(rect, -210f, 265f)
        }
        // 2: middle left + crown arch
        paths[2].apply {
            reset()
            val r = radius * 0.49f
            rect.set(cx - r * 0.82f, cy - r * 1.08f, cx + r * 0.82f, cy + r * 1.08f)
            addArc(rect, 152f, 232f)
        }
        // 3: middle lower-right arch
        paths[3].apply {
            reset()
            val r = radius * 0.49f
            rect.set(cx - r * 0.82f, cy - r * 1.08f, cx + r * 0.82f, cy + r * 1.08f)
            addArc(rect, 34f, 94f)
        }
        // 4: upper outer canopy
        paths[4].apply {
            reset()
            val r = radius * 0.65f
            rect.set(cx - r * 0.86f, cy - r * 1.04f, cx + r * 0.86f, cy + r * 1.04f)
            addArc(rect, -162f, 178f)
        }
        // 5: lower left/bottom cradle
        paths[5].apply {
            reset()
            val r = radius * 0.65f
            rect.set(cx - r * 0.86f, cy - r * 1.04f, cx + r * 0.86f, cy + r * 1.04f)
            addArc(rect, 32f, 140f)
        }
        // 6: outermost perimeter contour arcs
        paths[6].apply {
            reset()
            val r = radius * 0.81f
            rect.set(cx - r * 0.88f, cy - r * 1.0f, cx + r * 0.88f, cy + r * 1.0f)
            addArc(rect, -135f, 128f)
            addArc(rect, 48f, 112f)
        }
    }

    companion object {
        fun drawSensorGlassDome(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            radius: Float,
            accentColor: Int,
            scanProgress: Float,
            density: Float,
            fillPaint: Paint,
            rimPaint: Paint
        ) {
            fillPaint.shader = RadialGradient(
                cx - radius * 0.28f,
                cy - radius * 0.30f,
                radius * 1.25f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(
                        ColorUtils.blendARGB(0xFF1E293B.toInt(), accentColor, 0.24f + scanProgress * 0.25f),
                        196
                    ),
                    ColorUtils.setAlphaComponent(0xFF0A1122.toInt(), 216),
                    ColorUtils.setAlphaComponent(0xFF050814.toInt(), 228)
                ),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, fillPaint)

            rimPaint.strokeWidth = (1.6f * density).coerceAtLeast(1.5f)
            rimPaint.shader = LinearGradient(
                cx - radius, cy - radius, cx + radius, cy + radius,
                intArrayOf(
                    ColorUtils.setAlphaComponent(Color.WHITE, (165 + scanProgress * 75).toInt()),
                    ColorUtils.setAlphaComponent(accentColor, (120 + scanProgress * 125).toInt()),
                    ColorUtils.setAlphaComponent(Color.WHITE, 95)
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, rimPaint)
        }
    }
}
