package com.example.ui.launcher

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import com.example.R
import com.example.ai.AppCheckInitializer
import com.example.ai.DepthWallpaperComposer
import com.example.data.AodRepository
import com.example.data.AppRepository
import com.example.data.AppShortcutCatalog
import com.example.data.AutoDepthWallpaperRepository
import com.example.data.DynamicIslandEventBus
import com.example.ui.aod.AodSleepController
import com.example.ui.aod.FloatingLockButtonController
import com.example.data.HeavyAppGuard
import com.example.data.LaunchOutcome
import com.example.data.LauncherPreferences
import com.example.data.MiniAppResolver
import com.example.data.PopupGuardDecision
import com.example.data.PopupLaunchEngine
import com.example.data.SystemControlRepository
import com.example.databinding.ActivityMainBinding
import com.example.model.AodMediaSnapshot
import com.example.model.AppItem
import com.example.model.AppWidgetSizePreset
import com.example.model.AppWidgetTileConfig
import com.example.model.AutoDepthWallpaperState
import com.example.model.BatterySaverMode
import com.example.model.ControlPanelBarConfig
import com.example.model.ControlPanelBarPlacement
import com.example.model.DepthWallpaperConfig
import com.example.model.DynamicIslandEvent
import com.example.model.GeneratedWallpaperItem
import com.example.model.GestureAction
import com.example.model.GlassThemeConfig
import com.example.model.LaunchMode
import com.example.model.LauncherLayoutConfig
import com.example.model.MiniAppType
import com.example.model.PerAppPopupPolicy
import com.example.model.RecentAppEntry
import com.example.model.ResolvedMiniApp
import com.example.model.WallpaperPreset
import com.example.ui.controlpanel.ControlPanelController
import com.example.ui.controlpanel.ControlPanelSettingsActivity
import com.example.ui.glass.LiquidGlassIconEngine
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import com.example.ui.glass.WallpaperParallaxController
import com.example.ui.glass.WallpaperRenderer
import com.example.ui.home.HomeAppWidgetController
import com.example.ui.island.DynamicIslandController
import com.example.ui.lockscreen.LockScreenController
import com.example.ui.miniapp.MiniAppContentFactory
import com.example.ui.popup.AppQuickActionMenuController
import com.example.ui.popup.ExternalAppLimitationDialog
import com.example.ui.popup.ExternalAppNoticeAction
import com.example.ui.popup.FloatingPopupWindowController
import com.example.ui.popup.FullscreenAppController
import com.example.ui.popup.HeavyAppWarningDialog
import com.example.ui.popup.HeavyWarningAction
import com.example.ui.popup.HomeWidgetKind
import com.example.ui.popup.SplitWorkspaceController
import com.example.ui.recents.CoexistenceNavOverlayController
import com.example.ui.recents.RecentsController
import com.example.ui.recents.RecentsSettingsActivity
import com.example.ui.settings.LauncherSettingsActivity
import com.example.ui.settings.LauncherSettingsDetailActivity
import com.example.ui.vault.AppVaultController
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SHOW_LOCK_SCREEN = "extra_show_lock_screen"
        const val EXTRA_SHOW_RECENTS = "extra_show_recents"
        internal const val CP_BLUR_SCRIM_LOCK = 0x55060B18
        internal const val CP_BLUR_SCRIM_HOME = 0x220A1324
        internal const val CP_FALLBACK_SCRIM_COLOR = 0xB8060B18.toInt()
        internal const val CP_PULL_MAX_ALPHA_BLUR = 120
        internal const val CP_PULL_MAX_ALPHA_FALLBACK = 188

        internal fun resolveControlPanelScrimColor(
            isLockOrOverlay: Boolean,
            renderEffectActive: Boolean
        ): Int = when {
            !renderEffectActive -> CP_FALLBACK_SCRIM_COLOR
            isLockOrOverlay -> CP_BLUR_SCRIM_LOCK
            else -> CP_BLUR_SCRIM_HOME
        }

        @Volatile
        private var cachedTestFloralWallpaper: android.graphics.Bitmap? = null
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: LauncherPreferences
    private lateinit var aodRepo: AodRepository
    private lateinit var autoDepthRepo: AutoDepthWallpaperRepository
    private lateinit var appRepo: AppRepository
    private lateinit var popupEngine: PopupLaunchEngine
    private lateinit var systemControl: SystemControlRepository
    private lateinit var controlPanelController: ControlPanelController
    private lateinit var floatingPopupController: FloatingPopupWindowController
    private lateinit var fullscreenAppController: FullscreenAppController
    private lateinit var splitWorkspaceController: SplitWorkspaceController
    private lateinit var appQuickMenuController: AppQuickActionMenuController
    private lateinit var recentsController: RecentsController
    private lateinit var coexistNavController: CoexistenceNavOverlayController
    private lateinit var lockScreenController: LockScreenController
    private lateinit var aodSleepController: AodSleepController
    private lateinit var floatingLockController: FloatingLockButtonController
    private lateinit var dynamicIslandController: DynamicIslandController
    private lateinit var wallpaperParallaxController: WallpaperParallaxController
    private lateinit var appVaultController: AppVaultController
    private lateinit var homeAppWidgetController: HomeAppWidgetController

    private var lastHomeAutoDepthWallpaperId: String? = null
    private var lastHomeAutoDepthSubjectShown: Boolean? = null

    private val lockAutoDepthPhotoPickerLauncher = registerForActivityResult(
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
                autoDepthRepo.generateAndSaveFromUri(
                    context = this@MainActivity,
                    uriString = uri.toString()
                )
            }
        }
    }

    private lateinit var homeAdapter: AppGridAdapter
    private lateinit var homeAuxAdapter: AppGridAdapter
    private lateinit var dockAdapter: AppGridAdapter
    private lateinit var drawerAdapter: AppGridAdapter

    private var allApps: List<AppItem> = emptyList()
    private var isDrawerOpen = false
    private var isHomeEditMode = false
    private var isClockResizeSelected = false
    private var currentHomePage = 0
    private val homePageHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var edgePageTurnRunnable: Runnable? = null
    private var pendingEdgeTurnDirection = 0
    private var isScrubbingAlphabet = false
    private var isDrawerPullClosing = false
    private var drawerPullDownStartY = 0f
    private var drawerPullVelocityTracker: VelocityTracker? = null
    private lateinit var homeScaleDetector: ScaleGestureDetector
    private lateinit var clockGestureDetector: GestureDetector
    private lateinit var homeGestureDetector: GestureDetector
    private var trackingClockGesture = false
    private var trackingHomeGesture = false
    private var currentLayoutConfig = LauncherLayoutConfig()
    private var currentThemeConfig = GlassThemeConfig()
    private var currentControlPanelBarConfig = ControlPanelBarConfig()

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("EEE, d MMM", Locale.getDefault())

    private var pendingCameraPermissionCallback: (() -> Unit)? = null
    private var rootTouchDownX = 0f
    private var rootTouchDownY = 0f
    private var trackingRootHomeSwipe = false
    private var touchStartedInFloatingPopup = false
    private var touchStartedInDynamicIsland = false
    private var touchStartedInControlPanelBar = false
    private var cpBarSwipeTriggered = false
    private var interactivePullMode = 0 // 0=none, 1=controlPanelBar, 2=homeWorkspace
    private var workspacePullStartDy = 0f
    private var pullVelocityTracker: VelocityTracker? = null
    private var lastStatusBarTopPx = 0
    private var lastNavBarBottomPx = 0
    private var lastDisplayCutoutRect: Rect? = null
    private var pendingDrawerDragItem: AppItem? = null
    private var pendingDrawerDragStartX = 0f
    private var pendingDrawerDragStartY = 0f
    private var activeDrawerDragItem: AppItem? = null
    private var activeHomeDragItem: AppItem? = null
    private var activeHomeDragSourcePage: Int = 0
    private var activeHomeDragFromDock: Boolean = false
    private var activeHomeDragSourceView: View? = null
    private var isHomeIconDragging = false
    private var activeAppWidgetResizePackage: String? = null

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && ::controlPanelController.isInitialized) {
            controlPanelController.refreshLiveStates()
        }
        if (!::controlPanelController.isInitialized || !controlPanelController.isDetailPopupOpen()) {
            systemControl.openBluetoothSettings()
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingCameraPermissionCallback?.invoke()
        } else {
            Toast.makeText(this, R.string.camera_permission_rationale, Toast.LENGTH_SHORT).show()
        }
        pendingCameraPermissionCallback = null
    }

    private val appWidgetBindLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (::homeAppWidgetController.isInitialized) {
            val widgetId = result.data?.getIntExtra(
                android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID,
                android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID
            ) ?: android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID
            homeAppWidgetController.handleBindResult(
                granted = result.resultCode == RESULT_OK,
                returnedWidgetId = widgetId
            )
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            reloadInstalledApps()
        }
    }

    private val systemStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateHomeClock()
            if (::lockScreenController.isInitialized) {
                lockScreenController.refreshClock()
                lockScreenController.refreshFlashlightUi()
            }
            if (::controlPanelController.isInitialized && controlPanelController.isPanelOpen()) {
                controlPanelController.refreshLiveStates()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppCheckInitializer.configureAppCheck(this, intent)
        enableEdgeToEdge()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = LauncherPreferences.getInstance(this)
        appRepo = AppRepository(this)
        popupEngine = PopupLaunchEngine(this, appRepo)
        systemControl = SystemControlRepository(this)
        homeAppWidgetController = HomeAppWidgetController(
            context = this,
            onLaunchBindPermission = { intent -> appWidgetBindLauncher.launch(intent) },
            onWidgetBound = { placed ->
                prefs.addPlacedAppWidget(placed)
                Toast.makeText(
                    this,
                    getString(R.string.widgets_added_fmt, placed.label.ifBlank { getString(R.string.widgets_picker_title) }),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onWidgetBindFailed = {
                Toast.makeText(this, R.string.widgets_bind_denied, Toast.LENGTH_SHORT).show()
            }
        )
        autoDepthRepo = AutoDepthWallpaperRepository.getInstance(this)
        aodRepo = AodRepository.getInstance(this)

        setupInsets()
        setupWallpaperParallax()
        setupAdapters()
        setupControlPanel()
        setupFloatingAndSplitWorkspace()
        setupQuickActionMenu()
        setupRecents()
        setupLockScreen()
        setupAodSleepOverlay()
        setupFloatingLockButton()
        setupDynamicIsland()
        setupAppVault()
        setupDrawer()
        setupHomeGesturesAndButtons()
        setupBackNavigation()
        observePreferences()
        applyControlPanelBarConfig(prefs.controlPanelBarConfig.value)
        updateDynamicIslandInsets()
        reloadInstalledApps()
        updateHomeClock()

        if (intent?.getBooleanExtra(EXTRA_SHOW_LOCK_SCREEN, false) == true ||
            prefs.fingerprintLockConfig.value.lockOnLaunch
        ) {
            openLockScreen(animated = false)
        } else if (intent?.getBooleanExtra(EXTRA_SHOW_RECENTS, false) == true) {
            binding.rootContainer.post { openRecentApps() }
        }
    }

    private fun setupWallpaperParallax() {
        wallpaperParallaxController = WallpaperParallaxController(
            context = this,
            farLayer = binding.wallpaperLayerFar,
            midLayer = binding.wallpaperLayerMid,
            foreLayer = binding.wallpaperLayerFore
        )
    }

    private fun setupDynamicIsland() {
        dynamicIslandController = DynamicIslandController(
            context = this,
            binding = binding.dynamicIslandInclude,
            prefs = prefs,
            systemControl = systemControl,
            onRequestOpenApp = { pkg ->
                if (!pkg.isNullOrBlank()) {
                    val target = allApps.firstOrNull { it.packageName == pkg }
                    if (target != null) {
                        launchAppThroughPipeline(target, explicitMode = LaunchMode.FULLSCREEN)
                    } else {
                        appRepo.launchPackage(pkg)
                    }
                }
            },
            onStateChanged = {
                ensureGlobalOverlayOrder()
            }
        )
    }

    private fun updateDynamicIslandInsets() {
        if (!::dynamicIslandController.isInitialized) return
        val hostFullscreen = isDrawerOpen ||
            isAppVaultOpen() ||
            isRecentsOpen() ||
            isSplitWorkspaceOpen() ||
            isFullscreenAppOpen() ||
            isLockScreenOpen() ||
            (::controlPanelController.isInitialized && controlPanelController.isPanelOpen())
        dynamicIslandController.updatePositionAndInsets(
            statusBarTopPx = lastStatusBarTopPx,
            cutoutRect = lastDisplayCutoutRect,
            hostFullscreenActive = hostFullscreen
        )
    }

    override fun onStart() {
        super.onStart()
        val pkgFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            this,
            packageReceiver,
            pkgFilter,
            ContextCompat.RECEIVER_EXPORTED
        )

        val sysFilter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction("android.media.VOLUME_CHANGED_ACTION")
        }
        ContextCompat.registerReceiver(
            this,
            systemStateReceiver,
            sysFilter,
            ContextCompat.RECEIVER_EXPORTED
        )
        systemControl.registerSystemObservers {
            runOnUiThread {
                if (::lockScreenController.isInitialized) {
                    lockScreenController.refreshFlashlightUi()
                }
                if (::controlPanelController.isInitialized) {
                    controlPanelController.refreshLiveStates()
                }
            }
        }
        if (::dynamicIslandController.isInitialized) {
            dynamicIslandController.start()
        }
        if (::homeAppWidgetController.isInitialized) {
            homeAppWidgetController.startListening()
        }
    }

    override fun onResume() {
        super.onResume()
        updateHomeClock()
        if (::lockScreenController.isInitialized) {
            lockScreenController.refreshClock()
            lockScreenController.refreshFlashlightUi()
            lockScreenController.onHostResume()
        }
        if (::wallpaperParallaxController.isInitialized) {
            wallpaperParallaxController.onHostResume()
        }
        if (::aodSleepController.isInitialized) {
            aodSleepController.refreshConfigIfActive()
        }
        if (::floatingLockController.isInitialized) {
            floatingLockController.applyConfig(aodRepo.currentConfig)
        }
        if (::coexistNavController.isInitialized) {
            coexistNavController.applyConfig(prefs.recentsConfig.value)
        }
        com.example.data.GlassNotificationListenerService.requestRebindIfNeeded(this)
        val currentNotifs = com.example.data.GlassNotificationListenerService.notifications.value
        if (::lockScreenController.isInitialized) {
            lockScreenController.refreshLatestNotificationSummary()
        }
        if (::aodSleepController.isInitialized) {
            aodSleepController.onLiveNotificationsUpdated(currentNotifs)
        }
        if (::appVaultController.isInitialized) {
            appVaultController.updateLiveNotifications(currentNotifs)
        }
        if (::controlPanelController.isInitialized) {
            controlPanelController.refreshLiveStates()
        }
    }

    override fun onPause() {
        super.onPause()
        if (::aodSleepController.isInitialized) {
            aodSleepController.cancelAllTimers()
        }
        if (::lockScreenController.isInitialized) {
            lockScreenController.onHostPause()
        }
        if (::wallpaperParallaxController.isInitialized) {
            wallpaperParallaxController.onHostPause()
        }
        com.example.data.GlassNotificationListenerService.cancelPendingRebind()
        com.example.data.GlassNotificationListenerService.trimIconCache()
    }

    override fun onStop() {
        super.onStop()
        if (::aodSleepController.isInitialized) {
            aodSleepController.cancelAllTimers()
        }
        cancelEdgePageTurn()
        drawerPullVelocityTracker?.recycle()
        drawerPullVelocityTracker = null
        systemControl.unregisterSystemObservers()
        try {
            unregisterReceiver(packageReceiver)
        } catch (_: IllegalArgumentException) {
        }
        try {
            unregisterReceiver(systemStateReceiver)
        } catch (_: IllegalArgumentException) {
        }
        if (::dynamicIslandController.isInitialized) {
            dynamicIslandController.stop()
        }
        if (::homeAppWidgetController.isInitialized) {
            homeAppWidgetController.stopListening()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::aodSleepController.isInitialized) {
            aodSleepController.release()
        }
        if (::lockScreenController.isInitialized) {
            lockScreenController.onHostDestroy()
        }
        if (::floatingLockController.isInitialized) {
            floatingLockController.release()
        }
        if (::coexistNavController.isInitialized) {
            coexistNavController.release()
        }
        if (::floatingPopupController.isInitialized) {
            floatingPopupController.closeImmediate()
        }
        if (::fullscreenAppController.isInitialized) {
            fullscreenAppController.closeImmediate()
        }
        if (::splitWorkspaceController.isInitialized) {
            splitWorkspaceController.closeImmediate()
        }
        if (::dynamicIslandController.isInitialized) {
            dynamicIslandController.release()
        }
        com.example.data.GlassNotificationListenerService.cancelPendingRebind()
        com.example.data.GlassNotificationListenerService.clearIconCache()
        clearAllBackdropRenderEffects()
        pullVelocityTracker?.recycle()
        pullVelocityTracker = null
        controlPanelController.release()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (controlPanelController.isPanelOpen()) {
            controlPanelController.close()
        }
        if (::appQuickMenuController.isInitialized && appQuickMenuController.isMenuOpen()) {
            appQuickMenuController.close()
        }
        hideAppShortcutPicker()
        if (activeAppWidgetResizePackage != null) {
            activeAppWidgetResizePackage = null
            homeAdapter.setActiveResizingPackage(null)
        }
        if (::fullscreenAppController.isInitialized && fullscreenAppController.isOpen()) {
            fullscreenAppController.close()
        }
        if (::splitWorkspaceController.isInitialized && splitWorkspaceController.isSplitOpen()) {
            splitWorkspaceController.close()
        }
        if (::recentsController.isInitialized && recentsController.isOpen()) {
            recentsController.close()
        }
        if (isDrawerOpen) {
            closeAppDrawer()
        }
        if (isAppVaultOpen()) {
            appVaultController.close()
        }
        if (intent.getBooleanExtra(EXTRA_SHOW_LOCK_SCREEN, false)) {
            openLockScreen(animated = false)
        } else if (intent.getBooleanExtra(EXTRA_SHOW_RECENTS, false)) {
            binding.rootContainer.post { openRecentApps() }
        }
        // Intentionally preserve active floatingPopupController windows ("Popup is Always Popup")
        ensureGlobalOverlayOrder()
    }

    private fun setupInsets() {
        val density = resources.displayMetrics.density
        binding.homeTopBar.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val measuredH = if (currentLayoutConfig.showHomeClockWidget) {
                (bottom - top).coerceAtLeast((114 * density).toInt())
            } else {
                (lastStatusBarTopPx + (24 * density)).toInt().coerceAtLeast((44 * density).toInt())
            }
            val lp = binding.homeClockSpacer.layoutParams
            if (lp.height != measuredH) {
                lp.height = measuredH
                binding.homeClockSpacer.layoutParams = lp
            }
        }
        binding.rootContainer.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if ((r - l) != (oldR - oldL) || (b - t) != (oldB - oldT)) {
                binding.rootContainer.post {
                    applyControlPanelBarConfig(currentControlPanelBarConfig)
                    updateDynamicIslandInsets()
                }
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            lastStatusBarTopPx = bars.top
            lastNavBarBottomPx = bars.bottom
            lastDisplayCutoutRect = insets.displayCutout?.boundingRects?.firstOrNull()
            binding.homeTopBar.updatePadding(
                top = bars.top + ((if (isHomeEditMode) 56 else 12) * density).toInt()
            )
            updateClockFrameTopMargin()
            binding.homeEditTopBar.updatePadding(
                top = bars.top + (8 * density).toInt()
            )
            binding.homeWorkspace.updatePadding(
                top = 0,
                bottom = bars.bottom
            )
            binding.appDrawerContainer.updatePadding(
                top = bars.top,
                bottom = maxOf(bars.bottom, ime.bottom)
            )
            binding.appVaultInclude.appVaultRoot.updatePadding(
                top = bars.top,
                bottom = maxOf(bars.bottom, ime.bottom)
            )
            binding.fullscreenAppInclude.fullscreenAppRoot.updatePadding(
                top = bars.top,
                bottom = maxOf(bars.bottom, ime.bottom)
            )
            binding.splitWorkspaceInclude.splitWorkspaceRoot.updatePadding(
                top = bars.top,
                bottom = maxOf(bars.bottom, ime.bottom)
            )
            binding.controlPanelInclude.controlPanelRoot.updatePadding(
                top = bars.top,
                bottom = bars.bottom
            )
            if (::floatingPopupController.isInitialized) {
                floatingPopupController.updateSystemInsets(bars.top, maxOf(bars.bottom, ime.bottom))
            }
            if (::appQuickMenuController.isInitialized) {
                appQuickMenuController.updateSystemInsets(bars.top, bars.bottom)
            }
            if (::recentsController.isInitialized) {
                recentsController.updateSystemInsets(bars.top, bars.bottom)
            }
            if (::lockScreenController.isInitialized) {
                lockScreenController.updateSystemInsets(bars.top, bars.bottom)
            }
            if (::floatingLockController.isInitialized) {
                floatingLockController.setSafeInsets(bars.top, bars.bottom)
            }
            if (::coexistNavController.isInitialized) {
                coexistNavController.setBottomInset(bars.bottom)
            }
            applyControlPanelBarConfig(currentControlPanelBarConfig)
            updateDynamicIslandInsets()
            insets
        }
    }

    private fun setupAdapters() {
        val onAppClick: (AppItem, View) -> Unit = { item, view ->
            if (isHomeEditMode) {
                showAppCustomizerSheet(item)
            } else {
                launchAppThroughPipeline(item, view)
            }
        }
        val onAppLongClick: (AppItem, View) -> Unit = { item, anchorView ->
            appQuickMenuController.showForAnchor(item, anchorView)
        }

        homeAdapter = AppGridAdapter(
            isDockMode = false,
            allowEditRemove = true,
            onAppClick = onAppClick,
            onAppLongClick = onAppLongClick,
            onEditRemoveClick = { item ->
                prefs.removeFromHome(item.packageName)
                prefs.removeAppWidgetConfig(item.packageName)
                if (activeAppWidgetResizePackage == item.packageName) {
                    activeAppWidgetResizePackage = null
                    homeAdapter.setActiveResizingPackage(null)
                }
                Toast.makeText(
                    this,
                    getString(R.string.home_removed_from_home_fmt, item.label),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onAppWidgetShortcutClick = { item, option, _ ->
                AppShortcutCatalog.executeShortcut(
                    context = this,
                    item = item,
                    option = option,
                    systemControl = systemControl,
                    appRepo = appRepo
                ) { fallbackItem ->
                    launchAppThroughPipeline(fallbackItem)
                }
            },
            onAppWidgetPlusClick = { item, slotIndex, anchorView ->
                showAppShortcutPicker(item, slotIndex, anchorView)
            },
            onAppWidgetResizeDrag = { item, nextPreset ->
                prefs.setAppWidgetSize(item.packageName, nextPreset)
                activeAppWidgetResizePackage = if (nextPreset == AppWidgetSizePreset.SIZE_1X1) {
                    null
                } else {
                    item.packageName
                }
                homeAdapter.updateAppWidgetConfigs(prefs.appWidgetConfigs.value, activeAppWidgetResizePackage)
                binding.homeGridRecycler.requestLayout()
            },
            onItemStartDrag = { item, anchorView, ev ->
                beginHomeIconDrag(item, anchorView, ev, sourcePage = 0, fromDock = false)
            },
            deferLongClickUntilRelease = true
        )
        dockAdapter = AppGridAdapter(
            isDockMode = true,
            allowEditRemove = true,
            onAppClick = onAppClick,
            onAppLongClick = onAppLongClick,
            onEditRemoveClick = { item ->
                prefs.removeFromDock(item.packageName)
                Toast.makeText(
                    this,
                    getString(R.string.home_removed_from_home_fmt, item.label),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onItemStartDrag = { item, anchorView, ev ->
                beginHomeIconDrag(item, anchorView, ev, sourcePage = currentHomePage, fromDock = true)
            },
            deferLongClickUntilRelease = true
        )
        drawerAdapter = AppGridAdapter(
            isDockMode = false,
            allowEditRemove = false,
            onAppClick = { item, view ->
                closeAppDrawer()
                launchAppThroughPipeline(item, view)
            },
            onAppLongClick = { item, anchorView ->
                appQuickMenuController.showForAnchor(item, anchorView, isDrawerSource = true)
            },
            onItemStartDrag = { item, anchorView, ev ->
                appQuickMenuController.showForAnchor(item, anchorView, isDrawerSource = true)
                pendingDrawerDragItem = item
                pendingDrawerDragStartX = ev.rawX
                pendingDrawerDragStartY = ev.rawY
            }
        )

        val homeGridLayoutManager = GridLayoutManager(this, 4).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    return homeAdapter.getColumnSpanAt(position, spanCount)
                }
            }
        }
        binding.homeGridRecycler.layoutManager = homeGridLayoutManager
        binding.homeGridRecycler.adapter = homeAdapter

        val homeTouchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
            0
        ) {
            override fun isLongPressDragEnabled(): Boolean = false

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                prefs.swapOrMoveHomePackage(from, to)
                return true
            }

            override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(viewHolder, actionState)
                val draggingNow = actionState == ItemTouchHelper.ACTION_STATE_DRAG
                if (draggingNow != isHomeIconDragging) {
                    isHomeIconDragging = draggingNow
                    if (draggingNow && ::appQuickMenuController.isInitialized && appQuickMenuController.isMenuOpen()) {
                        appQuickMenuController.close(immediate = true)
                    }
                    refreshBackdropAndHomeVisibility()
                }
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit
        })
        homeTouchHelper.attachToRecyclerView(binding.homeGridRecycler)

        homeAuxAdapter = AppGridAdapter(
            isDockMode = false,
            allowEditRemove = true,
            onAppClick = onAppClick,
            onAppLongClick = onAppLongClick,
            onEditRemoveClick = { item ->
                prefs.removePackageFromHomePage(currentHomePage, item.packageName)
                Toast.makeText(
                    this,
                    getString(R.string.home_removed_from_home_fmt, item.label),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onItemStartDrag = { item, anchorView, ev ->
                beginHomeIconDrag(item, anchorView, ev, sourcePage = currentHomePage, fromDock = false)
            },
            deferLongClickUntilRelease = true
        )
        binding.homeAuxPageRecycler.layoutManager = GridLayoutManager(this, 4)
        binding.homeAuxPageRecycler.adapter = homeAuxAdapter

        val auxTouchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
            0
        ) {
            override fun isLongPressDragEnabled(): Boolean = isHomeEditMode && currentHomePage >= 1

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                prefs.swapOrMovePackageInHomePage(currentHomePage, from, to)
                return true
            }

            override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(viewHolder, actionState)
                val draggingNow = actionState == ItemTouchHelper.ACTION_STATE_DRAG
                if (draggingNow != isHomeIconDragging) {
                    isHomeIconDragging = draggingNow
                    refreshBackdropAndHomeVisibility()
                }
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit
        })
        auxTouchHelper.attachToRecyclerView(binding.homeAuxPageRecycler)

        binding.btnHomeAddPage.setOnClickListener {
            val newPageIdx = prefs.addHomeExtraPage()
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            switchHomePage(newPageIdx, animated = true)
            Toast.makeText(
                this,
                getString(R.string.home_aux_page_created_fmt, newPageIdx + 1),
                Toast.LENGTH_SHORT
            ).show()
        }
        binding.btnRemoveEmptyAuxPage.setOnClickListener {
            if (currentHomePage >= 1 && prefs.getPackagesForHomePage(currentHomePage).isEmpty()) {
                val removedIdx = currentHomePage
                prefs.removeHomeExtraPage(removedIdx)
                switchHomePage((removedIdx - 1).coerceAtLeast(0), animated = true)
            }
        }

        binding.dockRecycler.layoutManager = GridLayoutManager(this, 4)
        binding.dockRecycler.adapter = dockAdapter

        binding.appDrawerRecycler.layoutManager = GridLayoutManager(this, 4)
        binding.appDrawerRecycler.adapter = drawerAdapter
    }

    private fun setupControlPanel() {
        controlPanelController = ControlPanelController(
            activity = this,
            binding = binding.controlPanelInclude,
            prefs = prefs,
            systemControl = systemControl,
            onVisibilityChanged = { _ ->
                ensureGlobalOverlayOrder()
                refreshBackdropAndHomeVisibility()
            },
            onRequestBluetoothPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                } else {
                    systemControl.openBluetoothSettings()
                }
            },
            onLockScreenRequested = {
                lockOrSleepScreen()
            }
        )
        controlPanelController.onPullProgressChanged = { progress ->
            updateBackdropForInteractivePull(progress)
        }
        systemControl.setSleepTimerCompletionListener { dimScreen ->
            if (dimScreen) {
                val lp = window.attributes
                lp.screenBrightness = 0.08f
                window.attributes = lp
            }
            Toast.makeText(this, R.string.cp_sleep_timer_finished, Toast.LENGTH_LONG).show()
            if (controlPanelController.isPanelOpen()) {
                controlPanelController.refreshLiveStates()
            }
        }
    }

    private fun setupFloatingAndSplitWorkspace() {
        floatingPopupController = FloatingPopupWindowController(
            binding = binding.floatingPopupInclude,
            prefs = prefs,
            systemControl = systemControl,
            appRepo = appRepo,
            installedAppsProvider = { allApps },
            onSwitchToSplit = { type, url, title ->
                splitWorkspaceController.openSplit(type, url, title)
                ensureGlobalOverlayOrder()
            },
            onRequestCameraPermission = { onGranted ->
                requestCameraAccess(onGranted)
            },
            onVisibilityOrModeChanged = { _, _ ->
                ensureGlobalOverlayOrder()
                refreshBackdropAndHomeVisibility()
            }
        )

        fullscreenAppController = FullscreenAppController(
            binding = binding.fullscreenAppInclude,
            prefs = prefs,
            systemControl = systemControl,
            appRepo = appRepo,
            installedAppsProvider = { allApps },
            onVisibilityChanged = { _ ->
                ensureGlobalOverlayOrder()
                refreshBackdropAndHomeVisibility()
            },
            onPopOutToFloating = { item, resolved ->
                floatingPopupController.showMiniApp(item, resolved, startExpanded = false)
                ensureGlobalOverlayOrder()
            },
            onRequestCameraPermission = { onGranted ->
                requestCameraAccess(onGranted)
            }
        )

        splitWorkspaceController = SplitWorkspaceController(
            binding = binding.splitWorkspaceInclude,
            prefs = prefs,
            systemControl = systemControl,
            appRepo = appRepo,
            installedAppsProvider = { allApps },
            onVisibilityChanged = { _ ->
                ensureGlobalOverlayOrder()
                refreshBackdropAndHomeVisibility()
            },
            onPopOutToFloating = { type, url, title ->
                val miniItem = findOrBuildMiniAppItem(type, title, url)
                val resolved = ResolvedMiniApp(type, title, url)
                floatingPopupController.showMiniApp(miniItem, resolved, startExpanded = false)
                ensureGlobalOverlayOrder()
            },
            onRequestCameraPermission = { onGranted ->
                requestCameraAccess(onGranted)
            }
        )
    }

    private fun requestCameraAccess(onGranted: () -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            onGranted()
        } else {
            pendingCameraPermissionCallback = onGranted
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun setupQuickActionMenu() {
        appQuickMenuController = AppQuickActionMenuController(
            binding = binding.appQuickMenuInclude,
            prefs = prefs,
            onLaunchRequested = { selectedApp, requestedMode ->
                if (isDrawerOpen) {
                    closeAppDrawer()
                }
                launchAppThroughPipeline(selectedApp, null, explicitMode = requestedMode)
            },
            onCustomizeRequested = { selectedApp ->
                showAppCustomizerSheet(selectedApp)
            },
            onEditHomeRequested = {
                if (isDrawerOpen) {
                    closeAppDrawer()
                }
                enterHomeEditMode()
            },
            onAppInfoRequested = { selectedApp ->
                if (isDrawerOpen) {
                    closeAppDrawer()
                }
                appRepo.openAppInfo(selectedApp.packageName)
            },
            onHideToggled = { selectedApp, nowHidden ->
                filterDrawerApps(binding.drawerSearchInput.text?.toString()?.trim().orEmpty())
                val msg = if (nowHidden) {
                    getString(R.string.app_hidden_toast, selectedApp.label)
                } else {
                    getString(R.string.app_unhidden_toast, selectedApp.label)
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            },
            onLockToggled = { selectedApp, nowLocked ->
                val msg = if (nowLocked) {
                    getString(R.string.action_lock_app) + ": " + selectedApp.label
                } else {
                    getString(R.string.action_unlock_app) + ": " + selectedApp.label
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            },
            onRemoveOrUninstallRequested = { selectedApp, fromDrawer ->
                val pkg = selectedApp.packageName
                val isBuiltIn = selectedApp.isBuiltInMiniApp || selectedApp.isLauncherSettingsApp
                if (fromDrawer && !isBuiltIn) {
                    closeAppDrawer()
                    try {
                        startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))
                    } catch (_: Exception) {
                        appRepo.openAppInfo(pkg)
                    }
                } else {
                    val removedHome = prefs.removeFromHome(pkg)
                    val removedDock = prefs.removeFromDock(pkg)
                    if (removedHome) {
                        prefs.removeAppWidgetConfig(pkg)
                        if (activeAppWidgetResizePackage == pkg) {
                            activeAppWidgetResizePackage = null
                            homeAdapter.setActiveResizingPackage(null)
                        }
                    }
                    if (removedHome || removedDock) {
                        Toast.makeText(
                            this,
                            getString(R.string.home_removed_from_home_fmt, selectedApp.label),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            onWidgetSettingsRequested = { kind ->
                when (kind) {
                    HomeWidgetKind.CLOCK -> enterHomeEditMode(selectClock = true)
                    HomeWidgetKind.WEATHER -> showWeatherPresetPickerDialog()
                    HomeWidgetKind.ANALOG_CLOCK -> systemControl.openAlarmClock()
                }
            },
            onWidgetRemoveRequested = { kind ->
                when (kind) {
                    HomeWidgetKind.CLOCK -> {
                        prefs.updateLayoutConfig { it.copy(showHomeClockWidget = false) }
                        isClockResizeSelected = false
                        syncHomeEditVisuals()
                    }
                    HomeWidgetKind.WEATHER, HomeWidgetKind.ANALOG_CLOCK -> {
                        prefs.updateLayoutConfig { it.copy(showHomeWidgets = false) }
                    }
                }
            },
            onAppWidgetSizeSelected = { selectedApp, preset ->
                prefs.setAppWidgetSize(selectedApp.packageName, preset)
                activeAppWidgetResizePackage = if (preset == AppWidgetSizePreset.SIZE_1X1) {
                    null
                } else {
                    selectedApp.packageName
                }
                homeAdapter.updateAppWidgetConfigs(prefs.appWidgetConfigs.value, activeAppWidgetResizePackage)
                binding.homeGridRecycler.requestLayout()
                Toast.makeText(
                    this,
                    getString(R.string.app_widget_resized_toast, selectedApp.label, getString(preset.labelRes)),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onVisibilityChanged = { _ ->
                ensureGlobalOverlayOrder()
                refreshBackdropAndHomeVisibility()
            }
        )
    }

    private fun showAppCustomizerSheet(item: AppItem) {
        AppIconCustomizerBottomSheet().apply {
            setAppItem(item)
            setOnLaunchModeRequestedListener { selectedApp, requestedMode ->
                if (isDrawerOpen) {
                    closeAppDrawer()
                }
                launchAppThroughPipeline(selectedApp, null, explicitMode = requestedMode)
            }
        }.show(supportFragmentManager, "app_customizer")
    }

    private fun setupRecents() {
        recentsController = RecentsController(
            context = this,
            binding = binding.recentsInclude,
            prefs = prefs,
            installedAppsProvider = { allApps },
            onVisibilityChanged = { _ ->
                ensureGlobalOverlayOrder()
                refreshBackdropAndHomeVisibility()
            },
            onRestoreRecent = { entry ->
                restoreRecentApp(entry)
            },
            onOpenSettings = {
                startActivity(Intent(this, RecentsSettingsActivity::class.java))
            }
        )
        coexistNavController = CoexistenceNavOverlayController(
            context = this,
            inAppBinding = binding.coexistNavInclude,
            onInAppBack = { onBackPressedDispatcher.onBackPressed() },
            onInAppHome = {
                if (isRecentsOpen()) recentsController.close()
                if (isDrawerOpen) closeAppDrawer()
                if (isAppVaultOpen()) appVaultController.close()
                if (isFullscreenAppOpen()) fullscreenAppController.close()
                if (::splitWorkspaceController.isInitialized && splitWorkspaceController.isSplitOpen()) {
                    splitWorkspaceController.close()
                }
            },
            onInAppRecent = {
                if (isRecentsOpen()) {
                    recentsController.close()
                } else {
                    openRecentApps()
                }
            }
        )
        coexistNavController.setBottomInset(lastNavBarBottomPx)
        coexistNavController.applyConfig(prefs.recentsConfig.value)
    }

    private fun setupLockScreen() {
        lockScreenController = LockScreenController(
            context = this,
            binding = binding.lockScreenInclude,
            prefs = prefs,
            systemControl = systemControl,
            coroutineScope = lifecycleScope,
            onUnlocked = {
                ensureGlobalOverlayOrder()
                refreshBackdropAndHomeVisibility()
            },
            onCameraShortcutRequested = {
                launchMiniCameraFromLock()
            },
            onVisibilityChanged = { _ ->
                ensureGlobalOverlayOrder()
                refreshBackdropAndHomeVisibility()
            },
            onOpenNotificationCenterRequested = {
                if (currentControlPanelBarConfig.openControlCenterOnLockScreen) {
                    controlPanelController.open(initialPage = 1)
                }
            },
            onUnlockTransitionStarted = {
                binding.homeWorkspace.animate().cancel()
                binding.homeWorkspace.visibility = View.VISIBLE
                binding.homeWorkspace.scaleX = 0.965f
                binding.homeWorkspace.scaleY = 0.965f
                binding.homeWorkspace.alpha = 0.85f
                binding.homeWorkspace.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(280L)
                    .start()
            },
            onPickAutoDepthPhotoRequested = {
                lockAutoDepthPhotoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
        )
    }

    private fun setupAodSleepOverlay() {
        aodSleepController = AodSleepController(
            context = this,
            binding = binding.aodSleepInclude,
            aodRepo = aodRepo,
            prefs = prefs,
            onVisibilityChanged = { _ ->
                ensureGlobalOverlayOrder()
                refreshBackdropAndHomeVisibility()
            },
            onUnlocked = {
                ensureGlobalOverlayOrder()
                refreshBackdropAndHomeVisibility()
            },
            onOpenLockScreen = {
                openLockScreen(animated = true)
            }
        )
    }

    private fun setupFloatingLockButton() {
        floatingLockController = FloatingLockButtonController(
            context = this,
            binding = binding.floatingLockInclude,
            aodRepo = aodRepo,
            onLockTap = {
                lockOrSleepScreen()
            }
        )
        floatingLockController.setSafeInsets(lastStatusBarTopPx, lastNavBarBottomPx)
    }

    private fun lockOrSleepScreen() {
        if (::aodRepo.isInitialized && aodRepo.currentConfig.aodEnabled && ::aodSleepController.isInitialized) {
            if (::controlPanelController.isInitialized && controlPanelController.isPanelOpen()) {
                controlPanelController.close()
            }
            if (::appQuickMenuController.isInitialized && appQuickMenuController.isMenuOpen()) {
                appQuickMenuController.close()
            }
            if (isDrawerOpen) {
                closeAppDrawer()
            }
            aodSleepController.enterSleepMode(showAodImmediately = false)
        } else {
            openLockScreen(animated = true)
        }
    }

    private fun openLockScreen(animated: Boolean = true) {
        if (!::lockScreenController.isInitialized) return
        if (::controlPanelController.isInitialized && controlPanelController.isPanelOpen()) {
            controlPanelController.close()
        }
        if (::appQuickMenuController.isInitialized && appQuickMenuController.isMenuOpen()) {
            appQuickMenuController.close()
        }
        if (isDrawerOpen) {
            closeAppDrawer()
        }
        lockScreenController.showLockScreen(animated = animated)
    }

    private fun launchMiniCameraFromLock() {
        val installedCamera = allApps.firstOrNull {
            !it.isBuiltInMiniApp && it.packageName.contains("camera", ignoreCase = true)
        }
        if (installedCamera != null) {
            launchAppThroughPipeline(installedCamera, explicitMode = LaunchMode.FULLSCREEN)
        } else {
            systemControl.openCamera()
        }
    }

    private fun isSplitWorkspaceOpen(): Boolean =
        ::splitWorkspaceController.isInitialized && splitWorkspaceController.isSplitOpen()

    private fun setupAppVault() {
        appVaultController = AppVaultController(
            context = this,
            binding = binding.appVaultInclude,
            prefs = prefs,
            onAppClick = { item, view ->
                launchAppThroughPipeline(item, view)
            },
            onAppLongClick = { item, anchorView ->
                appQuickMenuController.showForAnchor(item, anchorView, isDrawerSource = true)
            },
            onVisibilityChanged = { _ ->
                ensureGlobalOverlayOrder()
                refreshBackdropAndHomeVisibility()
            }
        )
    }

    private fun openAppVault() {
        if (!::appVaultController.isInitialized || appVaultController.isOpen()) return
        if (controlPanelController.isPanelOpen()) {
            controlPanelController.close()
        }
        if (isDrawerOpen) {
            closeAppDrawer()
        }
        appVaultController.open()
    }

    private fun isAppVaultOpen(): Boolean =
        ::appVaultController.isInitialized && appVaultController.isOpen()

    private fun isFullscreenAppOpen(): Boolean =
        ::fullscreenAppController.isInitialized && fullscreenAppController.isOpen()

    private fun isRecentsOpen(): Boolean =
        ::recentsController.isInitialized && recentsController.isOpen()

    private fun isLockScreenOpen(): Boolean =
        ::lockScreenController.isInitialized && lockScreenController.isLocked()

    private fun isShortcutPickerOpen(): Boolean =
        binding.shortcutPickerInclude.shortcutPickerOverlay.visibility == View.VISIBLE

    private fun ensureGlobalOverlayOrder() {
        val root = binding.rootContainer
        fun raiseIfVisible(view: View) {
            if (view.visibility == View.VISIBLE && view.parent === root) {
                view.bringToFront()
            }
        }
        val cpOpen = ::controlPanelController.isInitialized && controlPanelController.isPanelOpen()
        val lockOpen = isLockScreenOpen()
        val aodOpen = ::aodSleepController.isInitialized && aodSleepController.isOverlayVisible()
        val density = resources.displayMetrics.density

        if (::floatingLockController.isInitialized) {
            floatingLockController.setSuppressed(aodOpen || lockOpen)
        }
        if (::coexistNavController.isInitialized) {
            coexistNavController.setSuppressed(aodOpen || lockOpen)
        }

        raiseIfVisible(binding.backdropScrim)
        raiseIfVisible(binding.appDrawerContainer)
        raiseIfVisible(binding.appVaultInclude.appVaultRoot)
        raiseIfVisible(binding.fullscreenAppInclude.fullscreenAppRoot)
        raiseIfVisible(binding.splitWorkspaceInclude.splitWorkspaceRoot)
        raiseIfVisible(binding.controlPanelBarHitZone)
        // Global Floating Popups stay mounted & visible strictly above Drawer, Fullscreen App, and Split View
        raiseIfVisible(binding.floatingPopupInclude.floatingPopupOverlay)
        // Recents shows cleanly above open windows without closing or unmounting them
        raiseIfVisible(binding.recentsInclude.recentsOverlayRoot)
        // Coexistence Nav Overlay stays accessible above Launcher & Recents, below Lock/AOD
        if (!aodOpen && !lockOpen) {
            raiseIfVisible(binding.coexistNavInclude.coexistNavRoot)
            raiseIfVisible(binding.floatingLockInclude.floatingLockButtonRoot)
        }
        raiseIfVisible(binding.dynamicIslandInclude.dynamicIslandRoot)
        raiseIfVisible(binding.controlPanelInclude.controlPanelRoot)
        raiseIfVisible(binding.appQuickMenuInclude.appQuickMenuOverlay)
        raiseIfVisible(binding.shortcutPickerInclude.shortcutPickerOverlay)
        // Depth-Effect Lock Screen stays on top when locked, unless Control Panel / Bar opens over Lock Screen
        raiseIfVisible(binding.lockScreenInclude.lockScreenRoot)
        // Pure-black AOD / Sleep overlay stays on top of everything when active
        raiseIfVisible(binding.aodSleepInclude.aodSleepRoot)
        raiseIfVisible(binding.drawerDropHintPill)
        raiseIfVisible(binding.drawerDragGhostIcon)

        if (lockOpen && cpOpen) {
            binding.controlPanelInclude.controlPanelRoot.elevation = 44f * density
            raiseIfVisible(binding.controlPanelInclude.controlPanelRoot)
        } else {
            binding.controlPanelInclude.controlPanelRoot.elevation = 36f * density
        }

        if (lockOpen && !cpOpen &&
            currentControlPanelBarConfig.enabled &&
            currentControlPanelBarConfig.openControlCenterOnLockScreen
        ) {
            binding.controlPanelBarHitZone.elevation = 42f * density
            raiseIfVisible(binding.controlPanelBarHitZone)
        } else {
            binding.controlPanelBarHitZone.elevation = 32f * density
        }
        if (binding.dynamicIslandInclude.dynamicIslandRoot.visibility == View.VISIBLE) {
            binding.dynamicIslandInclude.dynamicIslandRoot.elevation =
                if (lockOpen && !cpOpen) 43f * density else 34f * density
            raiseIfVisible(binding.dynamicIslandInclude.dynamicIslandRoot)
        }
        if (lockOpen && cpOpen) {
            binding.backdropScrim.elevation = 43f * density
            raiseIfVisible(binding.backdropScrim)
            binding.controlPanelInclude.controlPanelRoot.elevation = 45f * density
            raiseIfVisible(binding.controlPanelInclude.controlPanelRoot)
        } else if (cpOpen && (
                isRecentsOpen() ||
                    isAppVaultOpen() ||
                    isDrawerOpen ||
                    (::floatingPopupController.isInitialized && floatingPopupController.isFloatingOpen())
                )
        ) {
            binding.backdropScrim.elevation = 35f * density
            raiseIfVisible(binding.backdropScrim)
            binding.controlPanelInclude.controlPanelRoot.elevation = 36f * density
            raiseIfVisible(binding.controlPanelInclude.controlPanelRoot)
        } else {
            binding.backdropScrim.elevation = 16f * density
        }
    }

    private fun findOrBuildMiniAppItem(type: MiniAppType, title: String, url: String?): AppItem {
        val pkg = "${MiniAppResolver.MINI_APP_PACKAGE_PREFIX}${type.key}"
        return allApps.firstOrNull { it.packageName == pkg }
            ?: AppItem(
                packageName = pkg,
                activityName = type.name,
                label = title,
                icon = null,
                miniAppType = type,
                initialUrl = url
            )
    }

    private fun launchAppThroughPipeline(
        item: AppItem,
        anchorView: View? = null,
        explicitMode: LaunchMode? = null,
        bypassGuardPrompt: Boolean = false,
        bypassLockCheck: Boolean = false
    ) {
        if (!bypassLockCheck && prefs.lockedPackages.value.contains(item.packageName)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(item.label)
                .setMessage(getString(R.string.app_locked_toast, item.label))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_unlock_app) { _, _ ->
                    prefs.toggleLockedPackage(item.packageName)
                    launchAppThroughPipeline(item, anchorView, explicitMode, bypassGuardPrompt, bypassLockCheck = true)
                }
                .show()
            return
        }
        if (item.isLauncherSettingsApp) {
            startActivity(Intent(this, LauncherSettingsActivity::class.java))
            return
        }

        val config = prefs.popupConfig.value
        val resolvedMiniApp = MiniAppResolver.resolve(this, item)

        // Built-in mini-apps & mapped web tools are lightweight & never lag in popup mode
        if (resolvedMiniApp != null) {
            if (explicitMode == LaunchMode.FULLSCREEN &&
                (item.isBuiltInMiniApp ||
                    (item.packageName == AppRepository.CHROME_PACKAGE &&
                        !appRepo.isPackageLaunchableOnDevice(item.packageName)))
            ) {
                if (isSplitWorkspaceOpen()) {
                    splitWorkspaceController.closeImmediate()
                }
                fullscreenAppController.open(item, resolvedMiniApp)
                recordRecentLaunch(item, RecentAppEntry.MODE_FULLSCREEN, resolvedMiniApp.initialUrl ?: resolvedMiniApp.title)
                ensureGlobalOverlayOrder()
                return
            }
            val targetMode = HeavyAppGuard.resolveEffectiveMode(item, explicitMode, config)
            executeLaunchOutcome(popupEngine.launchWithMode(item, targetMode, config, anchorView))
            return
        }

        when (val decision = HeavyAppGuard.evaluateLaunch(item, explicitMode, config, bypassGuardPrompt)) {
            is PopupGuardDecision.LaunchFullscreenDirectly -> {
                executeLaunchOutcome(popupEngine.launchWithMode(item, LaunchMode.FULLSCREEN, config, anchorView))
            }
            is PopupGuardDecision.LaunchSplitDirectly -> {
                executeLaunchOutcome(popupEngine.launchWithMode(item, LaunchMode.SPLIT, config, anchorView))
            }
            is PopupGuardDecision.ProceedPopup -> {
                executeLaunchOutcome(popupEngine.launchWithMode(item, LaunchMode.POPUP, config, anchorView))
            }
            is PopupGuardDecision.ShowHeavyAppPrompt -> {
                HeavyAppWarningDialog.show(
                    context = this,
                    item = decision.item,
                    reason = decision.reason,
                    themeConfig = currentThemeConfig
                ) { action, rememberChoice ->
                    when (action) {
                        HeavyWarningAction.LAUNCH_FULLSCREEN -> {
                            if (rememberChoice) {
                                prefs.setPerAppPopupPolicy(decision.item.packageName, PerAppPopupPolicy.ALWAYS_FULLSCREEN)
                            }
                            val outcome = popupEngine.launchWithMode(decision.item, LaunchMode.FULLSCREEN, prefs.popupConfig.value, anchorView)
                            executeLaunchOutcome(outcome)
                            if (outcome is LaunchOutcome.LaunchedFullscreen) {
                                Toast.makeText(
                                    this,
                                    getString(R.string.popup_toast_fullscreen_perf, decision.item.label),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                        HeavyWarningAction.LAUNCH_SPLIT -> {
                            if (rememberChoice) {
                                prefs.setPerAppPopupPolicy(decision.item.packageName, PerAppPopupPolicy.FORCE_SPLIT)
                            }
                            executeLaunchOutcome(popupEngine.launchWithMode(decision.item, LaunchMode.SPLIT, prefs.popupConfig.value, anchorView))
                        }
                        HeavyWarningAction.FORCE_POPUP -> {
                            if (rememberChoice) {
                                prefs.setPerAppPopupPolicy(decision.item.packageName, PerAppPopupPolicy.FORCE_POPUP)
                            }
                            executeLaunchOutcome(popupEngine.launchWithMode(decision.item, LaunchMode.POPUP, prefs.popupConfig.value, anchorView))
                        }
                    }
                }
            }
        }
    }

    private fun executeLaunchOutcome(outcome: LaunchOutcome) {
        when (outcome) {
            is LaunchOutcome.LaunchedFullscreen -> {
                recordRecentLaunch(outcome.item, RecentAppEntry.MODE_FULLSCREEN, outcome.item.packageName)
            }
            is LaunchOutcome.LaunchedOsFreeform -> {
                recordRecentLaunch(outcome.item, RecentAppEntry.MODE_POPUP, outcome.item.packageName)
                Toast.makeText(this, getString(R.string.popup_toast_os_freeform, outcome.item.label), Toast.LENGTH_SHORT).show()
            }
            is LaunchOutcome.LaunchedSplit -> {
                recordRecentLaunch(outcome.item, RecentAppEntry.MODE_SPLIT, outcome.item.packageName)
                Toast.makeText(this, getString(R.string.popup_toast_split, outcome.item.label), Toast.LENGTH_SHORT).show()
            }
            is LaunchOutcome.OpenInLauncherFloating -> {
                if (outcome.startExpanded) {
                    // Open fullscreen app in the underlying FullscreenApp layer so active popups stay on top
                    if (isSplitWorkspaceOpen()) {
                        splitWorkspaceController.closeImmediate()
                    }
                    fullscreenAppController.open(outcome.item, outcome.resolved)
                    recordRecentLaunch(
                        outcome.item,
                        RecentAppEntry.MODE_FULLSCREEN,
                        outcome.resolved.initialUrl ?: outcome.resolved.title
                    )
                } else {
                    floatingPopupController.showMiniApp(outcome.item, outcome.resolved, startExpanded = false)
                    recordRecentLaunch(
                        outcome.item,
                        RecentAppEntry.MODE_POPUP,
                        outcome.resolved.initialUrl ?: outcome.resolved.title
                    )
                    Toast.makeText(
                        this,
                        getString(
                            if (outcome.isOsFreeformFallback) {
                                R.string.popup_toast_opening_companion
                            } else {
                                R.string.popup_toast_opening_popup
                            },
                            outcome.resolved.title
                        ),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                ensureGlobalOverlayOrder()
            }
            is LaunchOutcome.OpenInLauncherSplit -> {
                // Keep any active floating popups open on top while opening Split Workspace below
                if (isFullscreenAppOpen()) {
                    fullscreenAppController.closeImmediate()
                }
                splitWorkspaceController.openSplit(
                    primaryType = outcome.resolved.type,
                    primaryUrl = outcome.resolved.initialUrl,
                    primaryTitle = outcome.resolved.title
                )
                recordRecentLaunch(
                    outcome.item,
                    RecentAppEntry.MODE_SPLIT,
                    outcome.resolved.initialUrl ?: outcome.resolved.title
                )
                ensureGlobalOverlayOrder()
                Toast.makeText(
                    this,
                    getString(R.string.split_workspace_toast, outcome.resolved.title),
                    Toast.LENGTH_SHORT
                ).show()
            }
            is LaunchOutcome.ExternalOsSplitRequired -> {
                Toast.makeText(this, R.string.external_split_toast, Toast.LENGTH_SHORT).show()
                ExternalAppLimitationDialog.show(
                    context = this,
                    item = outcome.item,
                    themeConfig = currentThemeConfig,
                    report = outcome.report
                ) { action ->
                    when (action) {
                        ExternalAppNoticeAction.OPEN_OVERLAY_PERMISSION -> {
                            if (!PopupLaunchEngine.openOverlayPermissionSettings(this)) {
                                Toast.makeText(
                                    this,
                                    R.string.external_overlay_settings_unavailable,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                        ExternalAppNoticeAction.OPEN_OS_SPLIT_OR_INFO -> {
                            val triggeredAdjacent = popupEngine.triggerExternalOsSplitOrAppInfo(outcome.item)
                            if (triggeredAdjacent) {
                                recordRecentLaunch(outcome.item, RecentAppEntry.MODE_SPLIT, outcome.item.packageName)
                            } else {
                                Toast.makeText(this, R.string.external_os_split_hint, Toast.LENGTH_LONG).show()
                            }
                        }
                        ExternalAppNoticeAction.OPEN_MINI_BROWSER_POPUP -> {
                            val targetUrl = PopupLaunchEngine.resolveFloatingWebUrl(outcome.item)
                                ?: MiniAppContentFactory.normalizeUrlOrSearch(outcome.item.label)
                            val syntheticPkg = "${MiniAppResolver.MINI_APP_PACKAGE_PREFIX}web_${outcome.item.packageName}"
                            val browserItem = AppItem(
                                packageName = syntheticPkg,
                                activityName = MiniAppType.MINI_BROWSER.name,
                                label = "${outcome.item.label} (Popup)",
                                icon = outcome.item.icon,
                                miniAppType = MiniAppType.MINI_BROWSER,
                                initialUrl = targetUrl
                            )
                            val resolved = ResolvedMiniApp(
                                type = MiniAppType.MINI_BROWSER,
                                title = outcome.item.label,
                                initialUrl = targetUrl
                            )
                            floatingPopupController.showMiniApp(browserItem, resolved, startExpanded = false)
                            recordRecentLaunch(browserItem, RecentAppEntry.MODE_POPUP, targetUrl)
                            ensureGlobalOverlayOrder()
                        }
                        ExternalAppNoticeAction.OPEN_FULLSCREEN -> {
                            popupEngine.launchWithMode(outcome.item, LaunchMode.FULLSCREEN, prefs.popupConfig.value)
                            recordRecentLaunch(outcome.item, RecentAppEntry.MODE_FULLSCREEN, outcome.item.packageName)
                        }
                    }
                }
            }
            is LaunchOutcome.LaunchFailed -> {
                Toast.makeText(this, getString(R.string.popup_toast_launch_failed, outcome.item.label), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun recordRecentLaunch(item: AppItem, modeTag: String, subtitle: String = "") {
        prefs.recordRecentApp(
            item = item,
            resolved = null,
            launchModeTag = modeTag,
            previewSubtitle = subtitle
        )
    }

    private fun openRecentApps() {
        if (controlPanelController.isPanelOpen()) {
            controlPanelController.close()
        }
        if (::appQuickMenuController.isInitialized && appQuickMenuController.isMenuOpen()) {
            appQuickMenuController.close()
        }
        if (isDrawerOpen) {
            closeAppDrawer()
        }
        recentsController.open()
    }

    private fun restoreRecentApp(entry: RecentAppEntry) {
        val miniType = MiniAppType.fromKey(entry.miniAppTypeKey)
        val matchedItem = allApps.firstOrNull { it.packageName == entry.packageName }
            ?: AppItem(
                packageName = entry.packageName,
                activityName = entry.activityName,
                label = entry.label,
                icon = null,
                miniAppType = miniType,
                initialUrl = entry.initialUrl
            )

        val openPopups = if (::floatingPopupController.isInitialized) {
            floatingPopupController.getOpenWindowPackages()
        } else {
            emptyList()
        }
        if (entry.packageName in openPopups) {
            val resolved = MiniAppResolver.resolve(this, matchedItem) ?: miniType?.let {
                ResolvedMiniApp(it, entry.label, entry.initialUrl ?: it.defaultUrl)
            }
            if (resolved != null) {
                floatingPopupController.showMiniApp(matchedItem, resolved, startExpanded = false)
                recordRecentLaunch(matchedItem, RecentAppEntry.MODE_POPUP, resolved.initialUrl ?: resolved.title)
                ensureGlobalOverlayOrder()
                return
            }
        }

        val explicitMode = when (entry.launchModeTag) {
            RecentAppEntry.MODE_POPUP -> LaunchMode.POPUP
            RecentAppEntry.MODE_SPLIT -> LaunchMode.SPLIT
            else -> LaunchMode.FULLSCREEN
        }
        launchAppThroughPipeline(matchedItem, explicitMode = explicitMode)
    }

    private fun setupDrawer() {
        binding.drawerHandleTap.setOnClickListener { closeAppDrawer() }

        binding.btnClearSearch.setOnClickListener {
            binding.drawerSearchInput.setText("")
        }

        binding.drawerSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim().orEmpty()
                binding.btnClearSearch.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                filterDrawerApps(query)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        // Wire hold-to-spotlight A-Z right-edge index rail
        binding.alphabetIndexRail.onLetterSpotlight = { letter, centerYInParent ->
            handleAlphabetSpotlight(letter, centerYInParent)
        }

        // Allow swiping down inside top drawer header to close drawer
        val drawerCloseDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (e1 != null && e2.y - e1.y > 120 && abs(velocityY) > 300) {
                    closeAppDrawer()
                    return true
                }
                return false
            }
        })
        binding.drawerHandleTap.setOnTouchListener { _, event ->
            drawerCloseDetector.onTouchEvent(event)
            false
        }

        // Interactive swipe-down-to-close when App Drawer is at the top scroll position
        val drawerPullSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        val drawerPullCloseThreshold = 88f * resources.displayMetrics.density
        val drawerPullTouchListener = View.OnTouchListener { v, event ->
            if (!isDrawerOpen || isScrubbingAlphabet) return@OnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    drawerPullDownStartY = event.rawY
                    isDrawerPullClosing = false
                    drawerPullVelocityTracker?.recycle()
                    drawerPullVelocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    drawerPullVelocityTracker?.addMovement(event)
                    val dy = event.rawY - drawerPullDownStartY
                    val atTop = !binding.appDrawerRecycler.canScrollVertically(-1)
                    if (!isDrawerPullClosing && atTop && dy > drawerPullSlop * 1.4f) {
                        isDrawerPullClosing = true
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (isDrawerPullClosing) {
                        val clamped = dy.coerceAtLeast(0f)
                        binding.appDrawerContainer.translationY = clamped
                        val h = binding.appDrawerContainer.height.takeIf { it > 0 }?.toFloat() ?: 1400f
                        binding.appDrawerContainer.alpha = (1f - clamped / (h * 0.72f)).coerceIn(0.25f, 1f)
                        return@OnTouchListener true
                    }
                    false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    var shouldClose = false
                    if (isDrawerPullClosing) {
                        drawerPullVelocityTracker?.computeCurrentVelocity(1000)
                        val velY = drawerPullVelocityTracker?.yVelocity ?: 0f
                        val dy = event.rawY - drawerPullDownStartY
                        shouldClose = event.actionMasked == MotionEvent.ACTION_UP &&
                            (dy > drawerPullCloseThreshold || velY > 480f)
                        isDrawerPullClosing = false
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        if (shouldClose) {
                            closeAppDrawer()
                        } else {
                            binding.appDrawerContainer.animate()
                                .translationY(0f)
                                .alpha(1f)
                                .setDuration(160L)
                                .setInterpolator(DecelerateInterpolator())
                                .start()
                        }
                    }
                    drawerPullVelocityTracker?.recycle()
                    drawerPullVelocityTracker = null
                    shouldClose
                }
                else -> false
            }
        }
        binding.appDrawerRecycler.setOnTouchListener(drawerPullTouchListener)
        binding.drawerSearchBar.setOnTouchListener(drawerPullTouchListener)
    }

    private fun handleAlphabetSpotlight(letter: Char?, centerYInParent: Float) {
        isScrubbingAlphabet = letter != null
        val bubble = binding.drawerLetterPreviewBubble
        val noMatchPill = binding.drawerNoMatchPill

        if (letter == null) {
            bubble.visibility = View.GONE
            noMatchPill.visibility = View.GONE
            drawerAdapter.setSpotlightLetter(null)
            return
        }

        val normalized = letter.uppercaseChar()
        bubble.text = normalized.toString()
        val containerH = binding.drawerGridContainer.height.takeIf { it > 0 } ?: 600
        val bubbleH = bubble.height.takeIf { it > 0 } ?: (56f * resources.displayMetrics.density).roundToInt()
        bubble.translationY = (centerYInParent - bubbleH * 0.5f)
            .coerceIn(0f, (containerH - bubbleH).coerceAtLeast(0).toFloat())
        bubble.visibility = View.VISIBLE

        drawerAdapter.setSpotlightLetter(normalized)
        val firstMatch = drawerAdapter.getFirstIndexForLetter(normalized)
        if (firstMatch >= 0) {
            noMatchPill.visibility = View.GONE
            (binding.appDrawerRecycler.layoutManager as? GridLayoutManager)
                ?.scrollToPositionWithOffset(firstMatch, 0)
        } else {
            noMatchPill.text = getString(R.string.drawer_no_match_letter_fmt, normalized.toString())
            noMatchPill.visibility = View.VISIBLE
        }
    }

    private fun beginHomeIconDrag(
        item: AppItem,
        sourceView: View,
        ev: MotionEvent,
        sourcePage: Int,
        fromDock: Boolean
    ) {
        if (::appQuickMenuController.isInitialized && appQuickMenuController.isMenuOpen()) {
            appQuickMenuController.close(immediate = true)
        }
        activeHomeDragItem = item
        activeHomeDragSourcePage = sourcePage
        activeHomeDragFromDock = fromDock
        activeHomeDragSourceView?.alpha = 1f
        activeHomeDragSourceView = sourceView
        sourceView.alpha = 0.25f
        isHomeIconDragging = true
        if (!isHomeEditMode) {
            enterHomeEditMode()
        }
        refreshBackdropAndHomeVisibility()

        val ghost = binding.drawerDragGhostIcon
        ghost.bindIcon(
            key = "home_drag_${item.packageName}",
            drawable = item.icon,
            style = item.styleOverride ?: currentThemeConfig.globalIconStyle,
            tintOverride = item.tintOverride,
            iconScale = item.iconScale,
            themeConfig = currentThemeConfig
        )
        val ghostPx = 68f * resources.displayMetrics.density
        ghost.translationX = ev.rawX - ghostPx / 2f
        ghost.translationY = ev.rawY - ghostPx / 2f
        ghost.scaleX = 1.08f
        ghost.scaleY = 1.08f
        ghost.visibility = View.VISIBLE
        ghost.bringToFront()
        binding.drawerDropHintPill.visibility = View.GONE
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val activeHomeDrag = activeHomeDragItem
        if (activeHomeDrag != null) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val ghost = binding.drawerDragGhostIcon
                    val gw = ghost.width.takeIf { it > 0 } ?: (68f * resources.displayMetrics.density).roundToInt()
                    val gh = ghost.height.takeIf { it > 0 } ?: (68f * resources.displayMetrics.density).roundToInt()
                    ghost.translationX = ev.rawX - gw / 2f
                    ghost.translationY = ev.rawY - gh / 2f
                    val overDock = currentLayoutConfig.showDock && isPointInsideView(binding.dockCard, ev.rawX, ev.rawY)
                    binding.dockCard.scaleX = if (overDock) 1.03f else 1f
                    binding.dockCard.scaleY = if (overDock) 1.03f else 1f
                    updateDragEdgePageTurn(ev.rawX)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    cancelEdgePageTurn()
                    val sourcePage = activeHomeDragSourcePage
                    val fromDock = activeHomeDragFromDock
                    activeHomeDragItem = null
                    activeHomeDragSourceView?.alpha = 1f
                    activeHomeDragSourceView = null
                    isHomeIconDragging = false
                    binding.dockCard.scaleX = 1f
                    binding.dockCard.scaleY = 1f
                    binding.drawerDragGhostIcon.visibility = View.GONE
                    binding.drawerDragGhostIcon.scaleX = 1f
                    binding.drawerDragGhostIcon.scaleY = 1f
                    if (ev.actionMasked == MotionEvent.ACTION_UP) {
                        val droppedOnDock = currentLayoutConfig.showDock && isPointInsideView(binding.dockCard, ev.rawX, ev.rawY)
                        if (droppedOnDock) {
                            if (!fromDock) {
                                prefs.removePackageFromHomePage(sourcePage, activeHomeDrag.packageName)
                            }
                            if (!prefs.dockPackages.value.contains(activeHomeDrag.packageName)) {
                                prefs.togglePinDock(activeHomeDrag.packageName)
                            }
                        } else {
                            val targetPage = currentHomePage
                            val extraCount = prefs.homeExtraPages.value.size
                            val effectivePage = if (targetPage > extraCount) {
                                prefs.addHomeExtraPage()
                            } else {
                                targetPage
                            }
                            val rv = if (effectivePage == 0) binding.homeGridRecycler else binding.homeAuxPageRecycler
                            val loc = IntArray(2)
                            rv.getLocationOnScreen(loc)
                            val localX = (ev.rawX - loc[0]).coerceIn(0f, rv.width.toFloat().coerceAtLeast(1f))
                            val localY = (ev.rawY - loc[1]).coerceIn(0f, rv.height.toFloat().coerceAtLeast(1f))
                            val child = rv.findChildViewUnder(localX, localY)
                            val targetIdx = if (child != null) rv.getChildAdapterPosition(child) else -1
                            if (!fromDock && effectivePage == sourcePage) {
                                val currentList = prefs.getPackagesForHomePage(effectivePage)
                                val fromIdx = currentList.indexOf(activeHomeDrag.packageName)
                                val toIdx = if (targetIdx >= 0) targetIdx else (currentList.size - 1).coerceAtLeast(0)
                                if (fromIdx >= 0 && toIdx != fromIdx) {
                                    prefs.swapOrMovePackageInHomePage(effectivePage, fromIdx, toIdx)
                                }
                            } else {
                                if (fromDock) {
                                    prefs.removeFromDock(activeHomeDrag.packageName)
                                }
                                prefs.addPackageToHomePage(effectivePage, activeHomeDrag.packageName, targetIdx)
                                switchHomePage(effectivePage, animated = false)
                            }
                        }
                    }
                    refreshBackdropAndHomeVisibility()
                    return true
                }
                else -> return true
            }
        }
        if (isHomeIconDragging) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> updateDragEdgePageTurn(ev.rawX)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> cancelEdgePageTurn()
            }
        }
        val activeDrag = activeDrawerDragItem
        if (activeDrag != null) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val ghost = binding.drawerDragGhostIcon
                    val gw = ghost.width.takeIf { it > 0 } ?: (68f * resources.displayMetrics.density).roundToInt()
                    val gh = ghost.height.takeIf { it > 0 } ?: (68f * resources.displayMetrics.density).roundToInt()
                    ghost.translationX = ev.rawX - gw / 2f
                    ghost.translationY = ev.rawY - gh / 2f
                    val overDock = currentLayoutConfig.showDock && isPointInsideView(binding.dockCard, ev.rawX, ev.rawY)
                    binding.dockCard.scaleX = if (overDock) 1.03f else 1f
                    binding.dockCard.scaleY = if (overDock) 1.03f else 1f
                    updateDragEdgePageTurn(ev.rawX)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    cancelEdgePageTurn()
                    activeDrawerDragItem = null
                    binding.dockCard.scaleX = 1f
                    binding.dockCard.scaleY = 1f
                    binding.drawerDragGhostIcon.visibility = View.GONE
                    binding.drawerDropHintPill.visibility = View.GONE
                    if (ev.actionMasked == MotionEvent.ACTION_UP) {
                        val droppedOnDock = currentLayoutConfig.showDock && isPointInsideView(binding.dockCard, ev.rawX, ev.rawY)
                        if (droppedOnDock) {
                            if (!prefs.dockPackages.value.contains(activeDrag.packageName)) {
                                prefs.togglePinDock(activeDrag.packageName)
                            }
                            Toast.makeText(
                                this,
                                getString(R.string.home_added_to_dock_fmt, activeDrag.label),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            val targetPage = currentHomePage
                            val extraCount = prefs.homeExtraPages.value.size
                            val effectivePage = if (targetPage > extraCount) {
                                prefs.addHomeExtraPage()
                            } else {
                                targetPage
                            }
                            val rv = if (effectivePage == 0) binding.homeGridRecycler else binding.homeAuxPageRecycler
                            val loc = IntArray(2)
                            rv.getLocationOnScreen(loc)
                            val localX = (ev.rawX - loc[0]).coerceIn(0f, rv.width.toFloat().coerceAtLeast(1f))
                            val localY = (ev.rawY - loc[1]).coerceIn(0f, rv.height.toFloat().coerceAtLeast(1f))
                            val child = rv.findChildViewUnder(localX, localY)
                            val targetIdx = if (child != null) rv.getChildAdapterPosition(child) else -1
                            prefs.addPackageToHomePage(effectivePage, activeDrag.packageName, targetIdx)
                            switchHomePage(effectivePage, animated = true)
                            Toast.makeText(
                                this,
                                getString(R.string.home_added_to_home_fmt, activeDrag.label),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    return true
                }
                else -> return true
            }
        }

        val pendingDrag = pendingDrawerDragItem
        if (pendingDrag != null) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val moveDist = hypot((ev.rawX - pendingDrawerDragStartX).toDouble(), (ev.rawY - pendingDrawerDragStartY).toDouble()).toFloat()
                    val dragSlop = ViewConfiguration.get(this).scaledTouchSlop * 1.6f
                    if (moveDist > dragSlop) {
                        activeDrawerDragItem = pendingDrag
                        pendingDrawerDragItem = null
                        if (::appQuickMenuController.isInitialized && appQuickMenuController.isMenuOpen()) {
                            appQuickMenuController.close(immediate = true)
                        }
                        closeAppDrawer()
                        enterHomeEditMode()
                        refreshBackdropAndHomeVisibility()
                        val ghost = binding.drawerDragGhostIcon
                        ghost.bindIcon(
                            key = "drag_${pendingDrag.packageName}",
                            drawable = pendingDrag.icon,
                            style = pendingDrag.styleOverride ?: currentThemeConfig.globalIconStyle,
                            tintOverride = pendingDrag.tintOverride,
                            iconScale = pendingDrag.iconScale,
                            themeConfig = currentThemeConfig
                        )
                        val ghostPx = (68f * resources.displayMetrics.density)
                        ghost.translationX = ev.rawX - ghostPx / 2f
                        ghost.translationY = ev.rawY - ghostPx / 2f
                        ghost.visibility = View.VISIBLE
                        ghost.bringToFront()
                        binding.drawerDropHintPill.visibility = View.VISIBLE
                        binding.drawerDropHintPill.bringToFront()
                        val cancelEv = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancelEv)
                        cancelEv.recycle()
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pendingDrawerDragItem = null
                }
            }
        }

        val cpAlreadyOpen = ::controlPanelController.isInitialized && controlPanelController.isPanelOpen()
        val quickMenuOpen = ::appQuickMenuController.isInitialized && appQuickMenuController.isMenuOpen()
        val lockOpen = isLockScreenOpen()
        val canBarTriggerOnLock = !lockOpen || currentControlPanelBarConfig.openControlCenterOnLockScreen

        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            cpBarSwipeTriggered = false
            touchStartedInFloatingPopup = ::floatingPopupController.isInitialized &&
                floatingPopupController.isPointInsideAnyWindow(ev.rawX, ev.rawY)
            touchStartedInDynamicIsland = !touchStartedInFloatingPopup &&
                !cpAlreadyOpen &&
                !quickMenuOpen &&
                !isShortcutPickerOpen() &&
                ::dynamicIslandController.isInitialized &&
                dynamicIslandController.isPointInsideIslandHitArea(ev.rawX, ev.rawY)
            if (::dynamicIslandController.isInitialized &&
                dynamicIslandController.isExpanded() &&
                !touchStartedInDynamicIsland
            ) {
                dynamicIslandController.collapseIfExpanded()
            }
            touchStartedInControlPanelBar = currentControlPanelBarConfig.enabled &&
                !cpAlreadyOpen &&
                !quickMenuOpen &&
                !isRecentsOpen() &&
                canBarTriggerOnLock &&
                !touchStartedInFloatingPopup &&
                !touchStartedInDynamicIsland &&
                isPointInsideView(binding.controlPanelBarHitZone, ev.rawX, ev.rawY)
            if (touchStartedInControlPanelBar) {
                cancelPendingHomeAndClockDetectors(ev)
                rootTouchDownX = ev.rawX
                rootTouchDownY = ev.rawY
                trackingRootHomeSwipe = false
                interactivePullMode = if (currentControlPanelBarConfig.placement == ControlPanelBarPlacement.BOTTOM_HOME) 0 else 1
                pullVelocityTracker?.recycle()
                pullVelocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
                binding.controlPanelBarVisual.animate().cancel()
                binding.controlPanelBarVisual.animate().scaleX(1.06f).scaleY(1.12f).setDuration(90L).start()
                return true
            }
        }

        if (touchStartedInControlPanelBar) {
            pullVelocityTracker?.addMovement(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.rawY - rootTouchDownY
                    val dx = ev.rawX - rootTouchDownX
                    val barThreshold = maxOf(
                        ViewConfiguration.get(this).scaledTouchSlop * 1.15f,
                        16f * resources.displayMetrics.density
                    )
                    if (currentControlPanelBarConfig.placement == ControlPanelBarPlacement.BOTTOM_HOME) {
                        if (!cpBarSwipeTriggered && dy < -barThreshold && abs(dy) >= abs(dx) * 0.85f) {
                            cpBarSwipeTriggered = true
                            touchStartedInControlPanelBar = false
                            trackingRootHomeSwipe = false
                            binding.controlPanelBarVisual.animate().cancel()
                            binding.controlPanelBarVisual.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                            if (::wallpaperParallaxController.isInitialized) {
                                wallpaperParallaxController.onTouchEnd()
                            }
                            controlPanelController.open()
                        }
                    } else {
                        if (!controlPanelController.isInteractivePullActive() &&
                            dy > barThreshold * 0.55f &&
                            abs(dy) >= abs(dx) * 0.75f
                        ) {
                            cpBarSwipeTriggered = true
                            binding.controlPanelBarVisual.animate().cancel()
                            binding.controlPanelBarVisual.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                            if (::wallpaperParallaxController.isInitialized) {
                                wallpaperParallaxController.onTouchEnd()
                            }
                            controlPanelController.beginInteractivePullDown(initialPage = 0)
                            ensureGlobalOverlayOrder()
                        }
                        if (controlPanelController.isInteractivePullActive()) {
                            controlPanelController.updateInteractivePullDown(dy)
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val dy = ev.rawY - rootTouchDownY
                    val dx = ev.rawX - rootTouchDownX
                    val tapSlop = maxOf(
                        ViewConfiguration.get(this).scaledTouchSlop * 1.5f,
                        24f * resources.displayMetrics.density
                    )
                    val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                    pullVelocityTracker?.computeCurrentVelocity(1000)
                    val velY = pullVelocityTracker?.yVelocity ?: 0f
                    pullVelocityTracker?.recycle()
                    pullVelocityTracker = null

                    val wasInteractivePull = controlPanelController.isInteractivePullActive()
                    touchStartedInControlPanelBar = false
                    cpBarSwipeTriggered = false
                    interactivePullMode = 0
                    binding.controlPanelBarVisual.animate().cancel()
                    binding.controlPanelBarVisual.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()

                    if (wasInteractivePull) {
                        val forceCommit = if (dy >= tapSlop * 2f && velY >= 0f) true else null
                        controlPanelController.finishInteractivePullDown(velY, commitOpen = forceCommit)
                    } else {
                        val swipeMatches =
                            if (currentControlPanelBarConfig.placement == ControlPanelBarPlacement.BOTTOM_HOME) {
                                dy < -tapSlop
                            } else {
                                dy > tapSlop
                            }
                        // Single-tap on Control Panel handle is intentionally a no-op; only directional swipe opens it.
                        val shouldOpen = swipeMatches && abs(dy) >= abs(dx) * 0.85f
                        if (shouldOpen) {
                            controlPanelController.open()
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pullVelocityTracker?.recycle()
                    pullVelocityTracker = null
                    touchStartedInControlPanelBar = false
                    cpBarSwipeTriggered = false
                    interactivePullMode = 0
                    binding.controlPanelBarVisual.animate().cancel()
                    binding.controlPanelBarVisual.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                    if (controlPanelController.isInteractivePullActive()) {
                        controlPanelController.finishInteractivePullDown(0f, commitOpen = false)
                    }
                    return true
                }
                else -> return true
            }
        }

        if (interactivePullMode == 2 && controlPanelController.isInteractivePullActive()) {
            pullVelocityTracker?.addMovement(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val dy = (ev.rawY - rootTouchDownY) - workspacePullStartDy + 24f * resources.displayMetrics.density
                    controlPanelController.updateInteractivePullDown(dy)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    pullVelocityTracker?.computeCurrentVelocity(1000)
                    val velY = pullVelocityTracker?.yVelocity ?: 0f
                    pullVelocityTracker?.recycle()
                    pullVelocityTracker = null
                    interactivePullMode = 0
                    trackingRootHomeSwipe = false
                    val dy = ev.rawY - rootTouchDownY
                    val density = resources.displayMetrics.density
                    val commitOpen = if (dy >= 92f * density && velY >= 0f) true else null
                    controlPanelController.finishInteractivePullDown(velY, commitOpen = commitOpen)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pullVelocityTracker?.recycle()
                    pullVelocityTracker = null
                    interactivePullMode = 0
                    trackingRootHomeSwipe = false
                    controlPanelController.finishInteractivePullDown(0f, commitOpen = false)
                    return true
                }
                else -> return true
            }
        }

        val fullscreenPopupActive = ::floatingPopupController.isInitialized &&
            floatingPopupController.isFullscreen()
        val atRootHome = !isDrawerOpen &&
            !isAppVaultOpen() &&
            !cpAlreadyOpen &&
            !lockOpen &&
            !isRecentsOpen() &&
            !isSplitWorkspaceOpen() &&
            !isFullscreenAppOpen() &&
            !fullscreenPopupActive &&
            !touchStartedInFloatingPopup &&
            !quickMenuOpen &&
            !isShortcutPickerOpen()

        if (atRootHome) {
            if (::homeScaleDetector.isInitialized && ev.pointerCount >= 2) {
                homeScaleDetector.onTouchEvent(ev)
                if (homeScaleDetector.isInProgress) {
                    trackingRootHomeSwipe = false
                    cancelPendingHomeAndClockDetectors(ev)
                }
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    rootTouchDownX = ev.rawX
                    rootTouchDownY = ev.rawY
                    val insideClockResizeHandle = isClockResizeSelected &&
                        isPointInsideView(binding.clockResizeHandle, ev.rawX, ev.rawY)
                    trackingRootHomeSwipe = !touchStartedInControlPanelBar &&
                        !touchStartedInDynamicIsland &&
                        !insideClockResizeHandle &&
                        !isTouchInHorizontalSwipeSafeZone(ev.rawX, ev.rawY)
                    if (trackingRootHomeSwipe) {
                        pullVelocityTracker?.recycle()
                        pullVelocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
                    }
                    if (!touchStartedInControlPanelBar &&
                        !touchStartedInDynamicIsland &&
                        !isPointOverInteractiveHomeElement(ev.rawX, ev.rawY)
                    ) {
                        if (currentLayoutConfig.showHomeClockWidget &&
                            !isHomeEditMode &&
                            isPointInsideView(binding.homeClockSpacer, ev.rawX, ev.rawY) &&
                            ::clockGestureDetector.isInitialized
                        ) {
                            trackingClockGesture = true
                            clockGestureDetector.onTouchEvent(ev)
                        } else if (!isTouchInSystemGestureEdge(ev.rawX, ev.rawY) &&
                            ::homeGestureDetector.isInitialized
                        ) {
                            trackingHomeGesture = true
                            homeGestureDetector.onTouchEvent(ev)
                        }
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (trackingClockGesture && ::clockGestureDetector.isInitialized) {
                        clockGestureDetector.onTouchEvent(ev)
                    }
                    if (trackingHomeGesture && ::homeGestureDetector.isInitialized) {
                        homeGestureDetector.onTouchEvent(ev)
                    }
                    pullVelocityTracker?.addMovement(ev)
                    if (::wallpaperParallaxController.isInitialized) {
                        wallpaperParallaxController.onHomeTouchDelta(
                            dxPx = ev.rawX - rootTouchDownX,
                            dyPx = ev.rawY - rootTouchDownY
                        )
                    }
                    if (trackingRootHomeSwipe) {
                        val dy = ev.rawY - rootTouchDownY
                        val dx = ev.rawX - rootTouchDownX
                        val downAction = currentLayoutConfig.swipeDownAction
                        val blockWorkspaceCpPull = isHomeEditMode ||
                            isClockResizeSelected ||
                            isHomeIconDragging ||
                            activeAppWidgetResizePackage != null
                        val interactiveCpEligible = !blockWorkspaceCpPull &&
                            (downAction == GestureAction.CONTROL_PANEL || downAction == GestureAction.NOTIFICATIONS)
                        val density = resources.displayMetrics.density
                        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
                        val pullStartThreshold = maxOf(touchSlop * 2.0f, 46f * density)
                        val verticalThreshold = maxOf(touchSlop * 2.5f, 84f * density)
                        val horizontalVaultThreshold = maxOf(touchSlop * 1.6f, 44f * density)
                        if (interactiveCpEligible && dy > pullStartThreshold && abs(dy) > abs(dx) * 1.25f) {
                            trackingRootHomeSwipe = false
                            cancelPendingHomeAndClockDetectors(ev)
                            interactivePullMode = 2
                            workspacePullStartDy = dy
                            if (::wallpaperParallaxController.isInitialized) {
                                wallpaperParallaxController.onTouchEnd()
                            }
                            val cancelEvent = MotionEvent.obtain(ev).apply {
                                action = MotionEvent.ACTION_CANCEL
                            }
                            super.dispatchTouchEvent(cancelEvent)
                            cancelEvent.recycle()
                            val targetPage = if (downAction == GestureAction.NOTIFICATIONS) 1 else 0
                            controlPanelController.beginInteractivePullDown(initialPage = targetPage)
                            ensureGlobalOverlayOrder()
                            controlPanelController.updateInteractivePullDown(24f * density)
                            return true
                        } else if (!blockWorkspaceCpPull && abs(dy) > verticalThreshold && abs(dy) > abs(dx) * 1.25f) {
                            trackingRootHomeSwipe = false
                            cancelPendingHomeAndClockDetectors(ev)
                            pullVelocityTracker?.recycle()
                            pullVelocityTracker = null
                            if (::wallpaperParallaxController.isInitialized) {
                                wallpaperParallaxController.onTouchEnd()
                            }
                            val cancelEvent = MotionEvent.obtain(ev).apply {
                                action = MotionEvent.ACTION_CANCEL
                            }
                            super.dispatchTouchEvent(cancelEvent)
                            cancelEvent.recycle()
                            if (dy < 0f) {
                                openAppDrawer()
                            } else {
                                executeGestureAction(downAction)
                            }
                            return true
                        } else if (abs(dx) > horizontalVaultThreshold && abs(dx) > abs(dy) * 1.15f) {
                            val extraCount = prefs.homeExtraPages.value.size
                            val rootW = binding.rootContainer.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
                            val swipingLeft = dx < 0f
                            val swipingRight = dx > 0f
                            val canAdvancePage = swipingLeft && (
                                currentHomePage < extraCount ||
                                    (isHomeEditMode && currentHomePage == extraCount && extraCount < LauncherPreferences.MAX_EXTRA_HOME_PAGES)
                                )
                            val canGoBackPage = swipingRight && currentHomePage > 0
                            val canOpenVault = !blockWorkspaceCpPull && (
                                (swipingRight && currentHomePage == 0) ||
                                    (swipingLeft && currentHomePage == extraCount && !isHomeEditMode && rootTouchDownX > rootW - (64f * density))
                                )

                            if (canAdvancePage || canGoBackPage || canOpenVault) {
                                trackingRootHomeSwipe = false
                                cancelPendingHomeAndClockDetectors(ev)
                                pullVelocityTracker?.recycle()
                                pullVelocityTracker = null
                                if (::wallpaperParallaxController.isInitialized) {
                                    wallpaperParallaxController.onTouchEnd()
                                }
                                val cancelEvent = MotionEvent.obtain(ev).apply {
                                    action = MotionEvent.ACTION_CANCEL
                                }
                                super.dispatchTouchEvent(cancelEvent)
                                cancelEvent.recycle()
                                when {
                                    canAdvancePage -> switchHomePage(currentHomePage + 1, animated = true)
                                    canGoBackPage -> switchHomePage(currentHomePage - 1, animated = true)
                                    else -> openAppVault()
                                }
                                return true
                            }
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (trackingClockGesture && ::clockGestureDetector.isInitialized) {
                        clockGestureDetector.onTouchEvent(ev)
                        trackingClockGesture = false
                    }
                    if (trackingHomeGesture && ::homeGestureDetector.isInitialized) {
                        homeGestureDetector.onTouchEvent(ev)
                        trackingHomeGesture = false
                    }
                    trackingRootHomeSwipe = false
                    cancelEdgePageTurn()
                    pullVelocityTracker?.recycle()
                    pullVelocityTracker = null
                    if (::wallpaperParallaxController.isInitialized) {
                        wallpaperParallaxController.onTouchEnd()
                    }
                }
            }
        } else {
            trackingRootHomeSwipe = false
            cancelPendingHomeAndClockDetectors(ev)
        }

        val handled = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            touchStartedInFloatingPopup = false
            touchStartedInDynamicIsland = false
            touchStartedInControlPanelBar = false
            interactivePullMode = 0
        }
        return handled
    }

    private fun cancelPendingHomeAndClockDetectors(ev: MotionEvent?) {
        if (!trackingClockGesture && !trackingHomeGesture) return
        val cancelEv = if (ev != null) {
            MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
        } else {
            val now = android.os.SystemClock.uptimeMillis()
            MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        }
        if (trackingClockGesture && ::clockGestureDetector.isInitialized) {
            clockGestureDetector.onTouchEvent(cancelEv)
        }
        if (trackingHomeGesture && ::homeGestureDetector.isInitialized) {
            homeGestureDetector.onTouchEvent(cancelEv)
        }
        cancelEv.recycle()
        trackingClockGesture = false
        trackingHomeGesture = false
    }

    private fun isPointOverInteractiveHomeElement(rawX: Float, rawY: Float): Boolean {
        if (isPointInsideView(binding.btnClockRemoveBadge, rawX, rawY) ||
            isPointInsideView(binding.clockResizeHandle, rawX, rawY) ||
            (binding.clockEditFrameOverlay.visibility == View.VISIBLE &&
                isPointInsideView(binding.clockEditFrameOverlay, rawX, rawY)) ||
            (binding.homePlacedWidgetsContainer.visibility == View.VISIBLE &&
                isPointInsideView(binding.homePlacedWidgetsContainer, rawX, rawY)) ||
            isPointInsideView(binding.frostedWeatherWidget, rawX, rawY) ||
            isPointInsideView(binding.frostedAnalogClockWidget, rawX, rawY) ||
            isPointInsideView(binding.btnWeatherRemoveBadge, rawX, rawY) ||
            isPointInsideView(binding.btnAnalogClockRemoveBadge, rawX, rawY) ||
            isPointInsideView(binding.homeBottomActionsRow, rawX, rawY) ||
            isPointInsideView(binding.dockCard, rawX, rawY) ||
            isPointInsideView(binding.homeEditTopBar, rawX, rawY) ||
            isPointInsideView(binding.homeEditBottomBar, rawX, rawY) ||
            isPointInsideView(binding.edgePanelHandle, rawX, rawY)
        ) {
            return true
        }
        val rv = binding.homeGridRecycler
        if (isPointInsideView(rv, rawX, rawY)) {
            val loc = IntArray(2)
            rv.getLocationOnScreen(loc)
            if (rv.findChildViewUnder(rawX - loc[0], rawY - loc[1]) != null) {
                return true
            }
        }
        return false
    }

    private fun isTouchInSystemGestureEdge(rawX: Float, rawY: Float): Boolean {
        val rootW = binding.rootContainer.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val rootH = binding.rootContainer.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val density = resources.displayMetrics.density
        val topGuard = maxOf(lastStatusBarTopPx, (24f * density).roundToInt())
        val bottomGuard = maxOf(lastNavBarBottomPx, (24f * density).roundToInt())
        val sideGuard = (18f * density).roundToInt()
        return rawY < topGuard ||
            rawY > rootH - bottomGuard ||
            rawX < sideGuard ||
            rawX > rootW - sideGuard
    }

    private fun isTouchInHorizontalSwipeSafeZone(rawX: Float, rawY: Float): Boolean {
        val rootW = binding.rootContainer.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val rootH = binding.rootContainer.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val density = resources.displayMetrics.density
        val topGuard = maxOf(lastStatusBarTopPx, (24f * density).roundToInt())
        val bottomGuard = maxOf(lastNavBarBottomPx, (24f * density).roundToInt())
        val sideGuard = (6f * density).roundToInt()
        return rawY < topGuard ||
            rawY > rootH - bottomGuard ||
            rawX < sideGuard ||
            rawX > rootW - sideGuard
    }

    private fun setupHomeGesturesAndButtons() {
        LiquidGlassTouchHelper.attachPressEffect(binding.btnOpenRecentsPill, cornerRadiusDp = 99f, pressedScale = 0.94f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnHomeSearchPill, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnHomeLockPill, cornerRadiusDp = 99f, pressedScale = 0.94f)
        LiquidGlassTouchHelper.attachPressEffect(binding.frostedWeatherWidget, cornerRadiusDp = 24f, pressedScale = 0.97f)
        LiquidGlassTouchHelper.attachPressEffect(binding.frostedAnalogClockWidget, cornerRadiusDp = 24f, pressedScale = 0.97f)

        binding.btnOpenRecentsPill.setOnClickListener {
            openRecentApps()
        }
        binding.btnHomeSearchPill.setOnClickListener {
            openAppDrawer(focusSearch = true)
        }
        binding.btnHomeLockPill.setOnClickListener {
            openLockScreen(animated = true)
        }
        binding.frostedWeatherWidget.setOnClickListener {
            showWeatherPresetPickerDialog()
        }
        binding.frostedWeatherWidget.setOnLongClickListener {
            appQuickMenuController.showForWidget(
                kind = HomeWidgetKind.WEATHER,
                title = getString(R.string.home_weather_title),
                anchorView = binding.frostedWeatherWidget
            )
            true
        }
        binding.frostedAnalogClockWidget.setOnClickListener {
            systemControl.openAlarmClock()
        }
        binding.frostedAnalogClockWidget.setOnLongClickListener {
            appQuickMenuController.showForWidget(
                kind = HomeWidgetKind.ANALOG_CLOCK,
                title = getString(R.string.home_clock_widget_title),
                anchorView = binding.frostedAnalogClockWidget
            )
            true
        }

        binding.edgePanelHandle.setOnClickListener {
            controlPanelController.open()
        }
        binding.controlPanelBarHitZone.setOnClickListener(null)
        binding.controlPanelBarHitZone.isClickable = false
        binding.controlPanelBarHitZone.isFocusable = false

        binding.btnClockRemoveBadge.setOnClickListener {
            prefs.updateLayoutConfig { it.copy(showHomeClockWidget = false) }
            isClockResizeSelected = false
            syncHomeEditVisuals()
        }
        binding.btnWeatherRemoveBadge.setOnClickListener {
            prefs.updateLayoutConfig { it.copy(showHomeWidgets = false) }
        }
        binding.btnAnalogClockRemoveBadge.setOnClickListener {
            prefs.updateLayoutConfig { it.copy(showHomeWidgets = false) }
        }

        binding.btnHomeEditDone.setOnClickListener { exitHomeEditMode() }
        binding.btnEditActionDone.setOnClickListener { exitHomeEditMode() }
        val openWallpaperSettings: () -> Unit = {
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_WALLPAPER_BLUR
                )
            )
        }
        binding.btnHomeEditTopWallpapers.setOnClickListener { openWallpaperSettings() }
        binding.btnEditActionWallpapers.setOnClickListener { openWallpaperSettings() }
        binding.btnEditActionIconStyle.setOnClickListener {
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_ICON_ENGINE
                )
            )
        }
        binding.btnEditActionWidgets.setOnClickListener {
            showHomeWidgetsDialog()
        }
        binding.btnEditActionAllApps.setOnClickListener {
            exitHomeEditMode()
            openAppDrawer()
        }
        binding.btnEditActionSettings.setOnClickListener {
            startActivity(Intent(this, LauncherSettingsActivity::class.java))
        }
        binding.shortcutPickerInclude.shortcutPickerOverlay.setOnClickListener {
            hideAppShortcutPicker()
        }

        // Interactive Clock Bottom-Right Curved Corner Resize Handle (width/scale + tall/flat height + overflow)
        var resizeDownX = 0f
        var resizeDownY = 0f
        var resizeStartScale = 1.0f
        var resizeStartHeightScale = 1.0f
        var resizeLiveScale = 1.0f
        var resizeLiveHeightScale = 1.0f
        binding.clockResizeHandle.setOnTouchListener { v, event ->
            val density = resources.displayMetrics.density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    resizeDownX = event.rawX
                    resizeDownY = event.rawY
                    resizeStartScale = currentLayoutConfig.homeClockScale
                    resizeStartHeightScale = currentLayoutConfig.homeClockHeightScale
                    resizeLiveScale = resizeStartScale
                    resizeLiveHeightScale = resizeStartHeightScale
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - resizeDownX
                    val dy = event.rawY - resizeDownY
                    resizeLiveScale = (resizeStartScale + dx / (220f * density)).coerceIn(0.72f, 1.55f)
                    resizeLiveHeightScale = (resizeStartHeightScale + dy / (140f * density)).coerceIn(0.65f, 1.85f)
                    binding.homeClockText.setClockScale(resizeLiveScale)
                    binding.homeClockText.setClockHeightScale(resizeLiveHeightScale)
                    updateClockFrameDimensions(resizeLiveScale, resizeLiveHeightScale)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    prefs.updateLayoutConfig {
                        it.copy(
                            homeClockScale = resizeLiveScale,
                            homeClockHeightScale = resizeLiveHeightScale
                        )
                    }
                    if (resizeLiveHeightScale >= 1.32f && resizeLiveHeightScale > resizeStartHeightScale + 0.08f) {
                        overflowPage0IfClockCollides(resizeLiveHeightScale)
                    }
                    true
                }
                else -> false
            }
        }

        // Interactive Clock Hold & Drag (free move when Depth OFF; progressive wave tuck & hide when Depth ON)
        var clockDragDownX = 0f
        var clockDragDownY = 0f
        var clockDragStartOffX = 0f
        var clockDragStartOffY = 0f
        var clockDragLiveOffX = 0f
        var clockDragLiveOffY = 0f
        var clockDragActive = false
        val clockDragSlop = ViewConfiguration.get(this).scaledTouchSlop
        binding.clockEditFrameOverlay.setOnTouchListener { v, event ->
            if (!isHomeEditMode && !isClockResizeSelected) return@setOnTouchListener false
            val density = resources.displayMetrics.density
            val depthOn = currentLayoutConfig.clockSubjectDepthEnabled
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (isPointInsideView(binding.btnClockRemoveBadge, event.rawX, event.rawY) ||
                        isPointInsideView(binding.clockResizeHandle, event.rawX, event.rawY)
                    ) {
                        return@setOnTouchListener false
                    }
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    clockDragDownX = event.rawX
                    clockDragDownY = event.rawY
                    clockDragStartOffX = currentLayoutConfig.homeClockOffsetX
                    clockDragStartOffY = currentLayoutConfig.homeClockOffsetY
                    clockDragLiveOffX = clockDragStartOffX
                    clockDragLiveOffY = clockDragStartOffY
                    clockDragActive = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - clockDragDownX
                    val dy = event.rawY - clockDragDownY
                    if (!clockDragActive && (abs(dx) > clockDragSlop || abs(dy) > clockDragSlop)) {
                        clockDragActive = true
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    if (clockDragActive) {
                        val maxOffX = 110f * density
                        val minOffY = -20f * density
                        val maxOffY = if (depthOn) 280f * density else 340f * density
                        clockDragLiveOffX = (clockDragStartOffX + dx).coerceIn(-maxOffX, maxOffX)
                        clockDragLiveOffY = (clockDragStartOffY + dy).coerceIn(minOffY, maxOffY)
                        applyClockOffsetsLive(clockDragLiveOffX, clockDragLiveOffY, depthOn)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (clockDragActive) {
                        val hideThresholdPx = 190f * density
                        if (depthOn && clockDragLiveOffY >= hideThresholdPx) {
                            prefs.updateLayoutConfig {
                                it.copy(
                                    showHomeClockWidget = false,
                                    homeClockOffsetX = 0f,
                                    homeClockOffsetY = 0f
                                )
                            }
                            isClockResizeSelected = false
                            Toast.makeText(this, R.string.clock_depth_hidden_toast, Toast.LENGTH_SHORT).show()
                        } else {
                            prefs.updateLayoutConfig {
                                it.copy(
                                    homeClockOffsetX = clockDragLiveOffX,
                                    homeClockOffsetY = clockDragLiveOffY
                                )
                            }
                        }
                    }
                    clockDragActive = false
                    true
                }
                else -> false
            }
        }

        homeScaleDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val factor = detector.scaleFactor
                    if (!isHomeEditMode && factor > 1.07f) {
                        enterHomeEditMode()
                        return true
                    } else if (isHomeEditMode && factor < 0.90f) {
                        exitHomeEditMode()
                        return true
                    }
                    return false
                }
            }
        )

        clockGestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!isHomeEditMode && isClockResizeSelected) {
                    isClockResizeSelected = false
                    syncHomeEditVisuals()
                    return true
                }
                return false
            }

            override fun onLongPress(e: MotionEvent) {
                if (!isHomeEditMode && currentLayoutConfig.showHomeClockWidget) {
                    binding.homeClockSpacer.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    isClockResizeSelected = true
                    syncHomeEditVisuals()
                    appQuickMenuController.showForWidget(
                        kind = HomeWidgetKind.CLOCK,
                        title = getString(R.string.home_clock_widget_title),
                        anchorView = binding.homeClockText
                    )
                }
            }
        })

        homeGestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (activeAppWidgetResizePackage != null) {
                    activeAppWidgetResizePackage = null
                    homeAdapter.setActiveResizingPackage(null)
                    return true
                }
                return false
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (::aodRepo.isInitialized &&
                    aodRepo.currentConfig.doubleTapToSleepEnabled &&
                    !isHomeEditMode &&
                    !isClockResizeSelected &&
                    activeAppWidgetResizePackage == null
                ) {
                    lockOrSleepScreen()
                } else {
                    executeGestureAction(currentLayoutConfig.doubleTapAction)
                }
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (!isHomeEditMode) {
                    binding.homeWorkspace.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    enterHomeEditMode()
                }
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (e1 == null || isTouchInHorizontalSwipeSafeZone(e1.rawX, e1.rawY)) return false
                if (isHomeEditMode || isClockResizeSelected || isHomeIconDragging || activeAppWidgetResizePackage != null) return false
                val dy = e2.y - e1.y
                val dx = e2.x - e1.x
                val density = resources.displayMetrics.density
                if (abs(dy) > abs(dx) && abs(dy) > (96f * density) && abs(velocityY) > 250f) {
                    if (dy < 0) {
                        openAppDrawer()
                        return true
                    } else {
                        executeGestureAction(currentLayoutConfig.swipeDownAction)
                        return true
                    }
                } else if (dx > (48f * density) && abs(dx) > abs(dy) * 1.15f && abs(velocityX) > 160f) {
                    openAppVault()
                    return true
                }
                return false
            }
        })
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    ::aodSleepController.isInitialized && aodSleepController.handleBackPressed() -> {
                        Unit
                    }
                    isLockScreenOpen() -> {
                        lockScreenController.handleBackPressed()
                    }
                    isShortcutPickerOpen() -> hideAppShortcutPicker()
                    ::appQuickMenuController.isInitialized && appQuickMenuController.isMenuOpen() ->
                        appQuickMenuController.close()
                    ::dynamicIslandController.isInitialized && dynamicIslandController.collapseIfExpanded() ->
                        Unit
                    controlPanelController.isPanelOpen() -> {
                        if (!controlPanelController.handleBackPressed()) {
                            controlPanelController.close()
                        }
                    }
                    isRecentsOpen() -> recentsController.close()
                    ::floatingPopupController.isInitialized && floatingPopupController.dismissTopOverflowMenuIfOpen() ->
                        Unit
                    ::floatingPopupController.isInitialized && floatingPopupController.isTopWindowFullscreen() ->
                        floatingPopupController.restoreTopFullscreenToFloating()
                    isDrawerOpen -> closeAppDrawer()
                    ::appVaultController.isInitialized && appVaultController.handleBackPressed() ->
                        Unit
                    ::floatingPopupController.isInitialized && floatingPopupController.isWindowExpandedOrVisible() ->
                        floatingPopupController.close()
                    isSplitWorkspaceOpen() -> splitWorkspaceController.close()
                    isFullscreenAppOpen() -> fullscreenAppController.close()
                    isHomeEditMode -> exitHomeEditMode()
                    activeAppWidgetResizePackage != null -> {
                        activeAppWidgetResizePackage = null
                        homeAdapter.setActiveResizingPackage(null)
                    }
                    isClockResizeSelected -> {
                        isClockResizeSelected = false
                        syncHomeEditVisuals()
                    }
                    else -> {
                        // Home Launcher absorbs Back at root home screen
                    }
                }
            }
        })
    }

    private fun observePreferences() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        prefs.glassTheme,
                        prefs.layoutConfig,
                        prefs.batterySaverMode
                    ) { theme, layout, batteryMode -> Triple(theme, layout, batteryMode) }
                        .collect { (theme, layout, batteryMode) ->
                            val iconVisualChanged = theme.globalIconStyle != currentThemeConfig.globalIconStyle ||
                                theme.iconGlowIntensity != currentThemeConfig.iconGlowIntensity ||
                                theme.iconSpecularGloss != currentThemeConfig.iconSpecularGloss
                            if (iconVisualChanged) {
                                LiquidGlassIconEngine.clearCache()
                            }

                            currentThemeConfig = theme
                            currentLayoutConfig = layout

                            applyLayoutConfig(layout, batteryMode)
                            applyGlassThemeToHome(theme)
                            controlPanelController.applyTheme(theme)
                            if (::floatingPopupController.isInitialized) {
                                floatingPopupController.applyTheme(theme)
                            }
                            if (::fullscreenAppController.isInitialized) {
                                fullscreenAppController.applyTheme(theme)
                            }
                            if (::splitWorkspaceController.isInitialized) {
                                splitWorkspaceController.applyTheme(theme)
                            }
                            if (::appQuickMenuController.isInitialized) {
                                appQuickMenuController.applyTheme(theme)
                            }
                            if (::appVaultController.isInitialized) {
                                appVaultController.applyTheme(theme)
                            }
                            if (::recentsController.isInitialized) {
                                recentsController.applyTheme(theme)
                            }
                            if (::lockScreenController.isInitialized) {
                                lockScreenController.applyTheme(theme)
                            }
                        }
                }

                launch {
                    prefs.controlTiles.collect { tiles ->
                        controlPanelController.updateTileConfigs(tiles)
                    }
                }

                launch {
                    prefs.controlModules.collect { modules ->
                        controlPanelController.updateModuleConfigs(modules)
                    }
                }

                launch {
                    prefs.controlPanelBarConfig.collect { barConfig ->
                        currentControlPanelBarConfig = barConfig
                        applyControlPanelBarConfig(barConfig)
                    }
                }

                launch {
                    prefs.appWidgetConfigs.collect { configs ->
                        if (activeAppWidgetResizePackage != null &&
                            (configs[activeAppWidgetResizePackage]?.sizePreset ?: AppWidgetSizePreset.SIZE_1X1) == AppWidgetSizePreset.SIZE_1X1
                        ) {
                            activeAppWidgetResizePackage = null
                        }
                        homeAdapter.updateAppWidgetConfigs(configs, activeAppWidgetResizePackage)
                        binding.homeGridRecycler.requestLayout()
                    }
                }

                launch {
                    prefs.placedAppWidgets.collect {
                        renderPlacedAppWidgets()
                    }
                }

                launch {
                    com.example.data.GlassNotificationListenerService.notifications.collect { items ->
                        if (::lockScreenController.isInitialized) {
                            lockScreenController.refreshLatestNotificationSummary()
                        }
                        if (::aodSleepController.isInitialized) {
                            aodSleepController.onLiveNotificationsUpdated(items)
                        }
                        if (::appVaultController.isInitialized) {
                            appVaultController.updateLiveNotifications(items)
                        }
                        if (::controlPanelController.isInitialized && controlPanelController.isPanelOpen()) {
                            controlPanelController.refreshNotificationCenter()
                        }
                        if (::dynamicIslandController.isInitialized) {
                            dynamicIslandController.onLiveNotificationsUpdated(items)
                        }
                    }
                }

                launch {
                    prefs.dynamicIslandConfig.collect { diConfig ->
                        if (::dynamicIslandController.isInitialized) {
                            dynamicIslandController.updateConfig(diConfig)
                        }
                    }
                }

                launch {
                    DynamicIslandEventBus.commands.collect { cmd ->
                        if (::dynamicIslandController.isInitialized) {
                            dynamicIslandController.handleCommand(cmd)
                        }
                        when (cmd) {
                            is DynamicIslandEventBus.Command.PostEvent -> {
                                val ev = cmd.event
                                if (ev is DynamicIslandEvent.Music) {
                                    aodRepo.updateActiveMedia(
                                        AodMediaSnapshot(
                                            title = ev.title,
                                            artist = ev.artist,
                                            isPlaying = ev.isPlaying
                                        )
                                    )
                                    if (::aodSleepController.isInitialized) {
                                        aodSleepController.refreshMediaIfActive()
                                    }
                                }
                            }
                            is DynamicIslandEventBus.Command.RemoveEvent -> {
                                if (cmd.id == DynamicIslandEvent.ID_MUSIC) {
                                    aodRepo.updateActiveMedia(null)
                                    if (::aodSleepController.isInitialized) {
                                        aodSleepController.refreshMediaIfActive()
                                    }
                                }
                            }
                            else -> Unit
                        }
                    }
                }

                launch {
                    combine(
                        prefs.recentsConfig,
                        prefs.recentApps
                    ) { recentsCfg, entries -> recentsCfg to entries }
                        .collect { (recentsCfg, entries) ->
                            if (::recentsController.isInitialized) {
                                recentsController.updateState(recentsCfg, entries)
                            }
                            if (::coexistNavController.isInitialized) {
                                coexistNavController.applyConfig(recentsCfg)
                            }
                        }
                }

                launch {
                    prefs.fingerprintLockConfig.collect { fpConfig ->
                        binding.frostedWeatherWidget.bindWeather(
                            city = fpConfig.weatherCity,
                            tempC = fpConfig.weatherTempC,
                            condition = fpConfig.weatherCondition,
                            highC = fpConfig.weatherHighC,
                            lowC = fpConfig.weatherLowC
                        )
                        if (::lockScreenController.isInitialized) {
                            lockScreenController.applyFingerprintConfig(fpConfig)
                        }
                    }
                }

                launch {
                    combine(
                        prefs.lockCollections,
                        prefs.activeLockCollectionId
                    ) { list, activeId -> list to activeId }
                        .collect { (list, activeId) ->
                            if (::lockScreenController.isInitialized) {
                                lockScreenController.syncCollections(list, activeId)
                            }
                        }
                }

                launch {
                    combine(
                        prefs.homePackages,
                        prefs.homeExtraPages,
                        prefs.dockPackages,
                        prefs.perAppConfigs,
                        prefs.hiddenPackages
                    ) { _, _, _, perApp, _ ->
                        perApp
                    }.collect { perApp ->
                        allApps = allApps.map { app ->
                            val cfg = perApp[app.packageName]
                            app.copy(
                                styleOverride = cfg?.styleOverride,
                                tintOverride = cfg?.tintColorOverride,
                                iconScale = cfg?.iconScale ?: 0.68f
                            )
                        }
                        bindHomeAndDockLists()
                        filterDrawerApps(binding.drawerSearchInput.text?.toString()?.trim().orEmpty())
                        if (::appVaultController.isInitialized) {
                            appVaultController.updateApps(allApps)
                        }
                    }
                }

                launch {
                    combine(
                        prefs.wallpaperPreset,
                        prefs.customWallpaperUri,
                        prefs.activeGeneratedWallpaperId,
                        prefs.generatedWallpaperHistory,
                        prefs.depthWallpaperConfig
                    ) { preset, customUri, activeAiId, history, depthCfg ->
                        val activeAiItem = activeAiId?.let { id -> history.firstOrNull { it.id == id } }
                        listOf(preset, customUri, activeAiItem, depthCfg)
                    }.collect { tuple ->
                        val preset = tuple[0] as WallpaperPreset
                        val customUri = tuple[1] as String?
                        val activeAiItem = tuple[2] as GeneratedWallpaperItem?
                        val depthCfg = tuple[3] as DepthWallpaperConfig
                        renderWallpaperBackdrop(preset, customUri, activeAiItem, depthCfg)
                        if (::lockScreenController.isInitialized) {
                            lockScreenController.updateDepthWallpaperConfig(depthCfg)
                            lockScreenController.bindWallpaper(preset, customUri, activeAiItem)
                        }
                    }
                }

                launch {
                    autoDepthRepo.livePreviewState.collect { autoState ->
                        applyHomeAutoDepthState(autoState)
                        if (::lockScreenController.isInitialized) {
                            lockScreenController.bindAutoDepthState(autoState)
                        }
                    }
                }

                launch {
                    autoDepthRepo.processingState.collect { proc ->
                        if (::lockScreenController.isInitialized) {
                            lockScreenController.syncAutoDepthProcessingUi(proc)
                        }
                    }
                }

                launch {
                    autoDepthRepo.lastNotice.collect { notice ->
                        if (!notice.isNullOrBlank()) {
                            Toast.makeText(this@MainActivity, notice, Toast.LENGTH_SHORT).show()
                            autoDepthRepo.consumeNotice()
                        }
                    }
                }
            }
        }
    }

    private fun reloadInstalledApps() {
        lifecycleScope.launch {
            val loaded = appRepo.loadLaunchableApps(prefs.perAppConfigs.value)
            allApps = loaded

            val chromePkg = loaded.firstOrNull {
                it.packageName == AppRepository.CHROME_PACKAGE ||
                    it.packageName.startsWith("com.chrome.") ||
                    it.packageName.contains("browser", ignoreCase = true)
            }?.packageName
            val dialerPkg = loaded.firstOrNull {
                it.packageName.contains("dialer", ignoreCase = true) ||
                    it.packageName.contains("phone", ignoreCase = true)
            }?.packageName
            val messagesPkg = loaded.firstOrNull {
                it.packageName.contains("messaging", ignoreCase = true) ||
                    it.packageName.contains("messages", ignoreCase = true) ||
                    it.packageName.contains("mms", ignoreCase = true) ||
                    it.packageName.contains("whatsapp", ignoreCase = true)
            }?.packageName
            val cameraPkg = loaded.firstOrNull {
                it.packageName.contains("camera", ignoreCase = true)
            }?.packageName
            val settingsPkg = loaded.firstOrNull {
                it.packageName == "com.android.settings"
            }?.packageName

            val preferredDock = listOfNotNull(
                dialerPkg,
                messagesPkg,
                chromePkg,
                cameraPkg,
                settingsPkg,
                AppRepository.LAUNCHER_SETTINGS_PACKAGE
            ).distinct()
                .ifEmpty { loaded.take(4).map { it.packageName } }
                .take(4)

            val essentialHome = listOfNotNull(
                chromePkg,
                AppRepository.LAUNCHER_SETTINGS_PACKAGE,
                settingsPkg,
                dialerPkg,
                cameraPkg,
                messagesPkg
            ).distinct()

            if (!prefs.hasInitializedHomeDefaults() && loaded.isNotEmpty()) {
                val dockSet = preferredDock.toSet()
                val initialHome = (
                    essentialHome +
                        loaded.map { it.packageName }.filter { it !in dockSet }
                    ).distinct().take(16)
                prefs.setInitialHomeAndDock(initialHome, preferredDock)
            } else {
                val validPkgs = loaded.map { it.packageName }.toSet()
                prefs.ensureEssentialAppsRestored(
                    essentialHomePackages = essentialHome,
                    preferredDockPackages = preferredDock,
                    validPackages = validPkgs
                )
            }

            bindHomeAndDockLists()
            filterDrawerApps(binding.drawerSearchInput.text?.toString()?.trim().orEmpty())
            if (::appVaultController.isInitialized) {
                appVaultController.updateApps(allApps)
            }
            if (::recentsController.isInitialized) {
                recentsController.refreshAppsLookup()
            }
        }
    }

    private fun bindHomeAndDockLists() {
        val byPkg = allApps.associateBy { it.packageName }
        val homeList = prefs.homePackages.value.mapNotNull { byPkg[it] }
        val dockList = prefs.dockPackages.value.mapNotNull { byPkg[it] }

        homeAdapter.submitList(homeList)
        dockAdapter.submitList(dockList)

        binding.emptyHomeHint.visibility = if (currentHomePage == 0 && homeList.isEmpty()) View.VISIBLE else View.GONE

        val dockColumns = dockList.size.coerceIn(1, 5)
        (binding.dockRecycler.layoutManager as? GridLayoutManager)?.spanCount = dockColumns
        renderHomePageUi(byPkg)
    }

    private fun switchHomePage(targetPage: Int, animated: Boolean) {
        val extraCount = prefs.homeExtraPages.value.size
        val maxPage = if (isHomeEditMode && extraCount < LauncherPreferences.MAX_EXTRA_HOME_PAGES) {
            extraCount + 1
        } else {
            extraCount
        }
        val clamped = targetPage.coerceIn(0, maxPage)
        val direction = if (clamped >= currentHomePage) 1f else -1f
        currentHomePage = clamped
        val byPkg = allApps.associateBy { it.packageName }
        renderHomePageUi(byPkg)

        if (::wallpaperParallaxController.isInitialized) {
            val scrollNorm = WallpaperParallaxController.computePageScrollNorm(clamped, maxPage)
            wallpaperParallaxController.onPageScrollOffset(scrollNorm, animate = animated)
        }

        if (animated) {
            val activeView: View = when {
                clamped == 0 -> binding.homeGridRecycler
                clamped <= extraCount -> binding.homeAuxPageContainer
                else -> binding.homeAddPageSlot
            }
            val shiftPx = 44f * resources.displayMetrics.density * direction
            activeView.animate().cancel()
            activeView.translationX = shiftPx
            activeView.alpha = 0.6f
            activeView.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(190L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    private fun renderHomePageUi(byPkg: Map<String, AppItem> = allApps.associateBy { it.packageName }) {
        val extraPages = prefs.homeExtraPages.value
        val extraCount = extraPages.size
        if (!isHomeEditMode && currentHomePage > extraCount) {
            currentHomePage = extraCount
        }

        val onPrimary = currentHomePage == 0
        val onTrailingPlus = isHomeEditMode && currentHomePage > extraCount

        // Keep Page 0 layout completely untouched when on Page 0; slide/fade softly for auxiliary pages
        binding.homeGridRecycler.visibility = if (onPrimary) View.VISIBLE else View.GONE
        binding.emptyHomeHint.visibility = if (onPrimary && prefs.homePackages.value.isEmpty()) View.VISIBLE else View.GONE

        binding.homeTopBar.visibility = if (onPrimary && currentLayoutConfig.showHomeClockWidget) View.VISIBLE else View.GONE
        binding.homeWidgetsRow.visibility = if (onPrimary && currentLayoutConfig.showHomeWidgets) View.VISIBLE else View.GONE
        binding.homeClockSpacer.visibility = if (onPrimary) View.VISIBLE else View.GONE

        if (!onPrimary && !onTrailingPlus) {
            val auxList = extraPages.getOrNull(currentHomePage - 1).orEmpty().mapNotNull { byPkg[it] }
            binding.homeAuxPageContainer.visibility = View.VISIBLE
            binding.homeAuxPageLabel.text = getString(R.string.home_aux_page_label_fmt, currentHomePage + 1)
            homeAuxAdapter.submitList(auxList)
            binding.homeAuxPageEmptyHint.visibility = if (auxList.isEmpty()) View.VISIBLE else View.GONE
            binding.btnRemoveEmptyAuxPage.visibility =
                if (isHomeEditMode && auxList.isEmpty()) View.VISIBLE else View.GONE
        } else {
            binding.homeAuxPageContainer.visibility = View.GONE
        }

        binding.homeAddPageSlot.visibility = if (onTrailingPlus) View.VISIBLE else View.GONE
        renderPlacedAppWidgets()

        // Render compact page indicator dots
        val showIndicator = extraCount > 0 || isHomeEditMode
        val row = binding.homePageIndicatorRow
        row.visibility = if (showIndicator) View.VISIBLE else View.GONE
        if (showIndicator) {
            row.removeAllViews()
            val density = resources.displayMetrics.density
            val totalRealPages = extraCount + 1
            for (i in 0 until totalRealPages) {
                val active = i == currentHomePage
                val dot = View(this).apply {
                    val w = ((if (active) 16f else 6f) * density).roundToInt()
                    val h = (6f * density).roundToInt()
                    layoutParams = LinearLayout.LayoutParams(w, h).apply {
                        marginStart = (3f * density).roundToInt()
                        marginEnd = (3f * density).roundToInt()
                    }
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 99f * density
                        setColor(if (active) 0xFFFFFFFF.toInt() else 0x66FFFFFF)
                    }
                    setOnClickListener { switchHomePage(i, animated = true) }
                }
                row.addView(dot)
            }
            if (isHomeEditMode && extraCount < LauncherPreferences.MAX_EXTRA_HOME_PAGES) {
                val plusDot = TextView(this).apply {
                    text = "+"
                    textSize = 11f
                    setTextColor(if (onTrailingPlus) 0xFFFFFFFF.toInt() else 0xB3FFFFFF.toInt())
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        (18f * density).roundToInt(),
                        (18f * density).roundToInt()
                    ).apply {
                        marginStart = (2f * density).roundToInt()
                    }
                    setOnClickListener { switchHomePage(extraCount + 1, animated = true) }
                }
                row.addView(plusDot)
            }
        }
    }

    private fun updateDragEdgePageTurn(rawX: Float) {
        val rootW = binding.rootContainer.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val edgePx = 44f * resources.displayMetrics.density
        val dir = when {
            rawX > rootW - edgePx -> 1
            rawX < edgePx -> -1
            else -> 0
        }
        if (dir == 0) {
            cancelEdgePageTurn()
            return
        }
        if (dir == pendingEdgeTurnDirection && edgePageTurnRunnable != null) return
        cancelEdgePageTurn()
        pendingEdgeTurnDirection = dir
        val runnable = Runnable {
            edgePageTurnRunnable = null
            pendingEdgeTurnDirection = 0
            if (activeDrawerDragItem == null && !isHomeIconDragging) return@Runnable
            val extraCount = prefs.homeExtraPages.value.size
            if (dir > 0 && currentHomePage < LauncherPreferences.MAX_EXTRA_HOME_PAGES) {
                val nextPage = if (currentHomePage >= extraCount) {
                    prefs.addHomeExtraPage()
                } else {
                    currentHomePage + 1
                }
                binding.homePagesViewport.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                switchHomePage(nextPage, animated = true)
            } else if (dir < 0 && currentHomePage > 0) {
                binding.homePagesViewport.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                switchHomePage(currentHomePage - 1, animated = true)
            }
        }
        edgePageTurnRunnable = runnable
        homePageHandler.postDelayed(runnable, 480L)
    }

    private fun cancelEdgePageTurn() {
        edgePageTurnRunnable?.let { homePageHandler.removeCallbacks(it) }
        edgePageTurnRunnable = null
        pendingEdgeTurnDirection = 0
    }

    private fun filterDrawerApps(query: String) {
        val hidden = prefs.hiddenPackages.value
        val visibleApps = (if (hidden.isEmpty()) allApps else allApps.filterNot { it.packageName in hidden })
            .sortedWith(
                compareBy(
                    { it.label.trim().firstOrNull()?.isLetter() != true },
                    { it.label.lowercase(Locale.ROOT) }
                )
            )
        val filtered = if (query.isEmpty()) {
            visibleApps
        } else {
            visibleApps.filter { it.label.contains(query, ignoreCase = true) }
        }
        drawerAdapter.submitList(filtered)
        binding.alphabetIndexRail.setAvailableLetters(
            filtered.mapNotNull { it.label.trim().firstOrNull()?.uppercaseChar() }.toSet()
        )
    }

    private fun applyLayoutConfig(
        layout: LauncherLayoutConfig,
        batteryMode: BatterySaverMode = prefs.batterySaverMode.value
    ) {
        (binding.homeGridRecycler.layoutManager as? GridLayoutManager)?.spanCount = layout.gridColumns
        (binding.homeAuxPageRecycler.layoutManager as? GridLayoutManager)?.spanCount = layout.gridColumns
        (binding.appDrawerRecycler.layoutManager as? GridLayoutManager)?.spanCount = layout.gridColumns
        binding.dockCard.visibility = if (layout.showDock) View.VISIBLE else View.GONE
        binding.homeTopBar.visibility = if (layout.showHomeClockWidget) View.VISIBLE else View.GONE
        binding.homeWidgetsRow.visibility = if (layout.showHomeWidgets) View.VISIBLE else View.GONE
        binding.homeClockText.setClockScale(layout.homeClockScale)
        binding.homeClockText.setClockHeightScale(layout.homeClockHeightScale)
        updateClockFrameDimensions(layout.homeClockScale, layout.homeClockHeightScale)
        applyClockOffsetsLive(
            offsetX = layout.homeClockOffsetX,
            offsetY = layout.homeClockOffsetY,
            depthEnabled = layout.clockSubjectDepthEnabled
        )

        val overlayOpen = isDrawerOpen ||
            isAppVaultOpen() ||
            (::controlPanelController.isInitialized && controlPanelController.isPanelOpen()) ||
            isLockScreenOpen() ||
            isRecentsOpen() ||
            isSplitWorkspaceOpen() ||
            isFullscreenAppOpen()
        binding.edgePanelHandle.visibility =
            if (layout.showEdgeHandle && !overlayOpen && !isHomeEditMode) View.VISIBLE else View.GONE

        homeAdapter.updateVisualConfig(currentThemeConfig, layout.iconSizeDp, layout.showIconLabels)
        dockAdapter.updateVisualConfig(currentThemeConfig, (layout.iconSizeDp - 4).coerceAtLeast(48), false)
        drawerAdapter.updateVisualConfig(currentThemeConfig, layout.iconSizeDp, true)

        val density = resources.displayMetrics.density
        val autoDepth = if (::autoDepthRepo.isInitialized) autoDepthRepo.livePreviewState.value else AutoDepthWallpaperState()
        val effectiveHomeDepthEnabled = if (autoDepth.isCustomWallpaperActiveForHome) {
            autoDepth.isDepthActiveForHome
        } else {
            layout.clockSubjectDepthEnabled
        }
        binding.wallpaperForeDepthContainer.elevation =
            if (effectiveHomeDepthEnabled) 4f * density else 0.5f * density
        if (::lockScreenController.isInitialized) {
            lockScreenController.setSubjectDepthEnabled(layout.clockSubjectDepthEnabled)
            lockScreenController.syncGravityParallaxFromSettings()
        }

        if (::wallpaperParallaxController.isInitialized) {
            val allowParallax = layout.wallpaperParallaxEnabled &&
                autoDepth.parallaxEnabled &&
                batteryMode != BatterySaverMode.SUPER_BATTERY_SAVER
            wallpaperParallaxController.setConfig(
                enabled = allowParallax,
                intensity = if (batteryMode == BatterySaverMode.BATTERY_SAVER) {
                    layout.wallpaperParallaxIntensity * 0.5f
                } else {
                    layout.wallpaperParallaxIntensity
                }
            )
        }
        syncHomeEditVisuals()
    }

    private fun applyGlassThemeToHome(theme: GlassThemeConfig) {
        binding.dockCard.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            this, theme, cornerRadiusDp = 32f
        )
        binding.btnOpenRecentsPill.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            this, theme, cornerRadiusDp = 99f
        )
        binding.btnHomeSearchPill.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            this,
            theme.copy(panelOpacity = (theme.panelOpacity + 0.08f).coerceAtMost(0.45f)),
            cornerRadiusDp = 99f
        )
        binding.btnHomeLockPill.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            this, theme, cornerRadiusDp = 99f
        )
        binding.homeEditBottomBar.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            this, theme, cornerRadiusDp = 28f
        )
        binding.btnHomeEditDone.background = LiquidGlassSurfaceHelper.createLuminousGlassPillDrawable(
            this, cornerRadiusDp = 99f
        )
        binding.btnHomeEditTopWallpapers.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            this, theme, cornerRadiusDp = 99f
        )
        binding.clockEditFrameOverlay.background = LiquidGlassSurfaceHelper.createEditSelectionFrameDrawable(
            this, cornerRadiusDp = 28f
        )
        binding.btnClockRemoveBadge.setImageDrawable(LiquidGlassSurfaceHelper.createRemoveBadgeDrawable(this))
        binding.btnWeatherRemoveBadge.setImageDrawable(LiquidGlassSurfaceHelper.createRemoveBadgeDrawable(this))
        binding.btnAnalogClockRemoveBadge.setImageDrawable(LiquidGlassSurfaceHelper.createRemoveBadgeDrawable(this))
        binding.clockResizeHandle.setImageDrawable(LiquidGlassSurfaceHelper.createCornerResizeHandleDrawable(this))
        binding.appDrawerContainer.background = LiquidGlassSurfaceHelper.createDrawerFrostDrawable(this, theme)
        binding.drawerDropHintPill.background = LiquidGlassSurfaceHelper.createLuminousGlassPillDrawable(this, cornerRadiusDp = 99f)
        binding.drawerSearchBar.background = LiquidGlassSurfaceHelper.createGlassSearchBarDrawable(this, theme)

        homeAdapter.updateVisualConfig(theme, currentLayoutConfig.iconSizeDp, currentLayoutConfig.showIconLabels)
        homeAuxAdapter.updateVisualConfig(theme, currentLayoutConfig.iconSizeDp, currentLayoutConfig.showIconLabels)
        dockAdapter.updateVisualConfig(theme, (currentLayoutConfig.iconSizeDp - 4).coerceAtLeast(48), false)
        drawerAdapter.updateVisualConfig(theme, currentLayoutConfig.iconSizeDp, true)

        if (::controlPanelController.isInitialized && controlPanelController.isPanelOpen()) {
            refreshBackdropAndHomeVisibility()
        }
    }

    private fun applyHomeAutoDepthState(state: AutoDepthWallpaperState) {
        val safe = state.clamped()
        val density = resources.displayMetrics.density
        val batteryMode = prefs.batterySaverMode.value

        if (::wallpaperParallaxController.isInitialized) {
            val allowParallax = currentLayoutConfig.wallpaperParallaxEnabled &&
                safe.parallaxEnabled &&
                batteryMode != BatterySaverMode.SUPER_BATTERY_SAVER
            wallpaperParallaxController.setConfig(
                enabled = allowParallax,
                intensity = if (batteryMode == BatterySaverMode.BATTERY_SAVER) {
                    currentLayoutConfig.wallpaperParallaxIntensity * 0.5f
                } else {
                    currentLayoutConfig.wallpaperParallaxIntensity
                }
            )
        }

        if (safe.isCustomWallpaperActiveForHome && !safe.wallpaperId.isNullOrBlank()) {
            // Exact Home Z-order: Background (0dp) -> Clock (2dp) -> Subject Cutout (4dp) -> App Icons & Dock (6dp)
            binding.wallpaperParallaxContainer.visibility = View.VISIBLE
            binding.wallpaperParallaxContainer.elevation = 0f
            binding.homeTopBar.elevation = 2f * density
            binding.wallpaperForeDepthContainer.elevation = if (safe.isDepthActiveForHome) 4f * density else 0.5f * density
            binding.homeWorkspace.elevation = 6f * density

            val rootH = binding.rootContainer.height.takeIf { it > 0 }?.toFloat()
                ?: resources.displayMetrics.heightPixels.toFloat()
            binding.homeClockText.setClockScale(safe.clockScale)
            binding.homeTopBar.translationY = currentLayoutConfig.homeClockOffsetY + (safe.clockOffsetY * rootH * 0.45f)

            val needReload = lastHomeAutoDepthWallpaperId != safe.wallpaperId ||
                lastHomeAutoDepthSubjectShown != safe.isDepthActiveForHome
            if (needReload) {
                lastHomeAutoDepthWallpaperId = safe.wallpaperId
                lastHomeAutoDepthSubjectShown = safe.isDepthActiveForHome
                val targetId = safe.wallpaperId
                val showSubject = safe.isDepthActiveForHome
                lifecycleScope.launch(Dispatchers.IO) {
                    val cached = autoDepthRepo.loadCachedBitmaps(targetId)
                    withContext(Dispatchers.Main) {
                        if (autoDepthRepo.livePreviewState.value.wallpaperId != targetId ||
                            !autoDepthRepo.livePreviewState.value.applyToHomeScreen
                        ) {
                            return@withContext
                        }
                        if (cached?.original != null) {
                            binding.wallpaperLayerFar.setImageBitmap(cached.original)
                            binding.wallpaperLayerMid.setImageDrawable(null)
                            if (showSubject && cached.subject != null) {
                                binding.wallpaperForeDepthContainer.visibility = View.VISIBLE
                                binding.wallpaperLayerFore.scaleType = ImageView.ScaleType.CENTER_CROP
                                binding.wallpaperLayerFore.setImageBitmap(cached.subject)
                                binding.wallpaperLayerFore.alpha = 1f
                                binding.wallpaperLayerFore.rotation = 0f
                            } else {
                                binding.wallpaperLayerFore.setImageDrawable(null)
                                binding.wallpaperForeDepthContainer.visibility = View.GONE
                            }
                        }
                    }
                }
            } else {
                binding.wallpaperForeDepthContainer.visibility =
                    if (safe.isDepthActiveForHome) View.VISIBLE else View.GONE
            }
        } else if (lastHomeAutoDepthWallpaperId != null) {
            lastHomeAutoDepthWallpaperId = null
            lastHomeAutoDepthSubjectShown = null
            binding.homeClockText.setClockScale(currentLayoutConfig.homeClockScale)
            binding.homeTopBar.translationY = currentLayoutConfig.homeClockOffsetY
            val activeAiItem = prefs.activeGeneratedWallpaperId.value?.let { id ->
                prefs.generatedWallpaperHistory.value.firstOrNull { it.id == id }
            }
            renderWallpaperBackdrop(
                preset = prefs.wallpaperPreset.value,
                customUri = prefs.customWallpaperUri.value,
                activeAiItem = activeAiItem,
                depthCfg = prefs.depthWallpaperConfig.value
            )
        }
    }

    private fun renderWallpaperBackdrop(
        preset: WallpaperPreset,
        customUri: String?,
        activeAiItem: GeneratedWallpaperItem? = null,
        depthCfg: DepthWallpaperConfig = prefs.depthWallpaperConfig.value
    ) {
        if (::autoDepthRepo.isInitialized && autoDepthRepo.livePreviewState.value.isCustomWallpaperActiveForHome) {
            applyHomeAutoDepthState(autoDepthRepo.livePreviewState.value)
            return
        }
        val safeDepth = depthCfg.clamped()
        val hasCustomSubject = !safeDepth.subjectUri.isNullOrBlank()
        applyHomeSubjectTransform(safeDepth)

        fun applyLoadedSubjectOrDefault(
            defaultSubject: android.graphics.Bitmap?,
            customSubject: android.graphics.Bitmap?
        ) {
            if (customSubject != null) {
                binding.wallpaperForeDepthContainer.visibility = View.VISIBLE
                binding.wallpaperLayerFore.scaleType = ImageView.ScaleType.FIT_CENTER
                binding.wallpaperLayerFore.setImageBitmap(customSubject)
                binding.wallpaperLayerFore.alpha = 1f
            } else if (defaultSubject != null) {
                binding.wallpaperForeDepthContainer.visibility = View.VISIBLE
                binding.wallpaperLayerFore.scaleType = ImageView.ScaleType.CENTER_CROP
                binding.wallpaperLayerFore.setImageBitmap(defaultSubject)
                binding.wallpaperLayerFore.alpha = 1f
            } else {
                binding.wallpaperLayerFore.scaleType = ImageView.ScaleType.CENTER_CROP
                binding.wallpaperLayerFore.setImageDrawable(null)
            }
        }

        if (activeAiItem != null) {
            binding.wallpaperParallaxContainer.visibility = View.VISIBLE
            binding.wallpaperForeDepthContainer.visibility = View.VISIBLE
            binding.wallpaperLayerFore.alpha = 1f
            lifecycleScope.launch(Dispatchers.IO) {
                val bgBmp = DepthWallpaperComposer.loadBitmap(activeAiItem.backgroundPath)
                val customSubject = if (hasCustomSubject) {
                    DepthWallpaperComposer.loadSubjectBitmap(this@MainActivity, safeDepth.subjectUri)
                } else {
                    null
                }
                val fgBmp = DepthWallpaperComposer.loadBitmap(activeAiItem.foregroundPath)
                if (bgBmp != null && (fgBmp != null || customSubject != null)) {
                    withContext(Dispatchers.Main) {
                        binding.wallpaperLayerFar.setImageBitmap(bgBmp)
                        binding.wallpaperLayerMid.setImageDrawable(null)
                        applyLoadedSubjectOrDefault(fgBmp, customSubject)
                    }
                    return@launch
                }
                val layered = WallpaperRenderer.generateLayeredPreset(preset)
                withContext(Dispatchers.Main) {
                    binding.wallpaperLayerFar.setImageBitmap(layered.farLayer)
                    binding.wallpaperLayerMid.setImageBitmap(layered.midLayer)
                    applyLoadedSubjectOrDefault(layered.foreLayer, customSubject)
                }
            }
            return
        }

        if (customUri != null) {
            binding.wallpaperParallaxContainer.visibility = View.VISIBLE
            binding.wallpaperForeDepthContainer.visibility = View.VISIBLE
            lifecycleScope.launch(Dispatchers.IO) {
                val customBmp = DepthWallpaperComposer.decodeSampledBitmapFromUri(
                    this@MainActivity,
                    customUri,
                    maxDim = 1440
                )
                val customSubject = if (hasCustomSubject) {
                    DepthWallpaperComposer.loadSubjectBitmap(this@MainActivity, safeDepth.subjectUri)
                } else {
                    null
                }
                if (customBmp != null) {
                    val depthPair = if (customSubject == null) {
                        DepthWallpaperComposer.composeDepthPair(customBmp)
                    } else {
                        null
                    }
                    withContext(Dispatchers.Main) {
                        binding.wallpaperLayerFar.setImageBitmap(depthPair?.background ?: customBmp)
                        binding.wallpaperLayerMid.setImageDrawable(null)
                        applyLoadedSubjectOrDefault(depthPair?.foregroundSubject, customSubject)
                    }
                } else {
                    val layered = WallpaperRenderer.generateLayeredPreset(preset)
                    withContext(Dispatchers.Main) {
                        binding.wallpaperLayerFar.setImageBitmap(layered.farLayer)
                        binding.wallpaperLayerMid.setImageBitmap(layered.midLayer)
                        applyLoadedSubjectOrDefault(layered.foreLayer, customSubject)
                    }
                }
            }
            return
        }

        if (preset == WallpaperPreset.SYSTEM_LIVE) {
            binding.wallpaperParallaxContainer.visibility = View.GONE
            if (hasCustomSubject) {
                binding.wallpaperForeDepthContainer.visibility = View.VISIBLE
                lifecycleScope.launch(Dispatchers.IO) {
                    val customSubject = DepthWallpaperComposer.loadSubjectBitmap(
                        this@MainActivity,
                        safeDepth.subjectUri
                    )
                    withContext(Dispatchers.Main) {
                        applyLoadedSubjectOrDefault(null, customSubject)
                    }
                }
            } else {
                binding.wallpaperForeDepthContainer.visibility = View.GONE
            }
            return
        }

        if (preset == WallpaperPreset.AURORA_PRISM) {
            binding.wallpaperParallaxContainer.visibility = View.VISIBLE
            binding.wallpaperForeDepthContainer.visibility = View.VISIBLE
            val floralBmp = getOrDecodeTestFloralWallpaper()
            if (floralBmp != null) {
                binding.wallpaperLayerFar.setImageBitmap(floralBmp)
            } else {
                binding.wallpaperLayerFar.setImageResource(R.drawable.img_test_floral_wallpaper_1797822130052)
            }
            binding.wallpaperLayerMid.setImageDrawable(null)
            if (hasCustomSubject) {
                lifecycleScope.launch(Dispatchers.IO) {
                    val customSubject = DepthWallpaperComposer.loadSubjectBitmap(
                        this@MainActivity,
                        safeDepth.subjectUri
                    )
                    withContext(Dispatchers.Main) {
                        applyLoadedSubjectOrDefault(null, customSubject)
                    }
                }
            } else {
                binding.wallpaperLayerFore.setImageDrawable(null)
            }
            return
        }

        binding.wallpaperParallaxContainer.visibility = View.VISIBLE
        binding.wallpaperForeDepthContainer.visibility = View.VISIBLE
        binding.wallpaperLayerFore.alpha = 1f
        lifecycleScope.launch(Dispatchers.IO) {
            val layered = WallpaperRenderer.generateLayeredPreset(preset)
            val customSubject = if (hasCustomSubject) {
                DepthWallpaperComposer.loadSubjectBitmap(this@MainActivity, safeDepth.subjectUri)
            } else {
                null
            }
            withContext(Dispatchers.Main) {
                binding.wallpaperLayerFar.setImageBitmap(layered.farLayer)
                binding.wallpaperLayerMid.setImageBitmap(layered.midLayer)
                applyLoadedSubjectOrDefault(layered.foreLayer, customSubject)
            }
        }
    }

    private fun applyHomeSubjectTransform(depthCfg: DepthWallpaperConfig) {
        val safe = depthCfg.clamped()
        val hasCustomSubject = !safe.subjectUri.isNullOrBlank()
        val w = binding.wallpaperForeDepthContainer.width.takeIf { it > 0 }?.toFloat()
            ?: resources.displayMetrics.widthPixels.toFloat()
        val h = binding.wallpaperForeDepthContainer.height.takeIf { it > 0 }?.toFloat()
            ?: resources.displayMetrics.heightPixels.toFloat()
        binding.wallpaperLayerFore.apply {
            if (hasCustomSubject) {
                scaleX = safe.subjectScale
                scaleY = safe.subjectScale
                rotation = safe.subjectRotationDeg
                translationX = safe.subjectOffsetXFraction * w
                translationY = safe.subjectOffsetYFraction * h
            } else {
                rotation = 0f
                if (::wallpaperParallaxController.isInitialized) {
                    val batteryMode = prefs.batterySaverMode.value
                    val allowParallax = currentLayoutConfig.wallpaperParallaxEnabled &&
                        batteryMode != BatterySaverMode.SUPER_BATTERY_SAVER
                    wallpaperParallaxController.setConfig(
                        enabled = allowParallax,
                        intensity = if (batteryMode == BatterySaverMode.BATTERY_SAVER) {
                            currentLayoutConfig.wallpaperParallaxIntensity * 0.5f
                        } else {
                            currentLayoutConfig.wallpaperParallaxIntensity
                        }
                    )
                }
            }
        }
    }

    private fun openAppDrawer(focusSearch: Boolean = false) {
        if (isDrawerOpen) {
            if (focusSearch) focusDrawerSearch()
            return
        }
        if (isAppVaultOpen()) {
            appVaultController.close()
        }
        if (controlPanelController.isPanelOpen()) {
            controlPanelController.close()
        }
        isDrawerOpen = true
        val drawer = binding.appDrawerContainer
        drawer.visibility = View.VISIBLE
        drawer.alpha = 0f
        drawer.translationY = (binding.rootContainer.height.takeIf { it > 0 } ?: 1600) * 0.40f
        ensureGlobalOverlayOrder()

        drawer.animate()
            .alpha(1f)
            .setDuration(210L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        SpringAnimation(drawer, DynamicAnimation.TRANSLATION_Y, 0f).apply {
            spring.stiffness = 380f
            spring.dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
            addEndListener { _, _, _, _ ->
                if (focusSearch) focusDrawerSearch()
            }
            start()
        }
        updateBackdropState(true)
    }

    private fun focusDrawerSearch() {
        binding.drawerSearchInput.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(binding.drawerSearchInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closeAppDrawer() {
        if (!isDrawerOpen) return
        isDrawerOpen = false
        handleAlphabetSpotlight(null, 0f)
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.drawerSearchInput.windowToken, 0)
        binding.drawerSearchInput.clearFocus()

        val drawer = binding.appDrawerContainer
        val targetY = (binding.rootContainer.height.takeIf { it > 0 } ?: 1600) * 0.45f
        drawer.animate()
            .alpha(0f)
            .translationY(targetY)
            .setDuration(200L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!isDrawerOpen) {
                    drawer.visibility = View.GONE
                    drawer.translationY = 0f
                }
            }
            .start()
        refreshBackdropAndHomeVisibility()
    }

    private fun updateBackdropState(@Suppress("UNUSED_PARAMETER") overlayActive: Boolean) {
        refreshBackdropAndHomeVisibility()
    }

    private fun refreshBackdropAndHomeVisibility() {
        ensureGlobalOverlayOrder()
        val cpOpen = ::controlPanelController.isInitialized && controlPanelController.isPanelOpen()
        val lockOpen = isLockScreenOpen()
        val recentsOpen = isRecentsOpen()
        val splitOpen = isSplitWorkspaceOpen()
        val fullscreenAppOpen = isFullscreenAppOpen()
        val floatingOpen = ::floatingPopupController.isInitialized && floatingPopupController.isFloatingOpen()
        val floatingFullscreen = ::floatingPopupController.isInitialized && floatingPopupController.isFullscreen()
        val isDraggingNow = isHomeIconDragging || activeDrawerDragItem != null
        val quickMenuOpen = !isDraggingNow &&
            ::appQuickMenuController.isInitialized &&
            appQuickMenuController.isMenuOpen()
        val heavyOverlay = recentsOpen || splitOpen || fullscreenAppOpen || floatingFullscreen
        val vaultOpen = isAppVaultOpen()
        val frostedAppLayerOpen = isDrawerOpen || vaultOpen
        if (::wallpaperParallaxController.isInitialized) {
            wallpaperParallaxController.setPaused(heavyOverlay || frostedAppLayerOpen || cpOpen || lockOpen || quickMenuOpen)
        }
        val lockEditing = ::lockScreenController.isInitialized && lockScreenController.isInEditMode()
        if (::lockScreenController.isInitialized) {
            lockScreenController.setParallaxPaused(!lockOpen || cpOpen || heavyOverlay || lockEditing)
        }
        val allowedOnLock = !lockOpen || (currentControlPanelBarConfig.openControlCenterOnLockScreen && !lockEditing)
        binding.controlPanelBarHitZone.visibility =
            if (currentControlPanelBarConfig.enabled && !cpOpen && !recentsOpen && allowedOnLock) View.VISIBLE else View.GONE
        if (binding.controlPanelBarHitZone.visibility != View.VISIBLE) {
            ViewCompat.setSystemGestureExclusionRects(binding.controlPanelBarHitZone, emptyList())
        }
        updateDynamicIslandInsets()

        val density = resources.displayMetrics.density
        when {
            lockOpen && cpOpen -> {
                binding.edgePanelHandle.visibility = View.GONE
                val blurApplied = applyLiveBlur(
                    blurHomeBackdrop = false,
                    blurFloatingPopup = false,
                    blurLockBackdrop = true,
                    isCpSoftMode = true,
                    cpOnlySoftProgress = 1f
                )
                binding.backdropScrim.elevation = 43f * density
                binding.backdropScrim.setBackgroundColor(
                    resolveControlPanelScrimColor(isLockOrOverlay = true, renderEffectActive = blurApplied)
                )
                binding.backdropScrim.visibility = View.VISIBLE
                binding.backdropScrim.animate().cancel()
                binding.backdropScrim.animate().alpha(1f).setDuration(150L).start()
                ensureGlobalOverlayOrder()
            }
            lockOpen -> {
                binding.edgePanelHandle.visibility = View.GONE
                binding.backdropScrim.elevation = 16f * density
                binding.backdropScrim.visibility = View.GONE
                binding.backdropScrim.alpha = 0f
                applyLiveBlur(
                    blurHomeBackdrop = false,
                    blurFloatingPopup = false,
                    blurLockBackdrop = false
                )
            }
            isDraggingNow -> {
                binding.backdropScrim.animate().cancel()
                binding.backdropScrim.elevation = 16f * density
                binding.backdropScrim.visibility = View.GONE
                binding.backdropScrim.alpha = 0f
                binding.homeWorkspace.animate().cancel()
                binding.homeWorkspace.visibility = View.VISIBLE
                binding.homeWorkspace.scaleX = 1f
                binding.homeWorkspace.scaleY = 1f
                binding.homeWorkspace.alpha = 1f
                binding.homeTopBar.animate().cancel()
                binding.homeTopBar.visibility = View.VISIBLE
                binding.homeTopBar.alpha = 1f
                applyLiveBlur(blurHomeBackdrop = false, blurFloatingPopup = false)
            }
            cpOpen && (heavyOverlay || frostedAppLayerOpen) -> {
                binding.edgePanelHandle.visibility = View.GONE
                val blurApplied = applyLiveBlur(
                    blurHomeBackdrop = true,
                    blurFloatingPopup = floatingOpen,
                    isCpSoftMode = true,
                    cpOnlySoftProgress = 1f,
                    blurDrawerOverlay = isDrawerOpen,
                    blurVaultOverlay = vaultOpen,
                    blurRecentsOverlay = recentsOpen
                )
                binding.backdropScrim.elevation = 35f * density
                binding.backdropScrim.setBackgroundColor(
                    resolveControlPanelScrimColor(isLockOrOverlay = true, renderEffectActive = blurApplied)
                )
                binding.backdropScrim.visibility = View.VISIBLE
                binding.backdropScrim.animate().cancel()
                binding.backdropScrim.animate().alpha(1f).setDuration(150L).start()
                ensureGlobalOverlayOrder()
            }
            heavyOverlay -> {
                binding.edgePanelHandle.visibility = View.GONE
                binding.backdropScrim.elevation = 16f * density
                binding.backdropScrim.setBackgroundColor(0x99060B18.toInt())
                binding.backdropScrim.visibility = View.VISIBLE
                binding.backdropScrim.animate().cancel()
                binding.backdropScrim.animate().alpha(1f).setDuration(150L).start()

                binding.homeWorkspace.animate().cancel()
                binding.homeWorkspace.animate()
                    .scaleX(0.96f)
                    .scaleY(0.96f)
                    .alpha(0f)
                    .setDuration(130L)
                    .withEndAction {
                        if (isDrawerOpen || isAppVaultOpen() || isRecentsOpen() || isSplitWorkspaceOpen() || isFullscreenAppOpen() ||
                            (::floatingPopupController.isInitialized && floatingPopupController.isFullscreen())
                        ) {
                            binding.homeWorkspace.visibility = View.INVISIBLE
                            binding.homeTopBar.visibility = View.INVISIBLE
                        }
                    }
                    .start()

                binding.homeTopBar.animate().cancel()
                binding.homeTopBar.animate().alpha(0f).setDuration(130L).start()

                applyLiveBlur(blurHomeBackdrop = true, blurFloatingPopup = false)
            }
            frostedAppLayerOpen -> {
                binding.edgePanelHandle.visibility = View.GONE
                binding.backdropScrim.elevation = 16f * density
                binding.backdropScrim.setBackgroundColor(0x16091224)
                binding.backdropScrim.visibility = View.VISIBLE
                binding.backdropScrim.animate().cancel()
                binding.backdropScrim.animate().alpha(1f).setDuration(150L).start()

                binding.homeWorkspace.animate().cancel()
                binding.homeWorkspace.animate()
                    .scaleX(0.97f)
                    .scaleY(0.97f)
                    .alpha(0f)
                    .setDuration(130L)
                    .withEndAction {
                        if (isDrawerOpen || isAppVaultOpen()) {
                            binding.homeWorkspace.visibility = View.INVISIBLE
                            binding.homeTopBar.visibility = View.INVISIBLE
                        }
                    }
                    .start()

                binding.homeTopBar.animate().cancel()
                binding.homeTopBar.animate().alpha(0f).setDuration(130L).start()

                applyLiveBlur(
                    blurHomeBackdrop = true,
                    blurFloatingPopup = false,
                    isDrawerSoftMode = true,
                    blurDrawerOverlay = quickMenuOpen && isDrawerOpen,
                    blurVaultOverlay = quickMenuOpen && vaultOpen
                )
            }
            cpOpen -> {
                binding.edgePanelHandle.visibility = View.GONE
                val blurApplied = applyLiveBlur(
                    blurHomeBackdrop = true,
                    blurFloatingPopup = floatingOpen,
                    isCpSoftMode = true,
                    cpOnlySoftProgress = 1f
                )
                binding.backdropScrim.elevation = if (floatingOpen) 35f * density else 16f * density
                binding.backdropScrim.setBackgroundColor(
                    resolveControlPanelScrimColor(isLockOrOverlay = floatingOpen, renderEffectActive = blurApplied)
                )
                binding.backdropScrim.visibility = View.VISIBLE
                binding.backdropScrim.animate().cancel()
                binding.backdropScrim.animate().alpha(1f).setDuration(160L).start()

                // Keep home icons, wallpaper, dock, & clock softly visible behind the frosted Gaussian blur
                binding.homeWorkspace.animate().cancel()
                binding.homeWorkspace.visibility = View.VISIBLE
                binding.homeWorkspace.animate()
                    .scaleX(0.985f)
                    .scaleY(0.985f)
                    .alpha(1f)
                    .setDuration(160L)
                    .start()
                binding.homeTopBar.animate().cancel()
                binding.homeTopBar.visibility = View.VISIBLE
                binding.homeTopBar.animate().alpha(1f).setDuration(140L).start()
                if (floatingOpen) {
                    ensureGlobalOverlayOrder()
                }
            }
            quickMenuOpen -> {
                binding.edgePanelHandle.visibility = View.GONE
                binding.backdropScrim.elevation = 16f * density
                binding.backdropScrim.isClickable = false
                binding.backdropScrim.isFocusable = false
                binding.backdropScrim.setBackgroundColor(0x16070D1A)
                binding.backdropScrim.visibility = View.VISIBLE
                binding.backdropScrim.animate().cancel()
                binding.backdropScrim.animate().alpha(1f).setDuration(140L).start()

                binding.homeWorkspace.animate().cancel()
                binding.homeWorkspace.visibility = View.VISIBLE
                binding.homeWorkspace.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(140L)
                    .start()
                binding.homeTopBar.animate().cancel()
                binding.homeTopBar.visibility = View.VISIBLE
                binding.homeTopBar.animate().alpha(1f).setDuration(140L).start()

                applyLiveBlur(
                    blurHomeBackdrop = true,
                    blurFloatingPopup = floatingOpen,
                    isQuickMenuSoftMode = true
                )
            }
            floatingOpen -> {
                binding.edgePanelHandle.visibility =
                    if (currentLayoutConfig.showEdgeHandle) View.VISIBLE else View.GONE
                binding.backdropScrim.elevation = 16f * density
                binding.backdropScrim.isClickable = false
                binding.backdropScrim.isFocusable = false
                binding.backdropScrim.setBackgroundColor(0x14040814)
                binding.backdropScrim.visibility = View.VISIBLE
                binding.backdropScrim.animate().cancel()
                binding.backdropScrim.animate().alpha(1f).setDuration(150L).start()

                binding.homeWorkspace.animate().cancel()
                binding.homeWorkspace.visibility = View.VISIBLE
                binding.homeWorkspace.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(150L)
                    .start()
                binding.homeTopBar.animate().cancel()
                binding.homeTopBar.visibility = View.VISIBLE
                binding.homeTopBar.animate().alpha(1f).setDuration(150L).start()

                applyLiveBlur(blurHomeBackdrop = false, blurFloatingPopup = false)
            }
            else -> {
                binding.backdropScrim.elevation = 16f * density
                binding.backdropScrim.isClickable = false
                binding.backdropScrim.isFocusable = false
                binding.backdropScrim.animate().cancel()
                binding.backdropScrim.animate()
                    .alpha(0f)
                    .setDuration(170L)
                    .withEndAction { binding.backdropScrim.visibility = View.GONE }
                    .start()

                binding.homeWorkspace.animate().cancel()
                binding.homeWorkspace.visibility = View.VISIBLE
                binding.homeWorkspace.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(190L)
                    .start()
                binding.homeTopBar.animate().cancel()
                binding.homeTopBar.visibility = View.VISIBLE
                binding.homeTopBar.animate().alpha(1f).setDuration(170L).start()

                binding.edgePanelHandle.visibility =
                    if (currentLayoutConfig.showEdgeHandle) View.VISIBLE else View.GONE

                applyLiveBlur(blurHomeBackdrop = false, blurFloatingPopup = false)
            }
        }
    }

    private fun updateBackdropForInteractivePull(progress: Float) {
        val lockOpen = isLockScreenOpen()
        val cpOpen = ::controlPanelController.isInitialized && controlPanelController.isPanelOpen()
        if (cpOpen) return
        val clamped = progress.coerceIn(0f, 1f)
        val density = resources.displayMetrics.density
        if (clamped <= 0.001f) {
            clearLockBackdropBlur()
            binding.backdropScrim.elevation = 16f * density
            refreshBackdropAndHomeVisibility()
            return
        }
        val recentsOpen = isRecentsOpen()
        val vaultOpen = isAppVaultOpen()
        val floatingOpen = ::floatingPopupController.isInitialized && floatingPopupController.isFloatingOpen()
        val blurApplied = if (lockOpen) {
            applyLiveBlur(
                blurHomeBackdrop = false,
                blurFloatingPopup = false,
                blurLockBackdrop = true,
                isCpSoftMode = true,
                cpOnlySoftProgress = clamped
            )
        } else {
            val wsScale = 1f - 0.015f * clamped
            binding.homeWorkspace.animate().cancel()
            binding.homeWorkspace.scaleX = wsScale
            binding.homeWorkspace.scaleY = wsScale
            applyLiveBlur(
                blurHomeBackdrop = true,
                blurFloatingPopup = floatingOpen,
                isCpSoftMode = true,
                cpOnlySoftProgress = clamped,
                blurDrawerOverlay = isDrawerOpen,
                blurVaultOverlay = vaultOpen,
                blurRecentsOverlay = recentsOpen
            )
        }
        val maxAlpha = if (blurApplied) CP_PULL_MAX_ALPHA_BLUR else CP_PULL_MAX_ALPHA_FALLBACK
        val scrimAlpha = (clamped * maxAlpha).roundToInt().coerceIn(0, maxAlpha)
        binding.backdropScrim.elevation = when {
            lockOpen -> 43f * density
            recentsOpen || vaultOpen || isDrawerOpen || floatingOpen -> 35f * density
            else -> 16f * density
        }
        binding.backdropScrim.setBackgroundColor(ColorUtils.setAlphaComponent(0xFF060B18.toInt(), scrimAlpha))
        binding.backdropScrim.visibility = View.VISIBLE
        binding.backdropScrim.alpha = 1f
        if (lockOpen || recentsOpen || vaultOpen || isDrawerOpen || floatingOpen) {
            binding.backdropScrim.bringToFront()
            if (::controlPanelController.isInitialized) {
                binding.controlPanelInclude.controlPanelRoot.elevation =
                    if (lockOpen) 45f * density else 36f * density
                binding.controlPanelInclude.controlPanelRoot.bringToFront()
            }
        }
    }

    private fun clearLockBackdropBlur() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                binding.lockScreenInclude.lockScreenRoot.setRenderEffect(null)
            }
        } catch (_: Throwable) {
        }
    }

    private fun clearAllBackdropRenderEffects() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        try {
            binding.homeBackdropBlurLayer.setRenderEffect(null)
            binding.lockScreenInclude.lockScreenRoot.setRenderEffect(null)
            binding.floatingPopupInclude.floatingPopupOverlay.setRenderEffect(null)
            binding.appDrawerContainer.setRenderEffect(null)
            binding.appVaultInclude.appVaultRoot.setRenderEffect(null)
            binding.recentsInclude.recentsOverlayRoot.setRenderEffect(null)
        } catch (_: Throwable) {
        }
    }

    private fun applyLiveBlur(
        blurHomeBackdrop: Boolean,
        blurFloatingPopup: Boolean,
        isCpSoftMode: Boolean = false,
        cpOnlySoftProgress: Float = 1f,
        isDrawerSoftMode: Boolean = false,
        isQuickMenuSoftMode: Boolean = false,
        blurDrawerOverlay: Boolean = false,
        blurVaultOverlay: Boolean = false,
        blurLockBackdrop: Boolean = false,
        blurRecentsOverlay: Boolean = false
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val rawRadius = currentThemeConfig.panelBlurRadius
        val radius = when {
            isQuickMenuSoftMode -> (rawRadius * 0.56f).coerceIn(12f, 18f)
            isDrawerSoftMode -> (rawRadius * 0.42f).coerceIn(10f, 15f)
            isCpSoftMode -> {
                val baseSoft = if (rawRadius <= 1f) 1f else (rawRadius * 0.65f).coerceIn(10f, 22f)
                (baseSoft * cpOnlySoftProgress.coerceIn(0.15f, 1f)).coerceAtLeast(1f)
            }
            else -> (rawRadius * 1.15f).coerceIn(28f, 38f)
        }
        val lockCompositeRadius = if (isCpSoftMode) {
            (rawRadius.coerceAtLeast(24f) * cpOnlySoftProgress.coerceIn(0.12f, 1f)).coerceIn(2f, 34f)
        } else {
            radius
        }
        val menuOverlayRadius = (rawRadius * 0.45f).coerceIn(10f, 15f)
        return try {
            binding.homeBackdropBlurLayer.setRenderEffect(
                if (blurHomeBackdrop) {
                    RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
                } else {
                    null
                }
            )
            binding.lockScreenInclude.lockScreenRoot.setRenderEffect(
                if (blurLockBackdrop) {
                    RenderEffect.createBlurEffect(lockCompositeRadius, lockCompositeRadius, Shader.TileMode.CLAMP)
                } else {
                    null
                }
            )
            binding.floatingPopupInclude.floatingPopupOverlay.setRenderEffect(
                if (blurFloatingPopup) {
                    RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
                } else {
                    null
                }
            )
            binding.appDrawerContainer.setRenderEffect(
                if (blurDrawerOverlay) {
                    val r = if (isCpSoftMode) lockCompositeRadius else menuOverlayRadius
                    RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP)
                } else {
                    null
                }
            )
            binding.appVaultInclude.appVaultRoot.setRenderEffect(
                if (blurVaultOverlay) {
                    val r = if (isCpSoftMode) lockCompositeRadius else menuOverlayRadius
                    RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP)
                } else {
                    null
                }
            )
            binding.recentsInclude.recentsOverlayRoot.setRenderEffect(
                if (blurRecentsOverlay) {
                    RenderEffect.createBlurEffect(lockCompositeRadius, lockCompositeRadius, Shader.TileMode.CLAMP)
                } else {
                    null
                }
            )
            true
        } catch (_: Throwable) {
            clearAllBackdropRenderEffects()
            false
        }
    }

    private fun executeGestureAction(action: GestureAction) {
        when (action) {
            GestureAction.CONTROL_PANEL -> controlPanelController.open()
            GestureAction.RECENT_APPS -> openRecentApps()
            GestureAction.APP_SEARCH -> openAppDrawer(focusSearch = true)
            GestureAction.NOTIFICATIONS -> controlPanelController.open(initialPage = 1)
            GestureAction.FLASHLIGHT -> {
                if (systemControl.toggleFlashlight() == null) {
                    Toast.makeText(this, R.string.cp_torch_unavailable, Toast.LENGTH_SHORT).show()
                } else if (::lockScreenController.isInitialized) {
                    lockScreenController.refreshFlashlightUi()
                }
            }
            GestureAction.LOCK_SCREEN -> lockOrSleepScreen()
            GestureAction.LAUNCHER_SETTINGS -> {
                startActivity(Intent(this, LauncherSettingsActivity::class.java))
            }
            GestureAction.NONE -> Unit
        }
    }

    private fun showWeatherPresetPickerDialog() {
        val presets = listOf(
            Triple("Sapporo", -8, "Snow Showers") to (-3 to -12),
            Triple("Zurich", -2, "Alpine Mist") to (2 to -6),
            Triple("Tokyo", 11, "Crisp Clear") to (14 to 5),
            Triple("San Francisco", 15, "Coastal Breeze") to (18 to 11),
            Triple("Reykjavik", -5, "Frosted Wind") to (-1 to -9)
        )
        val labels = presets.map { (info, hiLo) ->
            "${info.first} • ${info.second}° (${info.third}, H:${hiLo.first}° L:${hiLo.second}°)"
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.home_weather_pick_title)
            .setItems(labels) { _, idx ->
                val (info, hiLo) = presets[idx]
                prefs.updateFingerprintLockConfig { cfg ->
                    cfg.copy(
                        weatherCity = info.first,
                        weatherTempC = info.second,
                        weatherCondition = info.third,
                        weatherHighC = hiLo.first,
                        weatherLowC = hiLo.second
                    )
                }
            }
            .show()
    }

    internal fun enterHomeEditMode(selectClock: Boolean = false) {
        isHomeEditMode = true
        isClockResizeSelected = selectClock || currentLayoutConfig.showHomeClockWidget
        syncHomeEditVisuals()
    }

    internal fun exitHomeEditMode() {
        isHomeEditMode = false
        isClockResizeSelected = false
        activeAppWidgetResizePackage = null
        homeAdapter.setActiveResizingPackage(null)
        hideAppShortcutPicker()
        syncHomeEditVisuals()
    }

    private fun showAppShortcutPicker(item: AppItem, slotIndex: Int, anchorView: View) {
        val picker = binding.shortcutPickerInclude
        val card = picker.shortcutPickerCard
        val optionsRow = picker.shortcutPickerOptionsRow
        val density = resources.displayMetrics.density

        card.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = this,
            config = currentThemeConfig.copy(panelOpacity = 0.28f, panelGlowIntensity = 0.90f),
            cornerRadiusDp = 24f
        )

        optionsRow.removeAllViews()
        val options = AppShortcutCatalog.getShortcutsForApp(item)
        options.forEach { option ->
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                minimumWidth = (64f * density).roundToInt()
                minimumHeight = (64f * density).roundToInt()
                setPadding(
                    (8f * density).roundToInt(),
                    (4f * density).roundToInt(),
                    (8f * density).roundToInt(),
                    (4f * density).roundToInt()
                )
                isClickable = true
                isFocusable = true
                contentDescription = getString(option.labelRes)
                LiquidGlassTouchHelper.attachPressEffect(this, cornerRadiusDp = 16f, pressedScale = 0.94f)
                setOnClickListener {
                    prefs.assignAppWidgetShortcut(item.packageName, slotIndex, option.id)
                    hideAppShortcutPicker()
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.app_widget_shortcut_added_toast, getString(option.labelRes)),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

            val circle = ImageView(this).apply {
                val circlePx = (48f * density).roundToInt()
                layoutParams = LinearLayout.LayoutParams(circlePx, circlePx)
                val pad = (11f * density).roundToInt()
                setPadding(pad, pad, pad, pad)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                background = LiquidGlassSurfaceHelper.createCircleToggleDrawable(
                    context = this@MainActivity,
                    config = currentThemeConfig.copy(panelOpacity = 0.24f),
                    isActive = false
                )
                setImageResource(option.iconRes)
                setColorFilter(0xFFFFFFFF.toInt())
                contentDescription = getString(option.labelRes)
            }
            val label = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (5f * density).roundToInt()
                }
                text = getString(option.labelRes)
                textSize = 11f
                setTextColor(0xFFFFFFFF.toInt())
                maxLines = 1
            }
            col.addView(circle)
            col.addView(label)
            optionsRow.addView(col)
        }

        picker.shortcutPickerOverlay.visibility = View.VISIBLE
        ensureGlobalOverlayOrder()

        val positionPicker = {
            val overlay = picker.shortcutPickerOverlay
            val overlayW = overlay.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            val overlayH = overlay.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
            val cardW = (276f * density).roundToInt()
                .coerceAtMost((overlayW - 24f * density).roundToInt().coerceAtLeast(200))
            card.measure(
                View.MeasureSpec.makeMeasureSpec(cardW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec((overlayH * 0.45f).roundToInt().coerceAtLeast(160), View.MeasureSpec.AT_MOST)
            )
            val measuredW = card.measuredWidth.coerceAtLeast(cardW)
            val measuredH = card.measuredHeight.coerceAtLeast((116f * density).roundToInt())

            val overlayLoc = IntArray(2)
            val anchorLoc = IntArray(2)
            overlay.getLocationInWindow(overlayLoc)
            anchorView.getLocationInWindow(anchorLoc)

            val anchorCenterX = (anchorLoc[0] - overlayLoc[0]) + anchorView.width / 2f
            val anchorTop = (anchorLoc[1] - overlayLoc[1]).toFloat()
            val anchorBottom = anchorTop + anchorView.height
            val margin = 12f * density
            val gap = 10f * density
            val safeTop = lastStatusBarTopPx + margin
            val safeBottom = overlayH - lastNavBarBottomPx - margin

            val x = (anchorCenterX - measuredW / 2f).coerceIn(margin, (overlayW - measuredW - margin).coerceAtLeast(margin))
            val aboveY = anchorTop - gap - measuredH
            val belowY = anchorBottom + gap
            val y = if (aboveY >= safeTop) {
                aboveY
            } else {
                belowY.coerceAtMost((safeBottom - measuredH).coerceAtLeast(safeTop))
            }
            card.translationX = x
            card.translationY = y
        }
        if (picker.shortcutPickerOverlay.width > 0) {
            positionPicker()
        } else {
            picker.shortcutPickerOverlay.post { positionPicker() }
        }
    }

    private fun hideAppShortcutPicker() {
        if (!::binding.isInitialized) return
        binding.shortcutPickerInclude.shortcutPickerOverlay.visibility = View.GONE
    }

    private fun syncHomeEditVisuals() {
        val density = resources.displayMetrics.density
        binding.homeTopBar.updatePadding(
            top = lastStatusBarTopPx + ((if (isHomeEditMode) 56 else 12) * density).toInt()
        )
        updateClockFrameTopMargin()
        homeAdapter.setEditMode(isHomeEditMode)
        homeAuxAdapter.setEditMode(isHomeEditMode)
        dockAdapter.setEditMode(isHomeEditMode)
        renderHomePageUi()

        binding.homeEditTopBar.visibility = if (isHomeEditMode) View.VISIBLE else View.GONE
        binding.homeEditBottomBar.visibility = if (isHomeEditMode) View.VISIBLE else View.GONE
        binding.homeBottomActionsRow.visibility = if (isHomeEditMode) View.GONE else View.VISIBLE

        val showClockFrame = currentLayoutConfig.showHomeClockWidget && (isHomeEditMode || isClockResizeSelected)
        binding.clockEditFrameOverlay.visibility = if (showClockFrame) View.VISIBLE else View.GONE
        binding.btnClockRemoveBadge.visibility =
            if (isHomeEditMode && currentLayoutConfig.showHomeClockWidget) View.VISIBLE else View.GONE

        val showWidgetBadges = isHomeEditMode && currentLayoutConfig.showHomeWidgets
        binding.btnWeatherRemoveBadge.visibility = if (showWidgetBadges) View.VISIBLE else View.GONE
        binding.btnAnalogClockRemoveBadge.visibility = if (showWidgetBadges) View.VISIBLE else View.GONE

        val overlayOpen = isDrawerOpen ||
            isAppVaultOpen() ||
            (::controlPanelController.isInitialized && controlPanelController.isPanelOpen()) ||
            isLockScreenOpen() ||
            isRecentsOpen() ||
            isSplitWorkspaceOpen() ||
            isFullscreenAppOpen()
        binding.edgePanelHandle.visibility =
            if (currentLayoutConfig.showEdgeHandle && !overlayOpen && !isHomeEditMode) View.VISIBLE else View.GONE
    }

    private fun updateClockFrameTopMargin() {
        val density = resources.displayMetrics.density
        val targetTop = lastStatusBarTopPx + ((if (isHomeEditMode) 56 else 8) * density).toInt()
        val lp = binding.clockEditFrameOverlay.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.topMargin != targetTop) {
            lp.topMargin = targetTop
            binding.clockEditFrameOverlay.layoutParams = lp
        }
    }

    private fun applyClockOffsetsLive(offsetX: Float, offsetY: Float, depthEnabled: Boolean) {
        val density = resources.displayMetrics.density
        binding.homeTopBar.translationX = offsetX
        binding.homeTopBar.translationY = offsetY
        binding.clockEditFrameOverlay.translationX = offsetX
        binding.clockEditFrameOverlay.translationY = offsetY
        if (depthEnabled) {
            val tuckStart = 96f * density
            val tuckEnd = 220f * density
            val progress = ((offsetY - tuckStart) / (tuckEnd - tuckStart)).coerceIn(0f, 1f)
            binding.homeTopBar.alpha = 1f - (progress * 0.72f)
        } else {
            binding.homeTopBar.alpha = 1f
        }
    }

    private fun updateClockFrameDimensions(scale: Float, heightScale: Float = currentLayoutConfig.homeClockHeightScale) {
        val density = resources.displayMetrics.density
        val targetW = (232f * density * scale).roundToInt()
            .coerceIn((168f * density).roundToInt(), (336f * density).roundToInt())
        val lp = binding.clockEditFrameOverlay.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.width != targetW) {
            lp.width = targetW
            binding.clockEditFrameOverlay.layoutParams = lp
        }
        val extraTopH = ((heightScale - 1.0f) * 56f * density).roundToInt().coerceAtLeast(0)
        val minSpacer = ((118f + (extraTopH / density)) * density).roundToInt()
        val spacerLp = binding.homeClockSpacer.layoutParams
        if (spacerLp.height < minSpacer && currentLayoutConfig.showHomeClockWidget) {
            spacerLp.height = minSpacer
            binding.homeClockSpacer.layoutParams = spacerLp
        }
    }

    private fun overflowPage0IfClockCollides(heightScale: Float) {
        overflowPage0IfCollides(heightScale)
    }

    private fun overflowPage0IfCollides(
        heightScale: Float = currentLayoutConfig.homeClockHeightScale
    ) {
        val cols = currentLayoutConfig.gridColumns.coerceIn(1, 5)
        val rows = currentLayoutConfig.gridRows.coerceIn(2, 6)
        val page0Widgets = prefs.placedAppWidgets.value.filter { it.pageIndex == 0 }
        val maxKeep = HomeAppWidgetController.computePage0KeepCapacity(
            gridColumns = cols,
            gridRows = rows,
            clockHeightScale = heightScale,
            page0Widgets = page0Widgets
        )
        if (maxKeep >= cols * rows) return
        val page0 = prefs.homePackages.value
        val existingPage1 = prefs.homeExtraPages.value.firstOrNull().orEmpty()
        val result = HomeAppWidgetController.computeOverflowAfterClockExpand(
            page0Packages = page0,
            existingPage1Packages = existingPage1,
            maxKeepCount = maxKeep
        )
        if (result.movedCount > 0) {
            prefs.replacePage0AndPage1Packages(result.newPage0, result.newPage1)
            Toast.makeText(
                this,
                getString(R.string.clock_depth_overflow_toast_fmt, result.movedCount),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun renderPlacedAppWidgets() {
        if (!::homeAppWidgetController.isInitialized) return
        homeAppWidgetController.renderPlacedWidgets(
            container = binding.homePlacedWidgetsContainer,
            allWidgets = prefs.placedAppWidgets.value,
            currentPage = currentHomePage,
            gridColumns = currentLayoutConfig.gridColumns,
            isEditMode = isHomeEditMode,
            theme = currentThemeConfig,
            onRemove = { removed ->
                homeAppWidgetController.releaseWidget(removed.appWidgetId)
                prefs.removePlacedAppWidget(removed.appWidgetId)
                Toast.makeText(
                    this,
                    getString(R.string.widgets_removed_fmt, removed.label.ifBlank { getString(R.string.widgets_picker_title) }),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onResizeCommit = { id, colSpan, heightDp ->
                val page = prefs.placedAppWidgets.value.firstOrNull { it.appWidgetId == id }?.pageIndex
                prefs.updatePlacedAppWidget(id) { it.copy(colSpan = colSpan, heightDp = heightDp) }
                if (page == 0) {
                    overflowPage0IfCollides()
                }
            }
        )
    }

    private fun showHomeWidgetsDialog() {
        val dialog = BottomSheetDialog(this)
        val sheetView = layoutInflater.inflate(R.layout.dialog_add_widgets_sheet, null)
        val density = resources.displayMetrics.density
        sheetView.background = LiquidGlassSurfaceHelper.createDrawerFrostDrawable(
            this, currentThemeConfig
        )
        val builtinCard = sheetView.findViewById<LinearLayout>(R.id.widgetsBuiltinCard)
        builtinCard.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            this, currentThemeConfig, cornerRadiusDp = 20f
        )

        val switchClock = sheetView.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.switchHeroClockWidget)
        val switchWeather = sheetView.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.switchWeatherAnalogWidgets)
        val switchDepth = sheetView.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.switchClockDepthToggle)
        switchClock.isChecked = currentLayoutConfig.showHomeClockWidget
        switchWeather.isChecked = currentLayoutConfig.showHomeWidgets
        switchDepth.isChecked = currentLayoutConfig.clockSubjectDepthEnabled

        switchClock.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateLayoutConfig {
                if (isChecked) {
                    it.copy(showHomeClockWidget = true, homeClockOffsetX = 0f, homeClockOffsetY = 0f)
                } else {
                    it.copy(showHomeClockWidget = false)
                }
            }
        }
        switchWeather.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateLayoutConfig { it.copy(showHomeWidgets = isChecked) }
        }
        switchDepth.setOnCheckedChangeListener { _, isChecked ->
            prefs.updateLayoutConfig { it.copy(clockSubjectDepthEnabled = isChecked) }
        }

        val btnSearchToggle = sheetView.findViewById<View>(R.id.btnWidgetsSearchToggle)
        val etSearch = sheetView.findViewById<android.widget.EditText>(R.id.etWidgetsSearch)
        val tabFeatured = sheetView.findViewById<TextView>(R.id.tabWidgetsFeatured)
        val tabAll = sheetView.findViewById<TextView>(R.id.tabWidgetsAll)
        val featuredContainer = sheetView.findViewById<LinearLayout>(R.id.widgetsFeaturedContainer)
        val allContainer = sheetView.findViewById<LinearLayout>(R.id.widgetsAllContainer)
        val emptyView = sheetView.findViewById<TextView>(R.id.tvWidgetsEmptyState)

        var selectedFeatured = true
        val expandedPackages = mutableSetOf<String>()

        fun makeTabBg(active: Boolean): GradientDrawable = GradientDrawable().apply {
            cornerRadius = 99f * density
            setColor(if (active) 0x42FFFFFF else 0x00000000)
        }

        fun renderPicker(query: String) {
            tabFeatured.background = makeTabBg(selectedFeatured)
            tabAll.background = makeTabBg(!selectedFeatured)
            tabFeatured.setTextColor(if (selectedFeatured) 0xFFFFFFFF.toInt() else 0xB3FFFFFF.toInt())
            tabAll.setTextColor(if (!selectedFeatured) 0xFFFFFFFF.toInt() else 0xB3FFFFFF.toInt())

            val groups = homeAppWidgetController.loadInstalledProviderGroups(query)
            featuredContainer.removeAllViews()
            allContainer.removeAllViews()
            emptyView.visibility = if (groups.isEmpty()) View.VISIBLE else View.GONE
            featuredContainer.visibility = if (selectedFeatured && groups.isNotEmpty()) View.VISIBLE else View.GONE
            allContainer.visibility = if (!selectedFeatured && groups.isNotEmpty()) View.VISIBLE else View.GONE

            if (selectedFeatured) {
                val flatProviders = groups.flatMap { g -> g.providers.map { g to it } }.take(10)
                var rowLayout: LinearLayout? = null
                flatProviders.forEachIndexed { idx, (group, info) ->
                    if (idx % 2 == 0) {
                        rowLayout = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = (10 * density).roundToInt() }
                        }
                        featuredContainer.addView(rowLayout)
                    }
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(
                            (12 * density).roundToInt(),
                            (14 * density).roundToInt(),
                            (12 * density).roundToInt(),
                            (14 * density).roundToInt()
                        )
                        background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
                            this@MainActivity, currentThemeConfig, cornerRadiusDp = 18f
                        )
                        layoutParams = LinearLayout.LayoutParams(
                            0,
                            (118 * density).roundToInt(),
                            1f
                        ).apply {
                            if (idx % 2 == 0) marginEnd = (6 * density).roundToInt()
                            else marginStart = (6 * density).roundToInt()
                        }
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            dialog.dismiss()
                            homeAppWidgetController.requestAddWidget(info, currentHomePage)
                        }
                    }
                    if (group.appIcon != null) {
                        card.addView(
                            ImageView(this).apply {
                                layoutParams = LinearLayout.LayoutParams(
                                    (36 * density).roundToInt(),
                                    (36 * density).roundToInt()
                                ).apply { bottomMargin = (8 * density).roundToInt() }
                                setImageDrawable(group.appIcon)
                                contentDescription = group.appLabel
                            }
                        )
                    }
                    card.addView(
                        TextView(this).apply {
                            text = homeAppWidgetController.resolveProviderLabel(info)
                            textSize = 13f
                            setTextColor(0xFFFFFFFF.toInt())
                            gravity = Gravity.CENTER
                            maxLines = 2
                        }
                    )
                    card.addView(
                        TextView(this).apply {
                            text = "${group.appLabel} (${group.providers.size})"
                            textSize = 11f
                            setTextColor(0x99FFFFFF.toInt())
                            gravity = Gravity.CENTER
                            maxLines = 1
                        }
                    )
                    rowLayout?.addView(card)
                }
                if (flatProviders.size % 2 == 1) {
                    rowLayout?.addView(
                        View(this).apply {
                            layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                                marginStart = (6 * density).roundToInt()
                            }
                        }
                    )
                }
            } else {
                groups.forEach { group ->
                    val expanded = group.packageName in expandedPackages || query.isNotBlank()
                    val header = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(
                            (12 * density).roundToInt(),
                            (10 * density).roundToInt(),
                            (12 * density).roundToInt(),
                            (10 * density).roundToInt()
                        )
                        minimumHeight = (52 * density).roundToInt()
                        background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
                            this@MainActivity, currentThemeConfig, cornerRadiusDp = 16f
                        )
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = (8 * density).roundToInt() }
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            if (expandedPackages.contains(group.packageName)) {
                                expandedPackages.remove(group.packageName)
                            } else {
                                expandedPackages.add(group.packageName)
                            }
                            renderPicker(etSearch.text?.toString().orEmpty())
                        }
                    }
                    if (group.appIcon != null) {
                        header.addView(
                            ImageView(this).apply {
                                layoutParams = LinearLayout.LayoutParams(
                                    (30 * density).roundToInt(),
                                    (30 * density).roundToInt()
                                ).apply { marginEnd = (12 * density).roundToInt() }
                                setImageDrawable(group.appIcon)
                                contentDescription = group.appLabel
                            }
                        )
                    }
                    header.addView(
                        TextView(this).apply {
                            text = group.appLabel
                            textSize = 14f
                            setTextColor(0xFFFFFFFF.toInt())
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        }
                    )
                    header.addView(
                        TextView(this).apply {
                            text = group.providers.size.toString()
                            textSize = 12.5f
                            setTextColor(0xB3FFFFFF.toInt())
                            setPadding(0, 0, (6 * density).roundToInt(), 0)
                        }
                    )
                    allContainer.addView(header)

                    if (expanded) {
                        group.providers.forEach { info ->
                            val itemRow = TextView(this).apply {
                                text = homeAppWidgetController.resolveProviderLabel(info)
                                textSize = 13.5f
                                setTextColor(0xE6FFFFFF.toInt())
                                gravity = Gravity.CENTER_VERTICAL
                                minimumHeight = (48 * density).roundToInt()
                                setPadding(
                                    (24 * density).roundToInt(),
                                    (8 * density).roundToInt(),
                                    (14 * density).roundToInt(),
                                    (8 * density).roundToInt()
                                )
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = (4 * density).roundToInt() }
                                setOnClickListener {
                                    dialog.dismiss()
                                    homeAppWidgetController.requestAddWidget(info, currentHomePage)
                                }
                            }
                            allContainer.addView(itemRow)
                        }
                    }
                }
            }
        }

        tabFeatured.setOnClickListener {
            selectedFeatured = true
            renderPicker(etSearch.text?.toString().orEmpty())
        }
        tabAll.setOnClickListener {
            selectedFeatured = false
            renderPicker(etSearch.text?.toString().orEmpty())
        }
        btnSearchToggle.setOnClickListener {
            val show = etSearch.visibility != View.VISIBLE
            etSearch.visibility = if (show) View.VISIBLE else View.GONE
            if (!show) {
                etSearch.setText("")
            } else {
                etSearch.requestFocus()
            }
        }
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                renderPicker(s?.toString().orEmpty())
            }
        })

        sheetView.findViewById<View>(R.id.btnWidgetsGridSettings).setOnClickListener {
            dialog.dismiss()
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_GRID_DOCK
                )
            )
        }
        sheetView.findViewById<View>(R.id.btnWidgetsSheetDone).setOnClickListener {
            dialog.dismiss()
        }

        renderPicker("")
        dialog.setContentView(sheetView)
        dialog.show()
    }

    private fun showHomeQuickMenu() {
        enterHomeEditMode()
    }

    internal fun applyControlPanelBarConfig(config: ControlPanelBarConfig) {
        currentControlPanelBarConfig = config
        val hitZone = binding.controlPanelBarHitZone
        val visual = binding.controlPanelBarVisual
        val cpOpen = ::controlPanelController.isInitialized && controlPanelController.isPanelOpen()
        val lockOpen = isLockScreenOpen()
        val recentsOpen = isRecentsOpen()
        val allowedOnLock = !lockOpen || config.openControlCenterOnLockScreen

        try {
            val insetsController = WindowCompat.getInsetsController(window, binding.root)
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (config.showStatusBar) {
                insetsController.show(WindowInsetsCompat.Type.statusBars())
            } else {
                insetsController.hide(WindowInsetsCompat.Type.statusBars())
            }
        } catch (_: Throwable) {
        }

        if (::lockScreenController.isInitialized) {
            lockScreenController.applyNotificationBarConfig(config)
        }

        if (!config.enabled || cpOpen || recentsOpen || !allowedOnLock) {
            hitZone.visibility = View.GONE
            ViewCompat.setSystemGestureExclusionRects(hitZone, emptyList())
            ensureGlobalOverlayOrder()
            return
        }

        hitZone.visibility = View.VISIBLE
        visual.visibility = View.VISIBLE

        val density = resources.displayMetrics.density
        val rootW = binding.rootContainer.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val edgeMarginPx = (8 * density).roundToInt()

        val cutoutRect = lastDisplayCutoutRect
        val defaultHalfCutout = (24 * density).roundToInt()
        val validCutout = cutoutRect?.takeIf {
            it.top <= (lastStatusBarTopPx + (48 * density).roundToInt()) &&
                it.left > edgeMarginPx &&
                it.right < rootW - edgeMarginPx
        }
        val cutoutLeft = validCutout?.left ?: ((rootW / 2) - defaultHalfCutout)
        val cutoutRight = validCutout?.right ?: ((rootW / 2) + defaultHalfCutout)

        val baselineClearancePx = maxOf(
            lastStatusBarTopPx,
            validCutout?.bottom ?: 0,
            (32 * density).roundToInt()
        )
        val maxSafeThicknessPx = (baselineClearancePx * 2)
            .coerceIn((48 * density).roundToInt(), (72 * density).roundToInt())
        val visualHeightPx = (config.thicknessDp.coerceIn(6, 64) * density)
            .roundToInt()
            .coerceAtMost(maxSafeThicknessPx)
        val hitHeightPx = maxOf(visualHeightPx + (14 * density).roundToInt(), (48 * density).roundToInt())
            .coerceAtMost(maxSafeThicknessPx + (16 * density).roundToInt())

        val lengthFraction = config.lengthPercent.coerceIn(25, 100) / 100f
        val barWidthPx: Int
        val targetGravity: Int
        var topMarginPx = 0
        var bottomMarginPx = 0
        var startMarginPx = 0
        var endMarginPx = 0

        when (config.placement) {
            ControlPanelBarPlacement.TOP_RIGHT -> {
                val startX = (cutoutRight + (6 * density).roundToInt()).coerceAtMost(rootW - edgeMarginPx)
                val endX = (rootW - edgeMarginPx).coerceAtLeast(startX + (48 * density).roundToInt())
                val availableSpan = (endX - startX).coerceAtLeast((48 * density).roundToInt())
                barWidthPx = (availableSpan * lengthFraction).roundToInt().coerceAtLeast((36 * density).roundToInt())
                targetGravity = Gravity.TOP or Gravity.END
                topMarginPx = (lastStatusBarTopPx / 3).coerceAtLeast((6 * density).roundToInt())
                endMarginPx = edgeMarginPx
            }
            ControlPanelBarPlacement.TOP_LEFT -> {
                val endX = (cutoutLeft - (6 * density).roundToInt()).coerceAtLeast(edgeMarginPx + (48 * density).roundToInt())
                val availableSpan = (endX - edgeMarginPx).coerceAtLeast((48 * density).roundToInt())
                barWidthPx = (availableSpan * lengthFraction).roundToInt().coerceAtLeast((36 * density).roundToInt())
                targetGravity = Gravity.TOP or Gravity.START
                topMarginPx = (lastStatusBarTopPx / 3).coerceAtLeast((6 * density).roundToInt())
                startMarginPx = edgeMarginPx
            }
            ControlPanelBarPlacement.TOP_FULL -> {
                val availableSpan = (rootW - edgeMarginPx * 2).coerceAtLeast((80 * density).roundToInt())
                barWidthPx = (availableSpan * lengthFraction).roundToInt().coerceAtLeast((56 * density).roundToInt())
                targetGravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMarginPx = (lastStatusBarTopPx / 3).coerceAtLeast((6 * density).roundToInt())
            }
            ControlPanelBarPlacement.BOTTOM_HOME -> {
                val availableSpan = (rootW - edgeMarginPx * 4).coerceAtLeast((80 * density).roundToInt())
                barWidthPx = (availableSpan * lengthFraction).roundToInt().coerceAtLeast((56 * density).roundToInt())
                targetGravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMarginPx = (lastNavBarBottomPx + (4 * density).roundToInt()).coerceAtLeast((8 * density).roundToInt())
            }
        }

        val currentHitLp = hitZone.layoutParams as FrameLayout.LayoutParams
        val hitChanged = currentHitLp.width != barWidthPx ||
            currentHitLp.height != hitHeightPx ||
            currentHitLp.gravity != targetGravity ||
            currentHitLp.topMargin != topMarginPx ||
            currentHitLp.bottomMargin != bottomMarginPx ||
            currentHitLp.marginStart != startMarginPx ||
            currentHitLp.marginEnd != endMarginPx
        if (hitChanged) {
            currentHitLp.width = barWidthPx
            currentHitLp.height = hitHeightPx
            currentHitLp.gravity = targetGravity
            currentHitLp.topMargin = topMarginPx
            currentHitLp.bottomMargin = bottomMarginPx
            currentHitLp.marginStart = startMarginPx
            currentHitLp.marginEnd = endMarginPx
            hitZone.layoutParams = currentHitLp
        }

        val visualGravity = if (config.placement == ControlPanelBarPlacement.BOTTOM_HOME) {
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        } else {
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }
        val currentVisualLp = visual.layoutParams as FrameLayout.LayoutParams
        if (currentVisualLp.width != barWidthPx ||
            currentVisualLp.height != visualHeightPx ||
            currentVisualLp.gravity != visualGravity
        ) {
            currentVisualLp.width = barWidthPx
            currentVisualLp.height = visualHeightPx
            currentVisualLp.gravity = visualGravity
            visual.layoutParams = currentVisualLp
        }
        visual.background = GradientDrawable().apply {
            cornerRadius = 99f * density
            setColor(0xC8F8FAFC.toInt())
            setStroke((1f * density).toInt().coerceAtLeast(1), 0x80FFFFFF.toInt())
        }
        visual.alpha = (config.opacityPercent.coerceIn(0, 100) / 100f)

        ViewCompat.setSystemGestureExclusionRects(hitZone, listOf(Rect(0, 0, barWidthPx, hitHeightPx)))
        hitZone.post {
            if (hitZone.visibility == View.VISIBLE && hitZone.width > 0 && hitZone.height > 0) {
                ViewCompat.setSystemGestureExclusionRects(
                    hitZone,
                    listOf(Rect(0, 0, hitZone.width, hitZone.height))
                )
            }
        }
        ensureGlobalOverlayOrder()
    }

    private fun isPointInsideView(view: View, rawX: Float, rawY: Float): Boolean {
        if (view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) return false
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val left = loc[0].toFloat()
        val top = loc[1].toFloat()
        return rawX >= left && rawX <= left + view.width && rawY >= top && rawY <= top + view.height
    }

    private fun updateHomeClock() {
        val now = Date()
        binding.homeClockText.text = timeFormat.format(now)
        binding.homeDateText.text = dateFormat.format(now)
    }

    private fun getOrDecodeTestFloralWallpaper(): android.graphics.Bitmap? {
        val existing = cachedTestFloralWallpaper
        if (existing != null && !existing.isRecycled) return existing
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        }
        val decoded = try {
            BitmapFactory.decodeResource(resources, R.drawable.img_test_floral_wallpaper_1797822130052, opts)
        } catch (_: Throwable) {
            null
        }
        if (decoded != null) {
            cachedTestFloralWallpaper = decoded
        }
        return decoded
    }
}
