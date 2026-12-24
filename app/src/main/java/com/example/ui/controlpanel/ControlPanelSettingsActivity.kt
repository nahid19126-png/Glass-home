package com.example.ui.controlpanel

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.data.LauncherPreferences
import com.example.databinding.ActivityControlPanelSettingsBinding
import com.example.model.GlassThemeConfig
import com.example.model.SliderStylePreset
import com.example.ui.glass.LiquidGlassSurfaceHelper
import kotlin.math.roundToInt

class ControlPanelSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityControlPanelSettingsBinding
    private lateinit var prefs: LauncherPreferences
    private lateinit var tileConfigAdapter: ControlTileConfigAdapter
    private lateinit var itemTouchHelper: ItemTouchHelper

    private val tintSwatches = listOf(
        0xFFFFFFFF.toInt(),
        0xFF7CE8FF.toInt(),
        0xFF4D8BFF.toInt(),
        0xFFB68CFF.toInt(),
        0xFFFF8AB8.toInt(),
        0xFF1C2438.toInt()
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityControlPanelSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = LauncherPreferences.getInstance(this)

        ViewCompat.setOnApplyWindowInsetsListener(binding.cpSettingsRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBar.updatePadding(top = bars.top)
            binding.cpSettingsRoot.updatePadding(bottom = bars.bottom)
            insets
        }

        binding.toolbar.setNavigationOnClickListener { finish() }

        applyLiquidGlassChrome()

        val initial = prefs.glassTheme.value
        setupGlassControls(initial)
        setupSliderControls(initial)
        setupTileReorderList()
        refreshPreview(initial)
    }

    private fun applyLiquidGlassChrome() {
        listOf(
            binding.cardCpLivePreview,
            binding.cardCpGlassSurface,
            binding.cardCpSliders,
            binding.cardCpTiles
        ).forEach { card ->
            card.background = LiquidGlassSurfaceHelper.createSettingsSectionCardDrawable(this, cornerRadiusDp = 22f)
        }
        LiquidGlassSurfaceHelper.styleGlassSlider(binding.sliderPanelOpacity)
        LiquidGlassSurfaceHelper.styleGlassSlider(binding.sliderPanelGlow)
        LiquidGlassSurfaceHelper.styleGlassSlider(binding.sliderPanelBlur)
        LiquidGlassSurfaceHelper.styleGlassChipGroup(binding.chipGroupSliderStyle)
    }

    private fun setupGlassControls(initial: GlassThemeConfig) {
        binding.sliderPanelOpacity.value = initial.panelOpacity.coerceIn(0.10f, 0.85f)
        binding.sliderPanelOpacity.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                prefs.updateGlassTheme { it.copy(panelOpacity = value) }
                refreshPreview(prefs.glassTheme.value)
            }
        }

        binding.sliderPanelGlow.value = initial.panelGlowIntensity.coerceIn(0f, 1f)
        binding.sliderPanelGlow.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                prefs.updateGlassTheme { it.copy(panelGlowIntensity = value) }
                refreshPreview(prefs.glassTheme.value)
            }
        }

        binding.sliderPanelBlur.value = initial.panelBlurRadius.coerceIn(0f, 36f)
        binding.sliderPanelBlur.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                prefs.updateGlassTheme { it.copy(panelBlurRadius = value) }
                refreshPreview(prefs.glassTheme.value)
            }
        }

        buildTintSwatches(initial.panelTintColor)
    }

    private fun buildTintSwatches(selectedColor: Int) {
        val row = binding.cpTintSwatchesRow
        row.removeAllViews()
        val density = resources.displayMetrics.density
        val sizePx = (38 * density).toInt()
        val marginPx = (10 * density).toInt()

        tintSwatches.forEach { color ->
            val swatch = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                    marginEnd = marginPx
                }
                val selected = color == selectedColor
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(
                        ((if (selected) 3 else 1) * density).toInt(),
                        if (selected) 0xFF7CE8FF.toInt() else 0x66FFFFFF
                    )
                }
                contentDescription = getString(R.string.cp_settings_tint)
                setOnClickListener {
                    prefs.updateGlassTheme { it.copy(panelTintColor = color) }
                    buildTintSwatches(color)
                    refreshPreview(prefs.glassTheme.value)
                }
            }
            row.addView(swatch)
        }
    }

    private fun setupSliderControls(initial: GlassThemeConfig) {
        val checkedId = when (initial.sliderStyle) {
            SliderStylePreset.LUMINOUS_WHITE -> R.id.chipSliderLuminous
            SliderStylePreset.TINTED_GLASS -> R.id.chipSliderTinted
            SliderStylePreset.SMOKED_MINIMAL -> R.id.chipSliderSmoked
        }
        binding.chipGroupSliderStyle.check(checkedId)
        binding.chipGroupSliderStyle.setOnCheckedStateChangeListener { _, checkedIds ->
            val id = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val style = when (id) {
                R.id.chipSliderTinted -> SliderStylePreset.TINTED_GLASS
                R.id.chipSliderSmoked -> SliderStylePreset.SMOKED_MINIMAL
                else -> SliderStylePreset.LUMINOUS_WHITE
            }
            prefs.updateGlassTheme { it.copy(sliderStyle = style) }
            refreshPreview(prefs.glassTheme.value)
        }

        binding.switchShowTicks.isChecked = initial.showSliderTicks
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchShowTicks)
        binding.switchShowTicks.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateGlassTheme { it.copy(showSliderTicks = isChecked) }
            refreshPreview(prefs.glassTheme.value)
        }

        binding.switchShowReadout.isChecked = initial.showSliderReadout
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchShowReadout)
        binding.switchShowReadout.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateGlassTheme { it.copy(showSliderReadout = isChecked) }
            refreshPreview(prefs.glassTheme.value)
        }

        binding.previewVerticalSlider.setIconResource(R.drawable.ic_sun_brightness)
        binding.previewVerticalSlider.setProgress(0.62f, notifyListener = false)
    }

    private fun setupTileReorderList() {
        tileConfigAdapter = ControlTileConfigAdapter(
            initialItems = prefs.controlTiles.value,
            onStartDrag = { holder -> itemTouchHelper.startDrag(holder) },
            onItemsChanged = { updated -> prefs.updateControlTiles(updated) }
        )

        itemTouchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            0
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                tileConfigAdapter.moveItem(
                    viewHolder.bindingAdapterPosition,
                    target.bindingAdapterPosition
                )
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit
        })

        binding.tilesConfigRecycler.layoutManager = LinearLayoutManager(this)
        binding.tilesConfigRecycler.adapter = tileConfigAdapter
        itemTouchHelper.attachToRecyclerView(binding.tilesConfigRecycler)
    }

    private fun refreshPreview(config: GlassThemeConfig) {
        binding.previewGlassCard.background =
            LiquidGlassSurfaceHelper.createGlassCardDrawable(this, config, 22f)
        binding.previewCircleToggle.background =
            LiquidGlassSurfaceHelper.createCircleToggleDrawable(this, config, true, 0xFF2563EB.toInt())
        binding.previewOpacityLabel.text = "${(config.panelOpacity * 100f).roundToInt()}% Glass"
        binding.previewVerticalSlider.applyThemeConfig(config)

        binding.labelPanelOpacity.text =
            "${getString(R.string.cp_settings_opacity)}: ${(config.panelOpacity * 100f).roundToInt()}%"
        binding.labelPanelGlow.text =
            "${getString(R.string.cp_settings_glow)}: ${(config.panelGlowIntensity * 100f).roundToInt()}%"
        binding.labelPanelBlur.text =
            "${getString(R.string.cp_settings_blur)}: ${config.panelBlurRadius.roundToInt()}dp"
    }
}
