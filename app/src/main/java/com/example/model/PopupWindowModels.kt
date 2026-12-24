package com.example.model

import androidx.annotation.StringRes
import com.example.R

enum class LaunchMode(val key: String, @StringRes val labelRes: Int) {
    FULLSCREEN("fullscreen", R.string.launch_mode_fullscreen),
    POPUP("popup", R.string.launch_mode_popup),
    SPLIT("split", R.string.launch_mode_split);

    companion object {
        fun fromKey(key: String?): LaunchMode =
            entries.firstOrNull { it.key == key } ?: FULLSCREEN
    }
}

enum class PopupSizePreset(
    val key: String,
    @StringRes val labelRes: Int,
    val widthFraction: Float,
    val heightFraction: Float
) {
    COMPACT("compact", R.string.popup_size_compact, 0.58f, 0.44f),
    MEDIUM("medium", R.string.popup_size_medium, 0.74f, 0.58f),
    TALL("tall", R.string.popup_size_tall, 0.68f, 0.74f);

    fun nextPreset(): PopupSizePreset {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromKey(key: String?): PopupSizePreset =
            entries.firstOrNull { it.key == key } ?: MEDIUM
    }
}

enum class PopupAnchorCorner(val key: String, @StringRes val labelRes: Int) {
    CENTER("center", R.string.popup_anchor_center),
    TOP_RIGHT("top_right", R.string.popup_anchor_top_right),
    TOP_LEFT("top_left", R.string.popup_anchor_top_left),
    BOTTOM_RIGHT("bottom_right", R.string.popup_anchor_bottom_right),
    BOTTOM_LEFT("bottom_left", R.string.popup_anchor_bottom_left);

    companion object {
        fun fromKey(key: String?): PopupAnchorCorner =
            entries.firstOrNull { it.key == key } ?: CENTER
    }
}

enum class HeavyAppProtectionMode(val key: String, @StringRes val labelRes: Int) {
    AUTO_WARN("auto_warn", R.string.heavy_guard_auto_warn),
    ALWAYS_ASK("always_ask", R.string.heavy_guard_always_ask),
    FORCE_ALLOW("force_allow", R.string.heavy_guard_force_allow);

    companion object {
        fun fromKey(key: String?): HeavyAppProtectionMode =
            entries.firstOrNull { it.key == key } ?: AUTO_WARN
    }
}

enum class PopupFallbackPolicy(val key: String, @StringRes val labelRes: Int) {
    ADJACENT_SPLIT_THEN_QUICK_VIEW("split_then_quick", R.string.popup_fallback_split_then_quick),
    QUICK_VIEW_CONTAINER("quick_view", R.string.popup_fallback_quick_view),
    FULLSCREEN_DIRECT("fullscreen_direct", R.string.popup_fallback_fullscreen);

    companion object {
        fun fromKey(key: String?): PopupFallbackPolicy =
            entries.firstOrNull { it.key == key } ?: ADJACENT_SPLIT_THEN_QUICK_VIEW
    }
}

enum class PerAppPopupPolicy(val key: String, @StringRes val labelRes: Int) {
    AUTO("auto", R.string.per_app_popup_auto),
    ALWAYS_FULLSCREEN("always_fullscreen", R.string.per_app_popup_fullscreen),
    FORCE_POPUP("force_popup", R.string.per_app_popup_force),
    FORCE_SPLIT("force_split", R.string.per_app_popup_split);

    companion object {
        fun fromKey(key: String?): PerAppPopupPolicy =
            entries.firstOrNull { it.key == key } ?: AUTO
    }
}

data class PopupWindowConfig(
    val defaultLaunchMode: LaunchMode = LaunchMode.FULLSCREEN,
    val defaultSizePreset: PopupSizePreset = PopupSizePreset.MEDIUM,
    val defaultAnchorCorner: PopupAnchorCorner = PopupAnchorCorner.CENTER,
    val heavyAppProtectionMode: HeavyAppProtectionMode = HeavyAppProtectionMode.AUTO_WARN,
    val fallbackPolicy: PopupFallbackPolicy = PopupFallbackPolicy.ADJACENT_SPLIT_THEN_QUICK_VIEW,
    val customHeavyPackages: Set<String> = emptySet(),
    val perAppPolicies: Map<String, PerAppPopupPolicy> = emptyMap()
)

data class PopupCapabilityReport(
    val apiLevel: Int,
    val supportsFreeformFeature: Boolean,
    val targetAppResizable: Boolean,
    val isHeavyOrGameApp: Boolean,
    val heavyReason: String?,
    val hasOverlayPermission: Boolean = true,
    val supportsFloatingCompanion: Boolean = false
)
