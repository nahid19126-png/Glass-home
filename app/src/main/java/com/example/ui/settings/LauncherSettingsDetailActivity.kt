package com.example.ui.settings

import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.FrameLayout
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.R
import com.example.ai.AppCheckInitializer
import com.example.ai.DepthWallpaperComposer
import com.example.data.AodRepository
import com.example.data.AppRepository
import com.example.data.AutoDepthWallpaperRepository
import com.example.data.DynamicIslandEventBus
import com.example.data.LauncherPreferences
import com.example.databinding.ActivityLauncherSettingsDetailBinding
import com.example.model.AodClockPresets
import com.example.model.AodConfig
import com.example.model.AodOrientationMode
import com.example.model.AutoDepthProcessingState
import com.example.model.AutoDepthWallpaperState
import com.example.ui.aod.AodClockWidgetPickerActivity
import com.example.model.ControlPanelBarConfig
import com.example.model.ControlPanelBarPlacement
import com.example.model.DepthLayerMode
import com.example.model.DepthWallpaperConfig
import com.example.model.DynamicIslandAlertKind
import com.example.model.DynamicIslandConfig
import com.example.model.DynamicIslandEvent
import com.example.model.FingerprintAnimationPreset
import com.example.model.FingerprintLockConfig
import com.example.model.FingerprintPlacementPreset
import com.example.model.GeneratedWallpaperItem
import com.example.model.GestureAction
import com.example.model.GlassThemeConfig
import com.example.model.HeavyAppProtectionMode
import com.example.model.IconStylePreset
import com.example.model.LaunchMode
import com.example.model.LauncherLayoutConfig
import com.example.model.LockDepthGeometryMath
import com.example.model.LockScreenCollectionPreset
import com.example.model.NotificationDisplayStyle
import com.example.model.PopupAnchorCorner
import com.example.model.PopupFallbackPolicy
import com.example.model.PopupSizePreset
import com.example.model.PopupWindowConfig
import com.example.model.RecentsConfig
import com.example.model.RecentsLayoutMode
import com.example.model.RecentsPreviewMode
import com.example.model.WallpaperPreset
import com.example.ui.fingerprint.VirtualFingerprintView
import com.example.ui.glass.LiquidGlassIconEngine
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.WallpaperRenderer
import com.example.ui.launcher.MainActivity
import com.example.ui.lockscreen.LockBiometricBridge
import com.example.ui.recents.RecentsPreviewArtDrawable
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Dedicated sub-screen for each Launcher Customization category tapped from LauncherSettingsActivity.
 */
class LauncherSettingsDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SECTION = "extra_section"
        const val SECTION_ICON_ENGINE = "icon_engine"
        const val SECTION_GRID_DOCK = "grid_dock"
        const val SECTION_WALLPAPER_BLUR = "wallpaper_blur"
        const val SECTION_POPUP_SPLIT = "popup_split"
        const val SECTION_CONTROL_PANEL_BAR = "control_panel_bar"
        const val SECTION_DYNAMIC_ISLAND = "dynamic_island"
        const val SECTION_RECENT_APPS = "recent_apps"
        const val SECTION_FINGERPRINT = "fingerprint"
        const val SECTION_ABOUT_RESET = "about_reset"

        fun newIntent(context: Context, section: String): Intent {
            return Intent(context, LauncherSettingsDetailActivity::class.java)
                .putExtra(EXTRA_SECTION, section)
        }
    }

    private lateinit var binding: ActivityLauncherSettingsDetailBinding
    private lateinit var prefs: LauncherPreferences
    private lateinit var aodRepo: AodRepository
    private lateinit var autoDepthRepo: AutoDepthWallpaperRepository
    private lateinit var appRepo: AppRepository
    private val studioViewModel: WallpaperStudioViewModel by viewModels()
    private var activeSection: String = SECTION_ICON_ENGINE
    private var isSyncingLaunchModeUi = false
    private var isSyncingDepthUi = false
    private var isSyncingAutoDepthUi = false
    private var isSyncingAodUi = false
    private var isCpBarGuideVisible = false

    private val aodGraphicPickerLauncher = registerForActivityResult(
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
                refreshAodSettingsUi(aodRepo.currentConfig)
                Toast.makeText(
                    this@LauncherSettingsDetailActivity,
                    if (saved != null) R.string.aod_graphic_saved_toast else R.string.aod_graphic_failed_toast,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private val autoDepthPhotoPickerLauncher = registerForActivityResult(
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
                val state = autoDepthRepo.generateAndSaveFromUri(
                    context = this@LauncherSettingsDetailActivity,
                    uriString = uri.toString()
                )
                refreshAutoDepthPreviewIfActive(state)
            }
        }
    }

    private val photoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            prefs.setCustomWallpaperUri(uri.toString())
            buildWallpaperPresetCards()
            refreshDepthPreviewLayers()
            Toast.makeText(this, R.string.settings_wallpaper_applied, Toast.LENGTH_SHORT).show()
        }
    }

    private val subjectPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            lifecycleScope.launch(Dispatchers.IO) {
                val cachedPath = DepthWallpaperComposer.cacheSubjectCutoutFromUri(
                    this@LauncherSettingsDetailActivity,
                    uri.toString()
                )
                val finalUri = cachedPath ?: uri.toString()
                withContext(Dispatchers.Main) {
                    prefs.updateDepthWallpaperConfig { it.copy(subjectUri = finalUri) }
                    refreshDepthPreviewLayers()
                    Toast.makeText(
                        this@LauncherSettingsDetailActivity,
                        R.string.settings_subject_applied,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppCheckInitializer.configureAppCheck(this, intent)
        enableEdgeToEdge()
        binding = ActivityLauncherSettingsDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = LauncherPreferences.getInstance(this)
        aodRepo = AodRepository.getInstance(this)
        autoDepthRepo = AutoDepthWallpaperRepository.getInstance(this)
        appRepo = AppRepository(this)
        activeSection = intent?.getStringExtra(EXTRA_SECTION) ?: SECTION_ICON_ENGINE

        ViewCompat.setOnApplyWindowInsetsListener(binding.launcherSettingsDetailRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBar.updatePadding(top = bars.top)
            binding.launcherSettingsDetailRoot.updatePadding(bottom = bars.bottom)
            insets
        }

        binding.toolbar.setNavigationOnClickListener { finish() }

        applyLiquidGlassChrome()
        showRequestedSection()
        bindSectionControls()
    }

    override fun onResume() {
        super.onResume()
        updateDefaultLauncherStatus()
        updatePerAppOverridesCount()
        updatePopupOverlayPermissionUi()
        if (::aodRepo.isInitialized) {
            refreshAodSettingsUi(aodRepo.currentConfig)
        }
        val latestLayout = prefs.layoutConfig.value
        binding.switchWallpaperParallax.isChecked = latestLayout.wallpaperParallaxEnabled
        binding.sliderParallaxIntensity.isEnabled = latestLayout.wallpaperParallaxEnabled
        binding.switchClockSubjectDepth.isChecked = latestLayout.clockSubjectDepthEnabled
    }

    private fun applyLiquidGlassChrome() {
        listOf(
            binding.cardIconEngine,
            binding.cardGridDock,
            binding.cardGestures,
            binding.cardWallpaper,
            binding.cardAiWallpaperGenerator,
            binding.cardDepthControls,
            binding.cardAiHistory,
            binding.cardLaunchMode,
            binding.cardPopup,
            binding.cardCpBarPreview,
            binding.cardCpBarControls,
            binding.cardRecentsOptions,
            binding.cardFingerprintControls,
            binding.cardFingerprintPresets,
            binding.cardFingerprintPreviewPad,
            binding.cardDiGeneral,
            binding.cardDiAlignment,
            binding.cardDiTriggers,
            binding.cardDiLiveActions,
            binding.cardDefaultHome,
            binding.cardAboutEngine
        ).forEach { card ->
            card.background = LiquidGlassSurfaceHelper.createSettingsSectionCardDrawable(this, cornerRadiusDp = 22f)
        }

        val density = resources.displayMetrics.density
        binding.cpBarPreviewPhoneFrame.background = GradientDrawable().apply {
            cornerRadius = 22f * density
            setColor(0xFF0A1224.toInt())
            setStroke((1.5f * density).toInt().coerceAtLeast(1), 0x4D93C5FD)
        }
        binding.cpBarPreviewCameraCutout.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF020617.toInt())
            setStroke((1f * density).toInt().coerceAtLeast(1), 0x66FFFFFF)
        }
        binding.cpBarPreviewVisual.background = GradientDrawable().apply {
            cornerRadius = 99f * density
            setColor(0xFFE0F2FE.toInt())
        }
        binding.cpBarPreviewGuideOutline.background = GradientDrawable().apply {
            cornerRadius = 99f * density
            setColor(0x1F38BDF8)
            setStroke((1.8f * density).toInt().coerceAtLeast(1), 0xFF38BDF8.toInt())
        }

        binding.aiPromptFieldContainer.background = LiquidGlassSurfaceHelper.createGlassSearchBarDrawable(this)

        binding.badgeSwipeDown.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF0EA5E9.toInt(), 99f)
        binding.badgeDoubleTap.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF6366F1.toInt(), 99f)
        binding.badgeLaunchMode.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF8B5CF6.toInt(), 99f)
        binding.badgeDefaultHome.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF2563EB.toInt(), 99f)

        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnClearPerAppOverrides)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnPickWallpaperPhoto, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnApplySystemWallpaper)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnPickSubjectCutout, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnClearSubjectCutout)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnResetSubjectFit)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnGenerateAiWallpaper, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnSetAiActive, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnSaveAiPreset)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnManagePopupExceptions)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnPreviewLockScreen, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnDiResetOffset)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnDiTestTimer, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnDiTestVideoRec)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnDiTestVoiceRec)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnDiTestMusic)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnDiTestLowBattery)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnDiTestBluetooth)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnSetDefaultHome, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnResetLauncherDefaults, isDestructive = true)

        LiquidGlassSurfaceHelper.styleGlassChipGroup(binding.chipGroupGlobalIconStyle)
        LiquidGlassSurfaceHelper.styleGlassChipGroup(binding.chipGroupColumns)
        LiquidGlassSurfaceHelper.styleGlassChipGroup(binding.chipGroupDepthMode)
        LiquidGlassSurfaceHelper.styleGlassChipGroup(binding.chipGroupAiStyle)
        LiquidGlassSurfaceHelper.styleGlassChipGroup(binding.chipGroupQuickLaunchMode)
        LiquidGlassSurfaceHelper.styleGlassChipGroup(binding.chipGroupCpBarPlacement)
        LiquidGlassSurfaceHelper.styleGlassChipGroup(binding.chipGroupNotificationStyle)
        LiquidGlassSurfaceHelper.styleGlassChipGroup(binding.chipGroupDiExpandMode)
    }

    private fun showRequestedSection() {
        binding.detailIconEngineSection.visibility = View.GONE
        binding.detailGridDockSection.visibility = View.GONE
        binding.detailWallpaperBlurSection.visibility = View.GONE
        binding.detailPopupSplitSection.visibility = View.GONE
        binding.detailControlPanelBarSection.visibility = View.GONE
        binding.detailDynamicIslandSection.visibility = View.GONE
        binding.detailRecentAppsSection.visibility = View.GONE
        binding.detailFingerprintSection.visibility = View.GONE
        binding.detailAboutResetSection.visibility = View.GONE

        when (activeSection) {
            SECTION_GRID_DOCK -> {
                binding.toolbar.setTitle(R.string.settings_cat_grid_dock)
                binding.detailGridDockSection.visibility = View.VISIBLE
            }
            SECTION_WALLPAPER_BLUR -> {
                binding.toolbar.setTitle(R.string.settings_cat_wallpaper_blur)
                binding.detailWallpaperBlurSection.visibility = View.VISIBLE
            }
            SECTION_POPUP_SPLIT -> {
                binding.toolbar.setTitle(R.string.settings_cat_popup_split)
                binding.detailPopupSplitSection.visibility = View.VISIBLE
            }
            SECTION_CONTROL_PANEL_BAR -> {
                binding.toolbar.setTitle(R.string.settings_cat_control_panel_bar)
                binding.detailControlPanelBarSection.visibility = View.VISIBLE
            }
            SECTION_DYNAMIC_ISLAND -> {
                binding.toolbar.setTitle(R.string.settings_cat_dynamic_island)
                binding.detailDynamicIslandSection.visibility = View.VISIBLE
            }
            SECTION_RECENT_APPS -> {
                binding.toolbar.setTitle(R.string.settings_cat_recent_apps)
                binding.detailRecentAppsSection.visibility = View.VISIBLE
            }
            SECTION_FINGERPRINT -> {
                binding.toolbar.setTitle(R.string.settings_cat_fingerprint)
                binding.detailFingerprintSection.visibility = View.VISIBLE
            }
            SECTION_ABOUT_RESET -> {
                binding.toolbar.setTitle(R.string.settings_cat_about_reset)
                binding.detailAboutResetSection.visibility = View.VISIBLE
            }
            else -> {
                binding.toolbar.setTitle(R.string.settings_cat_icon_engine)
                binding.detailIconEngineSection.visibility = View.VISIBLE
            }
        }
    }

    private fun bindSectionControls() {
        val theme = prefs.glassTheme.value
        val layout = prefs.layoutConfig.value
        val popup = prefs.popupConfig.value
        val cpBar = prefs.controlPanelBarConfig.value
        val diConfig = prefs.dynamicIslandConfig.value
        val recents = prefs.recentsConfig.value
        val fpConfig = prefs.fingerprintLockConfig.value

        setupIconEngineSection(theme)
        setupGridAndGesturesSection(layout)
        setupWallpaperAndBlurSection(theme)
        setupPopupSection(popup)
        setupControlPanelBarSection(cpBar)
        setupDynamicIslandSection(diConfig)
        setupRecentAppsSection(recents)
        setupFingerprintSection(fpConfig)
        setupAboutAndResetSection(theme)
    }

    private fun setupIconEngineSection(initial: GlassThemeConfig) {
        val checkedId = when (initial.globalIconStyle) {
            IconStylePreset.BLACK_3D -> R.id.chipGlobalBlack3d
            IconStylePreset.FROSTED_SQUIRCLE -> R.id.chipGlobalSquircle
            IconStylePreset.CRYSTAL_BUBBLE -> R.id.chipGlobalBubble
            IconStylePreset.NEON_PRISM -> R.id.chipGlobalPrism
            IconStylePreset.PURE_CLEAR -> R.id.chipGlobalClear
            IconStylePreset.ADAPTIVE_TINTED -> R.id.chipGlobalAdaptive
        }
        binding.chipGroupGlobalIconStyle.check(checkedId)
        binding.chipGroupGlobalIconStyle.setOnCheckedStateChangeListener { _, checkedIds ->
            val id = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val style = when (id) {
                R.id.chipGlobalBlack3d -> IconStylePreset.BLACK_3D
                R.id.chipGlobalBubble -> IconStylePreset.CRYSTAL_BUBBLE
                R.id.chipGlobalPrism -> IconStylePreset.NEON_PRISM
                R.id.chipGlobalClear -> IconStylePreset.PURE_CLEAR
                R.id.chipGlobalAdaptive -> IconStylePreset.ADAPTIVE_TINTED
                else -> IconStylePreset.FROSTED_SQUIRCLE
            }
            prefs.updateGlassTheme { it.copy(globalIconStyle = style) }
            LiquidGlassIconEngine.clearCache()
            refreshIconPreview(prefs.glassTheme.value)
        }

        binding.sliderIconGlow.value = initial.iconGlowIntensity.coerceIn(0f, 1f)
        binding.sliderIconGlow.setOnValueChangedListener { value, fromUser ->
            if (fromUser) {
                prefs.updateGlassTheme { it.copy(iconGlowIntensity = value) }
                refreshIconPreview(prefs.glassTheme.value)
            }
        }

        binding.sliderIconSpecular.value = initial.iconSpecularGloss.coerceIn(0f, 1f)
        binding.sliderIconSpecular.setOnValueChangedListener { value, fromUser ->
            if (fromUser) {
                prefs.updateGlassTheme { it.copy(iconSpecularGloss = value) }
                refreshIconPreview(prefs.glassTheme.value)
            }
        }

        binding.btnClearPerAppOverrides.setOnClickListener {
            prefs.clearAllPerAppConfigs()
            LiquidGlassIconEngine.clearCache()
            updatePerAppOverridesCount()
        }
        updatePerAppOverridesCount()
        refreshIconPreview(initial)
    }

    private fun refreshIconPreview(theme: GlassThemeConfig) {
        val sampleDrawable = com.example.ui.glass.Black3dGlyphDrawableFactory.createChromeDrawable()
        binding.iconStylePreview.bindIcon(
            key = "detail_preview_${theme.globalIconStyle.key}",
            drawable = sampleDrawable,
            style = theme.globalIconStyle,
            tintOverride = null,
            iconScale = 0.72f,
            themeConfig = theme
        )
        binding.labelIconGlow.text =
            "${getString(R.string.settings_icon_glow)}: ${(theme.iconGlowIntensity * 100f).roundToInt()}%"
        binding.labelIconSpecular.text =
            "${getString(R.string.settings_icon_specular)}: ${(theme.iconSpecularGloss * 100f).roundToInt()}%"
    }

    private fun setupGridAndGesturesSection(initial: LauncherLayoutConfig) {
        binding.chipGroupColumns.check(if (initial.gridColumns == 5) R.id.chipCols5 else R.id.chipCols4)
        binding.chipGroupColumns.setOnCheckedStateChangeListener { _, checkedIds ->
            val cols = if (checkedIds.firstOrNull() == R.id.chipCols5) 5 else 4
            prefs.updateLayoutConfig { it.copy(gridColumns = cols) }
        }

        binding.sliderIconSize.value = initial.iconSizeDp.toFloat().coerceIn(48f, 72f)
        binding.labelIconSize.text = "${getString(R.string.settings_icon_size)}: ${initial.iconSizeDp}dp"
        binding.sliderIconSize.setOnValueChangedListener { value, fromUser ->
            if (fromUser) {
                val dp = value.roundToInt()
                binding.labelIconSize.text = "${getString(R.string.settings_icon_size)}: ${dp}dp"
                prefs.updateLayoutConfig { it.copy(iconSizeDp = dp) }
            }
        }

        binding.switchShowDock.isChecked = initial.showDock
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchShowDock)
        binding.switchShowDock.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateLayoutConfig { it.copy(showDock = isChecked) }
        }

        binding.switchShowLabels.isChecked = initial.showIconLabels
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchShowLabels)
        binding.switchShowLabels.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateLayoutConfig { it.copy(showIconLabels = isChecked) }
        }

        binding.valueSwipeDownAction.setText(initial.swipeDownAction.labelRes)
        binding.valueDoubleTapAction.setText(initial.doubleTapAction.labelRes)

        binding.rowSwipeDownAction.setOnClickListener {
            showEnumPickerDialog(
                titleRes = R.string.settings_swipe_down,
                options = GestureAction.entries.toTypedArray(),
                current = prefs.layoutConfig.value.swipeDownAction,
                labelSelector = { getString(it.labelRes) }
            ) { chosen ->
                prefs.updateLayoutConfig { it.copy(swipeDownAction = chosen) }
                binding.valueSwipeDownAction.setText(chosen.labelRes)
            }
        }

        binding.rowDoubleTapAction.setOnClickListener {
            showEnumPickerDialog(
                titleRes = R.string.settings_double_tap,
                options = GestureAction.entries.toTypedArray(),
                current = prefs.layoutConfig.value.doubleTapAction,
                labelSelector = { getString(it.labelRes) }
            ) { chosen ->
                prefs.updateLayoutConfig { it.copy(doubleTapAction = chosen) }
                binding.valueDoubleTapAction.setText(chosen.labelRes)
            }
        }

        binding.switchEdgeHandle.isChecked = initial.showEdgeHandle
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchEdgeHandle)
        binding.switchEdgeHandle.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateLayoutConfig { it.copy(showEdgeHandle = isChecked) }
        }
    }

    private fun setupWallpaperAndBlurSection(theme: GlassThemeConfig) {
        buildWallpaperPresetCards()

        val layout = prefs.layoutConfig.value
        binding.switchWallpaperParallax.isChecked = layout.wallpaperParallaxEnabled
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchWallpaperParallax)
        binding.sliderParallaxIntensity.isEnabled = layout.wallpaperParallaxEnabled

        binding.switchClockSubjectDepth.isChecked = layout.clockSubjectDepthEnabled
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchClockSubjectDepth)

        val snappedIntensity = ((layout.wallpaperParallaxIntensity.coerceIn(0.1f, 1f) * 20f).roundToInt() / 20f)
            .coerceIn(0.1f, 1.0f)
        binding.sliderParallaxIntensity.value = snappedIntensity
        binding.labelParallaxIntensity.text =
            "${getString(R.string.settings_parallax_intensity)}: ${(snappedIntensity * 100f).roundToInt()}%"

        binding.switchWallpaperParallax.setOnCheckedChangeListener { _, isChecked ->
            binding.sliderParallaxIntensity.isEnabled = isChecked
            prefs.updateLayoutConfig { it.copy(wallpaperParallaxEnabled = isChecked) }
        }

        binding.switchClockSubjectDepth.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateLayoutConfig { it.copy(clockSubjectDepthEnabled = isChecked) }
            updatePreviewClockElevation(isChecked)
        }
        updatePreviewClockElevation(layout.clockSubjectDepthEnabled)

        binding.sliderParallaxIntensity.setOnValueChangedListener { value, fromUser ->
            if (fromUser) {
                binding.labelParallaxIntensity.text =
                    "${getString(R.string.settings_parallax_intensity)}: ${(value * 100f).roundToInt()}%"
                prefs.updateLayoutConfig { it.copy(wallpaperParallaxIntensity = value) }
            }
        }

        val initialBlur = theme.panelBlurRadius.coerceIn(0f, 36f)
        binding.sliderBackdropBlur.value = initialBlur
        binding.labelBackdropBlur.text =
            "${getString(R.string.settings_backdrop_blur)}: ${initialBlur.roundToInt()}dp"
        binding.sliderBackdropBlur.setOnValueChangedListener { value, fromUser ->
            if (fromUser) {
                binding.labelBackdropBlur.text =
                    "${getString(R.string.settings_backdrop_blur)}: ${value.roundToInt()}dp"
                prefs.updateGlassTheme { it.copy(panelBlurRadius = value) }
            }
        }

        binding.btnPickWallpaperPhoto.setOnClickListener {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        binding.btnApplySystemWallpaper.setOnClickListener {
            applyCurrentWallpaperToSystem()
        }

        setupDepthWallpaperControls()
        setupAutoDepthWallpaperControls()
        setupAiWallpaperStudio()
    }

    private fun setupAutoDepthWallpaperControls() {
        val card = binding.autoDepthCardInclude
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(card.switchAutoDepthEnabled)
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(card.switchAutoDepthTargetLock)
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(card.switchAutoDepthTargetHome)
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(card.switchAutoDepthParallax)

        card.btnAutoDepthPickPhoto.setOnClickListener {
            autoDepthPhotoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        card.btnAutoDepthRemoveDepth.setOnClickListener {
            val updated = autoDepthRepo.removeDepth()
            refreshAutoDepthPreviewIfActive(updated)
        }
        card.btnAutoDepthRevertNormal.setOnClickListener {
            autoDepthRepo.revertToNormalWallpaper()
            refreshDepthPreviewLayers()
        }
        card.btnAutoDepthApply.setOnClickListener {
            val committed = autoDepthRepo.applyLiveDraft()
            refreshAutoDepthPreviewIfActive(committed)
            Toast.makeText(this, R.string.auto_depth_applied_toast, Toast.LENGTH_SHORT).show()
        }

        card.switchAutoDepthEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAutoDepthUi) {
                autoDepthRepo.updateLiveDraft { cur ->
                    cur.copy(depthEnabled = isChecked && cur.hasSubject)
                }
            }
        }
        card.switchAutoDepthTargetLock.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAutoDepthUi) {
                autoDepthRepo.updateLiveDraft { cur ->
                    cur.copy(applyToLockScreen = isChecked || !cur.applyToHomeScreen)
                }
            }
        }
        card.switchAutoDepthTargetHome.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAutoDepthUi) {
                autoDepthRepo.updateLiveDraft { cur ->
                    cur.copy(
                        applyToHomeScreen = isChecked,
                        applyToLockScreen = if (!isChecked && !cur.applyToLockScreen) true else cur.applyToLockScreen
                    )
                }
            }
        }
        card.switchAutoDepthParallax.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAutoDepthUi) {
                autoDepthRepo.updateLiveDraft { cur -> cur.copy(parallaxEnabled = isChecked) }
            }
        }
        card.sliderAutoDepthClockScale.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingAutoDepthUi) {
                val snapped = ((value.coerceIn(
                    AutoDepthWallpaperState.MIN_CLOCK_SCALE,
                    AutoDepthWallpaperState.MAX_CLOCK_SCALE
                ) * 50f).roundToInt() / 50f)
                autoDepthRepo.updateLiveDraft { it.copy(clockScale = snapped) }
            }
        }
        card.sliderAutoDepthClockOffsetY.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingAutoDepthUi) {
                val snapped = ((value.coerceIn(
                    AutoDepthWallpaperState.MIN_CLOCK_OFFSET_Y,
                    AutoDepthWallpaperState.MAX_CLOCK_OFFSET_Y
                ) * 100f).roundToInt() / 100f)
                autoDepthRepo.updateLiveDraft { it.copy(clockOffsetY = snapped) }
            }
        }

        syncAutoDepthUi(autoDepthRepo.livePreviewState.value)
        syncAutoDepthProcessingUi(autoDepthRepo.processingState.value)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    autoDepthRepo.livePreviewState.collect { st ->
                        syncAutoDepthUi(st)
                        refreshAutoDepthPreviewIfActive(st)
                    }
                }
                launch {
                    autoDepthRepo.processingState.collect { proc ->
                        syncAutoDepthProcessingUi(proc)
                    }
                }
                launch {
                    autoDepthRepo.lastNotice.collect { notice ->
                        if (!notice.isNullOrBlank()) {
                            Toast.makeText(
                                this@LauncherSettingsDetailActivity,
                                notice,
                                Toast.LENGTH_SHORT
                            ).show()
                            autoDepthRepo.consumeNotice()
                        }
                    }
                }
            }
        }
    }

    private fun syncAutoDepthProcessingUi(proc: AutoDepthProcessingState) {
        val card = binding.autoDepthCardInclude
        card.autoDepthProgressRow.visibility = if (proc.isProcessing) View.VISIBLE else View.GONE
        card.tvAutoDepthProgress.text = proc.message.orEmpty()
        card.btnAutoDepthPickPhoto.isEnabled = !proc.isProcessing
    }

    private fun syncAutoDepthUi(state: AutoDepthWallpaperState) {
        val card = binding.autoDepthCardInclude
        val safe = state.clamped()
        isSyncingAutoDepthUi = true
        card.switchAutoDepthEnabled.isEnabled = safe.hasSubject
        card.switchAutoDepthEnabled.isChecked = safe.depthEnabled && safe.hasSubject
        card.switchAutoDepthTargetLock.isChecked = safe.applyToLockScreen
        card.switchAutoDepthTargetHome.isChecked = safe.applyToHomeScreen
        card.switchAutoDepthParallax.isChecked = safe.parallaxEnabled
        card.btnAutoDepthRemoveDepth.isEnabled = safe.hasSubject && safe.depthEnabled
        card.btnAutoDepthRevertNormal.isEnabled = !safe.wallpaperId.isNullOrBlank()

        card.tvAutoDepthStatus.setText(
            when {
                safe.wallpaperId.isNullOrBlank() -> R.string.auto_depth_status_none
                safe.hasSubject && safe.depthEnabled -> R.string.auto_depth_status_ready
                else -> R.string.auto_depth_status_normal
            }
        )

        val snappedScale = ((safe.clockScale * 50f).roundToInt() / 50f)
            .coerceIn(AutoDepthWallpaperState.MIN_CLOCK_SCALE, AutoDepthWallpaperState.MAX_CLOCK_SCALE)
        val snappedOffY = ((safe.clockOffsetY * 100f).roundToInt() / 100f)
            .coerceIn(AutoDepthWallpaperState.MIN_CLOCK_OFFSET_Y, AutoDepthWallpaperState.MAX_CLOCK_OFFSET_Y)
        card.sliderAutoDepthClockScale.value = snappedScale
        card.sliderAutoDepthClockOffsetY.value = snappedOffY
        card.labelAutoDepthClockScale.text =
            "${getString(R.string.auto_depth_clock_scale_label)}: ${(snappedScale * 100f).roundToInt()}%"
        card.labelAutoDepthClockOffsetY.text =
            "${getString(R.string.auto_depth_clock_offset_y_label)}: ${(snappedOffY * 100f).roundToInt()}%"

        if (!safe.wallpaperId.isNullOrBlank()) {
            val density = resources.displayMetrics.density
            val frameH = binding.depthLivePreviewFrame.height.takeIf { it > 0 }?.toFloat() ?: (248f * density)
            binding.depthPreviewClockMiddle.scaleX = snappedScale
            binding.depthPreviewClockMiddle.scaleY = snappedScale
            binding.depthPreviewMiddleClockContainer.translationY = snappedOffY * frameH
        }
        isSyncingAutoDepthUi = false
    }

    private fun refreshAutoDepthPreviewIfActive(state: AutoDepthWallpaperState) {
        val wpId = state.wallpaperId
        if (wpId.isNullOrBlank()) {
            refreshDepthPreviewLayers()
            return
        }
        val showSubject = state.depthEnabled && state.hasSubject
        val density = resources.displayMetrics.density
        lifecycleScope.launch(Dispatchers.IO) {
            val cached = autoDepthRepo.loadCachedBitmaps(wpId)
            withContext(Dispatchers.Main) {
                if (autoDepthRepo.livePreviewState.value.wallpaperId != wpId) return@withContext
                if (cached?.original != null) {
                    binding.depthPreviewLayerBg.setImageBitmap(cached.original)
                    binding.depthPreviewLayerBg.elevation = LockDepthGeometryMath.Z_WALLPAPER_BACKGROUND_DP * density
                    binding.depthPreviewMiddleClockContainer.elevation =
                        LockDepthGeometryMath.Z_MINUTE_CLOCK_OR_COMBINED_DP * density
                    binding.depthPreviewLayerSubject.elevation =
                        if (showSubject) LockDepthGeometryMath.Z_FOREGROUND_SUBJECT_DP * density
                        else LockDepthGeometryMath.Z_SUBJECT_DISABLED_BELOW_CLOCK_DP * density
                    if (showSubject && cached.subject != null) {
                        binding.depthPreviewLayerSubject.scaleType = ImageView.ScaleType.CENTER_CROP
                        binding.depthPreviewLayerSubject.setImageBitmap(cached.subject)
                        binding.depthPreviewLayerSubject.visibility = View.VISIBLE
                    } else {
                        binding.depthPreviewLayerSubject.setImageDrawable(null)
                        binding.depthPreviewLayerSubject.visibility = View.GONE
                    }
                    val frameH = binding.depthLivePreviewFrame.height.takeIf { it > 0 }?.toFloat() ?: (248f * density)
                    binding.depthPreviewClockMiddle.scaleX = state.clockScale
                    binding.depthPreviewClockMiddle.scaleY = state.clockScale
                    binding.depthPreviewMiddleClockContainer.translationY = state.clockOffsetY * frameH
                }
            }
        }
    }

    private fun setupDepthWallpaperControls() {
        val density = resources.displayMetrics.density
        binding.depthLivePreviewFrame.background = GradientDrawable().apply {
            cornerRadius = 18f * density
            setStroke((1.5f * density).toInt().coerceAtLeast(1), 0x66FFFFFF)
            setColor(0xFF0A1020.toInt())
        }

        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchLockNotifOverlapClock)

        binding.chipGroupDepthMode.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isSyncingDepthUi) return@setOnCheckedStateChangeListener
            val chosen = if (checkedIds.firstOrNull() == R.id.chipDepthMode4Layer) {
                DepthLayerMode.FOUR_LAYER
            } else {
                DepthLayerMode.THREE_LAYER
            }
            prefs.updateDepthWallpaperConfig { it.copy(mode = chosen) }
        }

        binding.btnPickSubjectCutout.setOnClickListener {
            subjectPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        binding.btnClearSubjectCutout.setOnClickListener {
            DepthWallpaperComposer.clearCachedSubjectCutout(this)
            prefs.updateDepthWallpaperConfig { it.copy(subjectUri = null) }
            refreshDepthPreviewLayers()
            Toast.makeText(this, R.string.settings_subject_cleared, Toast.LENGTH_SHORT).show()
        }

        binding.btnResetSubjectFit.setOnClickListener {
            prefs.updateDepthWallpaperConfig {
                it.copy(
                    subjectScale = 1.0f,
                    subjectRotationDeg = 0f,
                    subjectOffsetXFraction = 0f,
                    subjectOffsetYFraction = 0f
                )
            }
        }

        binding.sliderSubjectScale.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingDepthUi) {
                val snapped = ((value.coerceIn(
                    DepthWallpaperConfig.MIN_SUBJECT_SCALE,
                    DepthWallpaperConfig.MAX_SUBJECT_SCALE
                ) * 20f).roundToInt() / 20f)
                prefs.updateDepthWallpaperConfig { it.copy(subjectScale = snapped) }
            }
        }

        binding.sliderSubjectAngle.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingDepthUi) {
                val snapped = value.roundToInt().toFloat().coerceIn(
                    DepthWallpaperConfig.MIN_SUBJECT_ROTATION_DEG,
                    DepthWallpaperConfig.MAX_SUBJECT_ROTATION_DEG
                )
                prefs.updateDepthWallpaperConfig { it.copy(subjectRotationDeg = snapped) }
            }
        }

        binding.sliderSubjectOffsetX.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingDepthUi) {
                val snapped = ((value.coerceIn(
                    DepthWallpaperConfig.MIN_SUBJECT_OFFSET_FRAC,
                    DepthWallpaperConfig.MAX_SUBJECT_OFFSET_FRAC
                ) * 50f).roundToInt() / 50f)
                prefs.updateDepthWallpaperConfig { it.copy(subjectOffsetXFraction = snapped) }
            }
        }

        binding.sliderSubjectOffsetY.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingDepthUi) {
                val snapped = ((value.coerceIn(
                    DepthWallpaperConfig.MIN_SUBJECT_OFFSET_FRAC,
                    DepthWallpaperConfig.MAX_SUBJECT_OFFSET_FRAC
                ) * 50f).roundToInt() / 50f)
                prefs.updateDepthWallpaperConfig { it.copy(subjectOffsetYFraction = snapped) }
            }
        }

        binding.sliderSettingsHourScale.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingDepthUi) {
                val snapped = ((value.coerceIn(
                    LockScreenCollectionPreset.MIN_HOUR_SCALE,
                    LockScreenCollectionPreset.MAX_HOUR_SCALE
                ) * 20f).roundToInt() / 20f)
                val active = prefs.getActiveLockCollection()
                prefs.updateLockCollectionPreset(active.copy(hourScale = snapped))
            }
        }

        binding.sliderSettingsMinuteScale.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingDepthUi) {
                val snapped = ((value.coerceIn(
                    LockScreenCollectionPreset.MIN_MINUTE_SCALE,
                    LockScreenCollectionPreset.MAX_MINUTE_SCALE
                ) * 20f).roundToInt() / 20f)
                val active = prefs.getActiveLockCollection()
                prefs.updateLockCollectionPreset(active.copy(minuteScale = snapped))
            }
        }

        binding.switchLockNotifOverlapClock.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingDepthUi) {
                prefs.updateDepthWallpaperConfig { it.copy(allowNotificationOverlapClock = isChecked) }
            }
        }

        binding.sliderLockUpperBudget.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingDepthUi) {
                val snapped = ((value.coerceIn(
                    DepthWallpaperConfig.MIN_UPPER_CUSTOMIZATION_BUDGET,
                    DepthWallpaperConfig.MAX_UPPER_CUSTOMIZATION_BUDGET
                ) * 20f).roundToInt() / 20f)
                prefs.updateDepthWallpaperConfig {
                    it.copy(upperCustomizationBudgetFraction = snapped)
                }
            }
        }

        syncDepthUi(
            depthConfig = prefs.depthWallpaperConfig.value,
            activePreset = prefs.getActiveLockCollection(),
            clockSubjectDepthEnabled = prefs.layoutConfig.value.clockSubjectDepthEnabled
        )
        refreshDepthPreviewLayers()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        prefs.depthWallpaperConfig,
                        prefs.lockCollections,
                        prefs.activeLockCollectionId,
                        prefs.layoutConfig
                    ) { depthCfg, _, _, layoutCfg ->
                        Triple(depthCfg, prefs.getActiveLockCollection(), layoutCfg.clockSubjectDepthEnabled)
                    }.collect { (depthCfg, activePreset, depthEnabled) ->
                        syncDepthUi(depthCfg, activePreset, depthEnabled)
                    }
                }
                launch {
                    combine(
                        prefs.wallpaperPreset,
                        prefs.customWallpaperUri,
                        prefs.activeGeneratedWallpaperId,
                        prefs.depthWallpaperConfig
                    ) { preset, customUri, activeAiId, depthCfg ->
                        listOf(preset.key, customUri.orEmpty(), activeAiId.orEmpty(), depthCfg.subjectUri.orEmpty())
                    }.collect {
                        refreshDepthPreviewLayers()
                    }
                }
            }
        }
    }

    private fun syncDepthUi(
        depthConfig: DepthWallpaperConfig,
        activePreset: LockScreenCollectionPreset,
        clockSubjectDepthEnabled: Boolean
    ) {
        val safeDepth = depthConfig.clamped()
        val safePreset = activePreset.clampedSplitClock()
        isSyncingDepthUi = true

        val isFourLayer = safeDepth.mode == DepthLayerMode.FOUR_LAYER
        binding.chipGroupDepthMode.check(
            if (isFourLayer) R.id.chipDepthMode4Layer else R.id.chipDepthMode3Layer
        )
        binding.tvDepthLayerOrderSummary.setText(
            if (isFourLayer) R.string.settings_depth_mode_summary_4
            else R.string.settings_depth_mode_summary_3
        )
        binding.settingsSplitClockControlsContainer.visibility =
            if (isFourLayer) View.VISIBLE else View.GONE

        binding.btnClearSubjectCutout.isEnabled = !safeDepth.subjectUri.isNullOrBlank()

        val snappedScale = ((safeDepth.subjectScale * 20f).roundToInt() / 20f)
            .coerceIn(DepthWallpaperConfig.MIN_SUBJECT_SCALE, DepthWallpaperConfig.MAX_SUBJECT_SCALE)
        val snappedAngle = safeDepth.subjectRotationDeg.roundToInt().toFloat()
            .coerceIn(DepthWallpaperConfig.MIN_SUBJECT_ROTATION_DEG, DepthWallpaperConfig.MAX_SUBJECT_ROTATION_DEG)
        val snappedOffX = ((safeDepth.subjectOffsetXFraction * 50f).roundToInt() / 50f)
            .coerceIn(DepthWallpaperConfig.MIN_SUBJECT_OFFSET_FRAC, DepthWallpaperConfig.MAX_SUBJECT_OFFSET_FRAC)
        val snappedOffY = ((safeDepth.subjectOffsetYFraction * 50f).roundToInt() / 50f)
            .coerceIn(DepthWallpaperConfig.MIN_SUBJECT_OFFSET_FRAC, DepthWallpaperConfig.MAX_SUBJECT_OFFSET_FRAC)
        val snappedHour = ((safePreset.hourScale * 20f).roundToInt() / 20f)
            .coerceIn(LockScreenCollectionPreset.MIN_HOUR_SCALE, LockScreenCollectionPreset.MAX_HOUR_SCALE)
        val snappedMinute = ((safePreset.minuteScale * 20f).roundToInt() / 20f)
            .coerceIn(LockScreenCollectionPreset.MIN_MINUTE_SCALE, LockScreenCollectionPreset.MAX_MINUTE_SCALE)
        val snappedBudget = ((safeDepth.upperCustomizationBudgetFraction * 20f).roundToInt() / 20f)
            .coerceIn(
                DepthWallpaperConfig.MIN_UPPER_CUSTOMIZATION_BUDGET,
                DepthWallpaperConfig.MAX_UPPER_CUSTOMIZATION_BUDGET
            )

        binding.sliderSubjectScale.value = snappedScale
        binding.sliderSubjectAngle.value = snappedAngle
        binding.sliderSubjectOffsetX.value = snappedOffX
        binding.sliderSubjectOffsetY.value = snappedOffY
        binding.sliderSettingsHourScale.value = snappedHour
        binding.sliderSettingsMinuteScale.value = snappedMinute
        binding.switchLockNotifOverlapClock.isChecked = safeDepth.allowNotificationOverlapClock
        binding.sliderLockUpperBudget.value = snappedBudget

        binding.labelSubjectScale.text =
            "${getString(R.string.settings_subject_scale)}: ${(snappedScale * 100f).roundToInt()}%"
        binding.labelSubjectAngle.text =
            "${getString(R.string.settings_subject_angle)}: ${snappedAngle.roundToInt()}°"
        binding.labelSubjectOffsetX.text =
            "${getString(R.string.settings_subject_offset_x)}: ${(snappedOffX * 100f).roundToInt()}%"
        binding.labelSubjectOffsetY.text =
            "${getString(R.string.settings_subject_offset_y)}: ${(snappedOffY * 100f).roundToInt()}%"
        binding.labelSettingsHourScale.text =
            "${getString(R.string.lock_hour_size_label)}: ${(snappedHour * 100f).roundToInt()}%"
        binding.labelSettingsMinuteScale.text =
            "${getString(R.string.lock_minute_size_label)}: ${(snappedMinute * 100f).roundToInt()}%"
        binding.labelLockUpperBudget.text =
            "${getString(R.string.settings_upper_budget)}: ${(snappedBudget * 100f).roundToInt()}%"

        applyDepthPreviewVisuals(safeDepth, safePreset, clockSubjectDepthEnabled)
        isSyncingDepthUi = false
    }

    private fun applyDepthPreviewVisuals(
        depthConfig: DepthWallpaperConfig,
        activePreset: LockScreenCollectionPreset,
        clockSubjectDepthEnabled: Boolean
    ) {
        val density = resources.displayMetrics.density
        val isFourLayer = depthConfig.mode == DepthLayerMode.FOUR_LAYER

        binding.depthPreviewLayerBg.elevation = LockDepthGeometryMath.Z_WALLPAPER_BACKGROUND_DP * density
        binding.depthPreviewMiddleClockContainer.elevation =
            LockDepthGeometryMath.Z_MINUTE_CLOCK_OR_COMBINED_DP * density
        // Strict Depth Honesty: Minute/Middle remains beneath Subject regardless of scale
        val subjectZ = if (clockSubjectDepthEnabled) {
            LockDepthGeometryMath.Z_FOREGROUND_SUBJECT_DP
        } else {
            LockDepthGeometryMath.Z_SUBJECT_DISABLED_BELOW_CLOCK_DP
        }
        binding.depthPreviewLayerSubject.elevation = subjectZ * density
        binding.depthPreviewClockHourTop.elevation = LockDepthGeometryMath.Z_HOUR_CLOCK_TOP_DP * density

        if (isFourLayer) {
            binding.depthPreviewClockHourTop.visibility = View.VISIBLE
            binding.depthPreviewClockHourTop.text = "06"
            binding.depthPreviewClockHourTop.scaleX = activePreset.hourScale
            binding.depthPreviewClockHourTop.scaleY = activePreset.hourScale

            binding.depthPreviewClockMiddle.text = "45"
            binding.depthPreviewClockMiddle.scaleX = activePreset.minuteScale
            binding.depthPreviewClockMiddle.scaleY = activePreset.minuteScale
            binding.depthPreviewMiddleClockContainer.translationY = 44f * density
        } else {
            binding.depthPreviewClockHourTop.visibility = View.GONE
            binding.depthPreviewClockMiddle.text = "06:45"
            binding.depthPreviewClockMiddle.scaleX = activePreset.clockScale
            binding.depthPreviewClockMiddle.scaleY = activePreset.clockScale
            binding.depthPreviewMiddleClockContainer.translationY = 0f
        }

        val frameW = binding.depthLivePreviewFrame.width.takeIf { it > 0 }?.toFloat() ?: (148f * density)
        val frameH = binding.depthLivePreviewFrame.height.takeIf { it > 0 }?.toFloat() ?: (248f * density)
        binding.depthPreviewLayerSubject.apply {
            scaleX = depthConfig.subjectScale
            scaleY = depthConfig.subjectScale
            rotation = depthConfig.subjectRotationDeg
            translationX = depthConfig.subjectOffsetXFraction * frameW
            translationY = depthConfig.subjectOffsetYFraction * frameH
        }
    }

    private fun refreshDepthPreviewLayers() {
        val autoDepth = autoDepthRepo.livePreviewState.value
        if (!autoDepth.wallpaperId.isNullOrBlank()) {
            refreshAutoDepthPreviewIfActive(autoDepth)
            return
        }
        val preset = prefs.wallpaperPreset.value
        val customUri = prefs.customWallpaperUri.value
        val activeAiId = prefs.activeGeneratedWallpaperId.value
        val activeAiItem = activeAiId?.let { id ->
            prefs.generatedWallpaperHistory.value.firstOrNull { it.id == id }
        }
        val depthCfg = prefs.depthWallpaperConfig.value.clamped()

        lifecycleScope.launch(Dispatchers.IO) {
            val bgBmp = when {
                activeAiItem != null -> DepthWallpaperComposer.loadBitmap(activeAiItem.backgroundPath)
                customUri != null -> DepthWallpaperComposer.decodeSampledBitmapFromUri(
                    this@LauncherSettingsDetailActivity,
                    customUri,
                    maxDim = 720
                )
                preset == WallpaperPreset.AURORA_PRISM ->
                    BitmapFactory.decodeResource(resources, R.drawable.img_test_floral_wallpaper_1797822130052)
                preset != WallpaperPreset.SYSTEM_LIVE ->
                    WallpaperRenderer.generatePresetBitmap(preset, 300, 500)
                else -> WallpaperRenderer.generatePresetBitmap(WallpaperPreset.BLUE_SILK_WAVE, 300, 500)
            }
            val customSubject = DepthWallpaperComposer.loadSubjectBitmap(
                this@LauncherSettingsDetailActivity,
                depthCfg.subjectUri
            )
            val fgBmp = when {
                customSubject != null -> customSubject
                activeAiItem != null -> DepthWallpaperComposer.loadBitmap(activeAiItem.foregroundPath)
                customUri != null && bgBmp != null ->
                    DepthWallpaperComposer.composeDepthPair(bgBmp).foregroundSubject
                preset != WallpaperPreset.SYSTEM_LIVE && preset != WallpaperPreset.AURORA_PRISM ->
                    WallpaperRenderer.generateLayeredPreset(preset, 300, 500).foreLayer
                else -> null
            }

            withContext(Dispatchers.Main) {
                binding.depthPreviewLayerBg.setImageBitmap(bgBmp)
                if (fgBmp != null) {
                    binding.depthPreviewLayerSubject.setImageBitmap(fgBmp)
                    binding.depthPreviewLayerSubject.scaleType = if (customSubject != null) {
                        ImageView.ScaleType.FIT_CENTER
                    } else {
                        ImageView.ScaleType.CENTER_CROP
                    }
                } else {
                    binding.depthPreviewLayerSubject.setImageDrawable(null)
                }
                applyDepthPreviewVisuals(
                    depthConfig = prefs.depthWallpaperConfig.value.clamped(),
                    activePreset = prefs.getActiveLockCollection(),
                    clockSubjectDepthEnabled = prefs.layoutConfig.value.clockSubjectDepthEnabled
                )
            }
        }
    }

    private fun updatePreviewClockElevation(clockSubjectDepthEnabled: Boolean) {
        val density = resources.displayMetrics.density
        binding.aiPreviewLayerFg.elevation = if (clockSubjectDepthEnabled) 4f * density else 1f * density
        applyDepthPreviewVisuals(
            depthConfig = prefs.depthWallpaperConfig.value.clamped(),
            activePreset = prefs.getActiveLockCollection(),
            clockSubjectDepthEnabled = clockSubjectDepthEnabled
        )
    }

    private fun selectedAiStyleTag(): String {
        return when (binding.chipGroupAiStyle.checkedChipId) {
            R.id.chipStyleNature -> getString(R.string.ai_wp_style_nature)
            R.id.chipStyleCosmic -> getString(R.string.ai_wp_style_cosmic)
            R.id.chipStyleAbstract -> getString(R.string.ai_wp_style_abstract)
            R.id.chipStyleDarkLuxury -> getString(R.string.ai_wp_style_dark_luxury)
            R.id.chipStyleMoodyArt -> getString(R.string.ai_wp_style_moody_art)
            else -> getString(R.string.ai_wp_style_minimalist)
        }
    }

    private fun setupAiWallpaperStudio() {
        binding.aiDepthPreviewFrame.background = GradientDrawable().apply {
            cornerRadius = 18f * resources.displayMetrics.density
            setStroke((1.5f * resources.displayMetrics.density).toInt(), 0x66FFFFFF)
            setColor(0xFF0A1020.toInt())
        }

        binding.btnGenerateAiWallpaper.setOnClickListener {
            val prompt = binding.inputAiWallpaperPrompt.text?.toString()?.trim().orEmpty()
            val styleTag = selectedAiStyleTag()
            if (prompt.isEmpty() && binding.chipGroupAiStyle.checkedChipId == View.NO_ID) {
                Toast.makeText(this, R.string.ai_wp_prompt_required, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            studioViewModel.generateWallpaper(prompt, styleTag)
        }

        binding.btnSetAiActive.setOnClickListener {
            val applied = studioViewModel.applyCurrentAsActiveDepthWallpaper()
            if (applied != null) {
                buildWallpaperPresetCards()
                Toast.makeText(this, R.string.settings_wallpaper_applied, Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnSaveAiPreset.setOnClickListener {
            val saved = studioViewModel.saveCurrentToHistory(setActive = false)
            if (saved != null) {
                Toast.makeText(this, R.string.ai_wp_saved_toast, Toast.LENGTH_SHORT).show()
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    studioViewModel.uiState.collect { state ->
                        when (state) {
                            is WallpaperGenUiState.Idle -> {
                                binding.aiLoadingContainer.visibility = View.GONE
                                binding.aiErrorText.visibility = View.GONE
                                binding.aiPreviewContainer.visibility = View.GONE
                                binding.btnGenerateAiWallpaper.isEnabled = true
                            }
                            is WallpaperGenUiState.Loading -> {
                                binding.aiLoadingContainer.visibility = View.VISIBLE
                                binding.aiErrorText.visibility = View.GONE
                                binding.aiPreviewContainer.visibility = View.GONE
                                binding.btnGenerateAiWallpaper.isEnabled = false
                            }
                            is WallpaperGenUiState.Success -> {
                                binding.aiLoadingContainer.visibility = View.GONE
                                binding.aiErrorText.visibility = View.GONE
                                binding.aiPreviewContainer.visibility = View.VISIBLE
                                binding.btnGenerateAiWallpaper.isEnabled = true
                                binding.aiPreviewLayerBg.setImageBitmap(state.backgroundBitmap)
                                binding.aiPreviewLayerFg.setImageBitmap(state.foregroundBitmap)
                            }
                            is WallpaperGenUiState.Error -> {
                                binding.aiLoadingContainer.visibility = View.GONE
                                binding.aiErrorText.visibility = View.VISIBLE
                                binding.aiErrorText.text = state.message
                                binding.aiPreviewContainer.visibility = View.GONE
                                binding.btnGenerateAiWallpaper.isEnabled = true
                            }
                        }
                    }
                }

                launch {
                    combine(
                        studioViewModel.history,
                        studioViewModel.activeWallpaperId
                    ) { items, activeId -> items to activeId }
                        .collect { (items, activeId) ->
                            buildAiHistoryCards(items, activeId)
                            buildWallpaperPresetCards()
                        }
                }
            }
        }
    }

    private fun buildAiHistoryCards(items: List<GeneratedWallpaperItem>, activeId: String?) {
        val row = binding.aiHistoryRow
        row.removeAllViews()
        if (items.isEmpty()) {
            binding.textAiHistoryEmpty.visibility = View.VISIBLE
            binding.aiHistoryScroll.visibility = View.GONE
            return
        }
        binding.textAiHistoryEmpty.visibility = View.GONE
        binding.aiHistoryScroll.visibility = View.VISIBLE

        val density = resources.displayMetrics.density
        val cardW = (84 * density).toInt()
        val cardH = (128 * density).toInt()
        val marginEnd = (10 * density).toInt()

        items.forEach { item ->
            val isSelected = item.id == activeId
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(cardW, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    this.marginEnd = marginEnd
                }
            }

            val cardFrame = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(cardW, cardH)
                background = GradientDrawable().apply {
                    cornerRadius = 16 * density
                    setStroke(
                        ((if (isSelected) 2.5f else 1f) * density).toInt(),
                        if (isSelected) 0xFF7CE8FF.toInt() else 0x55FFFFFF
                    )
                }
                setPadding((3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt())
                setOnClickListener {
                    studioViewModel.applySavedWallpaper(item)
                    Toast.makeText(
                        this@LauncherSettingsDetailActivity,
                        R.string.settings_wallpaper_applied,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

            val thumb = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = item.prompt
                DepthWallpaperComposer.loadBitmap(item.backgroundPath)?.let { setImageBitmap(it) }
            }

            val deleteBtn = ImageView(this).apply {
                val btnSize = (32 * density).toInt()
                layoutParams = FrameLayout.LayoutParams(btnSize, btnSize, Gravity.TOP or Gravity.END).apply {
                    topMargin = (3 * density).toInt()
                    setMarginEnd((3 * density).toInt())
                }
                setPadding((7 * density).toInt(), (7 * density).toInt(), (7 * density).toInt(), (7 * density).toInt())
                setImageResource(R.drawable.ic_close)
                setColorFilter(0xFFFFFFFF.toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xAA0B1020.toInt())
                }
                contentDescription = getString(R.string.ai_wp_delete_cd)
                setOnClickListener {
                    studioViewModel.deleteSavedWallpaper(item)
                }
            }

            val label = TextView(this).apply {
                text = item.styleTag.ifBlank { "AI Depth" }
                textSize = 11f
                maxLines = 1
                gravity = Gravity.CENTER
                setTextColor(if (isSelected) 0xFF7CE8FF.toInt() else 0xFFB2C0DB.toInt())
                setPadding(0, (6 * density).toInt(), 0, 0)
            }

            cardFrame.addView(thumb)
            cardFrame.addView(deleteBtn)
            container.addView(cardFrame)
            container.addView(label)
            row.addView(container)
        }
    }

    private fun buildWallpaperPresetCards() {
        val row = binding.wallpaperPresetRow
        row.removeAllViews()
        val density = resources.displayMetrics.density
        val cardW = (84 * density).toInt()
        val cardH = (128 * density).toInt()
        val marginEnd = (10 * density).toInt()
        val selectedPreset = prefs.wallpaperPreset.value
        val hasCustom = prefs.customWallpaperUri.value != null
        val hasAiActive = prefs.activeGeneratedWallpaperId.value != null

        WallpaperPreset.entries.forEach { preset ->
            val isSelected = !hasCustom && !hasAiActive && preset == selectedPreset
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(cardW, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    this.marginEnd = marginEnd
                }
                setOnClickListener {
                    prefs.setWallpaperPreset(preset)
                    buildWallpaperPresetCards()
                    Toast.makeText(
                        this@LauncherSettingsDetailActivity,
                        R.string.settings_wallpaper_applied,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

            val preview = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(cardW, cardH)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setPadding(
                    (3 * density).toInt(),
                    (3 * density).toInt(),
                    (3 * density).toInt(),
                    (3 * density).toInt()
                )
                background = GradientDrawable().apply {
                    cornerRadius = 16 * density
                    setStroke(
                        ((if (isSelected) 2.5f else 1f) * density).toInt(),
                        if (isSelected) 0xFF7CE8FF.toInt() else 0x55FFFFFF
                    )
                }
                if (preset == WallpaperPreset.SYSTEM_LIVE) {
                    setImageResource(R.drawable.ic_wallpaper)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                } else {
                    setImageBitmap(WallpaperRenderer.generatePresetBitmap(preset, 180, 320))
                }
                contentDescription = getString(preset.labelRes)
            }

            val label = TextView(this).apply {
                text = getString(preset.labelRes)
                textSize = 11f
                maxLines = 1
                gravity = Gravity.CENTER
                setTextColor(if (isSelected) 0xFF7CE8FF.toInt() else 0xFFB2C0DB.toInt())
                setPadding(0, (6 * density).toInt(), 0, 0)
            }

            container.addView(preview)
            container.addView(label)
            row.addView(container)
        }
    }

    private fun applyCurrentWallpaperToSystem() {
        val customUri = prefs.customWallpaperUri.value
        val activeAiId = prefs.activeGeneratedWallpaperId.value
        val activeAiItem = activeAiId?.let { id ->
            prefs.generatedWallpaperHistory.value.firstOrNull { it.id == id }
        }
        val preset = prefs.wallpaperPreset.value
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val bmp = when {
                    activeAiItem != null -> DepthWallpaperComposer.loadBitmap(activeAiItem.backgroundPath)
                    customUri != null -> contentResolver.openInputStream(Uri.parse(customUri))?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                    preset != WallpaperPreset.SYSTEM_LIVE -> WallpaperRenderer.generatePresetBitmap(preset, 1080, 2400)
                    else -> null
                }
                if (bmp != null) {
                    WallpaperManager.getInstance(this@LauncherSettingsDetailActivity).setBitmap(bmp)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            this@LauncherSettingsDetailActivity,
                            R.string.settings_wallpaper_applied,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@LauncherSettingsDetailActivity,
                        e.localizedMessage ?: "Unable to set wallpaper",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun setupPopupSection(initial: PopupWindowConfig) {
        syncLaunchModeUi(initial.defaultLaunchMode)
        binding.valuePopupSizePreset.setText(initial.defaultSizePreset.labelRes)
        binding.valuePopupAnchorCorner.setText(initial.defaultAnchorCorner.labelRes)
        binding.valueHeavyGuardMode.setText(initial.heavyAppProtectionMode.labelRes)
        binding.valuePopupFallbackPolicy.setText(initial.fallbackPolicy.labelRes)
        updatePopupOverlayPermissionUi()
        updatePopupExceptionsCount()

        binding.chipGroupQuickLaunchMode.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isSyncingLaunchModeUi) return@setOnCheckedStateChangeListener
            val chosen = when (checkedIds.firstOrNull()) {
                R.id.chipQuickModePopup -> LaunchMode.POPUP
                R.id.chipQuickModeSplit -> LaunchMode.SPLIT
                else -> LaunchMode.FULLSCREEN
            }
            applyDefaultLaunchMode(chosen)
        }

        binding.rowDefaultLaunchMode.setOnClickListener {
            showEnumPickerDialog(
                titleRes = R.string.settings_default_launch_mode,
                options = LaunchMode.entries.toTypedArray(),
                current = prefs.popupConfig.value.defaultLaunchMode,
                labelSelector = { getString(it.labelRes) }
            ) { chosen ->
                applyDefaultLaunchMode(chosen)
            }
        }

        binding.rowPopupSizePreset.setOnClickListener {
            showEnumPickerDialog(
                titleRes = R.string.settings_popup_size_preset,
                options = PopupSizePreset.entries.toTypedArray(),
                current = prefs.popupConfig.value.defaultSizePreset,
                labelSelector = { getString(it.labelRes) }
            ) { chosen ->
                prefs.updatePopupConfig { it.copy(defaultSizePreset = chosen) }
                binding.valuePopupSizePreset.setText(chosen.labelRes)
            }
        }

        binding.rowPopupAnchorCorner.setOnClickListener {
            showEnumPickerDialog(
                titleRes = R.string.settings_popup_anchor_corner,
                options = PopupAnchorCorner.entries.toTypedArray(),
                current = prefs.popupConfig.value.defaultAnchorCorner,
                labelSelector = { getString(it.labelRes) }
            ) { chosen ->
                prefs.updatePopupConfig { it.copy(defaultAnchorCorner = chosen) }
                binding.valuePopupAnchorCorner.setText(chosen.labelRes)
            }
        }

        binding.rowHeavyGuardMode.setOnClickListener {
            showEnumPickerDialog(
                titleRes = R.string.settings_heavy_guard_mode,
                options = HeavyAppProtectionMode.entries.toTypedArray(),
                current = prefs.popupConfig.value.heavyAppProtectionMode,
                labelSelector = { getString(it.labelRes) }
            ) { chosen ->
                prefs.updatePopupConfig { it.copy(heavyAppProtectionMode = chosen) }
                binding.valueHeavyGuardMode.setText(chosen.labelRes)
            }
        }

        binding.rowPopupFallbackPolicy.setOnClickListener {
            showEnumPickerDialog(
                titleRes = R.string.settings_popup_fallback_policy,
                options = PopupFallbackPolicy.entries.toTypedArray(),
                current = prefs.popupConfig.value.fallbackPolicy,
                labelSelector = { getString(it.labelRes) }
            ) { chosen ->
                prefs.updatePopupConfig { it.copy(fallbackPolicy = chosen) }
                binding.valuePopupFallbackPolicy.setText(chosen.labelRes)
            }
        }

        binding.rowPopupOverlayPermission.setOnClickListener {
            if (!com.example.data.PopupLaunchEngine.openOverlayPermissionSettings(this)) {
                Toast.makeText(this, R.string.external_overlay_settings_unavailable, Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnManagePopupExceptions.setOnClickListener {
            showPopupExceptionsDialog()
        }
    }

    private fun updatePopupOverlayPermissionUi() {
        val granted = com.example.data.PopupLaunchEngine.hasOverlayPermission(this)
        binding.valuePopupOverlayPermission.setText(
            if (granted) R.string.settings_popup_overlay_granted else R.string.settings_popup_overlay_missing
        )
    }

    private fun setupControlPanelBarSection(initial: ControlPanelBarConfig) {
        isCpBarGuideVisible = false
        binding.switchCpBarEnabled.isChecked = initial.enabled
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchCpBarEnabled)
        binding.switchCpBarEnabled.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateControlPanelBarConfig { it.copy(enabled = isChecked) }
            refreshCpBarControlsState(prefs.controlPanelBarConfig.value)
        }

        val checkedPlacementId = when (initial.placement) {
            ControlPanelBarPlacement.TOP_RIGHT -> R.id.chipCpBarPlaceTopRight
            ControlPanelBarPlacement.TOP_LEFT -> R.id.chipCpBarPlaceTopLeft
            ControlPanelBarPlacement.TOP_FULL -> R.id.chipCpBarPlaceTopFull
            ControlPanelBarPlacement.BOTTOM_HOME -> R.id.chipCpBarPlaceBottomHome
        }
        binding.chipGroupCpBarPlacement.check(checkedPlacementId)
        binding.chipGroupCpBarPlacement.setOnCheckedStateChangeListener { _, checkedIds ->
            val chosen = when (checkedIds.firstOrNull()) {
                R.id.chipCpBarPlaceTopLeft -> ControlPanelBarPlacement.TOP_LEFT
                R.id.chipCpBarPlaceTopFull -> ControlPanelBarPlacement.TOP_FULL
                R.id.chipCpBarPlaceBottomHome -> ControlPanelBarPlacement.BOTTOM_HOME
                else -> ControlPanelBarPlacement.TOP_RIGHT
            }
            prefs.updateControlPanelBarConfig { it.copy(placement = chosen) }
            refreshCpBarControlsState(prefs.controlPanelBarConfig.value)
        }

        val snappedThickness = ((initial.thicknessDp.coerceIn(6, 64) / 2f).roundToInt() * 2f).coerceIn(6f, 64f)
        val snappedLength = ((initial.lengthPercent.coerceIn(25, 100) / 5f).roundToInt() * 5f).coerceIn(25f, 100f)
        val snappedOpacity = ((initial.opacityPercent.coerceIn(0, 100) / 5f).roundToInt() * 5f).coerceIn(0f, 100f)

        binding.sliderCpBarThickness.value = snappedThickness
        binding.sliderCpBarLength.value = snappedLength
        binding.sliderCpBarOpacity.value = snappedOpacity

        val guideTouchListener: (Boolean) -> Unit = { tracking ->
            isCpBarGuideVisible = tracking
            refreshCpBarControlsState(prefs.controlPanelBarConfig.value)
        }
        binding.sliderCpBarThickness.setOnTrackingStateChangedListener(guideTouchListener)
        binding.sliderCpBarLength.setOnTrackingStateChangedListener(guideTouchListener)
        binding.sliderCpBarOpacity.setOnTrackingStateChangedListener(guideTouchListener)

        binding.sliderCpBarThickness.setOnValueChangedListener { value, fromUser ->
            if (fromUser) {
                val dp = value.roundToInt().coerceIn(6, 64)
                prefs.updateControlPanelBarConfig { it.copy(thicknessDp = dp) }
                refreshCpBarControlsState(prefs.controlPanelBarConfig.value)
            }
        }
        binding.sliderCpBarLength.setOnValueChangedListener { value, fromUser ->
            if (fromUser) {
                val pct = value.roundToInt().coerceIn(25, 100)
                prefs.updateControlPanelBarConfig { it.copy(lengthPercent = pct) }
                refreshCpBarControlsState(prefs.controlPanelBarConfig.value)
            }
        }
        binding.sliderCpBarOpacity.setOnValueChangedListener { value, fromUser ->
            if (fromUser) {
                val pct = value.roundToInt().coerceIn(0, 100)
                prefs.updateControlPanelBarConfig { it.copy(opacityPercent = pct) }
                refreshCpBarControlsState(prefs.controlPanelBarConfig.value)
            }
        }

        binding.switchCpBarOnLockScreen.isChecked = initial.openControlCenterOnLockScreen
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchCpBarOnLockScreen)
        binding.switchCpBarOnLockScreen.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateControlPanelBarConfig { it.copy(openControlCenterOnLockScreen = isChecked) }
            refreshCpBarControlsState(prefs.controlPanelBarConfig.value)
        }

        binding.switchShowStatusBar.isChecked = initial.showStatusBar
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchShowStatusBar)
        binding.switchShowStatusBar.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateControlPanelBarConfig { it.copy(showStatusBar = isChecked) }
            refreshCpBarControlsState(prefs.controlPanelBarConfig.value)
        }

        binding.switchLockScreenNotifications.isChecked = initial.showNotificationsOnLockScreen
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchLockScreenNotifications)
        binding.switchLockScreenNotifications.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateControlPanelBarConfig { it.copy(showNotificationsOnLockScreen = isChecked) }
            refreshCpBarControlsState(prefs.controlPanelBarConfig.value)
        }

        val notifStyleChipId = when (initial.notificationStyle) {
            NotificationDisplayStyle.STACKED_GLASS -> R.id.chipNotifStyleStacked
            NotificationDisplayStyle.COMPACT_PILL -> R.id.chipNotifStyleCompact
        }
        binding.chipGroupNotificationStyle.check(notifStyleChipId)
        binding.chipGroupNotificationStyle.setOnCheckedStateChangeListener { _, checkedIds ->
            val style = when (checkedIds.firstOrNull()) {
                R.id.chipNotifStyleCompact -> NotificationDisplayStyle.COMPACT_PILL
                else -> NotificationDisplayStyle.STACKED_GLASS
            }
            prefs.updateControlPanelBarConfig { it.copy(notificationStyle = style) }
            refreshCpBarControlsState(prefs.controlPanelBarConfig.value)
        }

        refreshCpBarControlsState(initial)
    }

    private fun refreshCpBarControlsState(cfg: ControlPanelBarConfig) {
        binding.labelCpBarThickness.text =
            "${getString(R.string.cp_bar_thickness)}: ${cfg.thicknessDp}dp"
        binding.labelCpBarLength.text =
            "${getString(R.string.cp_bar_length)}: ${cfg.lengthPercent}%"
        binding.labelCpBarOpacity.text =
            "${getString(R.string.cp_bar_opacity)}: ${cfg.opacityPercent}%"

        binding.chipGroupCpBarPlacement.isEnabled = cfg.enabled
        binding.chipCpBarPlaceTopRight.isEnabled = cfg.enabled
        binding.chipCpBarPlaceTopLeft.isEnabled = cfg.enabled
        binding.chipCpBarPlaceTopFull.isEnabled = cfg.enabled
        binding.chipCpBarPlaceBottomHome.isEnabled = cfg.enabled
        binding.sliderCpBarThickness.isEnabled = cfg.enabled
        binding.sliderCpBarLength.isEnabled = cfg.enabled
        binding.sliderCpBarOpacity.isEnabled = cfg.enabled
        binding.switchCpBarOnLockScreen.isEnabled = cfg.enabled
        binding.chipNotifStyleStacked.isEnabled = cfg.showNotificationsOnLockScreen
        binding.chipNotifStyleCompact.isEnabled = cfg.showNotificationsOnLockScreen

        val density = resources.displayMetrics.density
        val scaledHeightPx = ((cfg.thicknessDp * 0.55f).coerceIn(4f, 34f) * density).roundToInt()
        val maxSideSpanDp = when (cfg.placement) {
            ControlPanelBarPlacement.TOP_FULL -> 196f
            ControlPanelBarPlacement.BOTTOM_HOME -> 172f
            ControlPanelBarPlacement.TOP_RIGHT, ControlPanelBarPlacement.TOP_LEFT -> 84f
        }
        val scaledWidthPx = ((maxSideSpanDp * (cfg.lengthPercent / 100f)).coerceAtLeast(22f) * density).roundToInt()
        val targetGravity = when (cfg.placement) {
            ControlPanelBarPlacement.TOP_RIGHT -> Gravity.TOP or Gravity.END
            ControlPanelBarPlacement.TOP_LEFT -> Gravity.TOP or Gravity.START
            ControlPanelBarPlacement.TOP_FULL -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ControlPanelBarPlacement.BOTTOM_HOME -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }
        val marginV = (4f * density).roundToInt()

        listOf(binding.cpBarPreviewVisual, binding.cpBarPreviewGuideOutline).forEach { barView ->
            val lp = barView.layoutParams as FrameLayout.LayoutParams
            lp.width = scaledWidthPx
            lp.height = scaledHeightPx
            lp.gravity = targetGravity
            lp.topMargin = if (cfg.placement == ControlPanelBarPlacement.BOTTOM_HOME) 0 else marginV
            lp.bottomMargin = if (cfg.placement == ControlPanelBarPlacement.BOTTOM_HOME) marginV else 0
            barView.layoutParams = lp
        }

        binding.cpBarPreviewVisual.visibility = if (cfg.enabled) View.VISIBLE else View.INVISIBLE
        binding.cpBarPreviewVisual.alpha = (cfg.opacityPercent / 100f).coerceIn(0f, 1f)

        val showGuide = isCpBarGuideVisible && cfg.enabled
        binding.cpBarPreviewGuideOutline.visibility = if (showGuide) View.VISIBLE else View.GONE
        binding.textCpBarGuideBadge.visibility = if (showGuide) View.VISIBLE else View.GONE
    }

    private var isSyncingRecentsUi = false

    private fun setupRecentAppsSection(initial: RecentsConfig) {
        binding.cardRecentsLayoutVertically.setOnClickListener {
            prefs.updateRecentsConfig { it.copy(layoutMode = RecentsLayoutMode.VERTICALLY) }
            refreshRecentAppsSectionUi(prefs.recentsConfig.value)
        }
        binding.cardRecentsLayoutHorizontally.setOnClickListener {
            prefs.updateRecentsConfig { it.copy(layoutMode = RecentsLayoutMode.HORIZONTALLY) }
            refreshRecentAppsSectionUi(prefs.recentsConfig.value)
        }
        binding.cardRecentsLayoutStack.setOnClickListener {
            prefs.updateRecentsConfig { it.copy(layoutMode = RecentsLayoutMode.STACK) }
            refreshRecentAppsSectionUi(prefs.recentsConfig.value)
        }

        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchShowMemoryStatus)
        binding.switchShowMemoryStatus.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingRecentsUi) {
                prefs.updateRecentsConfig { it.copy(showMemoryStatus = isChecked) }
            }
        }

        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchBlurAppPreviews)
        binding.switchBlurAppPreviews.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingRecentsUi) {
                val targetMode = when {
                    isChecked -> RecentsPreviewMode.ALL_BLURRED
                    prefs.recentsConfig.value.blurredPackages.isNotEmpty() ->
                        RecentsPreviewMode.SELECTED_APPS_BLURRED
                    else -> RecentsPreviewMode.ALL_CLEAR
                }
                prefs.setRecentsPreviewMode(targetMode)
                refreshRecentAppsSectionUi(prefs.recentsConfig.value)
            }
        }

        binding.rowBlurAppPreviews.setOnClickListener {
            showBlurAppPreviewsDialog()
        }

        binding.rowPreviewModeClear.setOnClickListener {
            prefs.setRecentsPreviewMode(RecentsPreviewMode.ALL_CLEAR)
            refreshRecentAppsSectionUi(prefs.recentsConfig.value)
        }
        binding.rowPreviewModeBlurred.setOnClickListener {
            prefs.setRecentsPreviewMode(RecentsPreviewMode.ALL_BLURRED)
            refreshRecentAppsSectionUi(prefs.recentsConfig.value)
        }
        binding.rowPreviewModeSelective.setOnClickListener {
            prefs.setRecentsPreviewMode(RecentsPreviewMode.SELECTED_APPS_BLURRED)
            refreshRecentAppsSectionUi(prefs.recentsConfig.value)
        }
        binding.rowSelectBlurredApps.setOnClickListener {
            showBlurAppPreviewsDialog()
        }

        refreshRecentAppsSectionUi(initial)
    }

    private var isSyncingFingerprintUi = false

    private fun setupFingerprintSection(initial: FingerprintLockConfig) {
        listOf(
            binding.switchFingerprintEnabled,
            binding.switchLockOnLaunch,
            binding.switchEditOnLockScreen,
            binding.switchSystemBiometricBridge
        ).forEach { LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(it) }

        setupAodSettingsCard()

        binding.switchFingerprintEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingFingerprintUi) {
                prefs.updateFingerprintLockConfig { it.copy(enabled = isChecked) }
                refreshFingerprintSectionUi(prefs.fingerprintLockConfig.value)
            }
        }

        binding.switchLockOnLaunch.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingFingerprintUi) {
                prefs.updateFingerprintLockConfig { it.copy(lockOnLaunch = isChecked) }
            }
        }

        binding.switchEditOnLockScreen.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingFingerprintUi) {
                prefs.updateFingerprintLockConfig { it.copy(editLockScreenEnabled = isChecked) }
            }
        }

        binding.switchSystemBiometricBridge.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingFingerprintUi) {
                prefs.updateFingerprintLockConfig { it.copy(useSystemBiometricPrompt = isChecked) }
                refreshFingerprintSectionUi(prefs.fingerprintLockConfig.value)
            }
        }

        binding.chipGroupFpPlacement.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isSyncingFingerprintUi) return@setOnCheckedStateChangeListener
            val preset = when (checkedIds.firstOrNull()) {
                R.id.chipFpPlaceCenterLow -> FingerprintPlacementPreset.CENTER_LOWER
                R.id.chipFpPlaceCenterMid -> FingerprintPlacementPreset.CENTER_MID
                R.id.chipFpPlaceLeft -> FingerprintPlacementPreset.LEFT_LOWER
                R.id.chipFpPlaceRight -> FingerprintPlacementPreset.RIGHT_LOWER
                else -> return@setOnCheckedStateChangeListener
            }
            prefs.updateFingerprintLockConfig {
                it.copy(
                    placementPreset = preset,
                    placementNormX = preset.normX,
                    placementNormY = preset.normY
                )
            }
            refreshFingerprintSectionUi(prefs.fingerprintLockConfig.value, syncSliders = true)
        }

        binding.fpPlacementPad.setOnPositionChangedListener { nx, ny ->
            if (!isSyncingFingerprintUi) {
                prefs.updateFingerprintLockConfig {
                    it.copy(
                        placementPreset = FingerprintPlacementPreset.CUSTOM,
                        placementNormX = nx.coerceIn(0f, 1f),
                        placementNormY = ny.coerceIn(0f, 1f)
                    )
                }
                refreshFingerprintSectionUi(prefs.fingerprintLockConfig.value, syncSliders = true)
            }
        }

        binding.sliderFpPlacementX.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingFingerprintUi) {
                val nx = (value / 100f).coerceIn(0f, 1f)
                prefs.updateFingerprintLockConfig {
                    it.copy(
                        placementPreset = FingerprintPlacementPreset.CUSTOM,
                        placementNormX = nx
                    )
                }
                refreshFingerprintSectionUi(prefs.fingerprintLockConfig.value, syncSliders = false)
            }
        }

        binding.sliderFpPlacementY.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingFingerprintUi) {
                val ny = (value / 100f).coerceIn(0f, 1f)
                prefs.updateFingerprintLockConfig {
                    it.copy(
                        placementPreset = FingerprintPlacementPreset.CUSTOM,
                        placementNormY = ny
                    )
                }
                refreshFingerprintSectionUi(prefs.fingerprintLockConfig.value, syncSliders = false)
            }
        }

        binding.cardPresetNeonPulse.setOnClickListener {
            prefs.updateFingerprintLockConfig { it.copy(preset = FingerprintAnimationPreset.NEON_PULSE_GLOW) }
            refreshFingerprintSectionUi(prefs.fingerprintLockConfig.value)
        }
        binding.cardPresetLiquidRipple.setOnClickListener {
            prefs.updateFingerprintLockConfig { it.copy(preset = FingerprintAnimationPreset.LIQUID_RIPPLE_WAVE) }
            refreshFingerprintSectionUi(prefs.fingerprintLockConfig.value)
        }
        binding.cardPresetStarlightBurst.setOnClickListener {
            prefs.updateFingerprintLockConfig { it.copy(preset = FingerprintAnimationPreset.STARLIGHT_PARTICLE_BURST) }
            refreshFingerprintSectionUi(prefs.fingerprintLockConfig.value)
        }

        binding.btnPreviewLockScreen.setOnClickListener {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_SHOW_LOCK_SCREEN, true)
            )
        }

        binding.settingsFingerprintPreview.setOnScanStateListener { phase, _ ->
            when (phase) {
                VirtualFingerprintView.ScanPhase.IDLE ->
                    binding.textFpPreviewStatus.setText(R.string.fp_preview_hint)
                VirtualFingerprintView.ScanPhase.SCANNING ->
                    binding.textFpPreviewStatus.setText(R.string.lock_fp_scanning_hint)
                VirtualFingerprintView.ScanPhase.UNLOCKED ->
                    binding.textFpPreviewStatus.setText(R.string.fp_preview_unlocked)
            }
        }
        binding.settingsFingerprintPreview.setOnUnlockCompleteListener {
            binding.settingsFingerprintPreview.postDelayed({
                binding.settingsFingerprintPreview.resetState()
                binding.textFpPreviewStatus.setText(R.string.fp_preview_hint)
            }, 950L)
        }

        refreshFingerprintSectionUi(initial, syncSliders = true)
    }

    private fun refreshFingerprintSectionUi(
        cfg: FingerprintLockConfig,
        syncSliders: Boolean = true
    ) {
        isSyncingFingerprintUi = true
        val density = resources.displayMetrics.density
        binding.switchFingerprintEnabled.isChecked = cfg.enabled
        binding.switchLockOnLaunch.isChecked = cfg.lockOnLaunch
        binding.switchEditOnLockScreen.isChecked = cfg.editLockScreenEnabled
        binding.switchSystemBiometricBridge.isChecked = cfg.useSystemBiometricPrompt

        val bioStatus = LockBiometricBridge.queryStatus(this)
        binding.textBiometricBridgeStatus.text = bioStatus.description

        when (cfg.placementPreset) {
            FingerprintPlacementPreset.CENTER_LOWER -> binding.chipGroupFpPlacement.check(R.id.chipFpPlaceCenterLow)
            FingerprintPlacementPreset.CENTER_MID -> binding.chipGroupFpPlacement.check(R.id.chipFpPlaceCenterMid)
            FingerprintPlacementPreset.LEFT_LOWER -> binding.chipGroupFpPlacement.check(R.id.chipFpPlaceLeft)
            FingerprintPlacementPreset.RIGHT_LOWER -> binding.chipGroupFpPlacement.check(R.id.chipFpPlaceRight)
            FingerprintPlacementPreset.CUSTOM -> binding.chipGroupFpPlacement.clearCheck()
        }

        binding.fpPlacementPad.setPlacement(cfg.placementNormX, cfg.placementNormY, cfg.preset.primaryColor)
        binding.fpPlacementPad.isEnabled = cfg.enabled
        binding.fpPlacementPad.alpha = if (cfg.enabled) 1f else 0.45f
        binding.sliderFpPlacementX.isEnabled = cfg.enabled
        binding.sliderFpPlacementY.isEnabled = cfg.enabled

        val xPct = (cfg.placementNormX * 100f).roundToInt().coerceIn(0, 100)
        val yPct = (cfg.placementNormY * 100f).roundToInt().coerceIn(0, 100)
        if (syncSliders) {
            binding.sliderFpPlacementX.value = ((xPct / 2f).roundToInt() * 2f).coerceIn(0f, 100f)
            binding.sliderFpPlacementY.value = ((yPct / 2f).roundToInt() * 2f).coerceIn(0f, 100f)
        }
        binding.textFpPlacementSummary.text = getString(
            R.string.fp_placement_coords_fmt,
            xPct,
            yPct,
            getString(cfg.placementPreset.labelRes)
        )

        val entries = listOf(
            Triple(FingerprintAnimationPreset.NEON_PULSE_GLOW, binding.cardPresetNeonPulse, binding.dotPresetNeonPulse),
            Triple(FingerprintAnimationPreset.LIQUID_RIPPLE_WAVE, binding.cardPresetLiquidRipple, binding.dotPresetLiquidRipple),
            Triple(FingerprintAnimationPreset.STARLIGHT_PARTICLE_BURST, binding.cardPresetStarlightBurst, binding.dotPresetStarlightBurst)
        )
        entries.forEach { (preset, card, dot) ->
            val selected = cfg.preset == preset
            card.background = GradientDrawable().apply {
                cornerRadius = 16f * density
                setColor(if (selected) 0x2638BDF8 else 0x140F172A)
                setStroke(
                    ((if (selected) 2f else 1f) * density).toInt().coerceAtLeast(1),
                    if (selected) preset.primaryColor else 0x33FFFFFF
                )
            }
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(preset.primaryColor)
                setStroke((1.5f * density).toInt().coerceAtLeast(1), preset.secondaryColor)
            }
        }

        binding.settingsFingerprintPreview.setPreset(cfg.preset)
        binding.settingsFingerprintPreview.alpha = if (cfg.enabled) 1f else 0.45f
        isSyncingFingerprintUi = false
    }

    private fun setupAodSettingsCard() {
        val card = binding.aodSettingsCardInclude
        listOf(
            card.switchAodEnabled,
            card.switchAodShowTopGraphic,
            card.switchAodShowDate,
            card.switchAodShowWeatherBattery,
            card.switchAodShowNotifIcons,
            card.switchLockShowSeconds,
            card.switchLockWidgetStrip,
            card.switchLockShowMediaCard
        ).forEach { LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(it) }

        card.btnOpenAodClockPicker.setOnClickListener {
            startActivity(Intent(this, AodClockWidgetPickerActivity::class.java))
        }
        card.switchAodEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAodUi) {
                aodRepo.update { it.copy(aodEnabled = isChecked) }
            }
        }
        card.switchAodShowTopGraphic.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAodUi) {
                aodRepo.update { it.copy(aodShowTopGraphic = isChecked) }
            }
        }
        card.btnPickAodGraphic.setOnClickListener {
            aodGraphicPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        card.btnClearAodGraphic.setOnClickListener {
            aodRepo.clearCustomGraphic()
            refreshAodSettingsUi(aodRepo.currentConfig)
            Toast.makeText(this, R.string.aod_graphic_cleared_toast, Toast.LENGTH_SHORT).show()
        }
        card.switchAodShowDate.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAodUi) aodRepo.update { it.copy(aodShowDate = isChecked) }
        }
        card.switchAodShowWeatherBattery.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAodUi) aodRepo.update { it.copy(aodShowWeatherAndBattery = isChecked) }
        }
        card.switchAodShowNotifIcons.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAodUi) aodRepo.update { it.copy(aodShowNotificationIcons = isChecked) }
        }
        card.sliderAodDelaySeconds.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncingAodUi) {
                val sec = value.roundToInt()
                aodRepo.update { it.copy(aodDelayAfterSleepSeconds = sec) }
                card.textAodDelayValue.text = getString(R.string.aod_delay_label, sec)
            }
        }
        card.sliderAodDurationSeconds.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncingAodUi) {
                val sec = value.roundToInt()
                aodRepo.update { it.copy(aodDurationSeconds = sec) }
                card.textAodDurationValue.text = getString(R.string.aod_duration_label, sec)
            }
        }
        card.chipGroupAodOrientation.setOnCheckedStateChangeListener { _, checkedIds ->
            if (!isSyncingAodUi) {
                val mode = if (checkedIds.firstOrNull() == R.id.chipAodLandscape) {
                    AodOrientationMode.LANDSCAPE
                } else {
                    AodOrientationMode.PORTRAIT
                }
                aodRepo.update { it.copy(aodOrientationMode = mode) }
            }
        }
        card.sliderAodFpScale.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncingAodUi) {
                val pct = value.roundToInt()
                aodRepo.update { it.copy(fingerprintScale = pct / 100f) }
                card.textAodFpScaleValue.text = getString(R.string.aod_fp_scale_label, pct)
            }
        }
        card.sliderAodFpOffsetX.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncingAodUi) {
                val pct = value.roundToInt()
                aodRepo.update { it.copy(fingerprintOffsetX = pct / 100f) }
                card.textAodFpOffsetXValue.text = getString(R.string.aod_fp_offset_x_label, pct)
            }
        }
        card.sliderAodFpOffsetY.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncingAodUi) {
                val pct = value.roundToInt()
                aodRepo.update { it.copy(fingerprintOffsetY = pct / 100f) }
                card.textAodFpOffsetYValue.text = getString(R.string.aod_fp_offset_y_label, pct)
            }
        }
        card.btnResetAodFpPlacement.setOnClickListener {
            aodRepo.resetFingerprintPlacement()
            refreshAodSettingsUi(aodRepo.currentConfig)
        }
        card.switchLockShowSeconds.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAodUi) aodRepo.update { it.copy(lockShowSeconds = isChecked) }
        }
        card.switchLockWidgetStrip.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAodUi) {
                aodRepo.update { it.copy(lockWidgetStripEnabled = isChecked) }
                prefs.updateLockCollectionPreset(
                    prefs.getActiveLockCollection().copy(showStatusWidgets = isChecked)
                )
            }
        }
        card.switchLockShowMediaCard.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingAodUi) aodRepo.update { it.copy(lockShowMediaCard = isChecked) }
        }
        card.sliderLockDateScale.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncingAodUi) {
                val pct = value.roundToInt()
                aodRepo.update { it.copy(lockDateScale = pct / 100f) }
                card.textLockDateScaleValue.text = getString(R.string.lock_date_scale_label, pct)
            }
        }

        refreshAodSettingsUi(aodRepo.currentConfig)
    }

    private fun refreshAodSettingsUi(cfg: AodConfig) {
        val card = binding.aodSettingsCardInclude
        isSyncingAodUi = true
        val preset = AodClockPresets.byId(cfg.aodStylePresetId)
        card.switchAodEnabled.isChecked = cfg.aodEnabled
        card.textAodCurrentPreset.text = preset.label
        card.switchAodShowTopGraphic.isChecked = cfg.aodShowTopGraphic
        card.textAodGraphicStatus.text = getString(
            if (cfg.aodGraphicUri.isNullOrBlank()) R.string.aod_graphic_none else R.string.aod_graphic_ready
        )
        card.btnClearAodGraphic.visibility = if (cfg.aodGraphicUri.isNullOrBlank()) View.GONE else View.VISIBLE
        card.switchAodShowDate.isChecked = cfg.aodShowDate
        card.switchAodShowWeatherBattery.isChecked = cfg.aodShowWeatherAndBattery
        card.switchAodShowNotifIcons.isChecked = cfg.aodShowNotificationIcons
        card.sliderAodDelaySeconds.value = cfg.aodDelayAfterSleepSeconds.toFloat().coerceIn(0f, 15f)
        card.textAodDelayValue.text = getString(R.string.aod_delay_label, cfg.aodDelayAfterSleepSeconds)
        card.sliderAodDurationSeconds.value = cfg.aodDurationSeconds.toFloat().coerceIn(3f, 30f)
        card.textAodDurationValue.text = getString(R.string.aod_duration_label, cfg.aodDurationSeconds)
        card.chipGroupAodOrientation.check(
            if (cfg.aodOrientationMode == AodOrientationMode.LANDSCAPE) {
                R.id.chipAodLandscape
            } else {
                R.id.chipAodPortrait
            }
        )
        val fpScalePct = (cfg.fingerprintScale * 100f).roundToInt().coerceIn(65, 165)
        val fpOffsetXPct = (cfg.fingerprintOffsetX * 100f).roundToInt().coerceIn(-35, 35)
        val fpOffsetYPct = (cfg.fingerprintOffsetY * 100f).roundToInt().coerceIn(-35, 15)
        card.sliderAodFpScale.value = ((fpScalePct / 5f).roundToInt() * 5f).coerceIn(65f, 165f)
        card.textAodFpScaleValue.text = getString(R.string.aod_fp_scale_label, fpScalePct)
        card.sliderAodFpOffsetX.value = fpOffsetXPct.toFloat()
        card.textAodFpOffsetXValue.text = getString(R.string.aod_fp_offset_x_label, fpOffsetXPct)
        card.sliderAodFpOffsetY.value = fpOffsetYPct.toFloat()
        card.textAodFpOffsetYValue.text = getString(R.string.aod_fp_offset_y_label, fpOffsetYPct)

        card.switchLockShowSeconds.isChecked = cfg.lockShowSeconds
        card.switchLockWidgetStrip.isChecked = cfg.lockWidgetStripEnabled
        card.switchLockShowMediaCard.isChecked = cfg.lockShowMediaCard
        val dateScalePct = (cfg.lockDateScale * 100f).roundToInt().coerceIn(80, 140)
        card.sliderLockDateScale.value = ((dateScalePct / 5f).roundToInt() * 5f).coerceIn(80f, 140f)
        card.textLockDateScaleValue.text = getString(R.string.lock_date_scale_label, dateScalePct)
        isSyncingAodUi = false
    }

    private fun refreshRecentAppsSectionUi(cfg: RecentsConfig) {
        isSyncingRecentsUi = true
        val activeColor = 0xFF60A5FA.toInt()
        val inactiveColor = ContextCompat.getColor(this, R.color.glass_text_primary)

        binding.previewRecentsVertically.setImageDrawable(
            RecentsPreviewArtDrawable(
                context = this,
                mode = RecentsLayoutMode.VERTICALLY,
                isSelected = cfg.layoutMode == RecentsLayoutMode.VERTICALLY
            )
        )
        binding.previewRecentsHorizontally.setImageDrawable(
            RecentsPreviewArtDrawable(
                context = this,
                mode = RecentsLayoutMode.HORIZONTALLY,
                isSelected = cfg.layoutMode == RecentsLayoutMode.HORIZONTALLY
            )
        )
        binding.previewRecentsStack.setImageDrawable(
            RecentsPreviewArtDrawable(
                context = this,
                mode = RecentsLayoutMode.STACK,
                isSelected = cfg.layoutMode == RecentsLayoutMode.STACK
            )
        )

        binding.labelRecentsVertically.setTextColor(
            if (cfg.layoutMode == RecentsLayoutMode.VERTICALLY) activeColor else inactiveColor
        )
        binding.labelRecentsHorizontally.setTextColor(
            if (cfg.layoutMode == RecentsLayoutMode.HORIZONTALLY) activeColor else inactiveColor
        )
        binding.labelRecentsStack.setTextColor(
            if (cfg.layoutMode == RecentsLayoutMode.STACK) activeColor else inactiveColor
        )

        binding.switchShowMemoryStatus.isChecked = cfg.showMemoryStatus
        // Keep quick toggle strictly synced with Preview Mode
        binding.switchBlurAppPreviews.isChecked = cfg.previewMode == RecentsPreviewMode.ALL_BLURRED
        binding.radioPreviewModeClear.isChecked = cfg.previewMode == RecentsPreviewMode.ALL_CLEAR
        binding.radioPreviewModeBlurred.isChecked = cfg.previewMode == RecentsPreviewMode.ALL_BLURRED
        binding.radioPreviewModeSelective.isChecked = cfg.previewMode == RecentsPreviewMode.SELECTED_APPS_BLURRED

        val buttonTint = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf(-android.R.attr.state_checked)),
            intArrayOf(activeColor, 0x80FFFFFF.toInt())
        )
        binding.radioPreviewModeClear.buttonTintList = buttonTint
        binding.radioPreviewModeBlurred.buttonTintList = buttonTint
        binding.radioPreviewModeSelective.buttonTintList = buttonTint

        binding.textBlurAppPreviewsSub.text = when (cfg.previewMode) {
            RecentsPreviewMode.ALL_BLURRED -> getString(R.string.recents_blur_all_active_sub)
            RecentsPreviewMode.SELECTED_APPS_BLURRED ->
                getString(R.string.recents_blur_selective_sub, cfg.blurredPackages.size)
            RecentsPreviewMode.ALL_CLEAR -> getString(R.string.recents_preview_mode_clear_sub)
        }

        val selectedNames = resolveSelectedAppLabels(cfg.blurredPackages)
        binding.textSelectBlurredAppsSub.text = if (selectedNames.isEmpty()) {
            getString(R.string.recents_select_blurred_apps_empty)
        } else {
            val previewList = selectedNames.take(3).joinToString(", ") +
                if (selectedNames.size > 3) "…" else ""
            getString(R.string.recents_select_blurred_apps_summary, selectedNames.size, previewList)
        }
        isSyncingRecentsUi = false
    }

    private fun resolveSelectedAppLabels(packages: Set<String>): List<String> {
        if (packages.isEmpty()) return emptyList()
        val recentLabels = prefs.recentApps.value.associate { it.packageName to it.label }
        return packages.map { pkg ->
            RecentsConfig.DEFAULT_SENSITIVE_APPS[pkg]
                ?: recentLabels[pkg]?.takeIf { it.isNotBlank() }
                ?: pkg.substringAfterLast('.').replace('_', ' ').replaceFirstChar { it.uppercase() }
        }.sorted()
    }

    private fun showBlurAppPreviewsDialog() {
        lifecycleScope.launch {
            val installed = withContext(Dispatchers.IO) {
                appRepo.loadLaunchableApps(prefs.perAppConfigs.value)
            }
            val cfg = prefs.recentsConfig.value
            val itemsByPkg = linkedMapOf<String, String>()
            // 1. Default sensitive apps (IMO, WhatsApp, Messenger) always easy to toggle
            RecentsConfig.DEFAULT_SENSITIVE_APPS.forEach { (pkg, label) ->
                itemsByPkg[pkg] = label
            }
            // 2. Installed launchable apps
            installed.filter { !it.isLauncherSettingsApp }.forEach { app ->
                itemsByPkg[app.packageName] = app.label.ifBlank { app.packageName.substringAfterLast('.') }
            }
            // 3. Recent apps history (in case an app was launched recently)
            prefs.recentApps.value.forEach { recent ->
                itemsByPkg.putIfAbsent(recent.packageName, recent.label.ifBlank { recent.packageName.substringAfterLast('.') })
            }

            val entries = itemsByPkg.entries.sortedBy { it.value.lowercase() }
            val labels = Array(entries.size) { index -> entries[index].value }
            val checked = BooleanArray(entries.size) { index ->
                entries[index].key in cfg.blurredPackages
            }

            MaterialAlertDialogBuilder(this@LauncherSettingsDetailActivity)
                .setTitle(R.string.recents_blur_picker_title)
                .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                    val pkg = entries[which].key
                    prefs.toggleBlurredRecentPackage(pkg, isChecked)
                    refreshRecentAppsSectionUi(prefs.recentsConfig.value)
                }
                .setPositiveButton(R.string.action_done) { _, _ ->
                    refreshRecentAppsSectionUi(prefs.recentsConfig.value)
                }
                .show()
        }
    }

    private var isSyncingDynamicIslandUi = false

    private fun setupDynamicIslandSection(initial: DynamicIslandConfig) {
        listOf(
            binding.switchDiEnabled,
            binding.switchDiIdlePill,
            binding.switchDiTriggerMusic,
            binding.switchDiTriggerConnectivity,
            binding.switchDiTriggerTorchDnd,
            binding.switchDiTriggerBattery,
            binding.switchDiTriggerLiveActivities
        ).forEach { LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(it) }

        binding.switchDiEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingDynamicIslandUi) {
                prefs.updateDynamicIslandConfig { it.copy(enabled = isChecked) }
                refreshDynamicIslandSectionUi(prefs.dynamicIslandConfig.value)
            }
        }
        binding.switchDiIdlePill.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingDynamicIslandUi) {
                prefs.updateDynamicIslandConfig { it.copy(showIdleCutoutPill = isChecked) }
                refreshDynamicIslandSectionUi(prefs.dynamicIslandConfig.value)
            }
        }
        binding.chipGroupDiExpandMode.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isSyncingDynamicIslandUi) return@setOnCheckedStateChangeListener
            val tapExpand = checkedIds.firstOrNull() != R.id.chipDiLongPressExpand
            prefs.updateDynamicIslandConfig { it.copy(tapToExpand = tapExpand) }
        }

        binding.sliderDiOffsetX.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingDynamicIslandUi) {
                val dp = value.roundToInt().coerceIn(-80, 80)
                prefs.updateDynamicIslandConfig { it.copy(offsetXDp = dp) }
                refreshDynamicIslandSectionUi(prefs.dynamicIslandConfig.value, syncSliders = false)
            }
        }
        binding.sliderDiOffsetY.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingDynamicIslandUi) {
                val dp = value.roundToInt().coerceIn(-16, 40)
                prefs.updateDynamicIslandConfig { it.copy(offsetYDp = dp) }
                refreshDynamicIslandSectionUi(prefs.dynamicIslandConfig.value, syncSliders = false)
            }
        }
        binding.btnDiResetOffset.setOnClickListener {
            prefs.updateDynamicIslandConfig { it.copy(offsetXDp = 0, offsetYDp = 0) }
            binding.sliderDiOffsetX.setValueAnimated(0f)
            binding.sliderDiOffsetY.setValueAnimated(0f)
            refreshDynamicIslandSectionUi(prefs.dynamicIslandConfig.value, syncSliders = false)
        }

        binding.switchDiTriggerMusic.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingDynamicIslandUi) prefs.updateDynamicIslandConfig { it.copy(triggerMusic = isChecked) }
        }
        binding.switchDiTriggerConnectivity.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingDynamicIslandUi) prefs.updateDynamicIslandConfig { it.copy(triggerConnectivity = isChecked) }
        }
        binding.switchDiTriggerTorchDnd.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingDynamicIslandUi) prefs.updateDynamicIslandConfig { it.copy(triggerTorchDnd = isChecked) }
        }
        binding.switchDiTriggerBattery.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingDynamicIslandUi) prefs.updateDynamicIslandConfig { it.copy(triggerBattery = isChecked) }
        }
        binding.switchDiTriggerLiveActivities.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingDynamicIslandUi) prefs.updateDynamicIslandConfig { it.copy(triggerLiveActivities = isChecked) }
        }

        val launchIslandPreview = { command: DynamicIslandEventBus.Command ->
            if (!prefs.dynamicIslandConfig.value.enabled) {
                prefs.updateDynamicIslandConfig { it.copy(enabled = true) }
                refreshDynamicIslandSectionUi(prefs.dynamicIslandConfig.value)
            }
            DynamicIslandEventBus.emit(command)
            Toast.makeText(this, R.string.di_test_launched_toast, Toast.LENGTH_SHORT).show()
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }

        binding.btnDiTestTimer.setOnClickListener {
            launchIslandPreview(
                DynamicIslandEventBus.Command.StartSampleTimer(
                    title = getString(R.string.di_focus_timer_default),
                    durationSeconds = 300
                )
            )
        }
        binding.btnDiTestVideoRec.setOnClickListener {
            launchIslandPreview(
                DynamicIslandEventBus.Command.StartRecording(
                    isVideoMode = true,
                    title = getString(R.string.di_video_record_title)
                )
            )
        }
        binding.btnDiTestVoiceRec.setOnClickListener {
            launchIslandPreview(
                DynamicIslandEventBus.Command.StartRecording(
                    isVideoMode = false,
                    title = getString(R.string.di_voice_record_title)
                )
            )
        }
        binding.btnDiTestMusic.setOnClickListener {
            launchIslandPreview(
                DynamicIslandEventBus.Command.PostEvent(
                    DynamicIslandEvent.Music(
                        title = "Blinding Lights",
                        artist = "The Weeknd",
                        elapsedSeconds = 51,
                        isPlaying = true
                    ),
                    makeCurrent = true
                )
            )
        }
        binding.btnDiTestLowBattery.setOnClickListener {
            launchIslandPreview(
                DynamicIslandEventBus.Command.PostSystemToggle(
                    kind = DynamicIslandAlertKind.LOW_BATTERY,
                    title = getString(R.string.cp_battery),
                    badgeText = "20%",
                    isActive = true,
                    accentColor = 0xFFEF4444.toInt(),
                    batteryPercent = 20
                )
            )
        }
        binding.btnDiTestBluetooth.setOnClickListener {
            launchIslandPreview(
                DynamicIslandEventBus.Command.PostSystemToggle(
                    kind = DynamicIslandAlertKind.BLUETOOTH_AUDIO,
                    title = "Glass Buds Pro",
                    badgeText = "85%",
                    isActive = true,
                    accentColor = 0xFF22C55E.toInt(),
                    progressFraction = 0.85f
                )
            )
        }

        refreshDynamicIslandSectionUi(initial, syncSliders = true)
    }

    private fun refreshDynamicIslandSectionUi(
        cfg: DynamicIslandConfig,
        syncSliders: Boolean = true
    ) {
        isSyncingDynamicIslandUi = true
        binding.switchDiEnabled.isChecked = cfg.enabled
        binding.switchDiIdlePill.isChecked = cfg.showIdleCutoutPill
        binding.chipGroupDiExpandMode.check(
            if (cfg.tapToExpand) R.id.chipDiTapExpand else R.id.chipDiLongPressExpand
        )

        if (syncSliders) {
            val snappedX = ((cfg.offsetXDp.coerceIn(-80, 80) / 2f).roundToInt() * 2f).coerceIn(-80f, 80f)
            val snappedY = ((cfg.offsetYDp.coerceIn(-16, 40) / 2f).roundToInt() * 2f).coerceIn(-16f, 40f)
            binding.sliderDiOffsetX.value = snappedX
            binding.sliderDiOffsetY.value = snappedY
        }

        binding.labelDiOffsetX.text = "${getString(R.string.di_settings_offset_x)}: ${cfg.offsetXDp}dp"
        binding.labelDiOffsetY.text = "${getString(R.string.di_settings_offset_y)}: ${cfg.offsetYDp}dp"
        binding.diAlignmentPreview.setConfig(cfg)

        binding.switchDiTriggerMusic.isChecked = cfg.triggerMusic
        binding.switchDiTriggerConnectivity.isChecked = cfg.triggerConnectivity
        binding.switchDiTriggerTorchDnd.isChecked = cfg.triggerTorchDnd
        binding.switchDiTriggerBattery.isChecked = cfg.triggerBattery
        binding.switchDiTriggerLiveActivities.isChecked = cfg.triggerLiveActivities

        listOf(
            binding.switchDiIdlePill,
            binding.chipDiTapExpand,
            binding.chipDiLongPressExpand,
            binding.sliderDiOffsetX,
            binding.sliderDiOffsetY,
            binding.btnDiResetOffset,
            binding.switchDiTriggerMusic,
            binding.switchDiTriggerConnectivity,
            binding.switchDiTriggerTorchDnd,
            binding.switchDiTriggerBattery,
            binding.switchDiTriggerLiveActivities
        ).forEach { it.isEnabled = cfg.enabled }
        isSyncingDynamicIslandUi = false
    }

    private fun setupAboutAndResetSection(theme: GlassThemeConfig) {
        updateDefaultLauncherStatus()
        val sampleDrawable = ContextCompat.getDrawable(this, R.mipmap.ic_launcher)
        binding.aboutEngineIcon.bindIcon(
            key = "about_engine_${theme.globalIconStyle.key}",
            drawable = sampleDrawable,
            style = theme.globalIconStyle,
            tintOverride = null,
            iconScale = 0.64f,
            themeConfig = theme
        )
        binding.btnSetDefaultHome.setOnClickListener {
            appRepo.openDefaultHomeSettings()
        }
        binding.btnResetLauncherDefaults.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_reset_confirm_title)
                .setMessage(R.string.settings_reset_confirm_msg)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_reset) { _, _ ->
                    prefs.resetAllToDefaults()
                    LiquidGlassIconEngine.clearCache()
                    bindSectionControls()
                    Toast.makeText(this, R.string.settings_defaults_restored, Toast.LENGTH_SHORT).show()
                }
                .show()
        }
    }

    private fun updateDefaultLauncherStatus() {
        val isDefault = appRepo.isDefaultHomeLauncher()
        binding.textDefaultLauncherStatus.setText(
            if (isDefault) R.string.settings_default_launcher_active
            else R.string.settings_default_launcher_inactive
        )
    }

    private fun updatePerAppOverridesCount() {
        val count = prefs.perAppConfigs.value.size
        binding.btnClearPerAppOverrides.text = getString(R.string.settings_clear_per_app, count)
        binding.btnClearPerAppOverrides.isEnabled = count > 0
        updatePopupExceptionsCount()
    }

    private fun updatePopupExceptionsCount() {
        val popupCfg = prefs.popupConfig.value
        val count = (popupCfg.perAppPolicies.keys + popupCfg.customHeavyPackages).size
        binding.btnManagePopupExceptions.text = getString(R.string.settings_manage_popup_exceptions, count)
    }

    private fun showPopupExceptionsDialog() {
        val cfg = prefs.popupConfig.value
        val allPackages = (cfg.perAppPolicies.keys + cfg.customHeavyPackages).sorted()
        if (allPackages.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_popup_exceptions_title)
                .setMessage(R.string.settings_popup_exceptions_empty)
                .setPositiveButton(R.string.action_done, null)
                .show()
            return
        }

        val items = allPackages.map { pkg ->
            val policyLabel = cfg.perAppPolicies[pkg]?.let { getString(it.labelRes) }
            val heavyTag = if (pkg in cfg.customHeavyPackages) "Heavy" else null
            val details = listOfNotNull(policyLabel, heavyTag).joinToString(" • ")
            "$pkg ($details)"
        }.toTypedArray()

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_popup_exceptions_title)
            .setItems(items, null)
            .setNeutralButton(R.string.settings_clear_popup_exceptions) { _, _ ->
                prefs.clearAllPopupExceptions()
                updatePopupExceptionsCount()
            }
            .setPositiveButton(R.string.action_done, null)
            .show()
    }

    private fun <T> showEnumPickerDialog(
        titleRes: Int,
        options: Array<T>,
        current: T,
        labelSelector: (T) -> String,
        onSelected: (T) -> Unit
    ) {
        val labels = options.map(labelSelector).toTypedArray()
        val checkedIndex = options.indexOf(current).coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setSingleChoiceItems(labels, checkedIndex) { dialog, which ->
                onSelected(options[which])
                dialog.dismiss()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun applyDefaultLaunchMode(chosen: LaunchMode) {
        prefs.updatePopupConfig { it.copy(defaultLaunchMode = chosen) }
        syncLaunchModeUi(chosen)
        Toast.makeText(
            this,
            getString(R.string.settings_launch_mode_updated, getString(chosen.labelRes)),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun syncLaunchModeUi(mode: LaunchMode) {
        isSyncingLaunchModeUi = true
        binding.valueDefaultLaunchMode.setText(mode.labelRes)
        val chipId = when (mode) {
            LaunchMode.FULLSCREEN -> R.id.chipQuickModeNormal
            LaunchMode.POPUP -> R.id.chipQuickModePopup
            LaunchMode.SPLIT -> R.id.chipQuickModeSplit
        }
        binding.chipGroupQuickLaunchMode.check(chipId)
        isSyncingLaunchModeUi = false
    }
}
