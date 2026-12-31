package com.example.ui.recents

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Lightweight, zero-bitmap color-coded frosted Blur Card drawable used for:
 * - Apps older than the 3–5 real thumbnail limit
 * - Disallowed / privacy-protected / FLAG_SECURE apps
 * - All Blur Cards privacy mode
 * - Apps exited via system gesture without a cached thumbnail
 */
class RecentsBlurCardDrawable(
    context: Context,
    private val packageName: String,
    private val appTitle: String
) : Drawable() {

    private val density = context.resources.displayMetrics.density
    private val palette = resolveColorPalette(packageName, appTitle)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x1AFFFFFF
    }
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 4f || h <= 4f) return

        // Base vertical rich color-tinted gradient
        fillPaint.shader = LinearGradient(
            0f, 0f, w * 0.4f, h,
            intArrayOf(palette.top, palette.mid, palette.bottom),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        fillPaint.shader = null

        // Soft diffused radial ambient glow mimicking heavily blurred app surface
        val glowR = maxOf(w, h) * 0.72f
        sheenPaint.shader = RadialGradient(
            w * 0.28f,
            h * 0.24f,
            glowR.coerceAtLeast(16f),
            palette.glow,
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, sheenPaint)

        // Subtle second counter-glow at lower right for frosted depth
        sheenPaint.shader = RadialGradient(
            w * 0.80f,
            h * 0.78f,
            (glowR * 0.78f).coerceAtLeast(16f),
            palette.secondaryGlow,
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, sheenPaint)
        sheenPaint.shader = null

        // Minimal ghost skeleton bars suggesting blurred app chrome without any real text leakage
        val padX = w * 0.12f
        val barH = (10f * density).coerceAtLeast(6f)
        val r = barH * 0.5f
        rect.set(padX, h * 0.14f, w * 0.52f, h * 0.14f + barH)
        canvas.drawRoundRect(rect, r, r, pillPaint)

        rect.set(padX, h * 0.78f, w - padX, h * 0.78f + barH * 1.1f)
        canvas.drawRoundRect(rect, r, r, pillPaint)

        rect.set(padX, h * 0.84f, w * 0.66f, h * 0.84f + barH * 0.9f)
        canvas.drawRoundRect(rect, r, r, pillPaint)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        sheenPaint.alpha = alpha
        pillPaint.alpha = (alpha * 0.10f).toInt()
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    data class CardPalette(
        val top: Int,
        val mid: Int,
        val bottom: Int,
        val glow: Int,
        val secondaryGlow: Int
    )

    companion object {
        /** Deterministic color-coded tint resolver for Blur Cards. */
        fun resolveColorPalette(packageName: String, appTitle: String): CardPalette {
            val key = "${packageName.lowercase()} ${appTitle.lowercase()}"
            return when {
                "youtube" in key -> CardPalette(
                    top = 0xFF450A0A.toInt(),
                    mid = 0xFF7F1D1D.toInt(),
                    bottom = 0xFF18080A.toInt(),
                    glow = 0x66EF4444,
                    secondaryGlow = 0x33DC2626
                )
                "whatsapp" in key -> CardPalette(
                    top = 0xFF052E16.toInt(),
                    mid = 0xFF14532D.toInt(),
                    bottom = 0xFF071A12.toInt(),
                    glow = 0x6622C55E,
                    secondaryGlow = 0x3310B981
                )
                "facebook" in key || "katana" in key -> CardPalette(
                    top = 0xFF0C2340.toInt(),
                    mid = 0xFF1E3A8A.toInt(),
                    bottom = 0xFF091326.toInt(),
                    glow = 0x663B82F6,
                    secondaryGlow = 0x332563EB
                )
                "messenger" in key || "orca" in key -> CardPalette(
                    top = 0xFF1E1B4B.toInt(),
                    mid = 0xFF1D4ED8.toInt(),
                    bottom = 0xFF110F2E.toInt(),
                    glow = 0x6660A5FA,
                    secondaryGlow = 0x44A855F7
                )
                "instagram" in key -> CardPalette(
                    top = 0xFF4A044E.toInt(),
                    mid = 0xFF9D174D.toInt(),
                    bottom = 0xFF1C0A1E.toInt(),
                    glow = 0x66EC4899,
                    secondaryGlow = 0x44F59E0B
                )
                "telegram" in key -> CardPalette(
                    top = 0xFF082F49.toInt(),
                    mid = 0xFF0369A1.toInt(),
                    bottom = 0xFF071828.toInt(),
                    glow = 0x6638BDF8,
                    secondaryGlow = 0x330EA5E9
                )
                "spotify" in key || "music" in key -> CardPalette(
                    top = 0xFF064E3B.toInt(),
                    mid = 0xFF065F46.toInt(),
                    bottom = 0xFF061613.toInt(),
                    glow = 0x6634D399,
                    secondaryGlow = 0x331DB954
                )
                "tiktok" in key || "musically" in key -> CardPalette(
                    top = 0xFF0F172A.toInt(),
                    mid = 0xFF1E1B4B.toInt(),
                    bottom = 0xFF090B14.toInt(),
                    glow = 0x5522D3EE,
                    secondaryGlow = 0x55EC4899
                )
                "chrome" in key || "browser" in key -> CardPalette(
                    top = 0xFF0B253A.toInt(),
                    mid = 0xFF155E75.toInt(),
                    bottom = 0xFF081421.toInt(),
                    glow = 0x5538BDF8,
                    secondaryGlow = 0x3322C55E
                )
                "gmail" in key || ".gm" in key -> CardPalette(
                    top = 0xFF3B1014.toInt(),
                    mid = 0xFF6B1E24.toInt(),
                    bottom = 0xFF160B0E.toInt(),
                    glow = 0x55F87171,
                    secondaryGlow = 0x3360A5FA
                )
                "maps" in key -> CardPalette(
                    top = 0xFF0B2E26.toInt(),
                    mid = 0xFF134E4A.toInt(),
                    bottom = 0xFF09171A.toInt(),
                    glow = 0x552DD4BF,
                    secondaryGlow = 0x333B82F6
                )
                "bank" in key || "wallet" in key || "pay" in key -> CardPalette(
                    top = 0xFF1E293B.toInt(),
                    mid = 0xFF0F172A.toInt(),
                    bottom = 0xFF090D16.toInt(),
                    glow = 0x4464748B,
                    secondaryGlow = 0x2238BDF8
                )
                else -> CardPalette(
                    top = 0xFF182235.toInt(),
                    mid = 0xFF1E293B.toInt(),
                    bottom = 0xFF0B101B.toInt(),
                    glow = 0x4494A3B8,
                    secondaryGlow = 0x2838BDF8
                )
            }
        }
    }
}
