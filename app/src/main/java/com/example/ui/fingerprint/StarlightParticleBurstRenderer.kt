package com.example.ui.fingerprint

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.example.model.FingerprintAnimationPreset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Preset 3: Starlight Particle Burst
 * Zero-allocation particle system: luminous stars swirl smoothly inward along spiral orbits
 * while holding, then erupt outward in a sparkling radial supernova on unlock.
 */
class StarlightParticleBurstRenderer : FingerprintEffectRenderer {

    override val preset: FingerprintAnimationPreset = FingerprintAnimationPreset.STARLIGHT_PARTICLE_BURST

    private data class StarParticle(
        val angleOffset: Float,
        val radiusFactor: Float,
        val orbitSpeed: Float,
        val sizeScale: Float,
        val colorVariant: Int,
        val twinklePhase: Float
    )

    private val particles: Array<StarParticle> = run {
        val rng = Random(707)
        val palette = intArrayOf(
            0xFFFDE68A.toInt(),
            0xFFE0F2FE.toInt(),
            0xFFC4B5FD.toInt(),
            0xFFFFFFFF.toInt()
        )
        Array(44) { idx ->
            StarParticle(
                angleOffset = (idx / 44f) * (2f * PI.toFloat()) + rng.nextFloat() * 0.35f,
                radiusFactor = 0.28f + rng.nextFloat() * 0.72f,
                orbitSpeed = 0.65f + rng.nextFloat() * 1.45f,
                sizeScale = 0.55f + rng.nextFloat() * 1.15f,
                colorVariant = palette[idx % palette.size],
                twinklePhase = rng.nextFloat() * 6.28f
            )
        }
    }

    private val ridgeGeo = FingerprintRidgeGeometry()
    private val novaPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }
    private val domeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val domeRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ridgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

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
        val maxExpand = (minOf(width, height) * 0.49f).coerceAtLeast(sensorRadius * 2.5f)
        val gold = preset.primaryColor
        val violet = preset.secondaryColor

        // 1. Warm gold-violet nebula aura behind sensor
        val novaRadius = sensorRadius * (1.75f + scanProgress * 0.9f + unlockBurst * 1.6f)
        val novaAlpha = ((64 + scanProgress * 135) * (1f - unlockBurst * 0.45f)).toInt().coerceIn(0, 230)
        novaPaint.shader = RadialGradient(
            cx, cy, novaRadius.coerceAtLeast(12f),
            intArrayOf(
                ColorUtils.setAlphaComponent(gold, novaAlpha),
                ColorUtils.setAlphaComponent(violet, (novaAlpha * 0.65f).toInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.50f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, novaRadius, novaPaint)

        // 2. Sensor glass dome
        FingerprintRidgeGeometry.drawSensorGlassDome(
            canvas = canvas,
            cx = cx,
            cy = cy,
            radius = sensorRadius,
            accentColor = gold,
            scanProgress = scanProgress,
            density = density,
            fillPaint = domeFillPaint,
            rimPaint = domeRimPaint
        )

        // 3. Illuminated starlit fingerprint ridges
        ridgeGeo.ensureBuilt(cx, cy, sensorRadius * 0.78f)
        val count = ridgeGeo.ridgeCount
        for (i in 0 until count) {
            val threshold = i.toFloat() / count
            val localLit = ((scanProgress * 1.25f) - threshold).coerceIn(0f, 1f)
            val ridgeColor = ColorUtils.blendARGB(violet, gold, localLit)
            ridgePaint.color = ColorUtils.setAlphaComponent(
                ridgeColor,
                (108 + localLit * 147).toInt().coerceIn(0, 255)
            )
            ridgePaint.strokeWidth = (2.1f * density)
            canvas.drawPath(ridgeGeo.getRidgePath(i), ridgePaint)
        }

        // 4. Swirl & Burst Particle Constellation
        for (i in particles.indices) {
            val p = particles[i]
            val swirlSpeed = p.orbitSpeed * (1f + scanProgress * 2.8f)
            val angle = p.angleOffset + timeSec * swirlSpeed + scanProgress * 2.6f

            val dist = if (unlockBurst > 0.005f) {
                // Energetic radial supernova burst outward from center
                sensorRadius * 0.55f + unlockBurst * (maxExpand * (0.65f + p.radiusFactor * 0.55f))
            } else if (scanProgress > 0.01f) {
                // Inward orbital convergence while holding
                val outerBand = sensorRadius * 1.15f + p.radiusFactor * (maxExpand - sensorRadius) * 0.72f
                val targetInward = sensorRadius * (0.72f + p.radiusFactor * 0.35f)
                outerBand + (targetInward - outerBand) * scanProgress
            } else {
                // Calm idle constellation orbiting near perimeter
                sensorRadius * 1.12f + p.radiusFactor * (sensorRadius * 0.95f)
            }

            val px = cx + cos(angle) * dist
            val py = cy + sin(angle) * dist
            val twinkle = 0.55f + 0.45f * sin(timeSec * 5.2f + p.twinklePhase)
            val alpha = if (unlockBurst > 0.005f) {
                ((1f - unlockBurst) * 255f * twinkle).toInt().coerceIn(0, 255)
            } else {
                ((105f + scanProgress * 145f) * twinkle).toInt().coerceIn(0, 255)
            }

            val dotR = (2.1f * p.sizeScale * (1f + scanProgress * 0.5f + unlockBurst * 0.4f) * density)

            // Draw motion streak tail when converging or bursting
            if (scanProgress > 0.10f || unlockBurst > 0.01f) {
                val tailLen = if (unlockBurst > 0.01f) 14f * density * (1f - unlockBurst * 0.5f) else 7f * density * scanProgress
                val tailX = px - cos(angle) * tailLen
                val tailY = py - sin(angle) * tailLen
                trailPaint.color = ColorUtils.setAlphaComponent(p.colorVariant, (alpha * 0.65f).toInt())
                trailPaint.strokeWidth = dotR * 0.85f
                canvas.drawLine(tailX, tailY, px, py, trailPaint)
            }

            particlePaint.color = ColorUtils.setAlphaComponent(p.colorVariant, alpha)
            canvas.drawCircle(px, py, dotR, particlePaint)

            // Crisp 4-point star flare on bright stars
            if (i % 3 == 0 && (scanProgress > 0.15f || unlockBurst > 0.01f)) {
                val ray = dotR * 2.4f
                trailPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (alpha * 0.78f).toInt())
                trailPaint.strokeWidth = (1.1f * density).coerceAtLeast(1f)
                canvas.drawLine(px - ray, py, px + ray, py, trailPaint)
                canvas.drawLine(px, py - ray, px, py + ray, trailPaint)
            }
        }
    }
}
