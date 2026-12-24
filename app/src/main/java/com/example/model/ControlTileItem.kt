package com.example.model

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.example.R

/**
 * Configurable tiles for the Control Panel's Quick Matrix.
 * Primary toggles (Wi-Fi, Bluetooth, Flashlight, Location, Mobile Data, Hotspot,
 * Do Not Disturb, Auto-Rotate, Airplane) can also appear in the modular layout or
 * Quick Matrix without duplicates.
 */
enum class ControlTileType(
    val key: String,
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
    val defaultEnabled: Boolean = true
) {
    LOCK_SCREEN("quick_lock", R.string.cp_lock, R.drawable.ic_lock, true),
    QUICK_AIRPLANE("quick_airplane", R.string.cp_airplane, R.drawable.ic_airplane, true),
    QUICK_FLASHLIGHT("quick_flashlight", R.string.cp_flashlight, R.drawable.ic_flashlight, true),
    QUICK_MOBILE_DATA("quick_mobile_data", R.string.cp_mobile_data, R.drawable.ic_mobile_data, true),
    QUICK_HOTSPOT("quick_hotspot", R.string.cp_hotspot, R.drawable.ic_hotspot, true),
    BATTERY_SAVER("battery_saver", R.string.cp_tile_battery_saver, R.drawable.ic_battery, true),
    QUICK_LOCATION("quick_location", R.string.cp_location, R.drawable.ic_location, true),
    CAST("cast_screen", R.string.cp_tile_cast, R.drawable.ic_cast, true),
    CAMERA("camera", R.string.cp_camera, R.drawable.ic_camera, false),
    ALARM("alarm", R.string.cp_alarm, R.drawable.ic_alarm, false),
    CALCULATOR("calculator", R.string.cp_calculator, R.drawable.ic_calculator, false),
    BATTERY("battery", R.string.cp_battery, R.drawable.ic_battery, false),
    DISPLAY_TIMEOUT("display_timeout", R.string.cp_timeout, R.drawable.ic_timeout, false),
    SOUND_PANEL("sound_panel", R.string.cp_sound_panel, R.drawable.ic_volume, false),
    NETWORK_SETTINGS("network_settings", R.string.cp_network_settings, R.drawable.ic_wifi, false),
    SETTINGS("launcher_settings", R.string.cp_settings, R.drawable.ic_settings, false),
    QR_SCANNER("qr_scanner", R.string.cp_tile_qr_scanner, R.drawable.ic_qr_code, false),
    DARK_THEME("dark_theme", R.string.cp_tile_dark_theme, R.drawable.ic_sun_brightness, false),
    DATA_SAVER("data_saver", R.string.cp_tile_data_saver, R.drawable.ic_mobile_data, false),
    STORAGE("storage_info", R.string.cp_tile_storage, R.drawable.ic_folder, false);

    companion object {
        fun fromKey(key: String): ControlTileType? = entries.firstOrNull { it.key == key }
    }
}

data class ControlTileConfig(
    val type: ControlTileType,
    val enabled: Boolean,
    val order: Int
)

data class ControlTileRuntimeState(
    val config: ControlTileConfig,
    val isActive: Boolean = false,
    val subtitle: String? = null
)

