package com.example.ui.glass

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.example.model.WallpaperPreset
import kotlin.math.sin
import kotlin.random.Random

data class LayeredWallpaperBitmaps(
    val farLayer: Bitmap,
    val midLayer: Bitmap,
    val foreLayer: Bitmap
)

/**
 * Generates curated 3-Layer Depth Wallpaper compositions:
 * - Layer 1 (farLayer) + ambient midLayer: Full-bleed sky, cosmic glow, stars/auroras, positioned behind the Home Clock.
 * - Layer 3 (foreLayer): Transparent upper sky + sculpted foreground subject silhouette whose upper crest
 *   rises to ~16.8%–21.5% down screen height so it subtly overlaps the lower edge of the Home Clock
 *   while staying strictly below Home Icons & Dock.
 */
object WallpaperRenderer {

    private val fullLayerCache = android.util.LruCache<String, LayeredWallpaperBitmaps>(3)
    private val thumbLayerCache = android.util.LruCache<String, LayeredWallpaperBitmaps>(6)
    private val layerCacheLock = Any()

    fun generatePresetBitmap(
        preset: WallpaperPreset,
        width: Int = 720,
        height: Int = 1440
    ): Bitmap {
        val w = width.coerceAtLeast(180)
        val h = height.coerceAtLeast(320)
        val layers = generateLayeredPreset(preset, w, h)
        val composite = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(composite)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(layers.farLayer, 0f, 0f, paint)
        canvas.drawBitmap(layers.midLayer, 0f, 0f, paint)
        canvas.drawBitmap(layers.foreLayer, 0f, 0f, paint)
        return composite
    }

    fun generateLayeredPreset(
        preset: WallpaperPreset,
        width: Int = 720,
        height: Int = 1440
    ): LayeredWallpaperBitmaps {
        val w = width.coerceAtLeast(180)
        val h = height.coerceAtLeast(320)
        val effectiveKey = if (preset == WallpaperPreset.SYSTEM_LIVE) {
            "AURORA_PRISM_${w}x${h}"
        } else {
            "${preset.name}_${w}x${h}"
        }
        val targetCache = if (w >= 400 || h >= 600) fullLayerCache else thumbLayerCache
        synchronized(layerCacheLock) {
            targetCache.get(effectiveKey)?.let { return it }
            val created = when (preset) {
                WallpaperPreset.AURORA_PRISM, WallpaperPreset.SYSTEM_LIVE -> renderMidnightMountainDepth(preset, w, h)
                WallpaperPreset.SUNSET_BOKEH -> renderArchitecturalLightDepth(preset, w, h)
                WallpaperPreset.COBALT_WAVE -> renderAuroraGlassMistDepth(preset, w, h)
                WallpaperPreset.OBSIDIAN_NEBULA -> renderCosmicHorizonDepth(preset, w, h)
                WallpaperPreset.ALPINE_SUN -> renderAlpineSunDepth(preset, w, h)
                WallpaperPreset.BLUE_SILK_WAVE -> renderBlueSilkWaveDepth(preset, w, h)
            }
            targetCache.put(effectiveKey, created)
            return created
        }
    }

