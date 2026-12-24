package com.example.model

import androidx.annotation.StringRes
import com.example.R

enum class FingerprintAnimationPreset(
    val key: String,
    @StringRes val labelRes: Int,
    @StringRes val descRes: Int,
    val primaryColor: Int,
    val secondaryColor: Int
) {
    NEON_PULSE_GLOW(
        key = "neon_pulse_glow",
        labelRes = R.string.fp_preset_neon_title,
        descRes = R.string.fp_preset_neon_desc,
        primaryColor = 0xFF06B6D4.toInt(),
        secondaryColor = 0xFF3B82F6.toInt()
    ),
    LIQUID_RIPPLE_WAVE(
        key = "liquid_ripple_wave",
        labelRes = R.string.fp_preset_ripple_title,
        descRes = R.string.fp_preset_ripple_desc,
        primaryColor = 0xFFE0F2FE.toInt(),
        secondaryColor = 0xFF60A5FA.toInt()
    ),
    STARLIGHT_PARTICLE_BURST(
        key = "starlight_particle_burst",
        labelRes = R.string.fp_preset_starlight_title,
        descRes = R.string.fp_preset_starlight_desc,
        primaryColor = 0xFFFDE68A.toInt(),
        secondaryColor = 0xFFA78BFA.toInt()
    );

    companion object {
        fun fromKey(key: String?): FingerprintAnimationPreset =
            entries.firstOrNull { it.key == key } ?: NEON_PULSE_GLOW
    }
}

enum class FingerprintPlacementPreset(
    val key: String,
    @StringRes val labelRes: Int,
    val normX: Float,
    val normY: Float
) {
    CENTER_LOWER(
        key = "center_lower",
        labelRes = R.string.fp_place_center_lower,
        normX = 0.50f,
        normY = 0.86f
    ),
    CENTER_MID(
        key = "center_mid",
        labelRes = R.string.fp_place_center_mid,
        normX = 0.50f,
        normY = 0.48f
    ),
    LEFT_LOWER(
        key = "left_lower",
        labelRes = R.string.fp_place_left_lower,
        normX = 0.24f,
        normY = 0.72f
    ),
    RIGHT_LOWER(
        key = "right_lower",
        labelRes = R.string.fp_place_right_lower,
        normX = 0.76f,
        normY = 0.72f
    ),
    CUSTOM(
        key = "custom",
        labelRes = R.string.fp_place_custom,
        normX = 0.50f,
        normY = 0.86f
    );

    companion object {
        fun fromKey(key: String?): FingerprintPlacementPreset =
            entries.firstOrNull { it.key == key } ?: CENTER_LOWER
    }
}

enum class LockClockFontPreset(
    val key: String,
    @StringRes val labelRes: Int,
    val fontFamily: String,
    val scaleX: Float
) {
    CONDENSED(
        key = "condensed",
        labelRes = R.string.lock_font_condensed,
        fontFamily = "sans-serif-condensed",
        scaleX = 0.74f
    ),
    ROUNDED(
        key = "rounded",
        labelRes = R.string.lock_font_rounded,
        fontFamily = "sans-serif-medium",
        scaleX = 0.96f
    ),
    CLASSIC(
        key = "classic",
        labelRes = R.string.lock_font_classic,
        fontFamily = "sans-serif",
        scaleX = 0.90f
    ),
    SERIF(
        key = "serif",
        labelRes = R.string.lock_font_serif,
        fontFamily = "serif",
        scaleX = 0.92f
    ),
    MONO(
        key = "mono",
        labelRes = R.string.lock_font_mono,
        fontFamily = "monospace",
        scaleX = 0.84f
    );

    companion object {
        fun fromKey(key: String?): LockClockFontPreset =
            entries.firstOrNull { it.key == key } ?: CONDENSED
    }
}

enum class LockClockStyle(val key: String) {
    GLASS("glass"),
    SOLID("solid");

    companion object {
        fun fromKey(key: String?): LockClockStyle =
            entries.firstOrNull { it.key == key } ?: GLASS
    }
}

