package com.example.ui.aod

import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.R
import com.example.data.AodRepository
import com.example.data.LauncherPreferences
import com.example.databinding.ActivityAodSettingsBinding
import com.example.model.AodBrightnessMode
import com.example.model.AodClockPresets
import com.example.model.AodConfig
import com.example.model.AodFingerprintStyle
import com.example.model.AodFontFamily
import com.example.model.AodOrientationMode
import com.example.model.AodScheduleMode
import com.example.model.FingerprintAnimationPreset
import com.example.ui.glass.LiquidGlassSurfaceHelper
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Dedicated "AOD & Lock Controls" settings screen with a pinned pure-black Live Preview
 * that reflects every clock style, font, color, size, offset, brightness, schedule,
 * content toggle, fingerprint style/color/scale, and Floating Lock Button change in real time.
 */
class AodSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAodSettingsBinding
    private lateinit var aodRepo: AodRepository
    private lateinit var prefs: LauncherPreferences
    private var isSyncing = false
    private var previewBitmap: Bitmap? = null
    private var previewBitmapPath: String? = null

    private val dateOnlyFmt = SimpleDateFormat("MMM d", Locale.getDefault())
    private val dayOnlyFmt = SimpleDateFormat("EEE", Locale.getDefault())
    private val dayAndDateFmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault())

    private val graphicPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Throwable) {
            }
            lifecycleScope.launch {
                val saved = aodRepo.saveCustomGraphicFromUri(uri.toString())
                syncUiAndPreview(aodRepo.currentConfig)
                Toast.makeText(
                    this@AodSettingsActivity,
                    if (saved != null) R.string.aod_graphic_saved_toast else R.string.aod_graphic_failed_toast,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityAodSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        aodRepo = AodRepository.getInstance(this)
        prefs = LauncherPreferences.getInstance(this)

        ViewCompat.setOnApplyWindowInsetsListener(binding.aodSettingsRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.aodSettingsHeader.updatePadding(top = bars.top + dp(6))
            binding.aodSettingsScroll.updatePadding(bottom = bars.bottom + dp(24))
            insets
        }

        styleSwitches()
        setupListeners()
        seedPreviewNotifDots()
        syncUiAndPreview(aodRepo.currentConfig)
    }

    override fun onResume() {
        super.onResume()
        syncUiAndPreview(aodRepo.currentConfig)
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            previewBitmap?.recycle()
        } catch (_: Throwable) {
        }
        previewBitmap = null
        previewBitmapPath = null
    }

    private fun styleSwitches() {
        listOf(
            binding.switchAodEnabled,
            binding.switchDoubleTapSleep,
            binding.switchShowDate,
            binding.switchShowDay,
            binding.switchShowBattery,
            binding.switchShowNotifIcons,
            binding.switchShowMiniMusic,
            binding.switchShowTopGraphic,
            binding.switchShowFpCue,
            binding.switchFloatingLockEnabled
        ).forEach { LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(it) }
    }

    private fun seedPreviewNotifDots() {
        val row = binding.aodPreviewNotifDots
        row.removeAllViews()
        val colors = listOf("#22C55E", "#3B82F6", "#EC4899")
        val size = dp(8)
        val gap = dp(3)
        colors.forEach { hex ->
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginStart = gap
                    marginEnd = gap
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(hex))
                }
            }
            row.addView(dot)
        }
    }

    private fun setupListeners() {
        binding.btnAodSettingsBack.setOnClickListener { finish() }
        binding.btnAodOpenClockPickerHeader.setOnClickListener {
            startActivity(Intent(this, AodClockWidgetPickerActivity::class.java))
        }

        binding.switchAodEnabled.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(aodEnabled = checked) }
        }
        binding.switchDoubleTapSleep.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(doubleTapToSleepEnabled = checked) }
        }
        binding.sliderDelaySeconds.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) {
                updateIfUser { it.copy(aodDelayAfterSleepSeconds = value.roundToInt()) }
            }
        }
        binding.sliderDurationSeconds.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) {
                updateIfUser { it.copy(aodDurationSeconds = value.roundToInt()) }
            }
        }

        binding.chipGroupFont.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val font = when (ids.firstOrNull()) {
                R.id.chipFontCondensed -> AodFontFamily.CONDENSED_SLIM
                R.id.chipFontScript -> AodFontFamily.SERIF_ITALIC
                R.id.chipFontBold -> AodFontFamily.ROUNDED_BOLD
                else -> AodFontFamily.PRESET_DEFAULT
            }
            updateIfUser { it.copy(aodFontId = font) }
        }
        binding.chipGroupClockColor.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val hex = when (ids.firstOrNull()) {
                R.id.chipColorWhite -> "#FFFFFF"
                R.id.chipColorCyan -> "#38BDF8"
                R.id.chipColorAmber -> "#F59E0B"
                R.id.chipColorPink -> "#EC4899"
                R.id.chipColorLime -> "#A3E635"
                else -> ""
            }
            updateIfUser { it.copy(aodColorHex = hex) }
        }
        binding.sliderClockSizeSp.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) updateIfUser { it.copy(aodClockSizeSp = value) }
        }
        binding.sliderClockOffsetX.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) updateIfUser { it.copy(aodOffsetX = value / 100f) }
        }
        binding.sliderClockOffsetY.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) updateIfUser { it.copy(aodOffsetY = value / 100f) }
        }
        binding.btnResetClockOffset.setOnClickListener {
            aodRepo.resetClockOffset()
            syncUiAndPreview(aodRepo.currentConfig)
        }

        binding.switchShowDate.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(aodShowDate = checked) }
        }
        binding.switchShowDay.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(aodShowDay = checked) }
        }
        binding.switchShowBattery.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(aodShowWeatherAndBattery = checked) }
        }
        binding.switchShowNotifIcons.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(aodShowNotificationIcons = checked) }
        }
        binding.switchShowMiniMusic.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(showMiniMusicWidgetWhenPlaying = checked) }
        }
        binding.switchShowTopGraphic.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(aodShowTopGraphic = checked) }
        }
        binding.btnPickGraphic.setOnClickListener {
            graphicPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        binding.btnClearGraphic.setOnClickListener {
            aodRepo.clearCustomGraphic()
            syncUiAndPreview(aodRepo.currentConfig)
            Toast.makeText(this, R.string.aod_graphic_cleared_toast, Toast.LENGTH_SHORT).show()
        }

        binding.chipGroupBrightnessMode.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val mode = if (ids.firstOrNull() == R.id.chipBrightnessCustom) {
                AodBrightnessMode.CUSTOM
            } else {
                AodBrightnessMode.AUTO
            }
            updateIfUser { it.copy(aodBrightnessMode = mode) }
        }
        binding.sliderCustomBrightness.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) {
                updateIfUser {
                    it.copy(
                        aodBrightnessMode = AodBrightnessMode.CUSTOM,
                        aodCustomBrightness = value / 100f
                    )
                }
            }
        }
        binding.chipGroupScheduleMode.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val mode = if (ids.firstOrNull() == R.id.chipScheduleWindow) {
                AodScheduleMode.SCHEDULED
            } else {
                AodScheduleMode.ALWAYS
            }
            updateIfUser { it.copy(aodScheduleMode = mode) }
        }
        binding.btnScheduleStart.setOnClickListener {
            val c = aodRepo.currentConfig
            showTimePicker(c.aodScheduleStartHour, c.aodScheduleStartMinute) { h, m ->
                updateIfUser { it.copy(aodScheduleStartHour = h, aodScheduleStartMinute = m) }
            }
        }
        binding.btnScheduleEnd.setOnClickListener {
            val c = aodRepo.currentConfig
            showTimePicker(c.aodScheduleEndHour, c.aodScheduleEndMinute) { h, m ->
                updateIfUser { it.copy(aodScheduleEndHour = h, aodScheduleEndMinute = m) }
            }
        }
        binding.chipGroupOrientation.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val mode = if (ids.firstOrNull() == R.id.chipOrientLandscape) {
                AodOrientationMode.LANDSCAPE
            } else {
                AodOrientationMode.PORTRAIT
            }
            updateIfUser { it.copy(aodOrientationMode = mode) }
        }

        binding.switchShowFpCue.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(showFingerprintCue = checked) }
        }
        binding.chipGroupFpStyle.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val style = when (ids.firstOrNull()) {
                R.id.chipFpGlow -> AodFingerprintStyle.DOT_GLOW
                R.id.chipFpDual -> AodFingerprintStyle.DOUBLE_RING
                else -> AodFingerprintStyle.RING
            }
            updateIfUser { it.copy(fingerprintStyle = style) }
        }
        binding.chipGroupFpAnim.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val anim = when (ids.firstOrNull()) {
                R.id.chipFpAnimRipple -> FingerprintAnimationPreset.LIQUID_RIPPLE_WAVE
                R.id.chipFpAnimStarlight -> FingerprintAnimationPreset.STARLIGHT_PARTICLE_BURST
                else -> FingerprintAnimationPreset.NEON_PULSE_GLOW
            }
            updateIfUser { it.copy(fingerprintAnimationType = anim) }
        }
        binding.chipGroupFpColor.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val hex = when (ids.firstOrNull()) {
                R.id.chipFpColorCyan -> "#38BDF8"
                R.id.chipFpColorLime -> "#A3E635"
                R.id.chipFpColorPink -> "#EC4899"
                else -> "#FFFFFF"
            }
            updateIfUser { it.copy(fingerprintColorHex = hex) }
        }
        binding.sliderFpScale.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) updateIfUser { it.copy(fingerprintScale = value / 100f) }
        }
        binding.sliderFpOffsetX.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) updateIfUser { it.copy(fingerprintOffsetX = value / 100f) }
        }
        binding.sliderFpOffsetY.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) updateIfUser { it.copy(fingerprintOffsetY = value / 100f) }
        }
        binding.btnResetFpCircle.setOnClickListener {
            aodRepo.resetFingerprintPlacement()
            syncUiAndPreview(aodRepo.currentConfig)
        }

        binding.switchFloatingLockEnabled.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(floatingLockEnabled = checked) }
        }
        binding.sliderFloatingLockSize.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) updateIfUser { it.copy(floatingLockSizeDp = value.roundToInt()) }
        }
        binding.sliderFloatingLockAlpha.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) updateIfUser { it.copy(floatingLockAlpha = value / 100f) }
        }
        binding.chipGroupFloatingLockColor.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val hex = when (ids.firstOrNull()) {
                R.id.chipFlColorCyan -> "#38BDF8"
                R.id.chipFlColorAmber -> "#F59E0B"
                R.id.chipFlColorPink -> "#EC4899"
                else -> "#FFFFFF"
            }
            updateIfUser { it.copy(floatingLockColorHex = hex) }
        }
    }

    private fun showTimePicker(hour: Int, minute: Int, onPicked: (Int, Int) -> Unit) {
        try {
            TimePickerDialog(
                this,
                { _, h, m -> onPicked(h, m) },
                hour,
                minute,
                DateFormat.is24HourFormat(this)
            ).show()
        } catch (_: Throwable) {
        }
    }

    private fun updateIfUser(transform: (AodConfig) -> AodConfig) {
        if (isSyncing) return
        aodRepo.update(transform)
        syncUiAndPreview(aodRepo.currentConfig)
    }

    private fun syncUiAndPreview(cfg: AodConfig) {
        isSyncing = true

        val preset = AodClockPresets.byId(cfg.aodStylePresetId)
        binding.switchAodEnabled.isChecked = cfg.aodEnabled
        binding.switchDoubleTapSleep.isChecked = cfg.doubleTapToSleepEnabled
        binding.textDelayLabel.text = getString(R.string.aod_delay_label, cfg.aodDelayAfterSleepSeconds)
        binding.sliderDelaySeconds.value = cfg.aodDelayAfterSleepSeconds.toFloat()
        binding.textDurationLabel.text = getString(R.string.aod_duration_label, cfg.aodDurationSeconds)
        binding.sliderDurationSeconds.value = cfg.aodDurationSeconds.toFloat()

        binding.textSelectedPresetLabel.text = getString(R.string.aod_current_preset_fmt, preset.label)
        binding.chipGroupFont.check(
            when (cfg.aodFontId) {
                AodFontFamily.CONDENSED_SLIM -> R.id.chipFontCondensed
                AodFontFamily.SERIF_ITALIC -> R.id.chipFontScript
                AodFontFamily.ROUNDED_BOLD -> R.id.chipFontBold
                else -> R.id.chipFontDefault
            }
        )
        binding.chipGroupClockColor.check(
            when (cfg.aodColorHex.uppercase()) {
                "#FFFFFF" -> R.id.chipColorWhite
                "#38BDF8" -> R.id.chipColorCyan
                "#F59E0B" -> R.id.chipColorAmber
                "#EC4899" -> R.id.chipColorPink
                "#A3E635" -> R.id.chipColorLime
                else -> R.id.chipColorGradient
            }
        )
        binding.textClockSizeLabel.text = getString(R.string.aod_clock_size_fmt, cfg.aodClockSizeSp.roundToInt())
        binding.sliderClockSizeSp.value = (cfg.aodClockSizeSp / 2f).roundToInt() * 2f
        val oxPct = (cfg.aodOffsetX * 100f).roundToInt()
        val oyPct = (cfg.aodOffsetY * 100f).roundToInt()
        binding.textClockOffsetXLabel.text = getString(R.string.aod_clock_offset_x_fmt, oxPct)
        binding.sliderClockOffsetX.value = oxPct.toFloat()
        binding.textClockOffsetYLabel.text = getString(R.string.aod_clock_offset_y_fmt, oyPct)
        binding.sliderClockOffsetY.value = oyPct.toFloat()

        binding.switchShowDate.isChecked = cfg.aodShowDate
        binding.switchShowDay.isChecked = cfg.aodShowDay
        binding.switchShowBattery.isChecked = cfg.aodShowWeatherAndBattery
        binding.switchShowNotifIcons.isChecked = cfg.aodShowNotificationIcons
        binding.switchShowMiniMusic.isChecked = cfg.showMiniMusicWidgetWhenPlaying
        binding.switchShowTopGraphic.isChecked = cfg.aodShowTopGraphic
        binding.btnClearGraphic.visibility = if (cfg.aodGraphicUri.isNullOrBlank()) View.GONE else View.VISIBLE

        binding.chipGroupBrightnessMode.check(
            if (cfg.aodBrightnessMode == AodBrightnessMode.CUSTOM) R.id.chipBrightnessCustom else R.id.chipBrightnessAuto
        )
        val brPct = (cfg.aodCustomBrightness * 100f).roundToInt()
        binding.textBrightnessLabel.text = getString(R.string.aod_brightness_fmt, brPct)
        binding.sliderCustomBrightness.value = ((brPct / 5f).roundToInt() * 5f).coerceIn(15f, 100f)

        binding.chipGroupScheduleMode.check(
            if (cfg.aodScheduleMode == AodScheduleMode.SCHEDULED) R.id.chipScheduleWindow else R.id.chipScheduleAlways
        )
        binding.scheduleHoursRow.visibility =
            if (cfg.aodScheduleMode == AodScheduleMode.SCHEDULED) View.VISIBLE else View.GONE
        binding.btnScheduleStart.text = getString(
            R.string.aod_sched_start_fmt,
            String.format(Locale.US, "%02d:%02d", cfg.aodScheduleStartHour, cfg.aodScheduleStartMinute)
        )
        binding.btnScheduleEnd.text = getString(
            R.string.aod_sched_end_fmt,
            String.format(Locale.US, "%02d:%02d", cfg.aodScheduleEndHour, cfg.aodScheduleEndMinute)
        )
        binding.chipGroupOrientation.check(
            if (cfg.aodOrientationMode == AodOrientationMode.LANDSCAPE) R.id.chipOrientLandscape else R.id.chipOrientPortrait
        )

        binding.switchShowFpCue.isChecked = cfg.showFingerprintCue
        binding.chipGroupFpStyle.check(
            when (cfg.fingerprintStyle) {
                AodFingerprintStyle.DOT_GLOW -> R.id.chipFpGlow
                AodFingerprintStyle.DOUBLE_RING -> R.id.chipFpDual
                else -> R.id.chipFpRing
            }
        )
        binding.chipGroupFpAnim.check(
            when (cfg.fingerprintAnimationType) {
                FingerprintAnimationPreset.LIQUID_RIPPLE_WAVE -> R.id.chipFpAnimRipple
                FingerprintAnimationPreset.STARLIGHT_PARTICLE_BURST -> R.id.chipFpAnimStarlight
                else -> R.id.chipFpAnimNeon
            }
        )
        binding.chipGroupFpColor.check(
            when (cfg.fingerprintColorHex.uppercase()) {
                "#38BDF8" -> R.id.chipFpColorCyan
                "#A3E635" -> R.id.chipFpColorLime
                "#EC4899" -> R.id.chipFpColorPink
                else -> R.id.chipFpColorWhite
            }
        )
        val fpScalePct = (cfg.fingerprintScale * 100f).roundToInt()
        val fpOx = (cfg.fingerprintOffsetX * 100f).roundToInt()
        val fpOy = (cfg.fingerprintOffsetY * 100f).roundToInt()
        binding.textFpScaleLabel.text = getString(R.string.aod_fp_scale_label, fpScalePct)
        binding.sliderFpScale.value = ((fpScalePct / 5f).roundToInt() * 5f).coerceIn(65f, 165f)
        binding.textFpOffsetXLabel.text = getString(R.string.aod_fp_offset_x_label, fpOx)
        binding.sliderFpOffsetX.value = fpOx.toFloat()
        binding.textFpOffsetYLabel.text = getString(R.string.aod_fp_offset_y_label, fpOy)
        binding.sliderFpOffsetY.value = fpOy.toFloat()

        binding.switchFloatingLockEnabled.isChecked = cfg.floatingLockEnabled
        binding.textFloatingLockSizeLabel.text = getString(R.string.floating_lock_size_fmt, cfg.floatingLockSizeDp)
        binding.sliderFloatingLockSize.value = cfg.floatingLockSizeDp.toFloat()
        val flAlphaPct = (cfg.floatingLockAlpha * 100f).roundToInt()
        binding.textFloatingLockAlphaLabel.text = getString(R.string.floating_lock_alpha_fmt, flAlphaPct)
        binding.sliderFloatingLockAlpha.value = ((flAlphaPct / 5f).roundToInt() * 5f).coerceIn(25f, 100f)
        binding.chipGroupFloatingLockColor.check(
            when (cfg.floatingLockColorHex.uppercase()) {
                "#38BDF8" -> R.id.chipFlColorCyan
                "#F59E0B" -> R.id.chipFlColorAmber
                "#EC4899" -> R.id.chipFlColorPink
                else -> R.id.chipFlColorWhite
            }
        )

        renderLivePreview(cfg)
        isSyncing = false
    }

    private fun renderLivePreview(cfg: AodConfig) {
        val preset = AodClockPresets.byId(cfg.aodStylePresetId)
        binding.aodPreviewClock.setCompactCardMode(false)
        binding.aodPreviewClock.setPreset(preset)
        binding.aodPreviewClock.setCustomFont(cfg.aodFontId)
        binding.aodPreviewClock.setCustomColorHex(cfg.aodColorHex)
        binding.aodPreviewClock.setClockSizeSp(cfg.aodClockSizeSp * 0.72f)
        binding.aodPreviewClock.setCurrentTime(DateFormat.is24HourFormat(this))
        binding.aodPreviewClock.setSubInfo(null, showCloud = false)

        val now = Date()
        val dateStr = when {
            cfg.aodShowDay && cfg.aodShowDate -> dayAndDateFmt.format(now)
            cfg.aodShowDay -> dayOnlyFmt.format(now)
            cfg.aodShowDate -> dateOnlyFmt.format(now)
            else -> ""
        }
        binding.aodPreviewDate.text = dateStr
        binding.aodPreviewDate.visibility = if (dateStr.isNotBlank()) View.VISIBLE else View.GONE

        val tempC = try { prefs.fingerprintLockConfig.value.weatherTempC } catch (_: Throwable) { 25 }
        binding.aodPreviewInfo.text = "$tempC°   •   98%"
        binding.aodPreviewInfo.visibility = if (cfg.aodShowWeatherAndBattery) View.VISIBLE else View.GONE
        binding.aodPreviewNotifDots.visibility = if (cfg.aodShowNotificationIcons) View.VISIBLE else View.GONE
        binding.aodPreviewMusicRow.visibility = if (cfg.showMiniMusicWidgetWhenPlaying) View.VISIBLE else View.GONE

        // Graphic preview
        val path = cfg.aodGraphicUri
        if (cfg.aodShowTopGraphic && !path.isNullOrBlank()) {
            if (previewBitmapPath != path || previewBitmap == null || previewBitmap?.isRecycled == true) {
                try { previewBitmap?.recycle() } catch (_: Throwable) {}
                previewBitmap = aodRepo.loadCustomGraphicBitmap(256)
                previewBitmapPath = path
            }
            val bmp = previewBitmap
            if (bmp != null && !bmp.isRecycled) {
                binding.aodPreviewGraphic.setImageBitmap(bmp)
                binding.aodPreviewGraphic.visibility = View.VISIBLE
            } else {
                binding.aodPreviewGraphic.visibility = View.GONE
            }
        } else {
            binding.aodPreviewGraphic.visibility = View.GONE
        }

        // Offset & orientation
        val density = resources.displayMetrics.density
        binding.aodPreviewContent.translationX = cfg.aodOffsetX * 160f * density
        binding.aodPreviewContent.translationY = cfg.aodOffsetY * 110f * density
        binding.aodPreviewContent.rotation =
            if (cfg.aodOrientationMode == AodOrientationMode.LANDSCAPE) 90f else 0f

        // Brightness scrim
        binding.aodPreviewDimScrim.alpha = when (cfg.aodBrightnessMode) {
            AodBrightnessMode.AUTO -> 0.16f
            AodBrightnessMode.CUSTOM -> (1f - cfg.aodCustomBrightness).coerceIn(0f, 0.85f)
        }

        // Fingerprint preview cue
        binding.aodPreviewFpContainer.visibility = if (cfg.showFingerprintCue) View.VISIBLE else View.INVISIBLE
        binding.aodPreviewFpContainer.scaleX = cfg.fingerprintScale
        binding.aodPreviewFpContainer.scaleY = cfg.fingerprintScale
        binding.aodPreviewFpContainer.translationX = cfg.fingerprintOffsetX * 140f * density
        binding.aodPreviewFpContainer.translationY = cfg.fingerprintOffsetY * 90f * density
        AodSleepController.applyFingerprintCueVisual(
            innerRing = binding.aodPreviewFpInner,
            outerRing = binding.aodPreviewFpOuter,
            style = cfg.fingerprintStyle,
            colorHex = cfg.fingerprintColorHex,
            density = density
        )

        // Floating Lock Button live badge preview
        binding.aodPreviewFloatingLock.visibility = if (cfg.floatingLockEnabled) View.VISIBLE else View.GONE
        binding.aodPreviewFloatingLock.alpha = cfg.floatingLockAlpha
        val flTint = AodConfig.parseHexColorSafe(cfg.floatingLockColorHex, Color.WHITE)
        binding.aodPreviewFloatingLockBg.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(90, (Color.red(flTint) * 0.3f).toInt(), (Color.green(flTint) * 0.3f).toInt(), (Color.blue(flTint) * 0.3f).toInt()))
            setStroke(dp(1), flTint)
        }
        binding.aodPreviewFloatingLockIcon.setColorFilter(flTint)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