    private fun renderMidnightMountainDepth(preset: WallpaperPreset, w: Int, h: Int): LayeredWallpaperBitmaps {
        val far = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val mid = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val fore = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

        // FAR: Polar midnight sky + crisp starfield + atmospheric glow behind the clock
        Canvas(far).apply {
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, 0f, w * 0.25f, h.toFloat(),
                    intArrayOf(0xFF030714.toInt(), 0xFF0A1D3B.toInt(), 0xFF102A4F.toInt(), 0xFF040814.toInt()),
                    floatArrayOf(0f, 0.22f, 0.48f, 1f),
                    Shader.TileMode.CLAMP
                )
            })
            drawSoftGlow(this, w * 0.72f, h * 0.14f, w * 0.68f, preset.secondaryColor, 115)
            drawSoftGlow(this, w * 0.24f, h * 0.20f, w * 0.62f, preset.primaryColor, 95)

            val rng = Random(107)
            val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            for (i in 0 until 95) {
                val sx = rng.nextFloat() * w
                val sy = rng.nextFloat() * h * 0.42f
                val sr = (0.7f + rng.nextFloat() * 1.45f) * (w / 720f).coerceAtLeast(0.5f)
                starPaint.color = ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), rng.nextInt(65, 205))
                drawCircle(sx, sy, sr, starPaint)
            }
        }

        // MID: Luminous northern-lights ribbon sweeping behind the upper clock
        Canvas(mid).apply {
            val auroraPath = Path().apply {
                moveTo(-w * 0.1f, h * 0.24f)
                cubicTo(w * 0.22f, h * 0.04f, w * 0.68f, h * 0.22f, w * 1.1f, h * 0.09f)
                lineTo(w * 1.1f, h * 0.34f)
                cubicTo(w * 0.65f, h * 0.38f, w * 0.25f, h * 0.20f, -w * 0.1f, h * 0.36f)
                close()
            }
            drawPath(auroraPath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, h * 0.05f, 0f, h * 0.38f,
                    intArrayOf(
                        Color.TRANSPARENT,
                        ColorUtils.setAlphaComponent(preset.primaryColor, 175),
                        ColorUtils.setAlphaComponent(preset.secondaryColor, 165),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.35f, 0.66f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            // Distant secondary twilight ridge below clock
            val backRidge = buildMountainPath(w, h * 0.22f, h * 0.56f, seed = 19, amp = h * 0.04f)
            drawPath(backRidge, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, h * 0.22f, 0f, h * 0.58f, 0xCC112240.toInt(), 0xFF060B18.toInt(), Shader.TileMode.CLAMP)
            })
        }

        // FORE: Sculpted Alpine Peak Silhouette overlapping lower ~25% of Clock (y ~ 0.168h crest)
        Canvas(fore).apply {
            val mountain = Path().apply {
                moveTo(-w * 0.06f, h * 0.30f)
                lineTo(w * 0.16f, h * 0.245f)
                lineTo(w * 0.30f, h * 0.225f)
                lineTo(w * 0.43f, h * 0.188f)
                lineTo(w * 0.505f, h * 0.168f) // Hero alpine peak tucking into lower clock edge
                lineTo(w * 0.59f, h * 0.194f)
                lineTo(w * 0.72f, h * 0.232f)
                lineTo(w * 0.87f, h * 0.214f)
                lineTo(w * 1.06f, h * 0.275f)
                lineTo(w * 1.06f, h.toFloat())
                lineTo(-w * 0.06f, h.toFloat())
                close()
            }
            drawPath(mountain, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.35f, h * 0.168f, w * 0.72f, h.toFloat(),
                    intArrayOf(0xFF0F203D.toInt(), 0xFF081226.toInt(), 0xFF050914.toInt(), 0xFF03050C.toInt()),
                    floatArrayOf(0f, 0.24f, 0.58f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            // Crisp emerald-cyan aurora rim-light catching the hero peak
            val rim = Path().apply {
                moveTo(-w * 0.06f, h * 0.30f)
                lineTo(w * 0.16f, h * 0.245f)
                lineTo(w * 0.30f, h * 0.225f)
                lineTo(w * 0.43f, h * 0.188f)
                lineTo(w * 0.505f, h * 0.168f)
                lineTo(w * 0.59f, h * 0.194f)
                lineTo(w * 0.72f, h * 0.232f)
                lineTo(w * 0.87f, h * 0.214f)
                lineTo(w * 1.06f, h * 0.275f)
            }
            drawPath(rim, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (w * 0.0055f).coerceAtLeast(2f)
                strokeJoin = Paint.Join.ROUND
                shader = LinearGradient(
                    w * 0.2f, h * 0.168f, w * 0.85f, h * 0.25f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(preset.primaryColor, 90),
                        ColorUtils.setAlphaComponent(0xFFA7F3D0.toInt(), 215),
                        ColorUtils.setAlphaComponent(preset.secondaryColor, 145)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            })

            // Subtle faceted shadow plane on right slope for 3D sculptural depth
            val facet = Path().apply {
                moveTo(w * 0.505f, h * 0.168f)
                lineTo(w * 0.44f, h * 0.35f)
                lineTo(w * 0.66f, h * 0.42f)
                lineTo(w * 1.06f, h * 0.275f)
                lineTo(w * 0.87f, h * 0.214f)
                lineTo(w * 0.72f, h * 0.232f)
                lineTo(w * 0.59f, h * 0.194f)
                close()
            }
            drawPath(facet, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.5f, h * 0.168f, w * 0.5f, h * 0.45f,
                    0x5502050D.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
            })
        }

        return LayeredWallpaperBitmaps(far, mid, fore)
    }

    private fun renderArchitecturalLightDepth(preset: WallpaperPreset, w: Int, h: Int): LayeredWallpaperBitmaps {
        val far = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val mid = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val fore = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

        // FAR: Warm amber-charcoal twilight sky behind clock
        Canvas(far).apply {
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(0xFF0B0E17.toInt(), 0xFF1D2234.toInt(), 0xFF2E2228.toInt(), 0xFF0A0C14.toInt()),
                    floatArrayOf(0f, 0.26f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
            })
            drawSoftGlow(this, w * 0.72f, h * 0.14f, w * 0.68f, preset.primaryColor, 155)
            drawSoftGlow(this, w * 0.34f, h * 0.24f, w * 0.58f, preset.secondaryColor, 95)
        }

        // MID: Warm atmospheric light shaft + distant architectural wall
        Canvas(mid).apply {
            val sunBeam = Path().apply {
                moveTo(w * 0.58f, 0f)
                lineTo(w * 1.04f, 0f)
                lineTo(w * 0.56f, h * 0.65f)
                lineTo(w * 0.16f, h * 0.65f)
                close()
            }
            drawPath(sunBeam, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.85f, h * 0.04f, w * 0.35f, h * 0.55f,
                    intArrayOf(ColorUtils.setAlphaComponent(0xFFFDE68A.toInt(), 75), Color.TRANSPARENT),
                    null,
                    Shader.TileMode.CLAMP
                )
            })
        }

        // FORE: Sculpted Curved Brutalist Arch Monolith overlapping lower clock edge (crest at 0.166h)
        Canvas(fore).apply {
            val monolith = Path().apply {
                moveTo(-w * 0.08f, h * 0.295f)
                cubicTo(w * 0.18f, h * 0.22f, w * 0.40f, h * 0.162f, w * 0.55f, h * 0.170f)
                cubicTo(w * 0.74f, h * 0.180f, w * 0.88f, h * 0.235f, w * 1.08f, h * 0.270f)
                lineTo(w * 1.08f, h.toFloat())
                lineTo(-w * 0.08f, h.toFloat())
                close()
            }
            drawPath(monolith, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.75f, h * 0.166f, w * 0.25f, h.toFloat(),
                    intArrayOf(0xFF282534.toInt(), 0xFF151824.toInt(), 0xFF0A0D15.toInt(), 0xFF05070C.toInt()),
                    floatArrayOf(0f, 0.25f, 0.60f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            val rim = Path().apply {
                moveTo(-w * 0.08f, h * 0.295f)
                cubicTo(w * 0.18f, h * 0.22f, w * 0.40f, h * 0.162f, w * 0.55f, h * 0.170f)
                cubicTo(w * 0.74f, h * 0.180f, w * 0.88f, h * 0.235f, w * 1.08f, h * 0.270f)
            }
            drawPath(rim, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (w * 0.006f).coerceAtLeast(2.2f)
                shader = LinearGradient(
                    w * 0.2f, h * 0.166f, w * 0.85f, h * 0.24f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(preset.primaryColor, 85),
                        ColorUtils.setAlphaComponent(0xFFFDE68A.toInt(), 210),
                        ColorUtils.setAlphaComponent(preset.secondaryColor, 95)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            })
        }

        return LayeredWallpaperBitmaps(far, mid, fore)
    }

    private fun renderAuroraGlassMistDepth(preset: WallpaperPreset, w: Int, h: Int): LayeredWallpaperBitmaps {
        val far = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val mid = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val fore = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

        // FAR: Deep sapphire-violet atmospheric backdrop
        Canvas(far).apply {
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(0xFF040716.toInt(), 0xFF0E204E.toInt(), 0xFF1D1346.toInt(), 0xFF050712.toInt()),
                    floatArrayOf(0f, 0.28f, 0.58f, 1f),
                    Shader.TileMode.CLAMP
                )
            })
            drawSoftGlow(this, w * 0.30f, h * 0.14f, w * 0.65f, preset.secondaryColor, 145)
            drawSoftGlow(this, w * 0.78f, h * 0.26f, w * 0.60f, preset.accentColor, 125)
        }

        // MID: Translucent back glass mist ribbon
        Canvas(mid).apply {
            val backWave = Path().apply {
                moveTo(-w * 0.1f, h * 0.23f)
                cubicTo(w * 0.28f, h * 0.12f, w * 0.66f, h * 0.28f, w * 1.1f, h * 0.15f)
                lineTo(w * 1.1f, h.toFloat())
                lineTo(-w * 0.1f, h.toFloat())
                close()
            }
            drawPath(backWave, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, h * 0.12f, w.toFloat(), h * 0.62f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(preset.primaryColor, 145),
                        ColorUtils.setAlphaComponent(preset.accentColor, 110),
                        0xFF050714.toInt()
                    ),
                    floatArrayOf(0f, 0.35f, 0.85f),
                    Shader.TileMode.CLAMP
                )
            })
        }

        // FORE: Sculpted Crystalline Liquid Wave Crest overlapping lower clock edge (y ~ 0.168h crest)
        Canvas(fore).apply {
            val crystalCrest = Path().apply {
                moveTo(-w * 0.08f, h * 0.285f)
                cubicTo(w * 0.18f, h * 0.245f, w * 0.34f, h * 0.172f, w * 0.51f, h * 0.168f)
                cubicTo(w * 0.68f, h * 0.165f, w * 0.82f, h * 0.228f, w * 1.08f, h * 0.262f)
                lineTo(w * 1.08f, h.toFloat())
                lineTo(-w * 0.08f, h.toFloat())
                close()
            }
            drawPath(crystalCrest, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.3f, h * 0.165f, w * 0.7f, h.toFloat(),
                    intArrayOf(0xEE182E62.toInt(), 0xFF10193B.toInt(), 0xFF070A18.toInt(), 0xFF04060E.toInt()),
                    floatArrayOf(0f, 0.24f, 0.58f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            val rim = Path().apply {
                moveTo(-w * 0.08f, h * 0.285f)
                cubicTo(w * 0.18f, h * 0.245f, w * 0.34f, h * 0.172f, w * 0.51f, h * 0.168f)
                cubicTo(w * 0.68f, h * 0.165f, w * 0.82f, h * 0.228f, w * 1.08f, h * 0.262f)
            }
            drawPath(rim, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (w * 0.0065f).coerceAtLeast(2.2f)
                shader = LinearGradient(
                    w * 0.15f, h * 0.165f, w * 0.88f, h * 0.25f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(preset.secondaryColor, 95),
                        ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), 220),
                        ColorUtils.setAlphaComponent(preset.accentColor, 145)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            })
        }

        return LayeredWallpaperBitmaps(far, mid, fore)
    }

    private fun renderCosmicHorizonDepth(preset: WallpaperPreset, w: Int, h: Int): LayeredWallpaperBitmaps {
        val far = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val mid = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val fore = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

        // FAR: Deep obsidian space + stellar corona halo right behind top clock
        Canvas(far).apply {
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    intArrayOf(0xFF04060F.toInt(), 0xFF0F1936.toInt(), 0xFF1F1634.toInt(), 0xFF04060E.toInt()),
                    floatArrayOf(0f, 0.24f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            })
            drawSoftGlow(this, w * 0.50f, h * 0.18f, w * 0.66f, preset.primaryColor, 145)
            drawSoftGlow(this, w * 0.50f, h * 0.22f, w * 0.42f, preset.secondaryColor, 130)

            val rng = Random(303)
            val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            for (i in 0 until 80) {
                val sx = rng.nextFloat() * w
                val sy = rng.nextFloat() * h * 0.36f
                val sr = (0.6f + rng.nextFloat() * 1.3f) * (w / 720f).coerceAtLeast(0.5f)
                starPaint.color = ColorUtils.setAlphaComponent(0xFFF8FAFC.toInt(), rng.nextInt(55, 195))
                drawCircle(sx, sy, sr, starPaint)
            }
        }

        // MID: Eclipse sun corona arc peering above planetary horizon
        Canvas(mid).apply {
            val orbX = w * 0.50f
            val orbY = h * 0.225f
            val orbR = w * 0.32f
            drawCircle(orbX, orbY, orbR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    orbX, orbY, orbR,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(0xFFFEF3C7.toInt(), 175),
                        ColorUtils.setAlphaComponent(preset.secondaryColor, 115),
                        ColorUtils.setAlphaComponent(preset.primaryColor, 55),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0.45f, 0.68f, 0.84f, 1f),
                    Shader.TileMode.CLAMP
                )
            })
        }

        // FORE: Dark Eclipsed Planetary Rim Foreground Silhouette overlapping lower clock edge (crest 0.172h)
        Canvas(fore).apply {
            val planetHorizon = Path().apply {
                moveTo(-w * 0.08f, h * 0.28f)
                cubicTo(w * 0.22f, h * 0.160f, w * 0.78f, h * 0.160f, w * 1.08f, h * 0.28f)
                lineTo(w * 1.08f, h.toFloat())
                lineTo(-w * 0.08f, h.toFloat())
                close()
            }
            drawPath(planetHorizon, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, h * 0.17f, 0f, h.toFloat(),
                    intArrayOf(0xFF0A1022.toInt(), 0xFF070B18.toInt(), 0xFF04060E.toInt()),
                    floatArrayOf(0f, 0.32f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            val coronaRim = Path().apply {
                moveTo(-w * 0.08f, h * 0.28f)
                cubicTo(w * 0.22f, h * 0.160f, w * 0.78f, h * 0.160f, w * 1.08f, h * 0.28f)
            }
            drawPath(coronaRim, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (w * 0.0065f).coerceAtLeast(2.2f)
                shader = LinearGradient(
                    w * 0.1f, h * 0.20f, w * 0.9f, h * 0.20f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(preset.primaryColor, 70),
                        ColorUtils.setAlphaComponent(0xFFFDE68A.toInt(), 225),
                        ColorUtils.setAlphaComponent(preset.primaryColor, 70)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            })
        }

        return LayeredWallpaperBitmaps(far, mid, fore)
    }

    private fun buildMountainPath(w: Int, peakY: Float, baseY: Float, seed: Int, amp: Float): Path {
        val rng = Random(seed)
        val path = Path()
        val steps = 8
        path.moveTo(-w * 0.08f, baseY)
        for (i in 0..steps) {
            val x = -w * 0.08f + (w * 1.16f) * (i.toFloat() / steps)
            val wave = sin(i * 0.9 + seed) * 0.5 + 0.5
            val y = peakY + amp * (0.25f + 0.75f * (wave.toFloat() * 0.65f + rng.nextFloat() * 0.35f))
            path.lineTo(x, y)
        }
        path.lineTo(w * 1.08f, baseY)
        path.close()
        return path
    }

    private fun drawSoftGlow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        color: Int,
        centerAlpha: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, radius,
                intArrayOf(
                    ColorUtils.setAlphaComponent(color, centerAlpha),
                    ColorUtils.setAlphaComponent(color, centerAlpha / 3),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, radius, paint)
    }

    /**
     * Curated Alpine Crimson Sun preset matching the reference composition:
     * - Far: Misty frosted blue-grey alpine sky
     * - Mid: Vivid crimson sun orb sitting behind the peak & lower clock digits
     * - Fore: Snow-capped jagged peaks peaking ~21.5% down screen + rolling snow dunes + red-cloaked traveler
     */
    private fun renderAlpineSunDepth(preset: WallpaperPreset, w: Int, h: Int): LayeredWallpaperBitmaps {
        val far = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val mid = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val fore = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

        // FAR: Soft cool misty alpine sky
        Canvas(far).apply {
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, 0f, w * 0.15f, h.toFloat(),
                    intArrayOf(
                        0xFFAFC0D1.toInt(),
                        0xFFC8D5E2.toInt(),
                        0xFFDDE6EE.toInt(),
                        0xFFBAC8D8.toInt()
                    ),
                    floatArrayOf(0f, 0.25f, 0.56f, 1f),
                    Shader.TileMode.CLAMP
                )
            })
            drawSoftGlow(this, w * 0.50f, h * 0.26f, w * 0.56f, 0xFFFEE2E2.toInt(), 92)
        }

        // MID: Vivid crimson sun disk centered behind lower digits & peak crest
        Canvas(mid).apply {
            val sunCx = w * 0.50f
            val sunCy = h * 0.258f
            val sunRadius = w * 0.175f
            drawSoftGlow(this, sunCx, sunCy, sunRadius * 2.1f, preset.primaryColor, 84)
            drawCircle(sunCx, sunCy, sunRadius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    sunCx, sunCy - sunRadius * 0.18f, sunRadius * 1.15f,
                    intArrayOf(0xFFEF4444.toInt(), 0xFFDC2626.toInt(), 0xFFB91C1C.toInt()),
                    floatArrayOf(0f, 0.68f, 1f),
                    Shader.TileMode.CLAMP
                )
            })
        }

        // FORE: Snowy jagged mountain ridge + faceted alpine slopes + foreground traveler in red cloak
        Canvas(fore).apply {
            val ridge = Path().apply {
                moveTo(-w * 0.06f, h * 0.355f)
                lineTo(w * 0.10f, h * 0.320f)
                lineTo(w * 0.22f, h * 0.295f)
                lineTo(w * 0.34f, h * 0.278f)
                lineTo(w * 0.435f, h * 0.242f)
                lineTo(w * 0.505f, h * 0.214f) // Hero snow peak tucking into lower clock edge
                lineTo(w * 0.595f, h * 0.248f)
                lineTo(w * 0.72f, h * 0.292f)
                lineTo(w * 0.85f, h * 0.274f)
                lineTo(w * 1.06f, h * 0.335f)
                lineTo(w * 1.06f, h.toFloat())
                lineTo(-w * 0.06f, h.toFloat())
                close()
            }
            drawPath(ridge, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.3f, h * 0.21f, w * 0.7f, h.toFloat(),
                    intArrayOf(
                        0xFFEBF2F7.toInt(),
                        0xFFD3DFEA.toInt(),
                        0xFF9FB2C6.toInt(),
                        0xFFDCE6F0.toInt()
                    ),
                    floatArrayOf(0f, 0.22f, 0.48f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            // Crisp right-side glacial shadow facets for crisp 3D mountain sculpting
            val shadowFacet = Path().apply {
                moveTo(w * 0.505f, h * 0.214f)
                lineTo(w * 0.475f, h * 0.36f)
                lineTo(w * 0.64f, h * 0.42f)
                lineTo(w * 0.86f, h * 0.39f)
                lineTo(w * 0.85f, h * 0.274f)
                lineTo(w * 0.72f, h * 0.292f)
                lineTo(w * 0.595f, h * 0.248f)
                close()
            }
            drawPath(shadowFacet, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.50f, h * 0.214f, w * 0.70f, h * 0.42f,
                    0xAA647A92.toInt(), 0x22647A92, Shader.TileMode.CLAMP
                )
            })

            // Secondary left shadow facet
            val leftFacet = Path().apply {
                moveTo(w * 0.22f, h * 0.295f)
                lineTo(w * 0.19f, h * 0.395f)
                lineTo(w * 0.39f, h * 0.415f)
                lineTo(w * 0.435f, h * 0.242f)
                lineTo(w * 0.34f, h * 0.278f)
                close()
            }
            drawPath(leftFacet, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.22f, h * 0.295f, w * 0.38f, h * 0.42f,
                    0x8C7388A0.toInt(), 0x1A7388A0, Shader.TileMode.CLAMP
                )
            })

            // Soft sweeping snow dunes across the mid-lower foreground
            val snowDune1 = Path().apply {
                moveTo(-w * 0.05f, h * 0.44f)
                cubicTo(w * 0.24f, h * 0.49f, w * 0.62f, h * 0.40f, w * 1.05f, h * 0.46f)
                lineTo(w * 1.05f, h.toFloat())
                lineTo(-w * 0.05f, h.toFloat())
                close()
            }
            drawPath(snowDune1, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, h * 0.41f, 0f, h.toFloat(),
                    intArrayOf(0xFFF1F6FA.toInt(), 0xFFD9E3ED.toInt(), 0xFFB8C8D8.toInt()),
                    floatArrayOf(0f, 0.34f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            val snowDune2 = Path().apply {
                moveTo(-w * 0.05f, h * 0.56f)
                cubicTo(w * 0.35f, h * 0.51f, w * 0.72f, h * 0.61f, w * 1.05f, h * 0.55f)
                lineTo(w * 1.05f, h.toFloat())
                lineTo(-w * 0.05f, h.toFloat())
                close()
            }
            drawPath(snowDune2, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, h * 0.52f, 0f, h.toFloat(),
                    intArrayOf(0xFFF8FAFC.toInt(), 0xFFDCE5EE.toInt(), 0xFFAEC0D2.toInt()),
                    floatArrayOf(0f, 0.38f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            // Crisp sunlit ridge highlight along main mountain crest
            val crestRim = Path().apply {
                moveTo(-w * 0.06f, h * 0.355f)
                lineTo(w * 0.10f, h * 0.320f)
                lineTo(w * 0.22f, h * 0.295f)
                lineTo(w * 0.34f, h * 0.278f)
                lineTo(w * 0.435f, h * 0.242f)
                lineTo(w * 0.505f, h * 0.214f)
                lineTo(w * 0.595f, h * 0.248f)
                lineTo(w * 0.72f, h * 0.292f)
                lineTo(w * 0.85f, h * 0.274f)
                lineTo(w * 1.06f, h * 0.335f)
            }
            drawPath(crestRim, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (w * 0.0045f).coerceAtLeast(1.8f)
                color = 0xE6FFFFFF.toInt()
            })

            // Iconic tiny red-cloaked traveler silhouette overlooking the valley
            val tx = w * 0.46f
            val ty = h * 0.578f
            val figH = w * 0.072f
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x45475569
            }
            drawOval(tx - figH * 0.30f, ty - figH * 0.04f, tx + figH * 0.26f, ty + figH * 0.10f, shadowPaint)

            val cloak = Path().apply {
                moveTo(tx, ty - figH * 0.84f)
                lineTo(tx - figH * 0.32f, ty)
                lineTo(tx + figH * 0.30f, ty)
                close()
            }
            drawPath(cloak, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    tx - figH * 0.25f, ty - figH * 0.84f,
                    tx + figH * 0.25f, ty,
                    0xFFEF4444.toInt(), 0xFF991B1B.toInt(),
                    Shader.TileMode.CLAMP
                )
            })
            // Hood
            drawCircle(tx, ty - figH * 0.86f, figH * 0.14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFDC2626.toInt()
            })
        }

        return LayeredWallpaperBitmaps(far, mid, fore)
    }

    /**
     * Signature Blue Silk Glass Wave aesthetic (matching reference 1797854552877.jpg):
     * - Far: Deep sapphire-cerulean backdrop with soft frosted sky bloom behind top digits
     * - Mid: Layered translucent diagonal cobalt wave ribbons with crisp specular edges
     * - Fore: Sweeping cobalt-glass foreground crest overlapping the lower clock edge (~0.355h–0.41h)
     */
    private fun renderBlueSilkWaveDepth(preset: WallpaperPreset, w: Int, h: Int): LayeredWallpaperBitmaps {
        val far = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val mid = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val fore = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

        // FAR: Deep ocean sapphire sky + icy upper-center bloom
        Canvas(far).apply {
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(
                        0xFF0A1D47.toInt(),
                        0xFF143C7D.toInt(),
                        0xFF1B539F.toInt(),
                        0xFF071634.toInt()
                    ),
                    floatArrayOf(0f, 0.30f, 0.64f, 1f),
                    Shader.TileMode.CLAMP
                )
            })
            drawSoftGlow(this, w * 0.66f, h * 0.16f, w * 0.68f, 0xFF93C5FD.toInt(), 146)
            drawSoftGlow(this, w * 0.18f, h * 0.28f, w * 0.58f, 0xFF38BDF8.toInt(), 118)
        }

        // MID: Flowing upper-left and upper-right translucent silk folds behind the tall clock
        Canvas(mid).apply {
            val topRibbon = Path().apply {
                moveTo(w * 0.42f, -h * 0.04f)
                cubicTo(w * 0.14f, h * 0.14f, w * 0.52f, h * 0.29f, w * 1.08f, h * 0.16f)
                lineTo(w * 1.08f, -h * 0.04f)
                close()
            }
            drawPath(topRibbon, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.24f, 0f, w * 0.96f, h * 0.28f,
                    intArrayOf(0xAA60A5FA.toInt(), 0xCC93C5FD.toInt(), 0x551E40AF.toInt()),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            val midSwoop = Path().apply {
                moveTo(-w * 0.08f, h * 0.30f)
                cubicTo(w * 0.18f, h * 0.18f, w * 0.55f, h * 0.34f, w * 1.08f, h * 0.24f)
                lineTo(w * 1.08f, h * 0.52f)
                lineTo(-w * 0.08f, h * 0.52f)
                close()
            }
            drawPath(midSwoop, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, h * 0.20f, w.toFloat(), h * 0.50f,
                    intArrayOf(0xCC1E40AF.toInt(), 0xEE3B82F6.toInt(), 0xCC0F2B63.toInt()),
                    floatArrayOf(0f, 0.48f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            val midRim = Path().apply {
                moveTo(-w * 0.08f, h * 0.30f)
                cubicTo(w * 0.18f, h * 0.18f, w * 0.55f, h * 0.34f, w * 1.08f, h * 0.24f)
            }
            drawPath(midRim, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (w * 0.0042f).coerceAtLeast(1.4f)
                color = 0xAABAE6FD.toInt()
            })
        }

        // FORE: 100% opaque cobalt silk foreground wave fold cutting unmistakably across lower ~35%-50% of tall clock digits
        // Upper sky area (y < 0.31h) stays transparent so top digits stay luminous; below crest is fully occluded (no ghosting)
        Canvas(fore).apply {
            val foreWave = Path().apply {
                moveTo(-w * 0.06f, h * 0.368f)
                cubicTo(w * 0.14f, h * 0.308f, w * 0.36f, h * 0.320f, w * 0.56f, h * 0.348f)
                cubicTo(w * 0.78f, h * 0.376f, w * 0.94f, h * 0.354f, w * 1.08f, h * 0.318f)
                lineTo(w * 1.08f, h.toFloat())
                lineTo(-w * 0.06f, h.toFloat())
                close()
            }
            drawPath(foreWave, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.12f, h * 0.31f, w * 0.85f, h.toFloat(),
                    intArrayOf(
                        0xFF1A4B9C.toInt(),
                        0xFF153B82.toInt(),
                        0xFF0E295D.toInt(),
                        0xFF071636.toInt()
                    ),
                    floatArrayOf(0f, 0.28f, 0.62f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            // Secondary sweeping silk ribbon in lower half matching reference composition
            val lowerFold = Path().apply {
                moveTo(-w * 0.08f, h * 0.76f)
                cubicTo(w * 0.26f, h * 0.64f, w * 0.62f, h * 0.47f, w * 1.08f, h * 0.40f)
                lineTo(w * 1.08f, h.toFloat())
                lineTo(-w * 0.08f, h.toFloat())
                close()
            }
            drawPath(lowerFold, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.3f, h * 0.42f, w * 0.92f, h * 0.95f,
                    intArrayOf(0x361D4ED8.toInt(), 0x8A38BDF8.toInt(), 0xD00A1C42.toInt()),
                    floatArrayOf(0f, 0.46f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            val lowerRibbon = Path().apply {
                moveTo(w * 0.16f, h.toFloat())
                cubicTo(w * 0.46f, h * 0.75f, w * 0.74f, h * 0.61f, w * 1.08f, h * 0.56f)
                lineTo(w * 1.08f, h.toFloat())
                close()
            }
            drawPath(lowerRibbon, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    w * 0.55f, h * 0.58f, w * 0.86f, h.toFloat(),
                    intArrayOf(0x887DD3FC.toInt(), 0x552563EB.toInt(), 0xEE091736.toInt()),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            })

            // Crisp 1.5dp-2dp specular rim highlight along the foreground wave crest
            val crestRim = Path().apply {
                moveTo(-w * 0.06f, h * 0.368f)
                cubicTo(w * 0.14f, h * 0.308f, w * 0.36f, h * 0.320f, w * 0.56f, h * 0.348f)
                cubicTo(w * 0.78f, h * 0.376f, w * 0.94f, h * 0.354f, w * 1.08f, h * 0.318f)
            }
            drawPath(crestRim, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (w * 0.0048f).coerceAtLeast(1.8f)
                shader = LinearGradient(
                    w * 0.08f, h * 0.32f, w * 0.92f, h * 0.36f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(preset.secondaryColor, 150),
                        0xF0FFFFFF.toInt(),
                        0xFFE0F2FE.toInt(),
                        ColorUtils.setAlphaComponent(preset.secondaryColor, 150)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            })

            val diagonalHighlight = Path().apply {
                moveTo(-w * 0.08f, h * 0.76f)
                cubicTo(w * 0.26f, h * 0.64f, w * 0.62f, h * 0.47f, w * 1.08f, h * 0.40f)
            }
            drawPath(diagonalHighlight, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (w * 0.0038f).coerceAtLeast(1.2f)
                shader = LinearGradient(
                    0f, h * 0.74f, w.toFloat(), h * 0.40f,
                    intArrayOf(0x33BAE6FD, 0xCCBAE6FD.toInt(), 0x557DD3FC),
                    null,
                    Shader.TileMode.CLAMP
                )
            })
        }

        return LayeredWallpaperBitmaps(far, mid, fore)
    }
}