data class LockScreenCollectionPreset(
    val id: String,
    val name: String,
    val wallpaperPreset: WallpaperPreset = WallpaperPreset.BLUE_SILK_WAVE,
    val clockFont: LockClockFontPreset = LockClockFontPreset.CONDENSED,
    val clockStyle: LockClockStyle = LockClockStyle.GLASS,
    val clockColor: Int = AUTO_GLASS_COLOR,
    val clockOpacity: Float = 0.88f,
    val clockScale: Float = 1.0f,
    val clockOffsetYFraction: Float = 0f,
    val hourScale: Float = 1.0f,
    val minuteScale: Float = 1.0f,
    val hourOffsetXFraction: Float = 0f,
    val hourOffsetYFraction: Float = 0f,
    val minuteOffsetXFraction: Float = 0f,
    val minuteOffsetYFraction: Float = 0f,
    val showFlashlight: Boolean = true,
    val showCamera: Boolean = true,
    val showStatusWidgets: Boolean = true,
    val greetingLabel: String = "hello"
) {
    fun clampedSplitClock(): LockScreenCollectionPreset = copy(
        clockScale = finiteOr(clockScale, 1.0f).coerceIn(MIN_CLOCK_SCALE, MAX_CLOCK_SCALE),
        clockOpacity = finiteOr(clockOpacity, 0.88f).coerceIn(MIN_CLOCK_OPACITY, MAX_CLOCK_OPACITY),
        hourScale = finiteOr(hourScale, 1.0f).coerceIn(MIN_HOUR_SCALE, MAX_HOUR_SCALE),
        minuteScale = finiteOr(minuteScale, 1.0f).coerceIn(MIN_MINUTE_SCALE, MAX_MINUTE_SCALE),
        hourOffsetXFraction = finiteOr(hourOffsetXFraction, 0f).coerceIn(MIN_SPLIT_OFFSET_X, MAX_SPLIT_OFFSET_X),
        hourOffsetYFraction = finiteOr(hourOffsetYFraction, 0f).coerceIn(MIN_SPLIT_OFFSET_Y, MAX_HOUR_OFFSET_Y),
        minuteOffsetXFraction = finiteOr(minuteOffsetXFraction, 0f).coerceIn(MIN_SPLIT_OFFSET_X, MAX_SPLIT_OFFSET_X),
        minuteOffsetYFraction = finiteOr(minuteOffsetYFraction, 0f).coerceIn(MIN_SPLIT_OFFSET_Y, MAX_MINUTE_OFFSET_Y)
    )

    companion object {
        const val MIN_CLOCK_SCALE = 0.45f
        const val MAX_CLOCK_SCALE = 1.45f
        const val MIN_CLOCK_OPACITY = 0.30f
        const val MAX_CLOCK_OPACITY = 1.0f
        const val MIN_HOUR_SCALE = 0.55f
        const val MAX_HOUR_SCALE = 1.85f
        const val MIN_MINUTE_SCALE = 0.45f
        const val MAX_MINUTE_SCALE = 1.85f
        const val MIN_SPLIT_OFFSET_X = -0.38f
        const val MAX_SPLIT_OFFSET_X = 0.38f
        const val MIN_SPLIT_OFFSET_Y = -0.12f
        const val MAX_HOUR_OFFSET_Y = 0.48f
        const val MAX_MINUTE_OFFSET_Y = 0.56f

        private fun finiteOr(v: Float, fallback: Float): Float =
            if (v.isFinite()) v else fallback

        const val AUTO_GLASS_COLOR: Int = 0xFFE0F2FE.toInt()
        val PALETTE_SWATCHES: IntArray = intArrayOf(
            0xFFE0F2FE.toInt(), // Frosted Ice
            0xFF93C5FD.toInt(), // Sky Glass
            0xFF60A5FA.toInt(), // Cobalt Tint
            0xFFA5B4FC.toInt(), // Periwinkle
            0xFFF9A8D4.toInt(), // Rose Quartz
            0xFFA7F3D0.toInt(), // Seafoam
            0xFFFDE68A.toInt()  // Warm Dawn
        )

        fun defaultCollections(): List<LockScreenCollectionPreset> = listOf(
            LockScreenCollectionPreset(
                id = "preset_blue_silk",
                name = "Blue Silk Glass",
                wallpaperPreset = WallpaperPreset.BLUE_SILK_WAVE,
                clockFont = LockClockFontPreset.CONDENSED,
                clockStyle = LockClockStyle.GLASS,
                clockColor = AUTO_GLASS_COLOR,
                clockOpacity = 0.90f,
                clockScale = 1.0f,
                showFlashlight = true,
                showCamera = true,
                showStatusWidgets = true,
                greetingLabel = "hello"
            ),
            LockScreenCollectionPreset(
                id = "preset_alpine_sun",
                name = "Alpine Depth",
                wallpaperPreset = WallpaperPreset.ALPINE_SUN,
                clockFont = LockClockFontPreset.CONDENSED,
                clockStyle = LockClockStyle.GLASS,
                clockColor = 0xFFF8FAFC.toInt(),
                clockOpacity = 0.88f,
                clockScale = 0.96f,
                showFlashlight = true,
                showCamera = true,
                showStatusWidgets = true,
                greetingLabel = "alpine"
            ),
            LockScreenCollectionPreset(
                id = "preset_aurora_prism",
                name = "Aurora Mist",
                wallpaperPreset = WallpaperPreset.AURORA_PRISM,
                clockFont = LockClockFontPreset.ROUNDED,
                clockStyle = LockClockStyle.GLASS,
                clockColor = 0xFFA7F3D0.toInt(),
                clockOpacity = 0.92f,
                clockScale = 0.94f,
                showFlashlight = true,
                showCamera = true,
                showStatusWidgets = true,
                greetingLabel = "aurora"
            ),
            LockScreenCollectionPreset(
                id = "preset_obsidian_editorial",
                name = "Midnight Solid",
                wallpaperPreset = WallpaperPreset.OBSIDIAN_NEBULA,
                clockFont = LockClockFontPreset.SERIF,
                clockStyle = LockClockStyle.SOLID,
                clockColor = 0xFFFDE68A.toInt(),
                clockOpacity = 0.95f,
                clockScale = 0.92f,
                showFlashlight = true,
                showCamera = true,
                showStatusWidgets = false,
                greetingLabel = "focus"
            )
        )
    }
}

