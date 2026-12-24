package com.example.model

import androidx.annotation.StringRes
import com.example.R

enum class SliderStylePreset(val key: String, @StringRes val labelRes: Int) {
    LUMINOUS_WHITE("luminous_white", R.string.slider_style_luminous),
    TINTED_GLASS("tinted_glass", R.string.slider_style_tinted),
    SMOKED_MINIMAL("smoked_minimal", R.string.slider_style_smoked);

    companion object {
        fun fromKey(key: String?): SliderStylePreset =
            entries.firstOrNull { it.key == key } ?: LUMINOUS_WHITE
    }
}

enum class GestureAction(val key: String, @StringRes val labelRes: Int) {
    CONTROL_PANEL("control_panel", R.string.gesture_control_panel),
    RECENT_APPS("recent_apps", R.string.gesture_recent_apps),
    APP_SEARCH("app_search", R.string.gesture_app_search),
    NOTIFICATIONS("notifications", R.string.gesture_notifications),
    FLASHLIGHT("flashlight", R.string.gesture_flashlight),
    LOCK_SCREEN("lock_screen", R.string.gesture_lock_screen),
    LAUNCHER_SETTINGS("launcher_settings", R.string.gesture_settings),
    NONE("none", R.string.gesture_none);

    companion object {
        fun fromKey(key: String?): GestureAction =
            entries.firstOrNull { it.key == key } ?: CONTROL_PANEL
    }
}

data class GlassThemeConfig(
    val panelOpacity: Float = 0.16f,
    val panelTintColor: Int = 0xFFFFFFFF.toInt(),
    val panelGlowIntensity: Float = 0.72f,
    val panelBlurRadius: Float = 28f,
    val sliderStyle: SliderStylePreset = SliderStylePreset.LUMINOUS_WHITE,
    val showSliderTicks: Boolean = true,
    val showSliderReadout: Boolean = true,
    val globalIconStyle: IconStylePreset = IconStylePreset.BLACK_3D,
    val iconGlowIntensity: Float = 0.65f,
    val iconSpecularGloss: Float = 0.80f
)

data class LauncherLayoutConfig(
    val gridColumns: Int = 4,
    val gridRows: Int = 5,
    val showDock: Boolean = true,
    val showIconLabels: Boolean = true,
    val iconSizeDp: Int = 60,
    val swipeDownAction: GestureAction = GestureAction.CONTROL_PANEL,
    val doubleTapAction: GestureAction = GestureAction.CONTROL_PANEL,
    val showEdgeHandle: Boolean = true,
    val wallpaperParallaxEnabled: Boolean = true,
    val wallpaperParallaxIntensity: Float = 0.78f,
    val clockSubjectDepthEnabled: Boolean = true,
    val homeClockScale: Float = 1.0f,
    val homeClockHeightScale: Float = 1.0f,
    val homeClockOffsetX: Float = 0f,
    val homeClockOffsetY: Float = 0f,
    val showHomeClockWidget: Boolean = true,
    val showHomeWidgets: Boolean = true
)

enum class ControlPanelBarPlacement(
    val key: String,
    @StringRes val labelRes: Int
) {
    TOP_RIGHT("top_right", R.string.cp_bar_place_top_right),
    TOP_LEFT("top_left", R.string.cp_bar_place_top_left),
    TOP_FULL("top_full", R.string.cp_bar_place_top_full),
    BOTTOM_HOME("bottom_home", R.string.cp_bar_place_bottom_home);

    companion object {
        fun fromKey(key: String?): ControlPanelBarPlacement =
            entries.firstOrNull { it.key == key } ?: TOP_RIGHT
    }
}

enum class NotificationDisplayStyle(
    val key: String,
    @StringRes val labelRes: Int
) {
    STACKED_GLASS("stacked_glass", R.string.notif_style_stacked_glass),
    COMPACT_PILL("compact_pill", R.string.notif_style_compact_pill);

    companion object {
        fun fromKey(key: String?): NotificationDisplayStyle =
            entries.firstOrNull { it.key == key } ?: STACKED_GLASS
    }
}

data class ControlPanelBarConfig(
    val enabled: Boolean = true,
    val placement: ControlPanelBarPlacement = ControlPanelBarPlacement.TOP_RIGHT,
    val thicknessDp: Int = 18,
    val lengthPercent: Int = 100,
    val opacityPercent: Int = 28,
    val openControlCenterOnLockScreen: Boolean = true,
    val showStatusBar: Boolean = true,
    val showNotificationsOnLockScreen: Boolean = true,
    val notificationStyle: NotificationDisplayStyle = NotificationDisplayStyle.STACKED_GLASS
)
