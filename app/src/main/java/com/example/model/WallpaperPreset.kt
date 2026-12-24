package com.example.model

import androidx.annotation.StringRes
import com.example.R

enum class WallpaperPreset(
    val key: String,
    @StringRes val labelRes: Int,
    val primaryColor: Int,
    val secondaryColor: Int,
    val accentColor: Int,
    val baseColor: Int
) {
    AURORA_PRISM(
        key = "aurora_prism",
        labelRes = R.string.wp_aurora_prism,
        primaryColor = 0xFF10B981.toInt(),
        secondaryColor = 0xFF06B6D4.toInt(),
        accentColor = 0xFF8B5CF6.toInt(),
        baseColor = 0xFF050B1C.toInt()
    ),
    SUNSET_BOKEH(
        key = "sunset_bokeh",
        labelRes = R.string.wp_sunset_bokeh,
        primaryColor = 0xFFF59E0B.toInt(),
        secondaryColor = 0xFFFB7185.toInt(),
        accentColor = 0xFF334155.toInt(),
        baseColor = 0xFF0D111A.toInt()
    ),
    COBALT_WAVE(
        key = "cobalt_wave",
        labelRes = R.string.wp_cobalt_wave,
        primaryColor = 0xFF2563EB.toInt(),
        secondaryColor = 0xFF38BDF8.toInt(),
        accentColor = 0xFFD946EF.toInt(),
        baseColor = 0xFF060A1B.toInt()
    ),
    OBSIDIAN_NEBULA(
        key = "obsidian_nebula",
        labelRes = R.string.wp_obsidian_nebula,
        primaryColor = 0xFF0EA5E9.toInt(),
        secondaryColor = 0xFFF97316.toInt(),
        accentColor = 0xFF6366F1.toInt(),
        baseColor = 0xFF080D1C.toInt()
    ),
    SYSTEM_LIVE(
        key = "system_live",
        labelRes = R.string.wp_system_live,
        primaryColor = 0xFF1D4ED8.toInt(),
        secondaryColor = 0xFF0EA5E9.toInt(),
        accentColor = 0xFF8B5CF6.toInt(),
        baseColor = 0xFF090D1A.toInt()
    ),
    ALPINE_SUN(
        key = "alpine_sun",
        labelRes = R.string.wp_alpine_sun,
        primaryColor = 0xFFDC2626.toInt(),
        secondaryColor = 0xFFBAC8D8.toInt(),
        accentColor = 0xFF93C5FD.toInt(),
        baseColor = 0xFF9FB1C3.toInt()
    ),
    BLUE_SILK_WAVE(
        key = "blue_silk_wave",
        labelRes = R.string.wp_blue_silk_wave,
        primaryColor = 0xFF1D4ED8.toInt(),
        secondaryColor = 0xFF60A5FA.toInt(),
        accentColor = 0xFFBAE6FD.toInt(),
        baseColor = 0xFF0A214D.toInt()
    );

    companion object {
        fun fromKey(key: String?): WallpaperPreset =
            entries.firstOrNull { it.key == key } ?: AURORA_PRISM
    }
}
