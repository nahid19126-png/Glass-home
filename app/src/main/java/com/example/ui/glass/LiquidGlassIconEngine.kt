package com.example.ui.glass

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import com.example.model.GlassThemeConfig
import com.example.model.IconStylePreset
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

object LiquidGlassIconEngine {

    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    private val cacheSizeKb = (maxMemoryKb / 8).coerceIn(4096, 24576)

    private val bitmapCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun clearCache() {
        bitmapCache.evictAll()
    }

    fun getOrCreateLiquidGlassIcon(
        cacheKey: String,
        sourceDrawable: Drawable?,
        sizePx: Int,
        style: IconStylePreset,
        tintColorOverride: Int?,
        iconScale: Float,
        themeConfig: GlassThemeConfig
    ): Bitmap {
        val safeSize = sizePx.coerceIn(48, 512)
        val fullKey = buildString {
            append("v6_")
            append(cacheKey)
            append('_').append(safeSize)
            append('_').append(style.key)
            append('_').append(tintColorOverride ?: 0)
            append('_').append((iconScale * 100).toInt())
            append('_').append((themeConfig.iconGlowIntensity * 100).toInt())
            append('_').append((themeConfig.iconSpecularGloss * 100).toInt())
        }

        bitmapCache.get(fullKey)?.let { cached ->
            if (!cached.isRecycled) return cached
        }

        val rendered = renderIcon(
            sourceDrawable = sourceDrawable,
            sizePx = safeSize,
            style = style,
            tintColorOverride = tintColorOverride,
            iconScale = iconScale.coerceIn(0.50f, 0.85f),
            glowIntensity = themeConfig.iconGlowIntensity.coerceIn(0f, 1f),
            specularGloss = themeConfig.iconSpecularGloss.coerceIn(0f, 1f)
        )
        bitmapCache.put(fullKey, rendered)
        return rendered
    }

    private fun renderIcon(
        sourceDrawable: Drawable?,
        sizePx: Int,
        style: IconStylePreset,
        tintColorOverride: Int?,
        iconScale: Float,
        glowIntensity: Float,
        specularGloss: Float
    ): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val pad = sizePx * 0.082f
        val glassRect = RectF(pad, pad, sizePx - pad, sizePx - pad)
        val isCircle = style == IconStylePreset.CRYSTAL_BUBBLE
        val isBlack3d = style == IconStylePreset.BLACK_3D

        val extractSize = (sizePx * 0.88f).toInt().coerceIn(56, 224)
        val fullBitmap = extractFullDrawableBitmap(sourceDrawable, extractSize)
        val foregroundBitmap = extractForegroundGlyphBitmap(sourceDrawable, extractSize, fullBitmap)
        val sampledAccent = if (fullBitmap != null) sampleDominantColor(fullBitmap) else 0xFF60A5FA.toInt()
        val accentColor = tintColorOverride ?: sampledAccent

        val shapePath = if (isCircle) {
            Path().apply { addOval(glassRect, Path.Direction.CW) }
        } else {
            createSquirclePath(glassRect, exponent = if (isBlack3d) 4.4 else 4.2)
        }

        val bezelWidth = if (isBlack3d) max(1.6f, sizePx * 0.022f) else max(2.8f, sizePx * 0.044f)
        val midBevelInset = bezelWidth * 0.72f
        val midGlassRect = RectF(
            glassRect.left + midBevelInset,
            glassRect.top + midBevelInset,
            glassRect.right - midBevelInset,
            glassRect.bottom - midBevelInset
        )
        val midBevelPath = if (isCircle) {
            Path().apply { addOval(midGlassRect, Path.Direction.CW) }
        } else {
            createSquirclePath(midGlassRect, exponent = if (isBlack3d) 4.4 else 4.2)
        }

        val innerLipInset = bezelWidth * 1.28f
        val innerGlassRect = RectF(
            glassRect.left + innerLipInset,
            glassRect.top + innerLipInset,
            glassRect.right - innerLipInset,
            glassRect.bottom - innerLipInset
        )
        val innerLipPath = if (isCircle) {
            Path().apply { addOval(innerGlassRect, Path.Direction.CW) }
        } else {
            createSquirclePath(innerGlassRect, exponent = if (isBlack3d) 4.4 else 4.2)
        }

