package com.example.ui.fingerprint

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.core.graphics.ColorUtils
import com.example.model.FingerprintAnimationPreset
import kotlin.math.sin

/**
 * Preset 2: Liquid Ripple Wave
 * Glassmorphic concentric water-ripple refraction rings, sinusoidal meniscus glints,
 * and frosted crystal droplet distortion expanding smoothly from the touch point.
 */
class LiquidRippleWaveRenderer : FingerprintEffectRenderer {

    override val preset: FingerprintAnimationPreset = FingerprintAnimationPreset.LIQUID_RIPPLE_WAVE

    private val ridgeGeo = FingerprintRidgeGeometry()
    private val causticHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rippleBandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val specularArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val domeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val domeRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ridgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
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
        val maxExpand = (minOf(width, height) * 0.49f).coerceAtLeast(sensorRadius * 2.4f)
        val ice = preset.primaryColor
        val cobalt = preset.secondaryColor

        // 1. Frosted liquid caustic glow
        val ambientRadius = sensorRadius * (1.7f + scanProgress * 1.25f + unlockBurst * 1.4f)
        val ambientAlpha = ((68 + scanProgress * 105) * (1f - unlockBurst * 0.4f)).toInt().coerceIn(0, 210)
        causticHaloPaint.shader = RadialGradient(
            cx, cy, ambientRadius.coerceAtLeast(12f),
            intArrayOf(
                ColorUtils.setAlphaComponent(ice, ambientAlpha),
                ColorUtils.setAlphaComponent(cobalt, (ambientAlpha * 0.55f).toInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, ambientRadius, causticHaloPaint)

        // 2. Smooth overlapping water-ripple wavefronts with optical refraction double-stroke
        val waveSpeed = if (scanProgress > 0.01f) 1.35f else 0.44f
        val waveCount = 4
        for (i in 0 until waveCount) {
            val phase = ((timeSec * waveSpeed) + i / waveCount.toFloat()) % 1f
            val r = sensorRadius * 0.88f + phase * (maxExpand - sensorRadius * 0.72f)
            val waveScale = if (scanProgress > 0.01f) 1f else 0.52f
            val fade = (1f - phase) * (1f - phase * 0.25f) * waveScale * (1f - unlockBurst * 0.65f)

            // Outer translucent refraction crest
            rippleBandPaint.strokeWidth = ((6.2f - phase * 3.8f) * density).coerceAtLeast(1.2f)
            rippleBandPaint.color = ColorUtils.setAlphaComponent(cobalt, (fade * 105f).toInt().coerceIn(0, 145))
            canvas.drawCircle(cx, cy, r, rippleBandPaint)

            // Crisp white specular water crest
            rippleBandPaint.strokeWidth = ((1.9f - phase * 0.9f) * density).coerceAtLeast(0.8f)
            rippleBandPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (fade * 215f).toInt().coerceIn(0, 240))
            canvas.drawCircle(cx, cy, r - 1.5f * density, rippleBandPaint)

            // Specular curved droplet glint orbiting along ripple rim
            arcRect.set(cx - r, cy - r, cx + r, cy + r)
            val shimmerAngle = -140f + sin(timeSec * 1.4f + i) * 28f
            specularArcPaint.strokeWidth = (2.6f * density)
            specularArcPaint.color = ColorUtils.setAlphaComponent(0xFFF8FAFC.toInt(), (fade * 230f).toInt().coerceIn(0, 245))
            canvas.drawArc(arcRect, shimmerAngle, 58f, false, specularArcPaint)
        }

        // 3. Final glassmorphic surface-tension shockwave on unlock
        if (unlockBurst > 0.005f) {
            val burstR = sensorRadius + unlockBurst * (maxExpand * 1.2f - sensorRadius)
            val burstAlpha = ((1f - unlockBurst) * 240f).toInt().coerceIn(0, 245)
            rippleBandPaint.shader = SweepGradient(
                cx, cy,
                intArrayOf(
                    ColorUtils.setAlphaComponent(Color.WHITE, burstAlpha),
                    ColorUtils.setAlphaComponent(cobalt, burstAlpha),
                    ColorUtils.setAlphaComponent(Color.WHITE, burstAlpha)
                ),
                null
            )
            rippleBandPaint.strokeWidth = (5.5f * (1f - unlockBurst * 0.55f) * density).coerceAtLeast(1.5f)
            canvas.drawCircle(cx, cy, burstR, rippleBandPaint)
            rippleBandPaint.shader = null
        }

        // 4. Liquid droplet lens dome
        FingerprintRidgeGeometry.drawSensorGlassDome(
            canvas = canvas,
            cx = cx,
            cy = cy,
            radius = sensorRadius,
            accentColor = cobalt,
            scanProgress = scanProgress,
            density = density,
            fillPaint = domeFillPaint,
            rimPaint = domeRimPaint
        )

        // 5. Curved fluid progress meniscus around dome edge during hold
        if (scanProgress > 0.01f) {
            val ringR = sensorRadius * 1.12f
            arcRect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR)
            specularArcPaint.strokeWidth = 3.2f * density
            specularArcPaint.color = ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), 240)
            canvas.drawArc(arcRect, -90f, scanProgress * 360f, false, specularArcPaint)
        }

        // 6. Crystalline silver-ice fingerprint ridges floating softly inside the droplet
        ridgeGeo.ensureBuilt(cx, cy, sensorRadius * 0.78f)
        val count = ridgeGeo.ridgeCount
        for (i in 0 until count) {
            val waveMod = 0.5f + 0.5f * sin(timeSec * 3.8f - i * 0.65f)
            val progressLit = ((scanProgress * 1.3f) - (i.toFloat() / count)).coerceIn(0f, 1f)
            val alpha = (115 + waveMod * 45 + progressLit * 95).toInt().coerceIn(0, 255)
            ridgePaint.color = ColorUtils.setAlphaComponent(
                ColorUtils.blendARGB(ice, Color.WHITE, progressLit * 0.65f),
                alpha
            )
            ridgePaint.strokeWidth = (2.1f + progressLit * 0.45f) * density
            canvas.drawPath(ridgeGeo.getRidgePath(i), ridgePaint)
        }
    }
}
