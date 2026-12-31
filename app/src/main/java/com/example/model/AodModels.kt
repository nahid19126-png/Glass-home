package com.example.model

import android.graphics.Color
import androidx.annotation.StringRes
import com.example.R

enum class AodOrientationMode(val key: String, @StringRes val labelRes: Int) {
    PORTRAIT("portrait", R.string.aod_orientation_portrait),
    LANDSCAPE("landscape", R.string.aod_orientation_landscape);

    companion object {
        fun fromKey(key: String?): AodOrientationMode =
            entries.firstOrNull { it.key == key } ?: PORTRAIT
    }
}

enum class AodBrightnessMode(val key: String, @StringRes val labelRes: Int) {
    AUTO("auto", R.string.aod_brightness_auto),
    CUSTOM("custom", R.string.aod_brightness_custom);

    companion object {
        fun fromKey(key: String?): AodBrightnessMode =
            entries.firstOrNull { it.key == key } ?: AUTO
    }
}

enum class AodScheduleMode(val key: String, @StringRes val labelRes: Int) {
    ALWAYS("always", R.string.aod_schedule_always),
    SCHEDULED("scheduled", R.string.aod_schedule_scheduled);

    companion object {
        fun fromKey(key: String?): AodScheduleMode =
            entries.firstOrNull { it.key == key } ?: ALWAYS
    }
}

enum class AodFontFamily(val key: String, val label: String) {
    PRESET_DEFAULT("default", "Preset"),
    CONDENSED_SLIM("condensed", "Slim"),
    SERIF_ITALIC("serif_italic", "Script"),
    ROUNDED_BOLD("rounded_bold", "Bold");

    companion object {
        fun fromKey(key: String?): AodFontFamily =
            entries.firstOrNull { it.key == key } ?: PRESET_DEFAULT
    }
}

enum class AodFingerprintStyle(val key: String, val label: String) {
    RING("ring", "Ring"),
    DOT_GLOW("dot_glow", "Glow"),
    DOUBLE_RING("double_ring", "Dual");

    companion object {
        fun fromKey(key: String?): AodFingerprintStyle =
            entries.firstOrNull { it.key == key } ?: RING
    }
}

enum class AodSleepPhase {
    AWAKE,
    SLEEP_BLACK,
    AOD_VISIBLE,
    FINGERPRINT_WAKE_CUE,
    UNLOCKING
}

enum class AodClockLayoutType {
    MINIMAL_SLIM,
    DIGITAL_WIDE,
    SCRIPT_ITALIC,
    STACKED_DUAL
}

data class AodMediaSnapshot(
    val title: String,
    val artist: String,
    val isPlaying: Boolean
)

data class AodClockPreset(
    val id: String,
    val label: String,
    val layoutType: AodClockLayoutType,
    val startColor: Int,
    val midColor: Int,
    val endColor: Int,
    val usesLeadingZero: Boolean = true
)

object AodClockPresets {
    const val ID_MINIMAL_SLIM = "minimal_slim"
    const val ID_DIGITAL_CYAN_BLUE = "digital_cyan_blue"
    const val ID_DIGITAL_ORANGE_WARM = "digital_orange_warm"
    const val ID_DIGITAL_WHITE_SILVER = "digital_white_silver"
    const val ID_SCRIPT_ORANGE_WARM = "script_orange_warm"
    const val ID_SCRIPT_VIOLET_BLUE = "script_violet_blue"
    const val ID_SCRIPT_GREEN_LIME = "script_green_lime"
    const val ID_STACKED_DUAL_ORANGE = "stacked_dual_orange"
    const val ID_STACKED_DUAL_CYAN = "stacked_dual_cyan"

    const val DEFAULT_PRESET_ID = ID_SCRIPT_ORANGE_WARM

