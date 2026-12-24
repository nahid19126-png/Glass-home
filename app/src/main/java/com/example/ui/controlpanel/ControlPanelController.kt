package com.example.ui.controlpanel

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.DragEvent
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import androidx.transition.ChangeBounds
import androidx.transition.TransitionManager
import com.example.R
import android.content.res.ColorStateList
import androidx.core.widget.ImageViewCompat
import com.example.data.DynamicIslandEventBus
import com.example.data.GlassNotificationListenerService
import com.example.data.LauncherPreferences
import com.example.data.NotificationCenterRepository
import com.example.data.SystemControlRepository
import com.example.data.ToggleActionResult
import com.example.databinding.ViewControlPanelBinding
import com.example.model.BatterySaverMode
import com.example.model.ControlModuleType
import com.example.model.ControlPanelModuleConfig
import com.example.model.ControlTileConfig
import com.example.model.ControlTileRuntimeState
import com.example.model.ControlTileType
import com.example.model.DynamicIslandAlertKind
import com.example.model.DynamicIslandEvent
import com.example.model.GlassNotificationItem
import com.example.model.GlassThemeConfig
import com.example.model.ScreenTimeoutOption
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import com.example.ui.notifications.NotificationCardsAdapter
import com.example.ui.settings.LauncherSettingsActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class ControlPanelController(
    private val activity: Activity,
    private val binding: ViewControlPanelBinding,
    private val prefs: LauncherPreferences,
    private val systemControl: SystemControlRepository,
    private val onVisibilityChanged: (isOpen: Boolean) -> Unit,
    private val onRequestBluetoothPermission: () -> Unit,
    private val onLockScreenRequested: () -> Unit = {}
) {

    private var isOpen = false
    private var isInteractivePulling = false
    private var interactivePullFraction = 0f
    private var isEditMode = false
    private var isResizingModule = false
    private var currentPage = 0
    private var isGlassTuningVisible = false
    private var isSyncingGlassTuning = false
    private var pagerSpring: SpringAnimation? = null
    private var rootSpringY: SpringAnimation? = null
    private var chromeScaleXSpring: SpringAnimation? = null
    private var chromeScaleYSpring: SpringAnimation? = null
    private var staggerPendingRunnable: Runnable? = null
    var onPullProgressChanged: ((progress: Float) -> Unit)? = null
    private var currentTheme = GlassThemeConfig()
    private var currentTiles: List<ControlTileConfig> = emptyList()
    private var allModules: List<ControlPanelModuleConfig> = prefs.controlModules.value
    private var pendingPermissionAction: (() -> Unit)? = null
    private lateinit var gridLayoutManager: ControlPanelGridLayoutManager
    private var activeDraggingSliderCount = 0
    private var pendingLiveRefreshAfterSliderDrag = false
    private var isDraggingModule = false
    private var pendingDragCommit: (() -> Unit)? = null
    private var pendingLiveRefreshAfterModuleDrag = false
    private var pendingModulesAfterDrag: List<ControlPanelModuleConfig>? = null
    private var pendingThemeAfterDrag: GlassThemeConfig? = null
    private var lastSubmittedModules: List<ControlPanelModuleConfig>? = null
    private var pendingEdgeScrollDy = 0
    private var edgeScrollPosted = false
    private var dragEndFlushPosted = false
    private val dragFallbackRunnable = Runnable { flushPendingDragCompletion() }
    private var pendingAddSlot: Pair<Int, Int>? = null

    private val notificationRepo = NotificationCenterRepository(activity, systemControl, prefs)
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
    private val notifDateFormat = SimpleDateFormat("EEE d", Locale.getDefault())

    private val detailPopupController = ControlDetailPopupController(
        context = activity,
        binding = binding.cpDetailPopupInclude,
        systemControl = systemControl,
        onRequestBluetoothPermission = onRequestBluetoothPermission,
        onStateMutated = { refreshLiveStates() },
        onCloseControlPanelRequested = { close() }
    )

    private val moduleCallbacks = object : ControlModuleCallbacks {
        override fun onModuleClick(type: ControlModuleType) {
            handleModuleInPlaceToggle(type)
        }

        override fun onModuleLongClick(type: ControlModuleType) {
            openModuleDetailPopup(type)
        }

        override fun onExpandedBarIconToggle(type: ControlModuleType) {
            handleModuleInPlaceToggle(type)
        }

        override fun onExpandedBarOpenPopup(type: ControlModuleType) {
            openModuleDetailPopup(type)
        }

        override fun onRemoveModule(type: ControlModuleType) {
            removeModule(type)
        }

        override fun onModuleResized(type: ControlModuleType, newSpanCols: Int, newSizeTier: Int) {
            resizeModule(type, newSpanCols, newSizeTier)
        }

        override fun onSliderOrientationSelected(type: ControlModuleType, isPortrait: Boolean) {
            setSliderOrientation(type, isPortrait)
        }

        override fun onResizingStateChanged(isResizing: Boolean) {
            isResizingModule = isResizing
        }

        override fun onDropModuleOnEmptySlot(type: ControlModuleType, targetRow: Int, targetCol: Int) {
            enqueueOrRunAfterDrag { moveModuleToSlot(type, targetRow, targetCol) }
        }

        override fun onSwapModules(fromType: ControlModuleType, toType: ControlModuleType) {
            enqueueOrRunAfterDrag { swapModules(fromType, toType) }
        }

        override fun onModuleDragStateChanged(isDragging: Boolean) {
            if (isDragging) {
                beginModuleDragSession()
            } else {
                scheduleFlushAfterDragEnded(binding.cpModulesRecycler)
            }
        }

        override fun onEmptySlotClick(targetRow: Int, targetCol: Int) {
            pendingAddSlot = targetRow to targetCol
            showAddControlOverlay()
        }

        override fun onVolumeQuickMuteClick() {
            val muted = systemControl.toggleMediaMute()
            Toast.makeText(
                activity,
                if (muted) R.string.cp_volume_muted_label else R.string.cp_volume_unmuted_label,
                Toast.LENGTH_SHORT
            ).show()
            refreshLiveStates()
        }

        override fun onBrightnessQuickAutoClick() {
            val autoEnabled = systemControl.toggleAutoBrightness()
            val lp = activity.window.attributes
            lp.screenBrightness = if (autoEnabled) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                systemControl.getScreenBrightnessNormalized().coerceIn(0.05f, 1f)
            }
            activity.window.attributes = lp
            Toast.makeText(
                activity,
                if (autoEnabled) R.string.cp_brightness_auto_on else R.string.cp_brightness_auto_off,
                Toast.LENGTH_SHORT
            ).show()
            refreshLiveStates()
        }

        override fun onSliderDragStateChanged(isDragging: Boolean) {
            if (isDragging) {
                activeDraggingSliderCount++
            } else {
                activeDraggingSliderCount = (activeDraggingSliderCount - 1).coerceAtLeast(0)
                if (activeDraggingSliderCount == 0 && pendingLiveRefreshAfterSliderDrag) {
                    pendingLiveRefreshAfterSliderDrag = false
                    refreshLiveStates()
                }
            }
        }

        override fun onMediaPrev() {
            systemControl.dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            emitMusicIslandEvent(isPlaying = true)
        }

        override fun onMediaPlayPause() {
            systemControl.dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            binding.controlPanelRoot.postDelayed({
                refreshLiveStates()
                emitMusicIslandEvent(isPlaying = systemControl.isMusicPlaying())
            }, 180L)
        }

        override fun onMediaNext() {
            systemControl.dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            emitMusicIslandEvent(isPlaying = true)
        }

        override fun onMediaOutput() {
            systemControl.openMediaOutputSettings()
        }

        override fun onBrightnessChanged(progress: Float, fromUser: Boolean) {
            if (!fromUser) return
            val lp = activity.window.attributes
            lp.screenBrightness = progress.coerceIn(0.05f, 1f)
            activity.window.attributes = lp
            if (systemControl.canWriteSystemSettings()) {
                systemControl.setSystemBrightnessNormalized(progress)
            }
        }

        override fun onBrightnessReleased(progress: Float) {
            if (!systemControl.canWriteSystemSettings()) {
                showPermissionBanner(R.string.cp_write_settings_prompt) {
                    systemControl.openWriteSettingsPermission()
                }
            }
        }

        override fun onVolumeChanged(progress: Float, fromUser: Boolean) {
            if (fromUser) {
                systemControl.setMediaVolumeNormalized(progress)
            }
        }

        override fun onMatrixTileClick(tileType: ControlTileType) {
            handleTileAction(tileType)
        }

        override fun onMatrixTileLongClick(tileType: ControlTileType) {
            detailPopupController.show(ControlDetailTarget.MatrixTile(tileType))
        }

        override fun onRemoveMatrixTile(tileType: ControlTileType) {
            removeMatrixTile(tileType)
        }

        override fun onOpenTileEditor() {
            activity.startActivity(Intent(activity, ControlPanelTileEditorActivity::class.java))
        }

        override fun onBottomActionCalls() {
            close()
            systemControl.openDialer()
        }

        override fun onBottomActionMessages() {
            close()
            systemControl.openMessages()
        }

        override fun onBottomActionSettings() {
            close()
            activity.startActivity(Intent(activity, LauncherSettingsActivity::class.java))
        }
    }

    private val modulesAdapter = ControlPanelModulesAdapter(moduleCallbacks)
    private val notificationsAdapter = NotificationCardsAdapter(
        onItemClick = { item -> handleNotificationClick(item) },
        onDismissClick = { item ->
            notificationRepo.dismissNotification(item)
            refreshNotificationCenter()
        }
    )

    init {
        binding.controlPanelRoot.dismissCallbacks = object : ControlPanelOverlayLayout.OverlayDismissCallbacks {
            override fun canSwipeUpDismiss(): Boolean {
                return isOpen &&
                    !isEditMode &&
                    !isResizingModule &&
                    !detailPopupController.isOpen() &&
                    binding.cpAddControlOverlay.visibility != View.VISIBLE
            }

            override fun onDismissRequested() {
                close()
            }
        }
        setupModularGrid()
        setupHorizontalPager()
        setupNotificationCenter()
        setupGlassTuningPanel()
        setupTouchFeedback()
        setupStaticButtons()
        systemControl.registerTorchListener {
            binding.controlPanelRoot.post { refreshLiveStates() }
        }
    }

    fun isPanelOpen(): Boolean = isOpen

    fun isEditModeActive(): Boolean = isEditMode

    fun isDetailPopupOpen(): Boolean = detailPopupController.isOpen()

    fun getCurrentPage(): Int = currentPage

    fun applyTheme(config: GlassThemeConfig) {
        currentTheme = config
        binding.cpBatteryPill.background =
            LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(activity, config, 99f)
        binding.cpPermissionBanner.background =
            LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(activity, config, 20f)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnCpGrantPermission, isPrimary = true)

        binding.cpPageSwitcherContainer.background =
            LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(activity, config, 99f)
        updatePagerTabVisuals()

        binding.cpGlassTuningPanel.background =
            LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(activity, config, 22f)
        LiquidGlassSurfaceHelper.styleGlassSlider(binding.sliderCpGlassOpacity)
        LiquidGlassSurfaceHelper.styleGlassSlider(binding.sliderCpGlassGlow)
        LiquidGlassSurfaceHelper.styleGlassSlider(binding.sliderCpGlassBlur)

        binding.btnCpEditDone.background =
            LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(activity, config, isActive = false)
        binding.btnCpPanelSettingsGear.background =
            LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(activity, config, isActive = false)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnCpEditReset, isPrimary = false)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnCpAddControl, isPrimary = false)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnCpGlassTuning, isPrimary = false)

        binding.cpAddControlCard.background =
            LiquidGlassSurfaceHelper.createPickerFrameDrawable(activity, config, 30f)
        binding.btnCloseAddControl.background =
            LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(activity, config, isActive = false)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnCpResetPanelLayout, isPrimary = false)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnDoneAddControl, isPrimary = true)

        binding.notifAccessBanner.background =
            LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(activity, config, 20f)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnNotifEnableAccess, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnNotifClearAll, isPrimary = false)
        binding.btnNotifClose.background =
            LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(activity, config, isActive = false)
        binding.btnNotifCamera.background =
            LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(activity, config, isActive = false)

        syncGlassTuningSliders(config)
        if (isDraggingModule) {
            pendingThemeAfterDrag = config
        } else {
            modulesAdapter.updateThemeConfig(config)
            notificationsAdapter.updateThemeConfig(config)
            refreshLiveStates()
        }
    }

    fun updateTileConfigs(configs: List<ControlTileConfig>) {
        currentTiles = configs
        refreshLiveStates()
    }

    fun updateModuleConfigs(modules: List<ControlPanelModuleConfig>) {
        if (isDraggingModule) {
            pendingModulesAfterDrag = modules
            return
        }
        if (modules == lastSubmittedModules) {
            allModules = modules
            return
        }
        allModules = modules
        lastSubmittedModules = modules
        modulesAdapter.submitModules(modules)
        if (binding.cpAddControlOverlay.visibility == View.VISIBLE) {
            populateAddControlList()
        }
    }

    fun refreshLiveStates() {
        val now = Date()
        binding.cpClockText.text = timeFormat.format(now)
        binding.cpDateText.text = dateFormat.format(now)

        val (batteryPct, _) = systemControl.getBatteryInfo()
        binding.cpBatteryText.text = "$batteryPct%"
        binding.cpCarrierText.text = notificationRepo.getCarrierLabel()
        binding.cpNetworkBadgeText.text = notificationRepo.getNetworkBadgeLabel()
        binding.cpTopBatteryLabel.text = "$batteryPct%"

        val wifiInfo = systemControl.getWifiDetailInfo()
        val btInfo = systemControl.getBluetoothDetailInfo()
        val mobileInfo = systemControl.getMobileDataDetailInfo()
        val hotspotInfo = systemControl.getHotspotDetailInfo()
        val locationInfo = systemControl.getLocationDetailInfo()
        val torchOn = systemControl.isFlashlightOn()
        val airplaneOn = systemControl.isAirplaneModeOn()
        val autoRotateOn = systemControl.isAutoRotateEnabled()
        val darkModeOn = systemControl.isDarkThemeActive()
        val quickShareOn = systemControl.isQuickShareEnabled()
        val privacyDisplayOn = systemControl.isPrivacyDisplayEnabled()
        val batterySaverMode = systemControl.getBatterySaverMode()
        val screenTimeoutMs = systemControl.getScreenTimeoutMs()
        val sleepModeActive = systemControl.isSleepModeActive()
        val sleepTimerRunning = systemControl.sleepTimerState.value.isRunning
        val dndOn = systemControl.isDndEnabled()
        val mediaMuted = systemControl.isMediaMuted()
        val mediaPlaying = systemControl.isMusicPlaying()
        val autoBrightness = systemControl.isAutoBrightnessEnabled()
        val brightness = systemControl.getScreenBrightnessNormalized()
        val volume = systemControl.getMediaVolumeNormalized()

        // Sync top status strip icons with real/persisted toggle states
        binding.cpStatusWifiIcon.visibility = if (wifiInfo.enabled) View.VISIBLE else View.GONE
        binding.cpStatusWifiIcon.alpha = if (wifiInfo.connected) 1f else 0.65f
        binding.cpStatusMobileDataIcon.visibility = if (mobileInfo.active) View.VISIBLE else View.GONE
        binding.cpStatusBluetoothIcon.visibility = if (btInfo.enabled) View.VISIBLE else View.GONE
        val btConnected = btInfo.pairedDevices.any { it.isConnected }
        ImageViewCompat.setImageTintList(
            binding.cpStatusBluetoothIcon,
            ColorStateList.valueOf(if (btConnected) 0xFF60A5FA.toInt() else 0xFFE0FFFFFF.toInt())
        )
        binding.cpStatusSleepIcon.visibility = if (sleepModeActive || sleepTimerRunning) View.VISIBLE else View.GONE

        // Reflect Battery Saver state directly on battery pill & header label
        val batteryAccent = when (batterySaverMode) {
            BatterySaverMode.SUPER_BATTERY_SAVER -> 0xFFFB923C.toInt()
            BatterySaverMode.BATTERY_SAVER -> 0xFFFBBF24.toInt()
            BatterySaverMode.NORMAL -> Color.WHITE
        }
        ImageViewCompat.setImageTintList(binding.cpBatteryPillIcon, ColorStateList.valueOf(batteryAccent))
        binding.cpBatteryText.setTextColor(batteryAccent)
        binding.cpTopBatteryLabel.setTextColor(
            if (batterySaverMode == BatterySaverMode.NORMAL) 0xE6FFFFFF.toInt() else batteryAccent
        )

        val timeoutOpt = ScreenTimeoutOption.fromDurationMs(screenTimeoutMs)
        val tileStates = currentTiles
            .filter { it.enabled }
            .sortedBy { it.order }
            .map { cfg ->
                val isTileActive = when (cfg.type) {
                    ControlTileType.QUICK_AIRPLANE -> airplaneOn
                    ControlTileType.QUICK_FLASHLIGHT -> torchOn
                    ControlTileType.QUICK_MOBILE_DATA -> mobileInfo.active
                    ControlTileType.QUICK_HOTSPOT -> hotspotInfo.enabled
                    ControlTileType.QUICK_LOCATION -> locationInfo.enabled
                    ControlTileType.BATTERY_SAVER -> batterySaverMode != BatterySaverMode.NORMAL
                    ControlTileType.DARK_THEME -> darkModeOn
                    ControlTileType.CAST -> quickShareOn
                    ControlTileType.DATA_SAVER -> mobileInfo.dataSaverEnabled
                    ControlTileType.NETWORK_SETTINGS -> wifiInfo.enabled
                    else -> false
                }
                val subtitle = when (cfg.type) {
                    ControlTileType.BATTERY -> "$batteryPct%"
                    ControlTileType.BATTERY_SAVER -> activity.getString(batterySaverMode.labelRes)
                    ControlTileType.DISPLAY_TIMEOUT -> timeoutOpt.shortLabel
                    else -> null
                }
                ControlTileRuntimeState(config = cfg, isActive = isTileActive, subtitle = subtitle)
            }

        if (activeDraggingSliderCount > 0 || isDraggingModule) {
            if (activeDraggingSliderCount > 0) {
                pendingLiveRefreshAfterSliderDrag = true
            }
            if (isDraggingModule) {
                pendingLiveRefreshAfterModuleDrag = true
            }
        } else {
            modulesAdapter.updateSnapshot(
                ControlPanelLiveSnapshot(
                    wifiEnabled = wifiInfo.enabled,
                    wifiConnected = wifiInfo.connected,
                    wifiLabel = wifiInfo.ssid ?: activity.getString(if (wifiInfo.enabled) R.string.cp_on else R.string.cp_off),
                    bluetoothEnabled = btInfo.enabled,
                    bluetoothDeviceLabel = btInfo.pairedDevices.firstOrNull { it.isConnected }?.name,
                    mobileDataActive = mobileInfo.active,
                    mobileCarrierLabel = mobileInfo.carrierName,
                    hotspotEnabled = hotspotInfo.enabled,
                    flashlightOn = torchOn,
                    airplaneOn = airplaneOn,
                    locationOn = locationInfo.enabled,
                    autoRotateOn = autoRotateOn,
                    darkModeOn = darkModeOn,
                    quickShareOn = quickShareOn,
                    privacyDisplayOn = privacyDisplayOn,
                    batterySaverMode = batterySaverMode,
                    screenTimeoutMs = screenTimeoutMs,
                    sleepModeActive = sleepModeActive,
                    sleepTimerRunning = sleepTimerRunning,
                    sleepTimerRemainingLabel = if (sleepTimerRunning) {
                        systemControl.formatSleepTimerRemaining()
                    } else {
                        null
                    },
                    dndOn = dndOn,
                    mediaMuted = mediaMuted,
                    mediaPlaying = mediaPlaying,
                    autoBrightnessEnabled = autoBrightness,
                    brightnessNormalized = brightness,
                    volumeNormalized = volume,
                    matrixTiles = tileStates
                )
            )
        }
        detailPopupController.refreshIfVisible()
        refreshNotificationCenter()
    }

    fun enterEditMode() {
        if (isEditMode) return
        if (currentPage != 0) {
            switchToPage(0, animated = true)
        }
        isEditMode = true
        isResizingModule = false
        modulesAdapter.setEditMode(true)
        binding.cpNormalHeader.visibility = View.GONE
        binding.cpEditHeader.visibility = View.VISIBLE
        binding.btnCpAddControl.visibility = View.VISIBLE
        binding.btnCpGlassTuning.visibility = View.VISIBLE
        binding.cpGlassTuningPanel.visibility = if (isGlassTuningVisible) View.VISIBLE else View.GONE
    }

    fun exitEditMode() {
        if (!isEditMode) return
        resetDragSessionState()
        isEditMode = false
        isResizingModule = false
        isGlassTuningVisible = false
        hideAddControlOverlay()
        modulesAdapter.setEditMode(false)
        binding.cpEditHeader.visibility = View.GONE
        binding.cpNormalHeader.visibility = View.VISIBLE
        binding.btnCpAddControl.visibility = View.GONE
        binding.btnCpGlassTuning.visibility = View.GONE
        binding.cpGlassTuningPanel.visibility = View.GONE
    }

    fun toggleGlassTuningPanel(visible: Boolean? = null) {
        val target = visible ?: !isGlassTuningVisible
        isGlassTuningVisible = target
        binding.cpGlassTuningPanel.visibility = if (isEditMode && target) View.VISIBLE else View.GONE
        if (target) {
            syncGlassTuningSliders(currentTheme)
        }
    }

    fun switchToPage(page: Int, animated: Boolean = true) {
        val targetPage = page.coerceIn(0, 1)
        if (targetPage == 1 && isEditMode) {
            exitEditMode()
        }
        currentPage = targetPage
        updatePagerTabVisuals()
        if (targetPage == 1) {
            refreshNotificationCenter()
        }
        ensurePagerPageWidths()
        val pageWidth = getPagerWidth().toFloat()
        val targetX = -targetPage * pageWidth
        pagerSpring?.cancel()
        if (!animated || pageWidth <= 0f) {
            binding.cpPagerTrack.translationX = targetX
            return
        }
        pagerSpring = SpringAnimation(binding.cpPagerTrack, DynamicAnimation.TRANSLATION_X, targetX).apply {
            spring.stiffness = 460f
            spring.dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
            start()
        }
    }

    fun refreshNotificationCenter() {
        val now = Date()
        binding.notifDateTaglineText.text =
            "${notifDateFormat.format(now)}  ${activity.getString(R.string.notif_center_tagline)}"
        binding.notifStencilClock.updateTimeNow()

        val (batteryPct, isCharging) = systemControl.getBatteryInfo()
        val saverMode = systemControl.getBatterySaverMode()
        binding.notifBatteryPercentText.text = "$batteryPct%"
        binding.notifOwnerStatusText.text = if (isCharging) {
            "Glass Home • Charging"
        } else {
            "Glass Home • ${activity.getString(saverMode.labelRes)}"
        }

        val density = activity.resources.displayMetrics.density
        binding.notifBatteryFill.background = GradientDrawable().apply {
            cornerRadius = 99f * density
            setColor(if (batteryPct <= 20) 0xFFF59E0B.toInt() else 0xF5FFFFFF.toInt())
        }
        binding.notifBatteryTrack.post {
            val trackW = binding.notifBatteryTrack.width
            if (trackW > 0) {
                val fillW = (trackW * (batteryPct / 100f)).roundToInt().coerceIn((6f * density).roundToInt(), trackW)
                val lp = binding.notifBatteryFill.layoutParams
                if (lp.width != fillW) {
                    lp.width = fillW
                    binding.notifBatteryFill.layoutParams = lp
                }
            }
        }

        val telemetry = notificationRepo.getMemoryTelemetry()
        binding.notifTrendSparkline.setMetric(
            label = telemetry.label,
            valueText = telemetry.valueText,
            dataSamples = telemetry.samples,
            isAlert = telemetry.lowMemory
        )

        val torchOn = systemControl.isFlashlightOn()
        binding.btnNotifFlashlight.background = LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(
            context = activity,
            config = currentTheme,
            isActive = torchOn,
            activeColor = 0xFFF59E0B.toInt()
        )
        binding.btnNotifFlashlight.setColorFilter(if (torchOn) 0xFF0F172A.toInt() else Color.WHITE)

        val dndOn = systemControl.isDndEnabled()
        binding.btnNotifFocusPill.background = LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(
            context = activity,
            config = currentTheme,
            cornerRadiusDp = 99f,
            isActive = dndOn,
            activeAccentColor = 0xFF6366F1.toInt()
        )
        binding.notifFocusLabel.setText(
            if (dndOn) R.string.notif_center_focus_dnd_on else R.string.notif_center_focus_pill
        )

        val accessGranted = notificationRepo.isNotificationAccessGranted()
        binding.notifAccessBanner.visibility = if (accessGranted) View.GONE else View.VISIBLE

        val items = notificationRepo.loadNotifications()
        notificationsAdapter.submitItems(items)
        binding.notifEmptyState.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        binding.btnNotifClearAll.isEnabled = items.isNotEmpty()
        binding.btnNotifClearAll.alpha = if (items.isNotEmpty()) 1f else 0.45f
    }

    fun handleBackPressed(): Boolean {
        if (!isOpen) return false
        return when {
            detailPopupController.isOpen() -> {
                detailPopupController.dismiss()
                true
            }
            binding.cpAddControlOverlay.visibility == View.VISIBLE -> {
                hideAddControlOverlay()
                true
            }
            isGlassTuningVisible && isEditMode -> {
                toggleGlassTuningPanel(false)
                true
            }
            isEditMode -> {
                exitEditMode()
                true
            }
            else -> {
                close()
                true
            }
        }
    }

    fun isInteractivePullActive(): Boolean = isInteractivePulling

    fun beginInteractivePullDown(initialPage: Int = 0) {
        if (isOpen || isInteractivePulling) return
        cancelOpenAnimations()
        isInteractivePulling = true
        interactivePullFraction = 0f
        exitEditMode()
        detailPopupController.dismiss()
        currentPage = initialPage.coerceIn(0, 1)
        updatePagerTabVisuals()
        refreshLiveStates()
        binding.cpPermissionBanner.visibility = View.GONE
        val root = binding.controlPanelRoot
        root.visibility = View.VISIBLE
        root.bringToFront()
        ensurePagerPageWidths()
        binding.cpPagerTrack.translationX = -currentPage * getPagerWidth().toFloat()
        applyInteractivePullFrame(0f)
        onPullProgressChanged?.invoke(0f)
    }

    fun updateInteractivePullDown(dragDistancePx: Float) {
        if (!isInteractivePulling) return
        val heightPx = (binding.controlPanelRoot.height.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.heightPixels.coerceAtLeast(800)).toFloat()
        val travelDistance = heightPx * 0.40f
        val fraction = (dragDistancePx / travelDistance).coerceIn(0f, 1.04f)
        interactivePullFraction = fraction
        applyInteractivePullFrame(fraction)
        onPullProgressChanged?.invoke(fraction.coerceIn(0f, 1f))
    }

    fun finishInteractivePullDown(velocityY: Float, commitOpen: Boolean? = null) {
        if (!isInteractivePulling) return
        val shouldOpen = commitOpen ?: (interactivePullFraction >= 0.22f || velocityY >= 520f)
        isInteractivePulling = false
        if (shouldOpen) {
            open(initialPage = currentPage, fromInteractivePull = true)
        } else {
            cancelInteractivePullDownAnimated()
        }
    }

    private fun applyInteractivePullFrame(fraction: Float) {
        val root = binding.controlPanelRoot
        val chrome = binding.cpOverlayChromeContainer
        val heightPx = (root.height.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.heightPixels.coerceAtLeast(800)).toFloat()
        val widthPx = (chrome.width.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.widthPixels.coerceAtLeast(480)).toFloat()
        val clamped = fraction.coerceIn(0f, 1.04f)
        root.alpha = (0.14f + clamped * 0.86f).coerceIn(0f, 1f)
        root.translationY = -heightPx * 0.26f * (1f - clamped)
        chrome.pivotX = widthPx * 0.5f
        chrome.pivotY = 0f
        val scale = (0.93f + 0.07f * clamped).coerceIn(0.93f, 1.005f)
        chrome.scaleX = scale
        chrome.scaleY = scale
    }

    private fun cancelInteractivePullDownAnimated() {
        val root = binding.controlPanelRoot
        val chrome = binding.cpOverlayChromeContainer
        val heightPx = (root.height.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.heightPixels.coerceAtLeast(800)).toFloat()
        onPullProgressChanged?.invoke(0f)
        root.animate()
            .alpha(0f)
            .translationY(-heightPx * 0.26f)
            .setDuration(175L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!isOpen && !isInteractivePulling) {
                    root.visibility = View.GONE
                    root.translationY = 0f
                    root.alpha = 1f
                    chrome.scaleX = 1f
                    chrome.scaleY = 1f
                }
            }
            .start()
    }

    private fun cancelOpenAnimations() {
        staggerPendingRunnable?.let { binding.cpModulesRecycler.removeCallbacks(it) }
        staggerPendingRunnable = null
        rootSpringY?.cancel()
        rootSpringY = null
        chromeScaleXSpring?.cancel()
        chromeScaleXSpring = null
        chromeScaleYSpring?.cancel()
        chromeScaleYSpring = null
        binding.controlPanelRoot.animate().cancel()
        binding.cpOverlayChromeContainer.animate().cancel()
        val rv = binding.cpModulesRecycler
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i)
            child.animate().cancel()
            child.translationY = 0f
            child.alpha = 1f
            child.scaleX = 1f
            child.scaleY = 1f
        }
    }

    private fun animateStaggeredModulesReveal(fromInteractivePull: Boolean) {
        if (currentPage != 0) return
        val rv = binding.cpModulesRecycler
        val density = activity.resources.displayMetrics.density
        val startOffsetPx = if (fromInteractivePull) -8f * density else -14f * density
        val startAlpha = if (fromInteractivePull) 0.72f else 0.42f
        val startScale = if (fromInteractivePull) 0.98f else 0.96f
        val runnable = Runnable {
            if (!isOpen) return@Runnable
            val visibleCount = minOf(rv.childCount, 12)
            for (i in 0 until visibleCount) {
                val child = rv.getChildAt(i) ?: continue
                child.animate().cancel()
                child.translationY = startOffsetPx
                child.alpha = startAlpha
                child.scaleX = startScale
                child.scaleY = startScale
                child.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(i * 18L)
                    .setDuration(220L)
                    .setInterpolator(DecelerateInterpolator(1.6f))
                    .start()
            }
        }
        staggerPendingRunnable = runnable
        rv.post(runnable)
    }

    @JvmOverloads
    fun open(initialPage: Int = 0, fromInteractivePull: Boolean = false) {
        val targetPage = initialPage.coerceIn(0, 1)
        if (isOpen) {
            if (currentPage != targetPage) {
                switchToPage(targetPage, animated = true)
            }
            return
        }
        isInteractivePulling = false
        cancelOpenAnimations()
        isOpen = true
        exitEditMode()
        detailPopupController.dismiss()
        currentPage = targetPage
        updatePagerTabVisuals()
        refreshLiveStates()
        binding.cpPermissionBanner.visibility = View.GONE
        val root = binding.controlPanelRoot
        val chrome = binding.cpOverlayChromeContainer
        root.bringToFront()
        root.visibility = View.VISIBLE
        ensurePagerPageWidths()
        binding.cpPagerTrack.translationX = -currentPage * getPagerWidth().toFloat()

        val heightPx = (root.height.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.heightPixels.coerceAtLeast(1200)).toFloat()
        val widthPx = (chrome.width.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.widthPixels.coerceAtLeast(480)).toFloat()
        chrome.pivotX = widthPx * 0.5f
        chrome.pivotY = 0f

        if (!fromInteractivePull) {
            root.alpha = 0f
            root.translationY = -heightPx * 0.24f
            chrome.scaleX = 0.94f
            chrome.scaleY = 0.94f
        }

        root.animate()
            .alpha(1f)
            .setDuration(if (fromInteractivePull) 130L else 185L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        rootSpringY = SpringAnimation(root, DynamicAnimation.TRANSLATION_Y, 0f).apply {
            spring.stiffness = 340f
            spring.dampingRatio = 0.78f
            start()
        }
        chromeScaleXSpring = SpringAnimation(chrome, DynamicAnimation.SCALE_X, 1f).apply {
            spring.stiffness = 380f
            spring.dampingRatio = 0.76f
            start()
        }
        chromeScaleYSpring = SpringAnimation(chrome, DynamicAnimation.SCALE_Y, 1f).apply {
            spring.stiffness = 380f
            spring.dampingRatio = 0.76f
            start()
        }
        animateStaggeredModulesReveal(fromInteractivePull)
        onVisibilityChanged(true)
    }

    fun close() {
        if (!isOpen && !isInteractivePulling) return
        isOpen = false
        isInteractivePulling = false
        cancelOpenAnimations()
        resetDragSessionState()
        pagerSpring?.cancel()
        detailPopupController.dismiss()
        hideAddControlOverlay()
        if (isEditMode) {
            exitEditMode()
        }
        val root = binding.controlPanelRoot
        val chrome = binding.cpOverlayChromeContainer
        val targetY = -(root.height.takeIf { it > 0 } ?: 1200).toFloat() * 0.26f
        root.animate()
            .alpha(0f)
            .translationY(targetY)
            .setDuration(190L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!isOpen && !isInteractivePulling) {
                    root.visibility = View.GONE
                    root.translationY = 0f
                    root.alpha = 1f
                    chrome.scaleX = 1f
                    chrome.scaleY = 1f
                }
            }
            .start()
        chrome.animate()
            .scaleX(0.95f)
            .scaleY(0.95f)
            .setDuration(180L)
            .setInterpolator(DecelerateInterpolator())
            .start()
        onVisibilityChanged(false)
    }

    fun release() {
        cancelOpenAnimations()
        resetDragSessionState()
        systemControl.unregisterTorchListener()
        pagerSpring?.cancel()
    }

    private fun setupModularGrid() {
        gridLayoutManager = ControlPanelGridLayoutManager(
            context = activity,
            cellProvider = { position -> modulesAdapter.getCellAt(position) },
            editModeProvider = { isEditMode }
        )
        binding.cpModulesRecycler.layoutManager = gridLayoutManager
        (binding.cpModulesRecycler.itemAnimator as? SimpleItemAnimator)?.apply {
            supportsChangeAnimations = false
            moveDuration = 220L
            addDuration = 180L
            removeDuration = 160L
        }
        binding.cpModulesRecycler.adapter = modulesAdapter

        val edgeScrollPx = (52f * activity.resources.displayMetrics.density).roundToInt()
        val scrollStepPx = (14f * activity.resources.displayMetrics.density).roundToInt()
        binding.cpModulesRecycler.setOnDragListener { rv, event ->
            val draggedType = event.localState as? ControlModuleType ?: return@setOnDragListener false
            if (!isEditMode) return@setOnDragListener false
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> {
                    beginModuleDragSession()
                    true
                }
                DragEvent.ACTION_DRAG_LOCATION -> {
                    val recycler = rv as RecyclerView
                    for (i in 0 until recycler.childCount) {
                        val child = recycler.getChildAt(i)
                        if (child.tag == "edit_empty_slot") {
                            val inside = event.x >= child.left && event.x <= child.right &&
                                event.y >= child.top && event.y <= child.bottom
                            if (inside != child.isActivated) {
                                child.isActivated = inside
                                child.animate().scaleX(if (inside) 1.04f else 1f)
                                    .scaleY(if (inside) 1.04f else 1f).setDuration(90L).start()
                            }
                        }
                    }
                    val dy = when {
                        event.y < edgeScrollPx -> -scrollStepPx
                        event.y > rv.height - edgeScrollPx -> scrollStepPx
                        else -> 0
                    }
                    if (dy != 0) {
                        pendingEdgeScrollDy = dy
                        if (!edgeScrollPosted) {
                            edgeScrollPosted = true
                            rv.post {
                                edgeScrollPosted = false
                                val step = pendingEdgeScrollDy
                                pendingEdgeScrollDy = 0
                                if (isEditMode && isDraggingModule && step != 0) {
                                    rv.scrollBy(0, step)
                                }
                            }
                        }
                    }
                    true
                }
                DragEvent.ACTION_DROP -> {
                    val recycler = rv as RecyclerView
                    var handledDrop = false
                    for (i in 0 until recycler.childCount) {
                        val child = recycler.getChildAt(i)
                        if (child.tag == "edit_empty_slot" &&
                            event.x >= child.left && event.x <= child.right &&
                            event.y >= child.top && event.y <= child.bottom
                        ) {
                            child.isActivated = false
                            child.scaleX = 1f
                            child.scaleY = 1f
                            val pos = recycler.getChildAdapterPosition(child)
                            val cell = modulesAdapter.getCellAt(pos) as? ControlGridCell.EmptySlotCell
                            if (cell != null) {
                                enqueueOrRunAfterDrag { moveModuleToSlot(draggedType, cell.row, cell.col) }
                                handledDrop = true
                                break
                            }
                        }
                    }
                    handledDrop
                }
                DragEvent.ACTION_DRAG_EXITED -> {
                    val recycler = rv as RecyclerView
                    for (i in 0 until recycler.childCount) {
                        val child = recycler.getChildAt(i)
                        if (child.tag == "edit_empty_slot" && child.isActivated) {
                            child.isActivated = false
                            child.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                        }
                    }
                    true
                }
                DragEvent.ACTION_DRAG_ENDED -> {
                    scheduleFlushAfterDragEnded(rv)
                    true
                }
                else -> false
            }
        }
        lastSubmittedModules = allModules
        modulesAdapter.submitModules(allModules)
    }

    private fun beginModuleDragSession() {
        binding.cpModulesRecycler.removeCallbacks(dragFallbackRunnable)
        isDraggingModule = true
        dragEndFlushPosted = false
    }

    private fun enqueueOrRunAfterDrag(action: () -> Unit) {
        if (!isDraggingModule) {
            action()
            return
        }
        pendingDragCommit = action
        binding.cpModulesRecycler.removeCallbacks(dragFallbackRunnable)
        binding.cpModulesRecycler.postDelayed(dragFallbackRunnable, 120L)
    }

    private fun scheduleFlushAfterDragEnded(view: View) {
        view.removeCallbacks(dragFallbackRunnable)
        if (!dragEndFlushPosted) {
            dragEndFlushPosted = true
            view.post { flushPendingDragCompletion() }
        }
    }

    private fun flushPendingDragCompletion() {
        binding.cpModulesRecycler.removeCallbacks(dragFallbackRunnable)
        dragEndFlushPosted = false
        if (!isDraggingModule && pendingDragCommit == null) {
            modulesAdapter.clearDragState()
            return
        }
        isDraggingModule = false
        edgeScrollPosted = false
        pendingEdgeScrollDy = 0
        modulesAdapter.clearDragState()

        val commit = pendingDragCommit
        pendingDragCommit = null
        commit?.invoke()

        val pendingMods = pendingModulesAfterDrag
        pendingModulesAfterDrag = null
        if (pendingMods != null && pendingMods != lastSubmittedModules) {
            updateModuleConfigs(pendingMods)
        }

        val pendingTheme = pendingThemeAfterDrag
        pendingThemeAfterDrag = null
        if (pendingTheme != null) {
            modulesAdapter.updateThemeConfig(pendingTheme)
            notificationsAdapter.updateThemeConfig(pendingTheme)
            refreshLiveStates()
        } else if (pendingLiveRefreshAfterModuleDrag) {
            pendingLiveRefreshAfterModuleDrag = false
            refreshLiveStates()
        }
    }

    private fun resetDragSessionState() {
        binding.cpModulesRecycler.removeCallbacks(dragFallbackRunnable)
        isDraggingModule = false
        dragEndFlushPosted = false
        edgeScrollPosted = false
        pendingEdgeScrollDy = 0
        pendingDragCommit = null
        pendingLiveRefreshAfterModuleDrag = false
        pendingModulesAfterDrag = null
        pendingThemeAfterDrag = null
        modulesAdapter.clearDragState()
    }

    private fun commitModuleLayoutChange(updated: List<ControlPanelModuleConfig>) {
        if (!isDraggingModule && binding.cpModulesRecycler.isLaidOut) {
            TransitionManager.beginDelayedTransition(
                binding.cpModulesRecycler,
                ChangeBounds().apply { duration = 210L }
            )
        }
        allModules = updated
        lastSubmittedModules = updated
        prefs.updateControlModules(updated)
        modulesAdapter.submitModules(updated)
    }

    private fun removeModule(type: ControlModuleType) {
        commitModuleLayoutChange(ControlPanelGridEngine.removeModule(allModules, type))
    }

    private fun removeMatrixTile(tileType: ControlTileType) {
        if (currentTiles.count { it.enabled } <= 1) return
        val updated = currentTiles.map { cfg ->
            if (cfg.type == tileType) cfg.copy(enabled = false) else cfg
        }
        currentTiles = updated
        prefs.updateControlTiles(updated)
        refreshLiveStates()
    }

    private fun addModuleBack(type: ControlModuleType) {
        val slot = pendingAddSlot
        pendingAddSlot = null
        val updated = if (slot != null) {
            ControlPanelGridEngine.addModuleAtSlot(allModules, type, slot.first, slot.second)
        } else {
            ControlPanelGridEngine.addModuleAtSlot(allModules, type)
        }
        commitModuleLayoutChange(updated)
        hideAddControlOverlay()
    }

    private fun resizeModule(type: ControlModuleType, newSpanCols: Int, newSizeTier: Int) {
        commitModuleLayoutChange(ControlPanelGridEngine.resizeModule(allModules, type, newSpanCols, newSizeTier))
    }

    private fun setSliderOrientation(type: ControlModuleType, isPortrait: Boolean) {
        commitModuleLayoutChange(ControlPanelGridEngine.setSliderOrientation(allModules, type, isPortrait))
    }

    private fun moveModuleToSlot(type: ControlModuleType, targetRow: Int, targetCol: Int) {
        commitModuleLayoutChange(ControlPanelGridEngine.moveModuleToSlot(allModules, type, targetRow, targetCol))
    }

    private fun swapModules(fromType: ControlModuleType, toType: ControlModuleType) {
        commitModuleLayoutChange(ControlPanelGridEngine.swapModules(allModules, fromType, toType))
    }

    private fun setupHorizontalPager() {
        binding.cpPagerViewport.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if ((right - left) != (oldRight - oldLeft)) {
                ensurePagerPageWidths()
                if (!isOpen) return@addOnLayoutChangeListener
                binding.cpPagerTrack.translationX = -currentPage * getPagerWidth().toFloat()
            }
        }

        binding.cpPagerViewport.callbacks = object : HorizontalSwipePagerLayout.PagerGestureCallbacks {
            override fun canSwipeHorizontally(): Boolean {
                return isOpen &&
                    !isEditMode &&
                    !isResizingModule &&
                    !detailPopupController.isOpen() &&
                    binding.cpAddControlOverlay.visibility != View.VISIBLE
            }

            override fun onHorizontalDragDelta(deltaX: Float) {
                val width = getPagerWidth().toFloat().coerceAtLeast(1f)
                pagerSpring?.cancel()
                val nextX = (binding.cpPagerTrack.translationX + deltaX).coerceIn(-width, 0f)
                binding.cpPagerTrack.translationX = nextX
            }

            override fun onHorizontalDragEnd(totalDeltaX: Float, velocityX: Float) {
                val width = getPagerWidth().toFloat().coerceAtLeast(1f)
                val targetPage = when {
                    velocityX < -420f -> 1
                    velocityX > 420f -> 0
                    totalDeltaX < -width * 0.22f -> 1
                    totalDeltaX > width * 0.22f -> 0
                    else -> {
                        val midpoint = -width * 0.5f
                        if (binding.cpPagerTrack.translationX < midpoint) 1 else 0
                    }
                }
                switchToPage(targetPage, animated = true)
            }
        }

        binding.btnTabControlPanel.setOnClickListener { switchToPage(0, animated = true) }
        binding.btnTabNotifications.setOnClickListener { switchToPage(1, animated = true) }
    }

    private fun getPagerWidth(): Int {
        return binding.cpPagerViewport.width.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.widthPixels.coerceAtLeast(320)
    }

    private fun ensurePagerPageWidths() {
        val pageWidth = getPagerWidth()
        listOf(binding.cpPageControlPanel, binding.notificationCenterPage).forEach { page ->
            val lp = page.layoutParams
            if (lp.width != pageWidth) {
                lp.width = pageWidth
                page.layoutParams = lp
            }
        }
    }

    private fun updatePagerTabVisuals() {
        val density = activity.resources.displayMetrics.density
        val activeBg = GradientDrawable().apply {
            cornerRadius = 99f * density
            setColor(0x45FFFFFF)
            setStroke((1f * density).toInt().coerceAtLeast(1), 0x80FFFFFF.toInt())
        }
        if (currentPage == 0) {
            binding.btnTabControlPanel.background = activeBg
            binding.btnTabControlPanel.setTextColor(Color.WHITE)
            binding.btnTabNotifications.background = null
            binding.btnTabNotifications.setTextColor(0xB8E2E8F0.toInt())
        } else {
            binding.btnTabNotifications.background = activeBg
            binding.btnTabNotifications.setTextColor(Color.WHITE)
            binding.btnTabControlPanel.background = null
            binding.btnTabControlPanel.setTextColor(0xB8E2E8F0.toInt())
        }
    }

    private fun setupNotificationCenter() {
        binding.notifRecyclerView.layoutManager = LinearLayoutManager(activity)
        binding.notifRecyclerView.adapter = notificationsAdapter

        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val pos = viewHolder.bindingAdapterPosition
                val item = notificationsAdapter.getItemAt(pos) ?: return
                notificationRepo.dismissNotification(item)
                refreshNotificationCenter()
            }
        }).attachToRecyclerView(binding.notifRecyclerView)

        binding.notificationCenterContent.setOnClickListener { /* consume inside column */ }
        binding.btnNotifClose.setOnClickListener { close() }
        binding.notifBottomHandle.setOnClickListener { close() }
        binding.btnNotifClearAll.setOnClickListener {
            notificationRepo.clearAllNotifications(notificationsAdapter.getCurrentItems())
            refreshNotificationCenter()
        }
        binding.btnNotifEnableAccess.setOnClickListener {
            notificationRepo.openNotificationAccessSettings()
        }
        binding.btnNotifFlashlight.setOnClickListener {
            toggleTorchWithFeedback()
        }
        binding.btnNotifFocusPill.setOnClickListener {
            toggleDndWithFeedback()
        }
        binding.btnNotifCamera.setOnClickListener {
            close()
            systemControl.openCamera()
        }
    }

    private fun handleNotificationClick(item: GlassNotificationItem) {
        when (item.key) {
            NotificationCenterRepository.KEY_STATUS_BATTERY -> {
                switchToPage(0, animated = true)
                detailPopupController.show(ControlDetailTarget.BatterySaver)
            }
            NotificationCenterRepository.KEY_STATUS_CONNECTIVITY -> {
                switchToPage(0, animated = true)
                detailPopupController.show(ControlDetailTarget.Wifi)
            }
            NotificationCenterRepository.KEY_STATUS_SLEEP_TIMER -> {
                switchToPage(0, animated = true)
                detailPopupController.show(ControlDetailTarget.SleepTimer)
            }
            NotificationCenterRepository.KEY_STATUS_WORKSPACE -> {
                close()
                activity.startActivity(Intent(activity, LauncherSettingsActivity::class.java))
            }
            else -> {
                if (notificationRepo.triggerNotificationAction(item)) {
                    close()
                }
            }
        }
    }

    private fun setupGlassTuningPanel() {
        binding.btnCpGlassTuning.setOnClickListener {
            toggleGlassTuningPanel()
        }
        binding.sliderCpGlassOpacity.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncingGlassTuning) {
                prefs.updateGlassTheme { it.copy(panelOpacity = value.coerceIn(0.10f, 0.90f)) }
                updateGlassTuningLabels(prefs.glassTheme.value)
            }
        }
        binding.sliderCpGlassGlow.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncingGlassTuning) {
                prefs.updateGlassTheme { it.copy(panelGlowIntensity = value.coerceIn(0.20f, 1.0f)) }
                updateGlassTuningLabels(prefs.glassTheme.value)
            }
        }
        binding.sliderCpGlassBlur.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncingGlassTuning) {
                prefs.updateGlassTheme { it.copy(panelBlurRadius = value.coerceIn(0f, 36f)) }
                updateGlassTuningLabels(prefs.glassTheme.value)
            }
        }
        syncGlassTuningSliders(currentTheme)
    }

    private fun syncGlassTuningSliders(cfg: GlassThemeConfig) {
        isSyncingGlassTuning = true
        val snappedOpacity = ((cfg.panelOpacity.coerceIn(0.10f, 0.90f) * 20f).roundToInt() / 20f)
            .coerceIn(0.10f, 0.90f)
        val snappedGlow = ((cfg.panelGlowIntensity.coerceIn(0.20f, 1.0f) * 20f).roundToInt() / 20f)
            .coerceIn(0.20f, 1.00f)
        val snappedBlur = ((cfg.panelBlurRadius.coerceIn(0f, 36f) / 2f).roundToInt() * 2f)
            .coerceIn(0f, 36f)
        binding.sliderCpGlassOpacity.value = snappedOpacity
        binding.sliderCpGlassGlow.value = snappedGlow
        binding.sliderCpGlassBlur.value = snappedBlur
        updateGlassTuningLabels(cfg.copy(panelOpacity = snappedOpacity, panelGlowIntensity = snappedGlow, panelBlurRadius = snappedBlur))
        isSyncingGlassTuning = false
    }

    private fun updateGlassTuningLabels(cfg: GlassThemeConfig) {
        binding.labelCpGlassOpacity.text =
            "${activity.getString(R.string.cp_glass_tuning_opacity)}: ${(cfg.panelOpacity * 100f).roundToInt()}%"
        binding.labelCpGlassGlow.text =
            "${activity.getString(R.string.cp_glass_tuning_glow)}: ${(cfg.panelGlowIntensity * 100f).roundToInt()}%"
        binding.labelCpGlassBlur.text =
            "${activity.getString(R.string.cp_glass_tuning_blur)}: ${cfg.panelBlurRadius.roundToInt()}dp"
    }

    private fun setupTouchFeedback() {
        listOf(
            binding.btnCpLockScreen,
            binding.btnCpEdit,
            binding.btnCpLauncherSettings,
            binding.btnCpClose,
            binding.btnCpEditDone,
            binding.btnCpPanelSettingsGear,
            binding.btnCloseAddControl,
            binding.btnNotifClose,
            binding.btnNotifFlashlight,
            binding.btnNotifCamera
        ).forEach { btn ->
            LiquidGlassTouchHelper.attachPressEffect(btn, isCircle = true, pressedScale = 0.94f)
        }
        LiquidGlassTouchHelper.attachPressEffect(binding.btnCpEditReset, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnCpAddControl, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnCpGlassTuning, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnCpResetPanelLayout, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnDoneAddControl, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnNotifFocusPill, cornerRadiusDp = 99f, pressedScale = 0.95f)
    }

    private fun setupStaticButtons() {
        binding.btnCpClose.setOnClickListener { close() }
        binding.cpBottomHandle.setOnClickListener {
            if (!isEditMode) close()
        }
        binding.controlPanelRoot.setOnClickListener {
            if (!isEditMode) close()
        }
        binding.controlPanelContent.setOnClickListener { /* consume inside card area */ }

        binding.btnCpLockScreen.setOnClickListener {
            close()
            onLockScreenRequested()
        }
        binding.btnCpEdit.setOnClickListener { enterEditMode() }
        binding.btnCpEditDone.setOnClickListener { exitEditMode() }
        binding.btnCpPanelSettingsGear.setOnClickListener {
            close()
            activity.startActivity(Intent(activity, ControlPanelSettingsActivity::class.java))
        }
        binding.btnCpLauncherSettings.setOnClickListener {
            close()
            activity.startActivity(Intent(activity, LauncherSettingsActivity::class.java))
        }

        binding.btnCpAddControl.setOnClickListener {
            pendingAddSlot = null
            showAddControlOverlay()
        }
        binding.cpAddControlOverlay.setOnClickListener { hideAddControlOverlay() }
        binding.cpAddControlCard.setOnClickListener { /* consume */ }
        binding.btnCloseAddControl.setOnClickListener { hideAddControlOverlay() }
        binding.btnDoneAddControl.setOnClickListener { hideAddControlOverlay() }
        binding.btnCpEditReset.setOnClickListener {
            resetControlPanelLayoutToDefaults(closeAddOverlay = false)
        }
        binding.btnCpResetPanelLayout.setOnClickListener {
            resetControlPanelLayoutToDefaults(closeAddOverlay = true)
        }

        val swipeUpDetector = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (isEditMode || detailPopupController.isOpen() || e1 == null) return false
                val dy = e2.y - e1.y
                val dx = e2.x - e1.x
                if (dy < -110f && kotlin.math.abs(dy) > kotlin.math.abs(dx) && kotlin.math.abs(velocityY) > 250f) {
                    close()
                    return true
                }
                return false
            }
        })
        binding.cpBottomHandle.setOnTouchListener { _, ev ->
            swipeUpDetector.onTouchEvent(ev)
            false
        }

        binding.btnCpGrantPermission.setOnClickListener {
            pendingPermissionAction?.invoke()
            binding.cpPermissionBanner.visibility = View.GONE
        }
    }

    private fun showAddControlOverlay() {
        populateAddControlList()
        binding.cpAddControlOverlay.bringToFront()
        binding.cpAddControlOverlay.visibility = View.VISIBLE
        binding.cpAddControlOverlay.alpha = 0f
        binding.cpAddControlOverlay.animate().alpha(1f).setDuration(170L).start()
    }

    private fun hideAddControlOverlay() {
        pendingAddSlot = null
        if (binding.cpAddControlOverlay.visibility != View.VISIBLE) return
        binding.cpAddControlOverlay.visibility = View.GONE
    }

    private fun resetControlPanelLayoutToDefaults(closeAddOverlay: Boolean) {
        pendingAddSlot = null
        prefs.resetControlModulesToDefaults()
        prefs.resetControlTilesToDefaults()
        allModules = prefs.controlModules.value
        currentTiles = prefs.controlTiles.value
        lastSubmittedModules = allModules
        modulesAdapter.submitModules(allModules)
        refreshLiveStates()
        if (closeAddOverlay) {
            hideAddControlOverlay()
        } else if (binding.cpAddControlOverlay.visibility == View.VISIBLE) {
            populateAddControlList()
        }
        Toast.makeText(activity, R.string.cp_reset_panel_done, Toast.LENGTH_SHORT).show()
    }

    private fun populateAddControlList() {
        val list = binding.cpAddControlList
        list.removeAllViews()
        val density = activity.resources.displayMetrics.density

        // Hidden/addable controls first so clicking the first available card immediately adds a control back,
        // followed by active controls that can be removed cleanly with the frosted (-) badge.
        val hiddenModules = allModules.filter { !it.enabled }.sortedBy { it.order }
        val activeModules = allModules.filter { it.enabled }.sortedBy { it.order }
        val orderedModules = hiddenModules + activeModules

        if (orderedModules.isEmpty()) {
            list.addView(TextView(activity).apply {
                setText(R.string.cp_no_hidden_controls)
                setTextColor(0xD8E2E8F0.toInt())
                textSize = 13.5f
                gravity = Gravity.CENTER
                setPadding(0, (20 * density).toInt(), 0, (20 * density).toInt())
            })
            return
        }

        val wifiSsid = systemControl.getWifiDetailInfo().ssid
        val btDevice = systemControl.getBluetoothDetailInfo().pairedDevices.firstOrNull { it.isConnected }?.name

        orderedModules.chunked(2).forEach { pair ->
            val rowContainer = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 2f
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (10f * density).roundToInt()
                }
            }

            pair.forEachIndexed { colIndex, cfg ->
                val isAddable = !cfg.enabled
                val cardWrapper = FrameLayout(activity).apply {
                    clipChildren = false
                    clipToPadding = false
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        (66f * density).roundToInt(),
                        1f
                    ).apply {
                        if (colIndex == 0) {
                            marginEnd = (5f * density).roundToInt()
                        } else {
                            marginStart = (5f * density).roundToInt()
                        }
                    }
                }

                val pillBody = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(
                        context = activity,
                        config = currentTheme,
                        cornerRadiusDp = 99f,
                        isActive = cfg.enabled
                    )
                    setPadding(
                        (10f * density).roundToInt(),
                        (8f * density).roundToInt(),
                        (10f * density).roundToInt(),
                        (8f * density).roundToInt()
                    )
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }

                val iconCircle = FrameLayout(activity).apply {
                    background = LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(
                        context = activity,
                        config = currentTheme,
                        isActive = cfg.enabled
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        (38f * density).roundToInt(),
                        (38f * density).roundToInt()
                    )
                }
                val iconView = ImageView(activity).apply {
                    setImageResource(cfg.type.iconRes)
                    setColorFilter(if (cfg.enabled) 0xFF0F172A.toInt() else Color.WHITE)
                    layoutParams = FrameLayout.LayoutParams(
                        (19f * density).roundToInt(),
                        (19f * density).roundToInt(),
                        Gravity.CENTER
                    )
                }
                iconCircle.addView(iconView)

                val textCol = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(
                        (8f * density).roundToInt(),
                        0,
                        (4f * density).roundToInt(),
                        0
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                    )
                }
                val titleView = TextView(activity).apply {
                    setText(cfg.type.labelRes)
                    setTextColor(Color.WHITE)
                    textSize = 12.5f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                textCol.addView(titleView)

                val subLabel = when {
                    isAddable -> activity.getString(R.string.cp_add_control)
                    cfg.type == ControlModuleType.WIFI_PILL -> wifiSsid
                    cfg.type == ControlModuleType.BLUETOOTH_PILL -> btDevice
                    else -> null
                }
                if (!subLabel.isNullOrBlank()) {
                    val subView = TextView(activity).apply {
                        text = subLabel
                        setTextColor(if (isAddable) 0xFFBAE6FD.toInt() else 0xD2E2E8F0.toInt())
                        textSize = 10.5f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }
                    textCol.addView(subView)
                }

                val indicatorDash = View(activity).apply {
                    background = GradientDrawable().apply {
                        cornerRadius = 99f * density
                        setColor(if (cfg.enabled) 0xE6FFFFFF.toInt() else 0x80E2E8F0.toInt())
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        (18f * density).roundToInt(),
                        (3f * density).roundToInt()
                    ).apply {
                        topMargin = (3f * density).roundToInt()
                    }
                }
                textCol.addView(indicatorDash)

                val chevronCircle = ImageView(activity).apply {
                    setImageResource(R.drawable.ic_chevron_right)
                    setColorFilter(Color.WHITE)
                    val pad = (4f * density).roundToInt()
                    setPadding(pad, pad, pad, pad)
                    background = LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(
                        context = activity,
                        config = currentTheme,
                        isActive = false
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        (22f * density).roundToInt(),
                        (22f * density).roundToInt()
                    )
                }

                pillBody.addView(iconCircle)
                pillBody.addView(textCol)
                pillBody.addView(chevronCircle)
                cardWrapper.addView(pillBody)

                val cornerBadge = ImageView(activity).apply {
                    val badgeSize = (22f * density).roundToInt()
                    elevation = 6f * density
                    isClickable = true
                    isFocusable = true
                    if (isAddable) {
                        setImageResource(R.drawable.edit_empty_slot_plus)
                        setColorFilter(0xFF0F172A.toInt())
                        val pad = (4f * density).roundToInt()
                        setPadding(pad, pad, pad, pad)
                        background = LiquidGlassSurfaceHelper.createEditRotateBadgeDrawable(activity)
                        contentDescription = activity.getString(R.string.cp_add_control)
                    } else {
                        setImageDrawable(LiquidGlassSurfaceHelper.createRemoveBadgeDrawable(activity))
                        contentDescription = activity.getString(R.string.edit_tile_remove_desc)
                    }
                    layoutParams = FrameLayout.LayoutParams(
                        badgeSize,
                        badgeSize,
                        Gravity.TOP or Gravity.START
                    ).apply {
                        marginStart = (-3f * density).roundToInt()
                        topMargin = (-3f * density).roundToInt()
                    }
                }
                cardWrapper.addView(cornerBadge)

                LiquidGlassTouchHelper.attachPressEffect(cardWrapper, cornerRadiusDp = 99f, pressedScale = 0.96f)
                if (isAddable) {
                    val addAction = View.OnClickListener { addModuleBack(cfg.type) }
                    cardWrapper.setOnClickListener(addAction)
                    cornerBadge.setOnClickListener(addAction)
                } else {
                    cornerBadge.setOnClickListener {
                        removeModule(cfg.type)
                        populateAddControlList()
                    }
                    cardWrapper.setOnClickListener {
                        hideAddControlOverlay()
                        openModuleDetailPopup(cfg.type)
                    }
                }

                rowContainer.addView(cardWrapper)
            }

            if (pair.size == 1) {
                rowContainer.addView(View(activity).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        (66f * density).roundToInt(),
                        1f
                    ).apply {
                        marginStart = (5f * density).roundToInt()
                    }
                })
            }

            list.addView(rowContainer)
        }
    }

    private fun handleToggleActionFeedback(result: ToggleActionResult) {
        when (result) {
            is ToggleActionResult.SystemRestricted -> {
                Toast.makeText(activity, result.reason, Toast.LENGTH_SHORT).show()
            }
            is ToggleActionResult.NeedsPermission -> {
                if (result.permissionHint == android.Manifest.permission.BLUETOOTH_CONNECT) {
                    onRequestBluetoothPermission()
                } else {
                    Toast.makeText(activity, result.permissionHint, Toast.LENGTH_SHORT).show()
                }
            }
            is ToggleActionResult.Applied -> Unit
        }
    }

    private fun handleModuleInPlaceToggle(type: ControlModuleType) {
        when (type) {
            ControlModuleType.WIFI_PILL -> {
                systemControl.openWifiSystemSettings()
                refreshLiveStates()
            }
            ControlModuleType.MOBILE_DATA_PILL -> {
                val res = systemControl.toggleMobileDataDirect()
                handleToggleActionFeedback(res)
                refreshLiveStates()
            }
            ControlModuleType.BLUETOOTH_PILL -> {
                systemControl.openBluetoothSettings()
                refreshLiveStates()
            }
            ControlModuleType.HOTSPOT_PILL -> {
                val res = systemControl.toggleHotspotDirect()
                if (res is ToggleActionResult.Applied) {
                    val hs = systemControl.getHotspotDetailInfo()
                    emitToggleIsland(
                        kind = DynamicIslandAlertKind.HOTSPOT,
                        title = activity.getString(R.string.cp_hotspot),
                        badgeText = activity.getString(if (hs.enabled) R.string.cp_on else R.string.cp_off),
                        isActive = hs.enabled,
                        accentColor = if (hs.enabled) 0xFF22C55E.toInt() else 0xFF9CA3AF.toInt()
                    )
                } else {
                    handleToggleActionFeedback(res)
                }
                refreshLiveStates()
            }
            ControlModuleType.FLASHLIGHT_PILL -> toggleTorchWithFeedback()
            ControlModuleType.DND_CIRCLE -> toggleDndWithFeedback()
            ControlModuleType.SOUND_CIRCLE -> {
                systemControl.toggleMediaMute()
                refreshLiveStates()
            }
            ControlModuleType.AIRPLANE_PILL -> {
                val res = systemControl.toggleAirplaneDirect()
                if (res is ToggleActionResult.Applied) {
                    val airOn = systemControl.isAirplaneModeOn()
                    emitToggleIsland(
                        kind = DynamicIslandAlertKind.AIRPLANE,
                        title = activity.getString(R.string.cp_airplane),
                        badgeText = activity.getString(if (airOn) R.string.cp_on else R.string.cp_off),
                        isActive = airOn,
                        accentColor = if (airOn) 0xFFF59E0B.toInt() else 0xFF9CA3AF.toInt()
                    )
                    refreshLiveStates()
                } else {
                    systemControl.openAirplaneModeSettings()
                }
            }
            ControlModuleType.LOCATION_PILL -> {
                val res = systemControl.toggleLocationDirect()
                handleToggleActionFeedback(res)
                refreshLiveStates()
            }
            ControlModuleType.AUTO_ROTATE_PILL -> toggleAutoRotateWithFeedback()
            ControlModuleType.DARK_MODE_PILL -> {
                val res = systemControl.toggleDarkModeDirect()
                handleToggleActionFeedback(res)
                refreshLiveStates()
            }
            ControlModuleType.PRIVACY_DISPLAY_PILL -> {
                systemControl.togglePrivacyDisplayInPlace()
                refreshLiveStates()
            }
            ControlModuleType.SMART_VIEW_PILL -> {
                systemControl.toggleQuickShareInPlace()
                refreshLiveStates()
            }
            ControlModuleType.NEARBY_DEVICES_PILL -> detailPopupController.show(ControlDetailTarget.NearbyDevices)
            ControlModuleType.SMART_THINGS_PILL -> detailPopupController.show(ControlDetailTarget.SmartThings)
            ControlModuleType.BATTERY_SAVER_PILL -> {
                val res = systemControl.toggleBatterySaverDirect()
                val mode = systemControl.getBatterySaverMode()
                emitToggleIsland(
                    kind = DynamicIslandAlertKind.BATTERY_SAVER,
                    title = activity.getString(R.string.cp_tile_battery_saver),
                    badgeText = (res as? ToggleActionResult.Applied)?.statusMessage
                        ?: activity.getString(mode.labelRes),
                    isActive = mode != BatterySaverMode.NORMAL,
                    accentColor = if (mode != BatterySaverMode.NORMAL) 0xFFF59E0B.toInt() else 0xFF9CA3AF.toInt()
                )
                refreshLiveStates()
            }
            ControlModuleType.SLEEP_TIMER_PILL -> {
                val res = systemControl.toggleSleepModeDirect()
                val active = (res as? ToggleActionResult.Applied)?.newStateActive == true
                emitToggleIsland(
                    kind = DynamicIslandAlertKind.SLEEP_TIMER,
                    title = activity.getString(R.string.cp_sleep_mode_title),
                    badgeText = activity.getString(if (active) R.string.cp_on else R.string.cp_off),
                    isActive = active,
                    accentColor = if (active) 0xFF6366F1.toInt() else 0xFF9CA3AF.toInt()
                )
                refreshLiveStates()
            }
            else -> Unit
        }
    }

    private fun openModuleDetailPopup(type: ControlModuleType) {
        val target = when (type) {
            ControlModuleType.WIFI_PILL -> ControlDetailTarget.Wifi
            ControlModuleType.MOBILE_DATA_PILL -> ControlDetailTarget.MobileData
            ControlModuleType.BLUETOOTH_PILL -> ControlDetailTarget.Bluetooth
            ControlModuleType.HOTSPOT_PILL -> ControlDetailTarget.Hotspot
            ControlModuleType.DND_CIRCLE -> ControlDetailTarget.DoNotDisturb
            ControlModuleType.FLASHLIGHT_PILL -> ControlDetailTarget.Flashlight
            ControlModuleType.AIRPLANE_PILL -> ControlDetailTarget.Airplane
            ControlModuleType.LOCATION_PILL -> ControlDetailTarget.Location
            ControlModuleType.AUTO_ROTATE_PILL -> ControlDetailTarget.AutoRotate
            ControlModuleType.SOUND_CIRCLE -> ControlDetailTarget.SoundMute
            ControlModuleType.DARK_MODE_PILL -> ControlDetailTarget.DarkMode
            ControlModuleType.PRIVACY_DISPLAY_PILL -> ControlDetailTarget.PrivacyDisplay
            ControlModuleType.SMART_VIEW_PILL -> ControlDetailTarget.QuickShare
            ControlModuleType.NEARBY_DEVICES_PILL -> ControlDetailTarget.NearbyDevices
            ControlModuleType.SMART_THINGS_PILL -> ControlDetailTarget.SmartThings
            ControlModuleType.BATTERY_SAVER_PILL -> ControlDetailTarget.BatterySaver
            ControlModuleType.SLEEP_TIMER_PILL -> ControlDetailTarget.SleepTimer
            else -> null
        } ?: return
        detailPopupController.show(target)
    }

    private fun handleTileAction(type: ControlTileType) {
        when (type) {
            ControlTileType.LOCK_SCREEN -> {
                close()
                onLockScreenRequested()
            }
            ControlTileType.QUICK_AIRPLANE -> handleModuleInPlaceToggle(ControlModuleType.AIRPLANE_PILL)
            ControlTileType.QUICK_FLASHLIGHT -> toggleTorchWithFeedback()
            ControlTileType.QUICK_MOBILE_DATA -> handleModuleInPlaceToggle(ControlModuleType.MOBILE_DATA_PILL)
            ControlTileType.QUICK_HOTSPOT -> handleModuleInPlaceToggle(ControlModuleType.HOTSPOT_PILL)
            ControlTileType.QUICK_LOCATION -> handleModuleInPlaceToggle(ControlModuleType.LOCATION_PILL)
            ControlTileType.CAMERA -> {
                close()
                systemControl.openCamera()
            }
            ControlTileType.ALARM -> {
                close()
                systemControl.openAlarmClock()
            }
            ControlTileType.CALCULATOR -> {
                close()
                systemControl.openCalculator()
            }
            ControlTileType.BATTERY -> detailPopupController.show(ControlDetailTarget.BatterySaver)
            ControlTileType.DISPLAY_TIMEOUT -> detailPopupController.show(ControlDetailTarget.SleepTimer)
            ControlTileType.SOUND_PANEL -> {
                systemControl.toggleMediaMute()
                refreshLiveStates()
            }
            ControlTileType.NETWORK_SETTINGS -> handleModuleInPlaceToggle(ControlModuleType.WIFI_PILL)
            ControlTileType.SETTINGS -> {
                close()
                activity.startActivity(Intent(activity, LauncherSettingsActivity::class.java))
            }
            ControlTileType.QR_SCANNER -> {
                close()
                systemControl.openQrScanner()
            }
            ControlTileType.BATTERY_SAVER -> handleModuleInPlaceToggle(ControlModuleType.BATTERY_SAVER_PILL)
            ControlTileType.CAST -> {
                systemControl.toggleQuickShareInPlace()
                refreshLiveStates()
            }
            ControlTileType.DARK_THEME -> handleModuleInPlaceToggle(ControlModuleType.DARK_MODE_PILL)
            ControlTileType.DATA_SAVER -> {
                val res = systemControl.toggleDataSaverDirect()
                handleToggleActionFeedback(res)
                refreshLiveStates()
            }
            ControlTileType.STORAGE -> detailPopupController.show(ControlDetailTarget.MatrixTile(ControlTileType.STORAGE))
        }
    }

    private fun toggleTorchWithFeedback() {
        val result = systemControl.toggleFlashlight()
        if (result == null) {
            Toast.makeText(activity, R.string.cp_torch_unavailable, Toast.LENGTH_SHORT).show()
        } else {
            emitToggleIsland(
                kind = DynamicIslandAlertKind.FLASHLIGHT,
                title = activity.getString(R.string.cp_flashlight),
                badgeText = activity.getString(if (result) R.string.cp_on else R.string.cp_off),
                isActive = result,
                accentColor = if (result) 0xFFF59E0B.toInt() else 0xFF9CA3AF.toInt()
            )
            refreshLiveStates()
        }
    }

    private fun toggleDndWithFeedback() {
        if (!systemControl.toggleDnd()) {
            showPermissionBanner(R.string.cp_dnd_permission_prompt) {
                systemControl.openDndAccessSettings()
            }
        } else {
            val dndOn = systemControl.isDndEnabled()
            emitToggleIsland(
                kind = DynamicIslandAlertKind.DND_FOCUS,
                title = activity.getString(R.string.cp_dnd),
                badgeText = activity.getString(if (dndOn) R.string.cp_on else R.string.cp_off),
                isActive = dndOn,
                accentColor = if (dndOn) 0xFFA855F7.toInt() else 0xFF9CA3AF.toInt()
            )
            refreshLiveStates()
        }
    }

    private fun toggleAutoRotateWithFeedback() {
        if (!systemControl.toggleAutoRotate()) {
            showPermissionBanner(R.string.cp_write_settings_prompt) {
                systemControl.openWriteSettingsPermission()
            }
        } else {
            refreshLiveStates()
        }
    }

    private fun showPermissionBanner(messageRes: Int, action: () -> Unit) {
        pendingPermissionAction = action
        binding.cpPermissionText.setText(messageRes)
        binding.cpPermissionBanner.visibility = View.VISIBLE
    }

    private fun emitToggleIsland(
        kind: DynamicIslandAlertKind,
        title: String,
        badgeText: String,
        isActive: Boolean,
        accentColor: Int,
        progressFraction: Float? = null
    ) {
        DynamicIslandEventBus.emit(
            DynamicIslandEventBus.Command.PostSystemToggle(
                kind = kind,
                title = title,
                badgeText = badgeText,
                isActive = isActive,
                accentColor = accentColor,
                progressFraction = progressFraction
            )
        )
    }

    private fun emitMusicIslandEvent(isPlaying: Boolean) {
        DynamicIslandEventBus.emit(
            DynamicIslandEventBus.Command.PostEvent(
                event = DynamicIslandEvent.Music(
                    id = DynamicIslandEvent.ID_MUSIC,
                    title = activity.getString(if (isPlaying) R.string.cp_playing_audio else R.string.cp_not_playing),
                    artist = activity.getString(R.string.cp_media_output),
                    elapsedSeconds = 0,
                    isPlaying = isPlaying
                ),
                makeCurrent = true
            )
        )
    }
}
