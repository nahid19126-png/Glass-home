package com.example.ui.launcher

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.example.R
import com.example.data.AppRepository
import com.example.data.HeavyAppGuard
import com.example.data.LauncherPreferences
import com.example.data.PopupLaunchEngine
import com.example.databinding.BottomSheetAppCustomizerBinding
import com.example.model.AppItem
import com.example.model.IconStylePreset
import com.example.model.LaunchMode
import com.example.model.PerAppIconConfig
import com.example.model.PerAppPopupPolicy
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class AppIconCustomizerBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetAppCustomizerBinding? = null
    private val binding get() = _binding!!

    private lateinit var prefs: LauncherPreferences
    private lateinit var appRepo: AppRepository

    private var currentApp: AppItem? = null
    private var selectedStyle: IconStylePreset? = null
    private var selectedTint: Int? = null
    private var selectedScale: Float = 0.64f
    private var launchModeListener: ((AppItem, LaunchMode) -> Unit)? = null

    private val swatchColors = listOf(
        null,
        0xFFFFFFFF.toInt(),
        0xFF7CE8FF.toInt(),
        0xFF4D8BFF.toInt(),
        0xFFB68CFF.toInt(),
        0xFFFF8AB8.toInt(),
        0xFF34D399.toInt(),
        0xFFFBBF24.toInt()
    )

    fun setAppItem(item: AppItem) {
        currentApp = item
    }

    fun setOnLaunchModeRequestedListener(listener: (AppItem, LaunchMode) -> Unit) {
        launchModeListener = listener
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetAppCustomizerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = LauncherPreferences.getInstance(requireContext())
        appRepo = AppRepository(requireContext())

        val app = currentApp ?: run {
            dismiss()
            return
        }

        val existingConfig = prefs.perAppConfigs.value[app.packageName]
        selectedStyle = existingConfig?.styleOverride
        selectedTint = existingConfig?.tintColorOverride
        selectedScale = existingConfig?.iconScale ?: 0.64f

        binding.sheetAppName.text = app.label
        binding.sheetAppPackage.text = app.packageName

        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnActionOpenPopup, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnActionLaunch)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnActionOpenSplit)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnActionPinHome)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnActionPinDock)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnActionAppInfo)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnResetAppStyle, isDestructive = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnSheetDone, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassChipGroup(binding.chipGroupPerAppPopupPolicy)
        LiquidGlassSurfaceHelper.styleGlassChipGroup(binding.chipGroupIconStyle)
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchMarkHeavyApp)
        LiquidGlassSurfaceHelper.styleGlassSlider(binding.sliderIconScale)

        updatePinButtons(app.packageName)
        setupPopupPolicyControls(app)
        setupStyleChips()
        buildTintSwatches()
        setupScaleSlider()
        refreshPreview(app)

        binding.btnActionLaunch.setOnClickListener {
            dismiss()
            launchModeListener?.invoke(app, LaunchMode.FULLSCREEN) ?: appRepo.launchApp(app, binding.previewIconView)
        }
        binding.btnActionOpenPopup.setOnClickListener {
            dismiss()
            launchModeListener?.invoke(app, LaunchMode.POPUP)
                ?: PopupLaunchEngine(requireContext(), appRepo).launchWithMode(app, LaunchMode.POPUP, prefs.popupConfig.value)
        }
        binding.btnActionOpenSplit.setOnClickListener {
            dismiss()
            launchModeListener?.invoke(app, LaunchMode.SPLIT)
                ?: PopupLaunchEngine(requireContext(), appRepo).launchWithMode(app, LaunchMode.SPLIT, prefs.popupConfig.value)
        }
        binding.btnActionPinHome.setOnClickListener {
            prefs.togglePinHome(app.packageName)
            updatePinButtons(app.packageName)
        }
        binding.btnActionPinDock.setOnClickListener {
            prefs.togglePinDock(app.packageName)
            updatePinButtons(app.packageName)
        }
        binding.btnActionAppInfo.setOnClickListener {
            appRepo.openAppInfo(app.packageName)
            dismiss()
        }
        binding.btnResetAppStyle.setOnClickListener {
            selectedStyle = null
            selectedTint = null
            selectedScale = 0.64f
            prefs.clearPerAppConfig(app.packageName)
            binding.chipGroupIconStyle.check(R.id.chipStyleGlobal)
            binding.sliderIconScale.value = 0.64f
            buildTintSwatches()
            refreshPreview(app)
        }
        binding.btnSheetDone.setOnClickListener {
            dismiss()
        }
    }

    private fun updatePinButtons(packageName: String) {
        val isHome = prefs.homePackages.value.contains(packageName)
        val isDock = prefs.dockPackages.value.contains(packageName)
        binding.btnActionPinHome.setText(
            if (isHome) R.string.action_unpin_home else R.string.action_pin_home
        )
        binding.btnActionPinDock.setText(
            if (isDock) R.string.action_unpin_dock else R.string.action_pin_dock
        )
    }

    private fun setupPopupPolicyControls(app: AppItem) {
        val popupConfig = prefs.popupConfig.value
        val currentPolicy = popupConfig.perAppPolicies[app.packageName] ?: PerAppPopupPolicy.AUTO
        val checkedPolicyId = when (currentPolicy) {
            PerAppPopupPolicy.AUTO -> R.id.chipPopupPolicyAuto
            PerAppPopupPolicy.ALWAYS_FULLSCREEN -> R.id.chipPopupPolicyFullscreen
            PerAppPopupPolicy.FORCE_POPUP -> R.id.chipPopupPolicyForce
            PerAppPopupPolicy.FORCE_SPLIT -> R.id.chipPopupPolicySplit
        }
        binding.chipGroupPerAppPopupPolicy.check(checkedPolicyId)
        binding.chipGroupPerAppPopupPolicy.setOnCheckedStateChangeListener { _, checkedIds ->
            val chosen = when (checkedIds.firstOrNull()) {
                R.id.chipPopupPolicyFullscreen -> PerAppPopupPolicy.ALWAYS_FULLSCREEN
                R.id.chipPopupPolicyForce -> PerAppPopupPolicy.FORCE_POPUP
                R.id.chipPopupPolicySplit -> PerAppPopupPolicy.FORCE_SPLIT
                else -> PerAppPopupPolicy.AUTO
            }
            prefs.setPerAppPopupPolicy(app.packageName, chosen)
        }

        val isCustomHeavy = app.packageName in popupConfig.customHeavyPackages
        val isAutoHeavy = HeavyAppGuard.isHeavyOrGameApp(app, popupConfig)
        binding.switchMarkHeavyApp.isChecked = isCustomHeavy || isAutoHeavy
        binding.switchMarkHeavyApp.setOnCheckedChangeListener { _, isChecked ->
            prefs.setCustomHeavyPackage(app.packageName, isChecked)
        }
    }

    private fun setupStyleChips() {
        val checkedId = when (selectedStyle) {
            null -> R.id.chipStyleGlobal
            IconStylePreset.BLACK_3D -> R.id.chipStyleBlack3d
            IconStylePreset.FROSTED_SQUIRCLE -> R.id.chipStyleSquircle
            IconStylePreset.CRYSTAL_BUBBLE -> R.id.chipStyleBubble
            IconStylePreset.NEON_PRISM -> R.id.chipStylePrism
            IconStylePreset.PURE_CLEAR -> R.id.chipStyleClear
            IconStylePreset.ADAPTIVE_TINTED -> R.id.chipStyleAdaptive
        }
        binding.chipGroupIconStyle.check(checkedId)

        binding.chipGroupIconStyle.setOnCheckedStateChangeListener { _, checkedIds ->
            val id = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            selectedStyle = when (id) {
                R.id.chipStyleBlack3d -> IconStylePreset.BLACK_3D
                R.id.chipStyleSquircle -> IconStylePreset.FROSTED_SQUIRCLE
                R.id.chipStyleBubble -> IconStylePreset.CRYSTAL_BUBBLE
                R.id.chipStylePrism -> IconStylePreset.NEON_PRISM
                R.id.chipStyleClear -> IconStylePreset.PURE_CLEAR
                R.id.chipStyleAdaptive -> IconStylePreset.ADAPTIVE_TINTED
                else -> null
            }
            persistAndPreview()
        }
    }

    private fun buildTintSwatches() {
        val container = binding.tintSwatchesRow
        container.removeAllViews()
        val density = resources.displayMetrics.density
        val sizePx = (36 * density).toInt()
        val marginPx = (8 * density).toInt()

        swatchColors.forEach { color ->
            val swatch = View(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                    marginEnd = marginPx
                }
                val isSelected = color == selectedTint
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color ?: 0xFF334155.toInt())
                    setStroke(
                        ((if (isSelected) 3 else 1) * density).toInt(),
                        if (isSelected) Color.WHITE else 0x66FFFFFF
                    )
                }
                contentDescription = if (color == null) "Default tint" else "Tint color"
                setOnClickListener {
                    selectedTint = color
                    buildTintSwatches()
                    persistAndPreview()
                }
            }
            container.addView(swatch)
        }
    }

    private fun setupScaleSlider() {
        binding.sliderIconScale.value = selectedScale.coerceIn(0.48f, 0.80f)
        binding.sliderIconScale.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                selectedScale = value
                persistAndPreview()
            }
        }
    }

    private fun persistAndPreview() {
        val app = currentApp ?: return
        prefs.setPerAppConfig(
            PerAppIconConfig(
                packageName = app.packageName,
                styleOverride = selectedStyle,
                tintColorOverride = selectedTint,
                iconScale = selectedScale
            )
        )
        refreshPreview(app)
    }

    private fun refreshPreview(app: AppItem) {
        val theme = prefs.glassTheme.value
        binding.previewIconView.bindIcon(
            key = "preview_${app.packageName}",
            drawable = app.icon,
            style = selectedStyle ?: theme.globalIconStyle,
            tintOverride = selectedTint,
            iconScale = selectedScale,
            themeConfig = theme
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