        // 1. Soft translucent elevation drop shadow beneath crystal glass lens
        val shadowAlphaCenter = if (isBlack3d) 0x52000000 else 0x3D000000
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.TRANSPARENT
            shader = RadialGradient(
                glassRect.centerX(),
                glassRect.centerY() + sizePx * 0.055f,
                glassRect.width() * 0.60f,
                intArrayOf(shadowAlphaCenter, 0x22000000, Color.TRANSPARENT),
                floatArrayOf(0.45f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(
            glassRect.centerX(),
            glassRect.centerY() + sizePx * 0.055f,
            glassRect.width() * 0.60f,
            shadowPaint
        )

        // 2. Subtle outer luminous aura glow (muted unless tinted)
        if (glowIntensity > 0.02f && (!isBlack3d || tintColorOverride != null)) {
            val glowColor = when (style) {
                IconStylePreset.NEON_PRISM -> 0xFF38BDF8.toInt()
                IconStylePreset.ADAPTIVE_TINTED -> accentColor
                else -> tintColorOverride ?: ColorUtils.blendARGB(sampledAccent, 0xFFE0F2FE.toInt(), 0.65f)
            }
            val haloAlpha = ((glowIntensity * if (isBlack3d) 44 else 72)).toInt().coerceIn(0, 96)
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.TRANSPARENT
                shader = RadialGradient(
                    glassRect.centerX(),
                    glassRect.centerY(),
                    glassRect.width() * 0.62f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(glowColor, haloAlpha),
                        ColorUtils.setAlphaComponent(glowColor, haloAlpha / 3),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0.55f, 0.84f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(glassRect.centerX(), glassRect.centerY(), sizePx * 0.50f, haloPaint)
        }

        // 3. Transparent Liquid Glass Lens Housing (wallpaper clearly shines through)
        val saveCount = canvas.save()
        canvas.clipPath(shapePath)

        val baseTop = when (style) {
            IconStylePreset.BLACK_3D -> ColorUtils.setAlphaComponent(0xFFF8FAFC.toInt(), 58)
            IconStylePreset.PURE_CLEAR -> ColorUtils.setAlphaComponent(0xFFFFFFFF.toInt(), 44)
            IconStylePreset.ADAPTIVE_TINTED -> ColorUtils.setAlphaComponent(
                ColorUtils.blendARGB(accentColor, Color.WHITE, 0.35f),
                86
            )
            IconStylePreset.NEON_PRISM -> ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), 64)
            else -> ColorUtils.setAlphaComponent(0xFFFFFFFF.toInt(), 64)
        }
        val baseMid = when (style) {
            IconStylePreset.BLACK_3D -> ColorUtils.setAlphaComponent(0xFF0F172A.toInt(), 42)
            IconStylePreset.PURE_CLEAR -> ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), 20)
            IconStylePreset.ADAPTIVE_TINTED -> ColorUtils.setAlphaComponent(
                ColorUtils.blendARGB(accentColor, 0xFF0F172A.toInt(), 0.28f),
                56
            )
            IconStylePreset.NEON_PRISM -> ColorUtils.setAlphaComponent(0xFF0F172A.toInt(), 46)
            else -> ColorUtils.setAlphaComponent(0xFFDBEAFE.toInt(), 30)
        }
        val baseBot = when (style) {
            IconStylePreset.BLACK_3D -> ColorUtils.setAlphaComponent(0xFFE2E8F0.toInt(), 48)
            IconStylePreset.PURE_CLEAR -> ColorUtils.setAlphaComponent(0xFFFFFFFF.toInt(), 36)
            IconStylePreset.ADAPTIVE_TINTED -> ColorUtils.setAlphaComponent(
                ColorUtils.blendARGB(accentColor, 0xFFE0F2FE.toInt(), 0.40f),
                74
            )
            IconStylePreset.NEON_PRISM -> ColorUtils.setAlphaComponent(0xFFC4B5FD.toInt(), 56)
            else -> ColorUtils.setAlphaComponent(0xFFFFFFFF.toInt(), 52)
        }

        val housingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = baseMid
            shader = LinearGradient(
                glassRect.left,
                glassRect.top,
                glassRect.right,
                glassRect.bottom,
                intArrayOf(baseTop, baseMid, baseBot),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(glassRect, housingPaint)

        // Subtle curved water-drop lens sheen inside crystal shell
        val domeVolumePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.TRANSPARENT
            shader = if (isBlack3d) {
                RadialGradient(
                    glassRect.left + glassRect.width() * 0.28f,
                    glassRect.top + glassRect.height() * 0.22f,
                    glassRect.width() * 0.84f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(Color.WHITE, (42 * specularGloss + 18).toInt().coerceIn(14, 60)),
                        ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), 16),
                        ColorUtils.setAlphaComponent(0xFF020617.toInt(), 32)
                    ),
                    floatArrayOf(0f, 0.46f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else {
                RadialGradient(
                    glassRect.left + glassRect.width() * 0.28f,
                    glassRect.top + glassRect.height() * 0.24f,
                    glassRect.width() * 0.78f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(Color.WHITE, (48 * specularGloss + 18).toInt().coerceIn(14, 66)),
                        ColorUtils.setAlphaComponent(0xFFBAE6FD.toInt(), 16),
                        ColorUtils.setAlphaComponent(0xFF020617.toInt(), 28)
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
        }
        canvas.drawRect(glassRect, domeVolumePaint)

        // Optional user tint wash
        if (tintColorOverride != null && style != IconStylePreset.ADAPTIVE_TINTED) {
            val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ColorUtils.setAlphaComponent(tintColorOverride, if (isBlack3d) 44 else 64)
            }
            canvas.drawRect(glassRect, tintPaint)
        }

        // 4. Sculpted 3D Embossed Foreground Glyph (Vivid high-contrast color in BLACK_3D!)
        val glyphSource = foregroundBitmap ?: fullBitmap ?: createFallbackGlyphBitmap(extractSize, accentColor)
        val sculptedGlyph = sculpt3dGlassGlyph(
            source = glyphSource,
            style = style,
            accentColor = accentColor,
            specularGloss = specularGloss
        )
        val isIsolatedSymbol = hasSignificantTransparency(glyphSource)
        val targetRatio = if (isBlack3d) {
            if (isIsolatedSymbol) {
                (iconScale + 0.14f).coerceIn(0.68f, 0.84f)
            } else {
                (iconScale + 0.06f).coerceIn(0.64f, 0.76f)
            }
        } else {
            if (isIsolatedSymbol) {
                (iconScale + 0.14f).coerceIn(0.68f, 0.86f)
            } else {
                (iconScale + 0.04f).coerceIn(0.62f, 0.78f)
            }
        }
        val innerSize = glassRect.width() * targetRatio
        val left = glassRect.centerX() - innerSize / 2f
        val top = glassRect.centerY() - innerSize / 2f
        val innerRect = RectF(left, top, left + innerSize, top + innerSize)

        // Deep drop shadow behind sculpted 3D glyph
        val glyphShadowBmp = buildAlphaShadowBitmap(sculptedGlyph)
        val glyphShadowRect = RectF(innerRect).apply {
            offset(sizePx * 0.015f, sizePx * (if (isBlack3d) 0.040f else 0.034f))
        }
        val glyphShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = if (isBlack3d) 195 else 155
        }
        if (isIsolatedSymbol) {
            canvas.drawBitmap(glyphShadowBmp, null, glyphShadowRect, glyphShadowPaint)
        } else {
            canvas.drawBitmap(roundBitmapCorners(glyphShadowBmp, innerSize * 0.24f), null, glyphShadowRect, glyphShadowPaint)
        }

        val glyphDrawBmp = if (isIsolatedSymbol) {
            sculptedGlyph
        } else {
            roundBitmapCorners(sculptedGlyph, innerSize * 0.24f)
        }
        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(glyphDrawBmp, null, innerRect, glyphPaint)

        // 5. Curved Meniscus, Specular Glare & Bottom Caustic
        if (isBlack3d) {
            // Subtle satin top cushion sheen — preserves deep matte-black contrast behind vivid glyph
            if (specularGloss > 0.05f) {
                val topSheenRect = RectF(
                    glassRect.left + glassRect.width() * 0.10f,
                    glassRect.top + glassRect.height() * 0.02f,
                    glassRect.right - glassRect.width() * 0.10f,
                    glassRect.top + glassRect.height() * 0.26f
                )
                val sheenAlpha = (specularGloss * 36).toInt().coerceIn(8, 42)
                val topSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.TRANSPARENT
                    shader = LinearGradient(
                        topSheenRect.centerX(),
                        topSheenRect.top,
                        topSheenRect.centerX(),
                        topSheenRect.bottom,
                        ColorUtils.setAlphaComponent(Color.WHITE, sheenAlpha),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawOval(topSheenRect, topSheenPaint)
            }
        } else if (specularGloss > 0.02f) {
            val diagAlpha = (specularGloss * 116).toInt().coerceIn(0, 140)
            val diagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.TRANSPARENT
                shader = LinearGradient(
                    glassRect.left,
                    glassRect.top,
                    glassRect.centerX() + glassRect.width() * 0.18f,
                    glassRect.centerY() + glassRect.height() * 0.12f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(Color.WHITE, diagAlpha),
                        ColorUtils.setAlphaComponent(Color.WHITE, diagAlpha / 4),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.42f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(glassRect, diagPaint)

            val meniscusRect = RectF(
                glassRect.left + glassRect.width() * 0.12f,
                glassRect.top + glassRect.height() * 0.032f,
                glassRect.right - glassRect.width() * 0.12f,
                glassRect.top + glassRect.height() * 0.30f
            )
            val meniscusAlpha = (specularGloss * 155).toInt().coerceIn(0, 185)
            val meniscusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.TRANSPARENT
                shader = LinearGradient(
                    meniscusRect.centerX(),
                    meniscusRect.top,
                    meniscusRect.centerX(),
                    meniscusRect.bottom,
                    ColorUtils.setAlphaComponent(Color.WHITE, meniscusAlpha),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawOval(meniscusRect, meniscusPaint)

            val causticAlpha = (specularGloss * 92).toInt().coerceIn(0, 118)
            val causticPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.TRANSPARENT
                shader = RadialGradient(
                    glassRect.centerX(),
                    glassRect.bottom,
                    glassRect.width() * 0.46f,
                    ColorUtils.setAlphaComponent(
                        if (style == IconStylePreset.ADAPTIVE_TINTED) accentColor else 0xFFE0F2FE.toInt(),
                        causticAlpha
                    ),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(glassRect.centerX(), glassRect.bottom, glassRect.width() * 0.46f, causticPaint)
        }

        canvas.restoreToCount(saveCount)

        // 6. Sculpted Liquid Glass Bezel / Water-Drop Rim Lighting
        if (isBlack3d) {
            // 6a. Subtle outer refraction grounding edge
            val outerEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                this.strokeWidth = max(1.1f, sizePx * 0.015f)
                this.color = 0x44020617
            }
            canvas.drawPath(shapePath, outerEdgePaint)

            // 6b. Crisp water-drop specular rim catchlight (bright top-left & bottom-right edge reflections)
            val rimAlpha = (188 + specularGloss * 62).toInt().coerceIn(170, 248)
            val waterRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                this.strokeWidth = max(1.5f, sizePx * 0.022f)
                shader = SweepGradient(
                    glassRect.centerX(),
                    glassRect.centerY(),
                    intArrayOf(
                        ColorUtils.setAlphaComponent(Color.WHITE, (rimAlpha * 0.88f).toInt()),
                        ColorUtils.setAlphaComponent(0xFFBAE6FD.toInt(), 90),
                        ColorUtils.setAlphaComponent(Color.WHITE, rimAlpha),
                        ColorUtils.setAlphaComponent(0xFF93C5FD.toInt(), 70),
                        ColorUtils.setAlphaComponent(Color.WHITE, rimAlpha)
                    ),
                    null
                )
            }
            canvas.drawPath(shapePath, waterRimPaint)

            // 6c. Delicate inner water-drop bevel lip
            val innerLipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                this.strokeWidth = max(1.0f, sizePx * 0.014f)
                this.color = ColorUtils.setAlphaComponent(Color.WHITE, 110)
            }
            canvas.drawPath(midBevelPath, innerLipPaint)
        } else {
            // 6a. Outer dark grounding stroke
            val outerContrastPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                this.strokeWidth = max(1.4f, sizePx * 0.020f)
                this.color = 0xAA020617.toInt()
            }
            canvas.drawPath(shapePath, outerContrastPaint)

            // 6b. Thick sculpted metallic/crystal tube rim
            val tubePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                this.strokeWidth = bezelWidth
                shader = when (style) {
                    IconStylePreset.NEON_PRISM -> SweepGradient(
                        glassRect.centerX(),
                        glassRect.centerY(),
                        intArrayOf(
                            0xFF38BDF8.toInt(),
                            0xFFA855F7.toInt(),
                            0xFFEC4899.toInt(),
                            0xFF22D3EE.toInt(),
                            0xFF38BDF8.toInt()
                        ),
                        null
                    )
                    IconStylePreset.ADAPTIVE_TINTED -> SweepGradient(
                        glassRect.centerX(),
                        glassRect.centerY(),
                        intArrayOf(
                            0xFFF8FAFC.toInt(),
                            ColorUtils.blendARGB(accentColor, Color.WHITE, 0.35f),
                            0xFF1E293B.toInt(),
                            ColorUtils.blendARGB(accentColor, Color.WHITE, 0.55f),
                            0xFFF8FAFC.toInt()
                        ),
                        null
                    )
                    else -> SweepGradient(
                        glassRect.centerX(),
                        glassRect.centerY(),
                        intArrayOf(
                            0xFFF8FAFC.toInt(),
                            0xFFB8C7DC.toInt(),
                            0xFF334155.toInt(),
                            0xFFE2E8F0.toInt(),
                            0xFF64748B.toInt(),
                            0xFFF8FAFC.toInt()
                        ),
                        null
                    )
                }
            }
            canvas.drawPath(shapePath, tubePaint)

            // 6c. Recessed inner bevel dark groove for 3D tube curvature
            val innerGroovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                this.strokeWidth = max(1.2f, bezelWidth * 0.42f)
                this.color = 0x8A020617.toInt()
            }
            canvas.drawPath(midBevelPath, innerGroovePaint)

            // 6d. Crisp inner specular highlight lip
            val innerLipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                this.strokeWidth = max(1.0f, sizePx * 0.016f)
                shader = LinearGradient(
                    innerGlassRect.left,
                    innerGlassRect.top,
                    innerGlassRect.right,
                    innerGlassRect.bottom,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(Color.WHITE, (175 + specularGloss * 65).toInt().coerceIn(150, 245)),
                        ColorUtils.setAlphaComponent(0xFF93C5FD.toInt(), 85),
                        ColorUtils.setAlphaComponent(Color.WHITE, 185)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawPath(innerLipPath, innerLipPaint)

            // 7. Crisp 4-point optical crystal glints on specular curve
            if (specularGloss > 0.20f) {
                val glintAlpha = (specularGloss * 235).toInt().coerceIn(75, 245)
                val cornerOffset = if (isCircle) glassRect.width() * 0.146f else glassRect.width() * 0.115f
                drawStarburstGlint(
                    canvas = canvas,
                    cx = glassRect.left + cornerOffset,
                    cy = glassRect.top + cornerOffset,
                    radius = sizePx * 0.072f,
                    alpha = glintAlpha
                )
                drawStarburstGlint(
                    canvas = canvas,
                    cx = glassRect.right - cornerOffset,
                    cy = glassRect.bottom - cornerOffset,
                    radius = sizePx * 0.048f,
                    alpha = (glintAlpha * 0.78f).toInt()
                )
            }
        }

        return output
    }

    /**
     * Converts flat glyph/icon pixels into a sculpted 3D Liquid Glass & Crystal relief bitmap
     * using real pixel-level normal-map edge shading, directional Phong specular highlights,
     * and Fresnel glass rim reflections.
     */
    internal fun sculpt3dGlassGlyph(
        source: Bitmap,
        style: IconStylePreset,
        accentColor: Int,
        specularGloss: Float
    ): Bitmap {
        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)

        val heightMap = FloatArray(w * h)
        var transparentCount = 0
        for (i in srcPixels.indices) {
            val p = srcPixels[i]
            val a = Color.alpha(p) / 255f
            if (a < 0.15f) transparentCount++
            val r = Color.red(p) / 255f
            val g = Color.green(p) / 255f
            val b = Color.blue(p) / 255f
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            heightMap[i] = a * (0.58f + 0.42f * lum)
        }
        val hasTransparency = transparentCount > (srcPixels.size * 0.08f)

        val outPixels = IntArray(w * h)
        val tintR = Color.red(accentColor) / 255f
        val tintG = Color.green(accentColor) / 255f
        val tintB = Color.blue(accentColor) / 255f

        for (y in 0 until h) {
            val yUp = max(0, y - 1)
            val yDown = min(h - 1, y + 1)
            val rowOffset = y * w
            val normY = (y.toFloat() / max(1, h - 1)) * 2f - 1f

            for (x in 0 until w) {
                val idx = rowOffset + x
                val srcColor = srcPixels[idx]
                val alpha = Color.alpha(srcColor)
                if (alpha < 6) {
                    outPixels[idx] = Color.TRANSPARENT
                    continue
                }

                val xLeft = max(0, x - 1)
                val xRight = min(w - 1, x + 1)

                val hLeft = heightMap[rowOffset + xLeft]
                val hRight = heightMap[rowOffset + xRight]
                val hUp = heightMap[yUp * w + x]
                val hDown = heightMap[yDown * w + x]

                val normX = (x.toFloat() / max(1, w - 1)) * 2f - 1f
                // Combine local glyph bevel slope + broad convex glass curvature
                val gx = (hLeft - hRight) * 3.1f - normX * 0.26f
                val gy = (hUp - hDown) * 3.1f - normY * 0.26f
                val gz = 0.62f
                val len = hypot(hypot(gx, gy), gz).coerceAtLeast(0.001f)
                val nx = gx / len
                val ny = gy / len
                val nz = gz / len

                // Key light from top-left (-0.58, -0.66, 0.48)
                val l1 = max(0f, nx * -0.58f + ny * -0.66f + nz * 0.48f)
                val spec1 = l1.pow(3.2f) * (0.78f + 0.48f * specularGloss)

                // Rim reflection light from bottom-right (0.54, 0.60, 0.59)
                val l2 = max(0f, nx * 0.54f + ny * 0.60f + nz * 0.59f)
                val spec2 = l2.pow(2.8f) * (0.38f + 0.34f * specularGloss)

                // Fresnel bright rim along glyph silhouette & bevel curves
                val edgeSlope = hypot(hLeft - hRight, hUp - hDown).coerceIn(0f, 1f)
                val fresnel = (1f - nz).coerceIn(0f, 1f) * 0.65f + edgeSlope * 0.72f

                // Original pixel normalized color
                val srcR = Color.red(srcColor) / 255f
                val srcG = Color.green(srcColor) / 255f
                val srcB = Color.blue(srcColor) / 255f
                val lum = 0.299f * srcR + 0.587f * srcG + 0.114f * srcB

                var outR: Float
                var outG: Float
                var outB: Float

                if (style == IconStylePreset.BLACK_3D) {
                    // Preserve FULL, vivid, high-contrast colors with tactile 3D relief shading!
                    val isDarkOnBlack = hasTransparency && lum < 0.18f
                    val baseR = if (isDarkOnBlack) 0.56f + srcR * 0.45f else srcR
                    val baseG = if (isDarkOnBlack) 0.62f + srcG * 0.45f else srcG
                    val baseB = if (isDarkOnBlack) 0.72f + srcB * 0.45f else srcB

                    val reliefGain = (0.76f + l1 * 0.42f + l2 * 0.12f - (1f - nz) * 0.14f).coerceIn(0.56f, 1.22f)
                    val glossLift = spec1 * (0.28f + 0.22f * specularGloss) + fresnel * 0.10f
                    outR = baseR * reliefGain + glossLift
                    outG = baseG * reliefGain + glossLift
                    outB = baseB * reliefGain + glossLift * 1.04f
                } else {
                    // Sculpted 3D liquid crystal shading curve
                    val bodyShade = if (hasTransparency) {
                        (0.16f + 0.30f * lum + l1 * 0.36f + l2 * 0.14f).coerceIn(0.08f, 0.92f)
                    } else {
                        (0.12f + 0.42f * lum + l1 * 0.32f + l2 * 0.12f).coerceIn(0.06f, 0.95f)
                    }

                    outR = bodyShade * 0.92f + spec1 * 1.05f + spec2 * 0.52f + fresnel * 0.48f
                    outG = bodyShade * 0.96f + spec1 * 1.07f + spec2 * 0.58f + fresnel * 0.54f
                    outB = bodyShade * 1.04f + spec1 * 1.12f + spec2 * 0.68f + fresnel * 0.64f

                    when (style) {
                        IconStylePreset.ADAPTIVE_TINTED -> {
                            outR = outR * 0.46f + (srcR * 0.55f + tintR * 0.45f) * (0.58f + l1 * 0.52f) + spec1 * 0.80f
                            outG = outG * 0.46f + (srcG * 0.55f + tintG * 0.45f) * (0.58f + l1 * 0.52f) + spec1 * 0.80f
                            outB = outB * 0.46f + (srcB * 0.55f + tintB * 0.45f) * (0.58f + l1 * 0.52f) + spec1 * 0.85f
                        }
                        IconStylePreset.NEON_PRISM -> {
                            val prismMix = fresnel.coerceIn(0f, 1f)
                            outR = outR * 0.80f + prismMix * (0.35f + 0.45f * max(0f, -normX))
                            outG = outG * 0.80f + prismMix * 0.42f
                            outB = outB * 0.84f + prismMix * 0.92f
                        }
                        else -> {
                            // Clearer 38% jewel color preservation inside 3D liquid crystal
                            outR = outR * 0.62f + srcR * (0.36f + 0.24f * lum)
                            outG = outG * 0.62f + srcG * (0.36f + 0.24f * lum)
                            outB = outB * 0.62f + srcB * (0.36f + 0.24f * lum)
                        }
                    }
                }

                val finalR = (outR * 255f).toInt().coerceIn(0, 255)
                val finalG = (outG * 255f).toInt().coerceIn(0, 255)
                val finalB = (outB * 255f).toInt().coerceIn(0, 255)
                outPixels[idx] = Color.argb(alpha, finalR, finalG, finalB)
            }
        }

        val sculpted = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        sculpted.setPixels(outPixels, 0, w, 0, 0, w, h)
        return sculpted
    }

    private fun buildAlphaShadowBitmap(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val a = Color.alpha(pixels[i])
            pixels[i] = if (a > 8) Color.argb((a * 0.65f).toInt(), 2, 6, 18) else Color.TRANSPARENT
        }
        val shadow = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        shadow.setPixels(pixels, 0, w, 0, 0, w, h)
        return shadow
    }

    private fun hasSignificantTransparency(bitmap: Bitmap): Boolean {
        val stepX = max(1, bitmap.width / 8)
        val stepY = max(1, bitmap.height / 8)
        var transparent = 0
        var total = 0
        for (x in 0 until bitmap.width step stepX) {
            for (y in 0 until bitmap.height step stepY) {
                total++
                if (Color.alpha(bitmap.getPixel(x, y)) < 40) transparent++
            }
        }
        return total > 0 && transparent.toFloat() / total.toFloat() > 0.14f
    }

    private fun drawStarburstGlint(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        alpha: Int
    ) {
        val coreGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.TRANSPARENT
            shader = RadialGradient(
                cx,
                cy,
                radius,
                intArrayOf(
                    ColorUtils.setAlphaComponent(Color.WHITE, alpha),
                    ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), alpha / 3),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.35f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, radius, coreGlow)

        val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(Color.WHITE, alpha)
            strokeCap = Paint.Cap.ROUND
            strokeWidth = max(1f, radius * 0.16f)
        }
        canvas.drawLine(cx - radius, cy, cx + radius, cy, rayPaint)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, rayPaint)
    }

    private fun extractFullDrawableBitmap(drawable: Drawable?, targetSize: Int): Bitmap? {
        if (drawable == null) return null
        val size = targetSize.coerceIn(48, 256)
        if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            return if (drawable.bitmap.width == size && drawable.bitmap.height == size) {
                drawable.bitmap
            } else {
                Bitmap.createScaledBitmap(drawable.bitmap, size, size, true)
            }
        }
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bmp
    }

    private fun extractForegroundGlyphBitmap(
        drawable: Drawable?,
        targetSize: Int,
        fallbackFull: Bitmap?
    ): Bitmap? {
        if (drawable == null) return fallbackFull
        val size = targetSize.coerceIn(48, 256)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && drawable is AdaptiveIconDrawable) {
            val fg = drawable.foreground
            if (fg != null) {
                val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                // Adaptive icon foreground uses 108dp viewport with 72dp safe center; expand slightly for crisp fill
                val expand = (size * 0.18f).toInt()
                fg.setBounds(-expand, -expand, size + expand, size + expand)
                fg.draw(canvas)
                if (hasSignificantTransparency(bmp)) {
                    return bmp
                }
            }
        }

        if (drawable is LayerDrawable && drawable.numberOfLayers >= 2) {
            val topLayer = drawable.getDrawable(drawable.numberOfLayers - 1)
            if (topLayer != null) {
                val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                val inset = (size * 0.16f).toInt()
                topLayer.setBounds(inset, inset, size - inset, size - inset)
                topLayer.draw(canvas)
                if (hasSignificantTransparency(bmp)) {
                    return bmp
                }
            }
        }

        return fallbackFull
    }

    private fun roundBitmapCorners(source: Bitmap, cornerRadius: Float): Bitmap {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val scaleRadius = (cornerRadius / max(1f, w.toFloat())) * w
        canvas.drawRoundRect(rect, scaleRadius, scaleRadius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    private fun sampleDominantColor(bitmap: Bitmap): Int {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        val stepX = max(1, bitmap.width / 8)
        val stepY = max(1, bitmap.height / 8)
        for (x in 0 until bitmap.width step stepX) {
            for (y in 0 until bitmap.height step stepY) {
                val pixel = bitmap.getPixel(x, y)
                val alpha = Color.alpha(pixel)
                if (alpha > 140) {
                    val r = Color.red(pixel)
                    val g = Color.green(pixel)
                    val b = Color.blue(pixel)
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val weight = if (maxC - minC > 30) 3L else 1L
                    rSum += r * weight
                    gSum += g * weight
                    bSum += b * weight
                    count += weight
                }
            }
        }
        if (count == 0L) return 0xFF60A5FA.toInt()
        val r = (rSum / count).toInt().coerceIn(0, 255)
        val g = (gSum / count).toInt().coerceIn(0, 255)
        val b = (bSum / count).toInt().coerceIn(0, 255)
        val hsv = FloatArray(3)
        Color.RGBToHSV(r, g, b, hsv)
        hsv[1] = max(hsv[1], 0.58f)
        hsv[2] = max(hsv[2], 0.78f)
        return Color.HSVToColor(hsv)
    }

    internal fun createFallbackGlyphBitmap(sizePx: Int, accentColor: Int): Bitmap {
        val size = sizePx.coerceIn(48, 224)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val topColor = ColorUtils.blendARGB(accentColor, Color.WHITE, 0.35f)
        val topR = Color.red(topColor)
        val topG = Color.green(topColor)
        val topB = Color.blue(topColor)
        val botR = Color.red(accentColor)
        val botG = Color.green(accentColor)
        val botB = Color.blue(accentColor)

        val halfSize = size * 0.34f
        val cornerRadius = halfSize * 0.45f
        val innerHalf = halfSize - cornerRadius
        val cx = size / 2f
        val cy = size / 2f
        val pixels = IntArray(size * size)

        for (y in 0 until size) {
            val dy = kotlin.math.abs(y - cy) - innerHalf
            val t = (y.toFloat() / max(1, size - 1)).coerceIn(0f, 1f)
            val r = (topR + (botR - topR) * t).toInt().coerceIn(0, 255)
            val g = (topG + (botG - topG) * t).toInt().coerceIn(0, 255)
            val b = (topB + (botB - topB) * t).toInt().coerceIn(0, 255)
            val rowOffset = y * size
            for (x in 0 until size) {
                val dx = kotlin.math.abs(x - cx) - innerHalf
                val qx = max(dx, 0f)
                val qy = max(dy, 0f)
                val dist = hypot(qx, qy) + min(max(dx, dy), 0f) - cornerRadius
                val alpha = ((0.5f - dist).coerceIn(0f, 1f) * 255f).toInt()
                if (alpha > 0) {
                    pixels[rowOffset + x] = Color.argb(alpha, r, g, b)
                }
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return bmp
    }

    private fun createSquirclePath(rect: RectF, exponent: Double = 4.2): Path {
        val path = Path()
        val rx = rect.width() / 2f
        val ry = rect.height() / 2f
        val cx = rect.centerX()
        val cy = rect.centerY()
        val steps = 72
        for (i in 0..steps) {
            val theta = (2.0 * Math.PI * i) / steps
            val cosT = kotlin.math.cos(theta)
            val sinT = kotlin.math.sin(theta)
            val x = (cx + rx * kotlin.math.sign(cosT) * kotlin.math.abs(cosT).pow(2.0 / exponent)).toFloat()
            val y = (cy + ry * kotlin.math.sign(sinT) * kotlin.math.abs(sinT).pow(2.0 / exponent)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }
}