    val ALL: List<AodClockPreset> = listOf(
        AodClockPreset(
            id = ID_DIGITAL_CYAN_BLUE,
            label = "Digital Cyan",
            layoutType = AodClockLayoutType.DIGITAL_WIDE,
            startColor = Color.parseColor("#38BDF8"),
            midColor = Color.parseColor("#2563EB"),
            endColor = Color.parseColor("#7DD3FC"),
            usesLeadingZero = true
        ),
        AodClockPreset(
            id = ID_DIGITAL_ORANGE_WARM,
            label = "Digital Amber",
            layoutType = AodClockLayoutType.DIGITAL_WIDE,
            startColor = Color.parseColor("#F59E0B"),
            midColor = Color.parseColor("#EA580C"),
            endColor = Color.parseColor("#FCD34D"),
            usesLeadingZero = true
        ),
        AodClockPreset(
            id = ID_DIGITAL_WHITE_SILVER,
            label = "Digital Silver",
            layoutType = AodClockLayoutType.DIGITAL_WIDE,
            startColor = Color.parseColor("#F8FAFC"),
            midColor = Color.parseColor("#94A3B8"),
            endColor = Color.parseColor("#E2E8F0"),
            usesLeadingZero = true
        ),
        AodClockPreset(
            id = ID_SCRIPT_ORANGE_WARM,
            label = "Script Ember",
            layoutType = AodClockLayoutType.SCRIPT_ITALIC,
            startColor = Color.parseColor("#FDBA74"),
            midColor = Color.parseColor("#F97316"),
            endColor = Color.parseColor("#475569"),
            usesLeadingZero = true
        ),
        AodClockPreset(
            id = ID_SCRIPT_VIOLET_BLUE,
            label = "Script Cobalt",
            layoutType = AodClockLayoutType.SCRIPT_ITALIC,
            startColor = Color.parseColor("#60A5FA"),
            midColor = Color.parseColor("#2563EB"),
            endColor = Color.parseColor("#C084FC"),
            usesLeadingZero = true
        ),
        AodClockPreset(
            id = ID_SCRIPT_GREEN_LIME,
            label = "Script Lime",
            layoutType = AodClockLayoutType.SCRIPT_ITALIC,
            startColor = Color.parseColor("#A3E635"),
            midColor = Color.parseColor("#22C55E"),
            endColor = Color.parseColor("#4D7C0F"),
            usesLeadingZero = true
        ),
        AodClockPreset(
            id = ID_STACKED_DUAL_ORANGE,
            label = "Stacked Ember",
            layoutType = AodClockLayoutType.STACKED_DUAL,
            startColor = Color.parseColor("#FACC15"),
            midColor = Color.parseColor("#F97316"),
            endColor = Color.parseColor("#FB7185"),
            usesLeadingZero = true
        ),
        AodClockPreset(
            id = ID_STACKED_DUAL_CYAN,
            label = "Stacked Ice",
            layoutType = AodClockLayoutType.STACKED_DUAL,
            startColor = Color.parseColor("#E2E8F0"),
            midColor = Color.parseColor("#38BDF8"),
            endColor = Color.parseColor("#0EA5E9"),
            usesLeadingZero = true
        ),
        AodClockPreset(
            id = ID_MINIMAL_SLIM,
            label = "Minimal Slim",
            layoutType = AodClockLayoutType.MINIMAL_SLIM,
            startColor = Color.parseColor("#F8FAFC"),
            midColor = Color.parseColor("#E2E8F0"),
            endColor = Color.parseColor("#CBD5E1"),
            usesLeadingZero = false
        )
    )

    fun byId(id: String?): AodClockPreset =
        ALL.firstOrNull { it.id == id } ?: ALL.first { it.id == DEFAULT_PRESET_ID }
}

