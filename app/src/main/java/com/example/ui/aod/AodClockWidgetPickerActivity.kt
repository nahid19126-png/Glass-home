package com.example.ui.aod

import android.os.Bundle
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.GridLayoutManager
import com.example.R
import com.example.data.AodRepository
import com.example.data.LauncherPreferences
import com.example.databinding.ActivityAodClockPickerBinding
import com.example.model.AodClockPresets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dedicated pure-black Big Clock Widgets customization screen matching reference 43650.png.
 * Updates live dashed preview card immediately on tap and persists strictly on Apply.
 */
class AodClockWidgetPickerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAodClockPickerBinding
    private lateinit var aodRepo: AodRepository
    private lateinit var prefs: LauncherPreferences
    private lateinit var adapter: AodClockPresetAdapter
    private var pendingPresetId: String = AodClockPresets.DEFAULT_PRESET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityAodClockPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        aodRepo = AodRepository.getInstance(this)
        prefs = LauncherPreferences.getInstance(this)
        pendingPresetId = aodRepo.currentConfig.aodStylePresetId

        applyWindowInsets()
        setupViews()
    }

    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.aodPickerRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.aodPickerHeader.updatePadding(top = bars.top + dp(8))
            binding.aodPickerBottomSheet.updatePadding(bottom = bars.bottom + dp(16))
            insets
        }
    }

    private fun setupViews() {
        val dateText = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date())
        val tempC = try {
            prefs.fingerprintLockConfig.value.weatherTempC
        } catch (_: Throwable) {
            25
        }
        val subInfo = "$dateText   $tempC°"

        updatePreview(pendingPresetId, subInfo)

        adapter = AodClockPresetAdapter(
            presets = AodClockPresets.ALL,
            initialSelectedId = pendingPresetId,
            subInfoText = subInfo,
            onSelect = { preset ->
                pendingPresetId = preset.id
                updatePreview(preset.id, subInfo)
            }
        )

        binding.aodPresetRecycler.layoutManager = GridLayoutManager(this, 2)
        binding.aodPresetRecycler.adapter = adapter

        binding.btnAodPickerBack.setOnClickListener {
            finish()
        }

        binding.btnAodPickerApply.setOnClickListener {
            aodRepo.applyClockPreset(pendingPresetId)
            Toast.makeText(this, R.string.aod_picker_applied_toast, Toast.LENGTH_SHORT).show()
            setResult(RESULT_OK)
            finish()
        }
    }

    private fun updatePreview(presetId: String, subInfo: String) {
        val preset = AodClockPresets.byId(presetId)
        binding.aodPickerPreviewClock.setCompactCardMode(false)
        binding.aodPickerPreviewClock.setPreset(preset)
        binding.aodPickerPreviewClock.setCurrentTime(DateFormat.is24HourFormat(this))
        binding.aodPickerPreviewClock.setSubInfo(subInfo, showCloud = true)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
