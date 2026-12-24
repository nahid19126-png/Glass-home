package com.example.model

enum class IconStylePreset(val key: String) {
    BLACK_3D("black_3d"),
    FROSTED_SQUIRCLE("frosted_squircle"),
    CRYSTAL_BUBBLE("crystal_bubble"),
    NEON_PRISM("neon_prism"),
    PURE_CLEAR("pure_clear"),
    ADAPTIVE_TINTED("adaptive_tinted");

    companion object {
        fun fromKey(key: String?): IconStylePreset {
            return entries.firstOrNull { it.key == key } ?: BLACK_3D
        }
    }
}

data class PerAppIconConfig(
    val packageName: String,
    val styleOverride: IconStylePreset? = null,
    val tintColorOverride: Int? = null,
    val iconScale: Float = 0.64f
)
