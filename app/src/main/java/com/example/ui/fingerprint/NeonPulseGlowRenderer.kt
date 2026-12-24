package com.example.ui.fingerprint

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.example.model.FingerprintAnimationPreset
import kotlin.math.PI
import kotlin.math.sin

/**
 * Preset 1: Neon Pulse Glow
 * Bioluminescent cyan-blue expanding sci-fi pulse rings, orbital scan sweep arcs,
 * and progressively illuminated isometric fingerprint ridges.
 */
class NeonPulseGlowRenderer : FingerprintEffectRenderer {

    override val preset: FingerprintAnimationPreset = FingerprintAnimationPreset.NEON_PULSE_GLOW

    private val ridgeGeo = FingerprintRidgeGeometry()
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val domeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val domeRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val sweepArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ridgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ridgeGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val arcRect = RectF()

    override fun draw(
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
    ) {
        val maxExpand = (minOf(width, height) * 0.48f).coerceAtLeast(sensorRadius * 2.2f)
        val cyan = preset.primaryColor
        val electricBlue = preset.secondaryColor

        // 1. Ambient neon plasma core glow behind sensor
        val breath = 0.5f + 0.5f * sin(timeSec * 3.1f)
        val glowRadius = sensorRadius * (1.6f + scanProgress * 1.15f + unlockBurst * 1.4f + breath * 0.14f)
        val glowAlpha = ((72 + scanProgress * 125 + breath * 22) * (1f - unlockBurst * 0.45f)).toInt().coerceIn(0, 235)
        haloPaint.shader = RadialGradient(
            cx, cy, glowRadius.coerceAtLeast(12f),
            intArrayOf(
                ColorUtils.setAlphaComponent(cyan, glowAlpha),
                ColorUtils.setAlphaComponent(electricBlue, (glowAlpha * 0.55f).toInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, glowRadius, haloPaint)

        // 2. Three staggered concentric neon pulse rings expanding smoothly outward
        val pulseSpeed = if (scanProgress > 0.01f) 1.65f else 0.52f
        for (i in 0 until 3) {
            val phase = ((timeSec * pulseSpeed) + i / 3f) % 1f
            val ringR = sensorRadius * 0.96f + phase * (maxExpand - sensorRadius * 0.85f)
            val baseAlpha = if (scanProgress > 0.01f) 195f else 95f
            val alpha = ((1f - phase) * baseAlpha * (1f - unlockBurst * 0.7f)).toInt().coerceIn(0, 220)
            ringPaint.color = ColorUtils.setAlphaComponent(if (i % 2 == 0) cyan else electricBlue, alpha)
            ringPaint.strokeWidth = (2.8f - phase * 1.8f) * density
            canvas.drawCircle(cx, cy, ringR, ringPaint)
        }

        // 3. Final unlock expanding neon shockwave
        if (unlockBurst > 0.005f) {
            val burstR = sensorRadius + unlockBurst * (maxExpand * 1.15f - sensorRadius)
            val burstAlpha = ((1f - unlockBurst) * 245f).toInt().coerceIn(0, 255)
            ringPaint.color = ColorUtils.setAlphaComponent(0xFFA5F3FC.toInt(), burstAlpha)
            ringPaint.strokeWidth = (4.5f * (1f - unlockBurst * 0.65f) * density).coerceAtLeast(1f)
            canvas.drawCircle(cx, cy, burstR, ringPaint)
        }

        // 4. Frosted glass sensor dome with cyan rim
        FingerprintRidgeGeometry.drawSensorGlassDome(
            canvas = canvas,
            cx = cx,
            cy = cy,
            radius = sensorRadius,
            accentColor = cyan,
            scanProgress = scanProgress,
            density = density,
            fillPaint = domeFillPaint,
            rimPaint = domeRimPaint
        )

        // 5. Rotating sci-fi scanner progress arc
        val orbitR = sensorRadius * 1.16f
        arcRect.set(cx - orbitR, cy - orbitR, cx + orbitR, cy + orbitR)
        val rotDeg = (timeSec * (if (scanProgress > 0.01f) 240f else 48f)) % 360f
        sweepArcPaint.strokeWidth = 2.8f * density
        sweepArcPaint.color = ColorUtils.setAlphaComponent(electricBlue, if (scanProgress > 0.01f) 110 else 65)
        canvas.drawArc(arcRect, rotDeg, 90f, false, sweepArcPaint)
        canvas.drawArc(arcRect, rotDeg + 180f, 90f, false, sweepArcPaint)

        if (scanProgress > 0.01f) {
            sweepArcPaint.strokeWidth = 3.2f * density
            sweepArcPaint.color = ColorUtils.setAlphaComponent(0xFF67E8F9.toInt(), 240)
            canvas.drawArc(arcRect, -90f, scanProgress * 360f, false, sweepArcPaint)
        }

        // 6. Biometric fingerprint ridges glowing progressively from inner loop outward
        ridgeGeo.ensureBuilt(cx, cy, sensorRadius * 0.78f)
        val count = ridgeGeo.ridgeCount
        for (i in 0 until count) {
            val threshold = i.toFloat() / count
            val localLit = ((scanProgress * 1.25f) - threshold).coerceIn(0f, 1f)
            val idlePulse = 0.25f + 0.15f * sin(timeSec * 3.5f - i * 0.55f)
            val intensity = maxOf(idlePulse, localLit)

            val ridgeColor = ColorUtils.blendARGB(electricBlue, 0xFFE0F2FE.toInt(), localLit * 0.72f)
            ridgeGlowPaint.color = ColorUtils.setAlphaComponent(cyan, (intensity * 105f).toInt().coerceIn(0, 140))
            ridgeGlowPaint.strokeWidth = (4.8f * density)
            canvas.drawPath(ridgeGeo.getRidgePath(i), ridgeGlowPaint)

            ridgePaint.color = ColorUtils.setAlphaComponent(ridgeColor, (115 + intensity * 140f).toInt().coerceIn(0, 255))
            ridgePaint.strokeWidth = (2.15f * density)
            canvas.drawPath(ridgeGeo.getRidgePath(i), ridgePaint)
        }

        // 7. Horizontal laser scan beam sweeping vertically while holding
        if (scanProgress > 0.01f && unlockBurst < 0.05f) {
            val beamOffset = sin(scanProgress * PI.toFloat() * 3.0f) * sensorRadius * 0.62f
            ringPaint.strokeWidth = 2.4f * density
            ringPaint.color = ColorUtils.setAlphaComponent(0xFFA5F3FC.toInt(), 210)
            canvas.drawLine(
                cx - sensorRadius * 0.58f,
                cy + beamOffset,
                cx + sensorRadius * 0.58f,
                cy + beamOffset,
                ringPaint
            )
        }
    }
}
