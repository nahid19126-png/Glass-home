package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.model.AodBrightnessMode
import com.example.model.AodClockPresets
import com.example.model.AodConfig
import com.example.model.AodFingerprintStyle
import com.example.model.AodFontFamily
import com.example.model.AodMediaSnapshot
import com.example.model.AodOrientationMode
import com.example.model.AodScheduleMode
import com.example.model.FingerprintAnimationPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * Single source of truth for Always-On Display (AOD), Sleep Mode timing,
 * Floating Lock Button appearance/position, fake in-display fingerprint settings,
 * active media metadata for the AOD mini music widget, and optional Lock Screen extras.
 * Stored in an isolated SharedPreferences file so Home Screen clock & depth state
 * are never touched or overwritten.
 */
class AodRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(readConfig())
    val config: StateFlow<AodConfig> = _config.asStateFlow()

    private val _activeMedia = MutableStateFlow<AodMediaSnapshot?>(null)
    val activeMedia: StateFlow<AodMediaSnapshot?> = _activeMedia.asStateFlow()

    val currentConfig: AodConfig
        get() = _config.value

    private fun readConfig(): AodConfig {
        return try {
            AodConfig(
                aodEnabled = prefs.getBoolean(KEY_AOD_ENABLED, true),
                aodStylePresetId = prefs.getString(KEY_AOD_STYLE_PRESET_ID, AodClockPresets.DEFAULT_PRESET_ID)
                    ?: AodClockPresets.DEFAULT_PRESET_ID,
                aodFontId = AodFontFamily.fromKey(prefs.getString(KEY_AOD_FONT_ID, null)),
                aodColorHex = prefs.getString(KEY_AOD_COLOR_HEX, "") ?: "",
                aodClockSizeSp = prefs.getFloat(KEY_AOD_CLOCK_SIZE_SP, AodConfig.DEFAULT_CLOCK_SIZE_SP),
                aodOffsetX = prefs.getFloat(KEY_AOD_OFFSET_X, 0f),
                aodOffsetY = prefs.getFloat(KEY_AOD_OFFSET_Y, 0f),
                aodShowTopGraphic = prefs.getBoolean(KEY_AOD_SHOW_TOP_GRAPHIC, false),
                aodGraphicUri = prefs.getString(KEY_AOD_GRAPHIC_URI, null)?.takeIf { it.isNotBlank() },
                aodShowDate = prefs.getBoolean(KEY_AOD_SHOW_DATE, true),
                aodShowDay = prefs.getBoolean(KEY_AOD_SHOW_DAY, true),
                aodShowWeatherAndBattery = prefs.getBoolean(KEY_AOD_SHOW_WEATHER_BATTERY, true),
                aodShowNotificationIcons = prefs.getBoolean(KEY_AOD_SHOW_NOTIF_ICONS, true),
                showMiniMusicWidgetWhenPlaying = prefs.getBoolean(KEY_AOD_SHOW_MINI_MUSIC, true),
                showFingerprintCue = prefs.getBoolean(KEY_AOD_SHOW_FP_CUE, true),
                fingerprintStyle = AodFingerprintStyle.fromKey(prefs.getString(KEY_FP_STYLE, null)),
                fingerprintColorHex = prefs.getString(KEY_FP_COLOR_HEX, "#FFFFFF") ?: "#FFFFFF",
                fingerprintAnimationType = FingerprintAnimationPreset.fromKey(prefs.getString(KEY_FP_ANIM_TYPE, null)),
                aodDurationSeconds = prefs.getInt(KEY_AOD_DURATION_SEC, AodConfig.DEFAULT_AOD_DURATION_SECONDS),
                aodDelayAfterSleepSeconds = prefs.getInt(KEY_AOD_DELAY_SEC, AodConfig.DEFAULT_AOD_DELAY_SECONDS),
                aodBrightnessMode = AodBrightnessMode.fromKey(prefs.getString(KEY_AOD_BRIGHTNESS_MODE, null)),
                aodCustomBrightness = prefs.getFloat(KEY_AOD_CUSTOM_BRIGHTNESS, AodConfig.DEFAULT_CUSTOM_BRIGHTNESS),
                aodScheduleMode = AodScheduleMode.fromKey(prefs.getString(KEY_AOD_SCHEDULE_MODE, null)),
                aodScheduleStartHour = prefs.getInt(KEY_AOD_SCHED_START_H, 7),
                aodScheduleStartMinute = prefs.getInt(KEY_AOD_SCHED_START_M, 0),
                aodScheduleEndHour = prefs.getInt(KEY_AOD_SCHED_END_H, 23),
                aodScheduleEndMinute = prefs.getInt(KEY_AOD_SCHED_END_M, 0),
                aodOrientationMode = AodOrientationMode.fromKey(prefs.getString(KEY_AOD_ORIENTATION, null)),
                doubleTapToSleepEnabled = prefs.getBoolean(KEY_DOUBLE_TAP_SLEEP, true),
                fingerprintOffsetX = prefs.getFloat(KEY_FP_OFFSET_X, 0f),
                fingerprintOffsetY = prefs.getFloat(KEY_FP_OFFSET_Y, 0f),
                fingerprintScale = prefs.getFloat(KEY_FP_SCALE, 1.0f),
                floatingLockEnabled = prefs.getBoolean(KEY_FLOAT_LOCK_ENABLED, true),
                floatingLockSizeDp = prefs.getInt(KEY_FLOAT_LOCK_SIZE_DP, AodConfig.DEFAULT_FLOATING_LOCK_SIZE_DP),
                floatingLockColorHex = prefs.getString(KEY_FLOAT_LOCK_COLOR_HEX, "#FFFFFF") ?: "#FFFFFF",
                floatingLockAlpha = prefs.getFloat(KEY_FLOAT_LOCK_ALPHA, AodConfig.DEFAULT_FLOATING_LOCK_ALPHA),
                floatingLockSnapRight = prefs.getBoolean(KEY_FLOAT_LOCK_SNAP_RIGHT, true),
                floatingLockNormalizedY = prefs.getFloat(KEY_FLOAT_LOCK_NORM_Y, AodConfig.DEFAULT_FLOATING_LOCK_NORM_Y),
                lockShowSeconds = prefs.getBoolean(KEY_LOCK_SHOW_SECONDS, false),
                lockDateScale = prefs.getFloat(KEY_LOCK_DATE_SCALE, 1.0f),
                lockWidgetStripEnabled = prefs.getBoolean(KEY_LOCK_WIDGET_STRIP, true),
                lockShowMediaCard = prefs.getBoolean(KEY_LOCK_SHOW_MEDIA_CARD, true)
            ).sanitized()
        } catch (_: Throwable) {
            AodConfig()
        }
    }

    fun update(transform: (AodConfig) -> AodConfig) {
        val next = transform(_config.value).sanitized()
        persist(next)
        _config.value = next
    }

    fun updateActiveMedia(snapshot: AodMediaSnapshot?) {
        _activeMedia.value = if (snapshot?.isPlaying == true) snapshot else null
    }

    fun applyClockPreset(presetId: String) {
        val resolved = AodClockPresets.byId(presetId).id
        update { it.copy(aodStylePresetId = resolved) }
    }

    fun resetFingerprintPlacement() {
        update { it.copy(fingerprintOffsetX = 0f, fingerprintOffsetY = 0f, fingerprintScale = 1.0f) }
    }

    fun resetClockOffset() {
        update { it.copy(aodOffsetX = 0f, aodOffsetY = 0f, aodClockSizeSp = AodConfig.DEFAULT_CLOCK_SIZE_SP) }
    }

    private fun persist(cfg: AodConfig) {
        try {
            prefs.edit()
                .putBoolean(KEY_AOD_ENABLED, cfg.aodEnabled)
                .putString(KEY_AOD_STYLE_PRESET_ID, cfg.aodStylePresetId)
                .putString(KEY_AOD_FONT_ID, cfg.aodFontId.key)
                .putString(KEY_AOD_COLOR_HEX, cfg.aodColorHex)
                .putFloat(KEY_AOD_CLOCK_SIZE_SP, cfg.aodClockSizeSp)
                .putFloat(KEY_AOD_OFFSET_X, cfg.aodOffsetX)
                .putFloat(KEY_AOD_OFFSET_Y, cfg.aodOffsetY)
                .putBoolean(KEY_AOD_SHOW_TOP_GRAPHIC, cfg.aodShowTopGraphic)
                .putString(KEY_AOD_GRAPHIC_URI, cfg.aodGraphicUri)
                .putBoolean(KEY_AOD_SHOW_DATE, cfg.aodShowDate)
                .putBoolean(KEY_AOD_SHOW_DAY, cfg.aodShowDay)
                .putBoolean(KEY_AOD_SHOW_WEATHER_BATTERY, cfg.aodShowWeatherAndBattery)
                .putBoolean(KEY_AOD_SHOW_NOTIF_ICONS, cfg.aodShowNotificationIcons)
                .putBoolean(KEY_AOD_SHOW_MINI_MUSIC, cfg.showMiniMusicWidgetWhenPlaying)
                .putBoolean(KEY_AOD_SHOW_FP_CUE, cfg.showFingerprintCue)
                .putString(KEY_FP_STYLE, cfg.fingerprintStyle.key)
                .putString(KEY_FP_COLOR_HEX, cfg.fingerprintColorHex)
                .putString(KEY_FP_ANIM_TYPE, cfg.fingerprintAnimationType.key)
                .putInt(KEY_AOD_DURATION_SEC, cfg.aodDurationSeconds)
                .putInt(KEY_AOD_DELAY_SEC, cfg.aodDelayAfterSleepSeconds)
                .putString(KEY_AOD_BRIGHTNESS_MODE, cfg.aodBrightnessMode.key)
                .putFloat(KEY_AOD_CUSTOM_BRIGHTNESS, cfg.aodCustomBrightness)
                .putString(KEY_AOD_SCHEDULE_MODE, cfg.aodScheduleMode.key)
                .putInt(KEY_AOD_SCHED_START_H, cfg.aodScheduleStartHour)
                .putInt(KEY_AOD_SCHED_START_M, cfg.aodScheduleStartMinute)
                .putInt(KEY_AOD_SCHED_END_H, cfg.aodScheduleEndHour)
                .putInt(KEY_AOD_SCHED_END_M, cfg.aodScheduleEndMinute)
                .putString(KEY_AOD_ORIENTATION, cfg.aodOrientationMode.key)
                .putBoolean(KEY_DOUBLE_TAP_SLEEP, cfg.doubleTapToSleepEnabled)
                .putFloat(KEY_FP_OFFSET_X, cfg.fingerprintOffsetX)
                .putFloat(KEY_FP_OFFSET_Y, cfg.fingerprintOffsetY)
                .putFloat(KEY_FP_SCALE, cfg.fingerprintScale)
                .putBoolean(KEY_FLOAT_LOCK_ENABLED, cfg.floatingLockEnabled)
                .putInt(KEY_FLOAT_LOCK_SIZE_DP, cfg.floatingLockSizeDp)
                .putString(KEY_FLOAT_LOCK_COLOR_HEX, cfg.floatingLockColorHex)
                .putFloat(KEY_FLOAT_LOCK_ALPHA, cfg.floatingLockAlpha)
                .putBoolean(KEY_FLOAT_LOCK_SNAP_RIGHT, cfg.floatingLockSnapRight)
                .putFloat(KEY_FLOAT_LOCK_NORM_Y, cfg.floatingLockNormalizedY)
                .putBoolean(KEY_LOCK_SHOW_SECONDS, cfg.lockShowSeconds)
                .putFloat(KEY_LOCK_DATE_SCALE, cfg.lockDateScale)
                .putBoolean(KEY_LOCK_WIDGET_STRIP, cfg.lockWidgetStripEnabled)
                .putBoolean(KEY_LOCK_SHOW_MEDIA_CARD, cfg.lockShowMediaCard)
                .apply()
        } catch (_: Throwable) {
        }
    }

    /**
     * Copies and downsamples a user-picked PNG/image into app-internal storage
     * using zero extra permissions (called with PickVisualMedia Uri).
     */
    suspend fun saveCustomGraphicFromUri(uriString: String): String? = withContext(Dispatchers.IO) {
        val dir = File(appContext.filesDir, GRAPHICS_DIR)
        var bitmap: Bitmap? = null
        try {
            if (!dir.exists()) dir.mkdirs()
            val uri = Uri.parse(uriString)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

            val maxDim = MAX_GRAPHIC_DIM_PX
            var sampleSize = 1
            while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > maxDim * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@withContext null

            val scale = maxDim.toFloat() / max(raw.width, raw.height).toFloat()
            bitmap = if (scale < 1f) {
                val targetW = (raw.width * scale).toInt().coerceAtLeast(1)
                val targetH = (raw.height * scale).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                if (scaled !== raw) raw.recycle()
                scaled
            } else {
                raw
            }

            val outFile = File(dir, GRAPHIC_FILENAME)
            FileOutputStream(outFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
            }
            val savedPath = outFile.absolutePath
            withContext(Dispatchers.Main) {
                update {
                    it.copy(
                        aodGraphicUri = savedPath,
                        aodShowTopGraphic = true
                    )
                }
            }
            savedPath
        } catch (_: Throwable) {
            null
        } finally {
            try {
                bitmap?.recycle()
            } catch (_: Throwable) {
            }
        }
    }

    fun clearCustomGraphic() {
        try {
            val file = File(File(appContext.filesDir, GRAPHICS_DIR), GRAPHIC_FILENAME)
            if (file.exists()) file.delete()
        } catch (_: Throwable) {
        }
        update { it.copy(aodGraphicUri = null, aodShowTopGraphic = false) }
    }

    fun loadCustomGraphicBitmap(maxDimPx: Int = 512): Bitmap? {
        val path = _config.value.aodGraphicUri ?: return null
        return try {
            val file = File(path)
            if (!file.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > maxDimPx * 2) {
                sampleSize *= 2
            }
            BitmapFactory.decodeFile(
                path,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            )
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val PREFS_NAME = "glass_home_aod_v1"
        private const val GRAPHICS_DIR = "aod_graphics"
        private const val GRAPHIC_FILENAME = "top_graphic.png"
        private const val MAX_GRAPHIC_DIM_PX = 720

        private const val KEY_AOD_ENABLED = "aod_enabled"
        private const val KEY_AOD_STYLE_PRESET_ID = "aod_style_preset_id"
        private const val KEY_AOD_FONT_ID = "aod_font_id"
        private const val KEY_AOD_COLOR_HEX = "aod_color_hex"
        private const val KEY_AOD_CLOCK_SIZE_SP = "aod_clock_size_sp"
        private const val KEY_AOD_OFFSET_X = "aod_offset_x"
        private const val KEY_AOD_OFFSET_Y = "aod_offset_y"
        private const val KEY_AOD_SHOW_TOP_GRAPHIC = "aod_show_top_graphic"
        private const val KEY_AOD_GRAPHIC_URI = "aod_graphic_uri"
        private const val KEY_AOD_SHOW_DATE = "aod_show_date"
        private const val KEY_AOD_SHOW_DAY = "aod_show_day"
        private const val KEY_AOD_SHOW_WEATHER_BATTERY = "aod_show_weather_battery"
        private const val KEY_AOD_SHOW_NOTIF_ICONS = "aod_show_notif_icons"
        private const val KEY_AOD_SHOW_MINI_MUSIC = "aod_show_mini_music"
        private const val KEY_AOD_SHOW_FP_CUE = "aod_show_fp_cue"
        private const val KEY_FP_STYLE = "fp_style"
        private const val KEY_FP_COLOR_HEX = "fp_color_hex"
        private const val KEY_FP_ANIM_TYPE = "fp_anim_type"
        private const val KEY_AOD_DURATION_SEC = "aod_duration_sec"
        private const val KEY_AOD_DELAY_SEC = "aod_delay_sec"
        private const val KEY_AOD_BRIGHTNESS_MODE = "aod_brightness_mode"
        private const val KEY_AOD_CUSTOM_BRIGHTNESS = "aod_custom_brightness"
        private const val KEY_AOD_SCHEDULE_MODE = "aod_schedule_mode"
        private const val KEY_AOD_SCHED_START_H = "aod_sched_start_h"
        private const val KEY_AOD_SCHED_START_M = "aod_sched_start_m"
        private const val KEY_AOD_SCHED_END_H = "aod_sched_end_h"
        private const val KEY_AOD_SCHED_END_M = "aod_sched_end_m"
        private const val KEY_AOD_ORIENTATION = "aod_orientation"
        private const val KEY_DOUBLE_TAP_SLEEP = "double_tap_sleep"
        private const val KEY_FP_OFFSET_X = "fp_offset_x"
        private const val KEY_FP_OFFSET_Y = "fp_offset_y"
        private const val KEY_FP_SCALE = "fp_scale"
        private const val KEY_FLOAT_LOCK_ENABLED = "float_lock_enabled"
        private const val KEY_FLOAT_LOCK_SIZE_DP = "float_lock_size_dp"
        private const val KEY_FLOAT_LOCK_COLOR_HEX = "float_lock_color_hex"
        private const val KEY_FLOAT_LOCK_ALPHA = "float_lock_alpha"
        private const val KEY_FLOAT_LOCK_SNAP_RIGHT = "float_lock_snap_right"
        private const val KEY_FLOAT_LOCK_NORM_Y = "float_lock_norm_y"
        private const val KEY_LOCK_SHOW_SECONDS = "lock_show_seconds"
        private const val KEY_LOCK_DATE_SCALE = "lock_date_scale"
        private const val KEY_LOCK_WIDGET_STRIP = "lock_widget_strip"
        private const val KEY_LOCK_SHOW_MEDIA_CARD = "lock_show_media_card"

        @Volatile
        private var instance: AodRepository? = null

        fun getInstance(context: Context): AodRepository {
            return instance ?: synchronized(this) {
                instance ?: AodRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