data class AodConfig(
    val aodEnabled: Boolean = true,
    val aodStylePresetId: String = AodClockPresets.DEFAULT_PRESET_ID,
    val aodFontId: AodFontFamily = AodFontFamily.PRESET_DEFAULT,
    val aodColorHex: String = "",
    val aodClockSizeSp: Float = DEFAULT_CLOCK_SIZE_SP,
    val aodOffsetX: Float = 0f,
    val aodOffsetY: Float = 0f,
    val aodShowTopGraphic: Boolean = false,
    val aodGraphicUri: String? = null,
    val aodShowDate: Boolean = true,
    val aodShowDay: Boolean = true,
    val aodShowWeatherAndBattery: Boolean = true,
    val aodShowNotificationIcons: Boolean = true,
    val showMiniMusicWidgetWhenPlaying: Boolean = true,
    val showFingerprintCue: Boolean = true,
    val fingerprintStyle: AodFingerprintStyle = AodFingerprintStyle.RING,
    val fingerprintColorHex: String = "#FFFFFF",
    val fingerprintAnimationType: FingerprintAnimationPreset = FingerprintAnimationPreset.NEON_PULSE_GLOW,
    val aodDurationSeconds: Int = DEFAULT_AOD_DURATION_SECONDS,
    val aodDelayAfterSleepSeconds: Int = DEFAULT_AOD_DELAY_SECONDS,
    val aodBrightnessMode: AodBrightnessMode = AodBrightnessMode.AUTO,
    val aodCustomBrightness: Float = DEFAULT_CUSTOM_BRIGHTNESS,
    val aodScheduleMode: AodScheduleMode = AodScheduleMode.ALWAYS,
    val aodScheduleStartHour: Int = 7,
    val aodScheduleStartMinute: Int = 0,
    val aodScheduleEndHour: Int = 23,
    val aodScheduleEndMinute: Int = 0,
    val aodOrientationMode: AodOrientationMode = AodOrientationMode.PORTRAIT,
    val doubleTapToSleepEnabled: Boolean = true,
    val fingerprintOffsetX: Float = 0f,
    val fingerprintOffsetY: Float = 0f,
    val fingerprintScale: Float = 1.0f,
    val floatingLockEnabled: Boolean = true,
    val floatingLockSizeDp: Int = DEFAULT_FLOATING_LOCK_SIZE_DP,
    val floatingLockColorHex: String = "#FFFFFF",
    val floatingLockAlpha: Float = DEFAULT_FLOATING_LOCK_ALPHA,
    val floatingLockSnapRight: Boolean = true,
    val floatingLockNormalizedY: Float = DEFAULT_FLOATING_LOCK_NORM_Y,
    val lockShowSeconds: Boolean = false,
    val lockDateScale: Float = 1.0f,
    val lockWidgetStripEnabled: Boolean = true,
    val lockShowMediaCard: Boolean = true
) {
    fun isWithinSchedule(hourOfDay: Int, minute: Int): Boolean {
        if (aodScheduleMode == AodScheduleMode.ALWAYS) return true
        val nowMins = hourOfDay.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59)
        val startMins = aodScheduleStartHour.coerceIn(0, 23) * 60 + aodScheduleStartMinute.coerceIn(0, 59)
        val endMins = aodScheduleEndHour.coerceIn(0, 23) * 60 + aodScheduleEndMinute.coerceIn(0, 59)
        return if (startMins == endMins) {
            true
        } else if (startMins < endMins) {
            nowMins in startMins until endMins
        } else {
            // Overnight window e.g. 22:00 -> 07:00
            nowMins >= startMins || nowMins < endMins
        }
    }

    fun sanitized(): AodConfig = copy(
        aodStylePresetId = AodClockPresets.byId(aodStylePresetId).id,
        aodColorHex = normalizeHexOrEmpty(aodColorHex),
        aodClockSizeSp = aodClockSizeSp.coerceIn(MIN_CLOCK_SIZE_SP, MAX_CLOCK_SIZE_SP),
        aodOffsetX = aodOffsetX.coerceIn(MIN_AOD_OFFSET, MAX_AOD_OFFSET),
        aodOffsetY = aodOffsetY.coerceIn(MIN_AOD_OFFSET, MAX_AOD_OFFSET),
        fingerprintColorHex = normalizeHexOrEmpty(fingerprintColorHex).ifEmpty { "#FFFFFF" },
        aodDurationSeconds = aodDurationSeconds.coerceIn(MIN_AOD_DURATION_SECONDS, MAX_AOD_DURATION_SECONDS),
        aodDelayAfterSleepSeconds = aodDelayAfterSleepSeconds.coerceIn(MIN_AOD_DELAY_SECONDS, MAX_AOD_DELAY_SECONDS),
        aodCustomBrightness = aodCustomBrightness.coerceIn(MIN_CUSTOM_BRIGHTNESS, MAX_CUSTOM_BRIGHTNESS),
        aodScheduleStartHour = aodScheduleStartHour.coerceIn(0, 23),
        aodScheduleStartMinute = aodScheduleStartMinute.coerceIn(0, 59),
        aodScheduleEndHour = aodScheduleEndHour.coerceIn(0, 23),
        aodScheduleEndMinute = aodScheduleEndMinute.coerceIn(0, 59),
        fingerprintOffsetX = fingerprintOffsetX.coerceIn(MIN_FP_OFFSET_X, MAX_FP_OFFSET_X),
        fingerprintOffsetY = fingerprintOffsetY.coerceIn(MIN_FP_OFFSET_Y, MAX_FP_OFFSET_Y),
        fingerprintScale = fingerprintScale.coerceIn(MIN_FP_SCALE, MAX_FP_SCALE),
        floatingLockSizeDp = floatingLockSizeDp.coerceIn(MIN_FLOATING_LOCK_SIZE_DP, MAX_FLOATING_LOCK_SIZE_DP),
        floatingLockColorHex = normalizeHexOrEmpty(floatingLockColorHex).ifEmpty { "#FFFFFF" },
        floatingLockAlpha = floatingLockAlpha.coerceIn(MIN_FLOATING_LOCK_ALPHA, MAX_FLOATING_LOCK_ALPHA),
        floatingLockNormalizedY = floatingLockNormalizedY.coerceIn(MIN_FLOATING_LOCK_NORM_Y, MAX_FLOATING_LOCK_NORM_Y),
        lockDateScale = lockDateScale.coerceIn(MIN_LOCK_DATE_SCALE, MAX_LOCK_DATE_SCALE)
    )

    companion object {
        const val DEFAULT_AOD_DELAY_SECONDS = 3
        const val DEFAULT_AOD_DURATION_SECONDS = 6
        const val MIN_AOD_DELAY_SECONDS = 0
        const val MAX_AOD_DELAY_SECONDS = 15
        const val MIN_AOD_DURATION_SECONDS = 3
        const val MAX_AOD_DURATION_SECONDS = 30
        const val DEFAULT_CLOCK_SIZE_SP = 68f
        const val MIN_CLOCK_SIZE_SP = 36f
        const val MAX_CLOCK_SIZE_SP = 108f
        const val MIN_AOD_OFFSET = -0.25f
        const val MAX_AOD_OFFSET = 0.25f
        const val DEFAULT_CUSTOM_BRIGHTNESS = 0.72f
        const val MIN_CUSTOM_BRIGHTNESS = 0.15f
        const val MAX_CUSTOM_BRIGHTNESS = 1.0f
        const val MIN_FP_OFFSET_X = -0.35f
        const val MAX_FP_OFFSET_X = 0.35f
        const val MIN_FP_OFFSET_Y = -0.35f
        const val MAX_FP_OFFSET_Y = 0.15f
        const val MIN_FP_SCALE = 0.65f
        const val MAX_FP_SCALE = 1.65f
        const val DEFAULT_FLOATING_LOCK_SIZE_DP = 52
        const val MIN_FLOATING_LOCK_SIZE_DP = 44
        const val MAX_FLOATING_LOCK_SIZE_DP = 72
        const val DEFAULT_FLOATING_LOCK_ALPHA = 0.80f
        const val MIN_FLOATING_LOCK_ALPHA = 0.25f
        const val MAX_FLOATING_LOCK_ALPHA = 1.0f
        const val DEFAULT_FLOATING_LOCK_NORM_Y = 0.62f
        const val MIN_FLOATING_LOCK_NORM_Y = 0.14f
        const val MAX_FLOATING_LOCK_NORM_Y = 0.86f
        const val MIN_LOCK_DATE_SCALE = 0.8f
        const val MAX_LOCK_DATE_SCALE = 1.4f

        fun parseHexColorSafe(hex: String?, fallback: Int): Int {
            if (hex.isNullOrBlank()) return fallback
            return try {
                Color.parseColor(hex.trim())
            } catch (_: Throwable) {
                fallback
            }
        }

        private fun normalizeHexOrEmpty(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            return try {
                Color.parseColor(trimmed)
                trimmed.uppercase()
            } catch (_: Throwable) {
                ""
            }
        }
    }
}