enum class BatterySaverMode(
    val key: String,
    @StringRes val labelRes: Int
) {
    NORMAL("normal", R.string.cp_battery_mode_normal),
    BATTERY_SAVER("battery_saver", R.string.cp_battery_mode_saver),
    SUPER_BATTERY_SAVER("super_battery_saver", R.string.cp_battery_mode_super);

    companion object {
        fun fromKey(key: String?): BatterySaverMode =
            entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

enum class ScreenTimeoutOption(
    val durationMs: Int,
    val shortLabel: String,
    val fullLabel: String
) {
    SEC_15(15_000, "15s", "15 seconds"),
    SEC_30(30_000, "30s", "30 seconds"),
    MIN_1(60_000, "1m", "1 minute"),
    MIN_2(120_000, "2m", "2 minutes"),
    MIN_5(300_000, "5m", "5 minutes"),
    MIN_10(600_000, "10m", "10 minutes");

    companion object {
        fun fromDurationMs(ms: Int): ScreenTimeoutOption {
            return entries.minByOrNull { kotlin.math.abs(it.durationMs - ms) } ?: MIN_1
        }
    }
}

/**
 * Modular draggable, removable, and corner-resizable blocks inside the Control Panel.
 * Grid uses 4 columns:
 *  - spanCols = 1 -> 1/4 width (compact 1x1 icon tile or portrait vertical slider)
 *  - spanCols = 2 -> 1/2 width (compact pill or medium card)
 *  - spanCols = 3 -> 3/4 width (expanded split-zone bar or landscape slider bar)
 *  - spanCols = 4 -> Full width (full expanded split-zone bar, wide card, matrix, or action row)
 */
enum class ControlModuleType(
    val key: String,
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
    val defaultSpanCols: Int,
    val defaultSizeTier: Int,
    val defaultEnabled: Boolean,
    val isResizable: Boolean
) {
    WIFI_PILL("wifi_pill", R.string.cp_wifi, R.drawable.ic_wifi, 2, 0, true, true),
    BLUETOOTH_PILL("bluetooth_pill", R.string.cp_bluetooth, R.drawable.ic_bluetooth, 2, 0, true, true),
    QUICK_MATRIX("quick_matrix", R.string.cp_module_quick_matrix, R.drawable.ic_tune, 4, 1, true, true),
    BRIGHTNESS_SLIDER("brightness_slider", R.string.cp_brightness_cd, R.drawable.ic_sun_brightness, 3, 0, true, true),
    DND_CIRCLE("dnd_circle", R.string.cp_dnd, R.drawable.ic_dnd, 1, 0, true, true),
    VOLUME_SLIDER("volume_slider", R.string.cp_volume_cd, R.drawable.ic_volume, 3, 0, true, true),
    SOUND_CIRCLE("sound_circle", R.string.cp_sound_panel, R.drawable.ic_volume, 1, 0, true, true),
    MEDIA_PLAYER("media_player", R.string.cp_module_media_player, R.drawable.ic_music_note, 4, 0, true, true),
    PRIVACY_DISPLAY_PILL("privacy_display_pill", R.string.cp_privacy_display, R.drawable.ic_privacy_shield, 2, 0, true, true),
    SMART_VIEW_PILL("smart_view_pill", R.string.cp_smart_view, R.drawable.ic_cast, 2, 0, true, true),
    NEARBY_DEVICES_PILL("nearby_devices_pill", R.string.cp_nearby_devices, R.drawable.ic_nearby_devices, 2, 0, true, true),
    SMART_THINGS_PILL("smart_things_pill", R.string.cp_smart_things, R.drawable.ic_smart_things, 2, 0, true, true),
    MOBILE_DATA_PILL("mobile_data_pill", R.string.cp_mobile_data, R.drawable.ic_mobile_data, 2, 0, true, true),
    HOTSPOT_PILL("hotspot_pill", R.string.cp_hotspot, R.drawable.ic_hotspot, 2, 0, true, true),
    FLASHLIGHT_PILL("flashlight_pill", R.string.cp_flashlight, R.drawable.ic_flashlight, 2, 0, false, true),
    AIRPLANE_PILL("airplane_pill", R.string.cp_airplane, R.drawable.ic_airplane, 2, 0, false, true),
    LOCATION_PILL("location_pill", R.string.cp_location, R.drawable.ic_location, 2, 0, false, true),
    AUTO_ROTATE_PILL("auto_rotate_pill", R.string.cp_auto_rotate, R.drawable.ic_auto_rotate, 2, 0, false, true),
    DARK_MODE_PILL("dark_mode_pill", R.string.cp_tile_dark_theme, R.drawable.ic_sun_brightness, 2, 0, false, true),
    BATTERY_SAVER_PILL("battery_saver_pill", R.string.cp_tile_battery_saver, R.drawable.ic_battery, 2, 0, false, true),
    SLEEP_TIMER_PILL("sleep_timer_pill", R.string.cp_sleep_timer, R.drawable.ic_timeout, 2, 0, false, true),
    BOTTOM_ACTIONS("bottom_actions", R.string.cp_module_bottom_actions, R.drawable.ic_phone, 4, 0, false, true);

    companion object {
        fun fromKey(key: String?): ControlModuleType? = entries.firstOrNull { it.key == key }
    }
}

enum class SliderOrientation(val key: String) {
    PORTRAIT("P"),
    LANDSCAPE("L");

    companion object {
        fun fromKey(key: String?): SliderOrientation? = entries.firstOrNull { it.key == key }
    }
}

data class ControlPanelModuleConfig(
    val type: ControlModuleType,
    val enabled: Boolean,
    val order: Int,
    val spanCols: Int = type.defaultSpanCols,
    val sizeTier: Int = type.defaultSizeTier,
    val gridRow: Int = -1,
    val gridCol: Int = -1,
    val sliderOrientation: SliderOrientation? = null
) {
    fun supportsOrientationToggle(): Boolean =
        type == ControlModuleType.BRIGHTNESS_SLIDER || type == ControlModuleType.VOLUME_SLIDER

    fun isSliderPortrait(): Boolean {
        if (!supportsOrientationToggle()) return false
        return when (sliderOrientation) {
            SliderOrientation.PORTRAIT -> true
            SliderOrientation.LANDSCAPE -> false
            null -> spanCols <= 1 || sizeTier >= 1
        }
    }

    fun effectiveRowSpan(): Int {
        return when (type) {
            ControlModuleType.BRIGHTNESS_SLIDER,
            ControlModuleType.VOLUME_SLIDER -> if (isSliderPortrait()) 2 else 1
            ControlModuleType.MEDIA_PLAYER -> if (spanCols >= 3 && sizeTier == 0) 1 else 2
            ControlModuleType.QUICK_MATRIX -> when {
                sizeTier <= 0 -> 1
                sizeTier == 1 -> 2
                else -> 3
            }
            ControlModuleType.BOTTOM_ACTIONS -> 1
            else -> 1
        }
    }
}