data class ClampedFingerprintPlacement(
    val centerX: Float,
    val centerY: Float,
    val minCenterX: Float,
    val maxCenterX: Float,
    val minCenterY: Float,
    val maxCenterY: Float,
    val effectiveNormX: Float,
    val effectiveNormY: Float
)

/**
 * Pure safe-zone clamping math guaranteeing the in-display fingerprint indicator
 * NEVER overlaps the lock clock above or clips behind bottom shortcuts / navigation bar.
 */
object LockFingerprintPlacementMath {
    fun computeClampedCenterPx(
        containerWidthPx: Float,
        containerHeightPx: Float,
        clockBottomPx: Float,
        bottomBarTopPx: Float,
        scannerWidthPx: Float,
        scannerHeightPx: Float,
        normX: Float,
        normY: Float,
        horizontalPaddingPx: Float = 24f,
        topGapPx: Float = 16f,
        bottomGapPx: Float = 12f
    ): ClampedFingerprintPlacement {
        val safeW = containerWidthPx.coerceAtLeast(scannerWidthPx + horizontalPaddingPx * 2f)
        val safeH = containerHeightPx.coerceAtLeast(scannerHeightPx + 120f)

        val minX = (horizontalPaddingPx + scannerWidthPx * 0.5f).coerceAtMost(safeW * 0.5f)
        val maxX = (safeW - horizontalPaddingPx - scannerWidthPx * 0.5f).coerceAtLeast(minX)

        val rawMinY = clockBottomPx + topGapPx + scannerHeightPx * 0.5f
        val rawMaxY = bottomBarTopPx - bottomGapPx - scannerHeightPx * 0.5f

        val clampedMaxY = rawMaxY.coerceIn(scannerHeightPx * 0.5f, safeH - scannerHeightPx * 0.5f)
        val clampedMinY = rawMinY.coerceIn(scannerHeightPx * 0.5f, clampedMaxY)

        val nx = normX.coerceIn(0f, 1f)
        val ny = normY.coerceIn(0f, 1f)

        val cx = (minX + (maxX - minX) * nx).coerceIn(minX, maxX)
        val cy = (clampedMinY + (clampedMaxY - clampedMinY) * ny).coerceIn(clampedMinY, clampedMaxY)

        return ClampedFingerprintPlacement(
            centerX = cx,
            centerY = cy,
            minCenterX = minX,
            maxCenterX = maxX,
            minCenterY = clampedMinY,
            maxCenterY = clampedMaxY,
            effectiveNormX = nx,
            effectiveNormY = ny
        )
    }
}

data class FingerprintLockConfig(
    val enabled: Boolean = true,
    val preset: FingerprintAnimationPreset = FingerprintAnimationPreset.NEON_PULSE_GLOW,
    val lockOnLaunch: Boolean = false,
    val weatherCity: String = "Sapporo",
    val weatherTempC: Int = -8,
    val weatherCondition: String = "Snow Showers",
    val weatherHighC: Int = -3,
    val weatherLowC: Int = -12,
    val placementPreset: FingerprintPlacementPreset = FingerprintPlacementPreset.CENTER_LOWER,
    val placementNormX: Float = FingerprintPlacementPreset.CENTER_LOWER.normX,
    val placementNormY: Float = FingerprintPlacementPreset.CENTER_LOWER.normY,
    val editLockScreenEnabled: Boolean = true,
    val useSystemBiometricPrompt: Boolean = true
)
