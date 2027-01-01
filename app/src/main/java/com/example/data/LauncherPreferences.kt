package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.model.BatterySaverMode
import com.example.model.ControlModuleType
import com.example.model.ControlPanelBarConfig
import com.example.model.ControlPanelBarPlacement
import com.example.model.ControlPanelModuleConfig
import com.example.model.SliderOrientation
import com.example.model.ControlTileConfig
import com.example.model.ControlTileType
import com.example.model.DepthLayerMode
import com.example.model.DepthWallpaperConfig
import com.example.model.DynamicIslandConfig
import com.example.model.FingerprintAnimationPreset
import com.example.model.FingerprintLockConfig
import com.example.model.GeneratedWallpaperItem
import com.example.model.GestureAction
import com.example.model.GlassThemeConfig
import com.example.model.HeavyAppProtectionMode
import com.example.model.IconStylePreset
import com.example.model.LaunchMode
import com.example.model.LauncherLayoutConfig
import com.example.model.PerAppIconConfig
import com.example.model.PerAppPopupPolicy
import com.example.model.PopupAnchorCorner
import com.example.model.PopupFallbackPolicy
import com.example.model.PopupSizePreset
import com.example.model.AppItem
import com.example.model.PlacedAppWidget
import com.example.model.PopupWindowConfig
import com.example.model.RecentAppEntry
import com.example.model.RecentsConfig
import com.example.model.RecentsLayoutMode
import com.example.model.RecentsPreviewMode
import com.example.model.ResolvedMiniApp
import com.example.model.SliderStylePreset
import com.example.model.AppWidgetSizePreset
import com.example.model.AppWidgetTileConfig
import com.example.model.FingerprintPlacementPreset
import com.example.model.LockClockFontPreset
import com.example.model.LockClockStyle
import com.example.model.LockClockTonePreset
import com.example.model.LockScreenCollectionPreset
import com.example.model.LockWidgetStripVariant
import com.example.model.WallpaperPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class LauncherPreferences private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _glassTheme = MutableStateFlow(readGlassTheme())
    val glassTheme: StateFlow<GlassThemeConfig> = _glassTheme.asStateFlow()

    private val _layoutConfig = MutableStateFlow(readLayoutConfig())
    val layoutConfig: StateFlow<LauncherLayoutConfig> = _layoutConfig.asStateFlow()

    private val _controlTiles = MutableStateFlow(readControlTiles())
    val controlTiles: StateFlow<List<ControlTileConfig>> = _controlTiles.asStateFlow()

    private val _controlModules = MutableStateFlow(readControlModules())
    val controlModules: StateFlow<List<ControlPanelModuleConfig>> = _controlModules.asStateFlow()

    private val _homePackages = MutableStateFlow(readPackageList(KEY_HOME_PACKAGES))
    val homePackages: StateFlow<List<String>> = _homePackages.asStateFlow()

    private val _homeExtraPages = MutableStateFlow(readHomeExtraPages())
    val homeExtraPages: StateFlow<List<List<String>>> = _homeExtraPages.asStateFlow()

    private val _placedAppWidgets = MutableStateFlow(readPlacedAppWidgets())
    val placedAppWidgets: StateFlow<List<PlacedAppWidget>> = _placedAppWidgets.asStateFlow()

    private val _dockPackages = MutableStateFlow(readPackageList(KEY_DOCK_PACKAGES))
    val dockPackages: StateFlow<List<String>> = _dockPackages.asStateFlow()

    private val _hiddenPackages = MutableStateFlow(readPackageList(KEY_HIDDEN_PACKAGES).toSet())
    val hiddenPackages: StateFlow<Set<String>> = _hiddenPackages.asStateFlow()

    private val _lockedPackages = MutableStateFlow(readPackageList(KEY_LOCKED_PACKAGES).toSet())
    val lockedPackages: StateFlow<Set<String>> = _lockedPackages.asStateFlow()

    private val _perAppConfigs = MutableStateFlow(readPerAppConfigs())
    val perAppConfigs: StateFlow<Map<String, PerAppIconConfig>> = _perAppConfigs.asStateFlow()

    private val _wallpaperPreset = MutableStateFlow(readWallpaperPreset())
    val wallpaperPreset: StateFlow<WallpaperPreset> = _wallpaperPreset.asStateFlow()

    private val _customWallpaperUri = MutableStateFlow(prefs.getString(KEY_CUSTOM_WALLPAPER_URI, null))
    val customWallpaperUri: StateFlow<String?> = _customWallpaperUri.asStateFlow()

    private val _depthWallpaperConfig = MutableStateFlow(readDepthWallpaperConfig())
    val depthWallpaperConfig: StateFlow<DepthWallpaperConfig> = _depthWallpaperConfig.asStateFlow()

    private val _activeGeneratedWallpaperId = MutableStateFlow(prefs.getString(KEY_ACTIVE_AI_WALLPAPER_ID, null))
    val activeGeneratedWallpaperId: StateFlow<String?> = _activeGeneratedWallpaperId.asStateFlow()

    private val _generatedWallpaperHistory = MutableStateFlow(readGeneratedWallpaperHistory())
    val generatedWallpaperHistory: StateFlow<List<GeneratedWallpaperItem>> = _generatedWallpaperHistory.asStateFlow()

    private val _popupConfig = MutableStateFlow(readPopupConfig())
    val popupConfig: StateFlow<PopupWindowConfig> = _popupConfig.asStateFlow()

    private val _batterySaverMode = MutableStateFlow(
        BatterySaverMode.fromKey(prefs.getString(KEY_BATTERY_SAVER_MODE, BatterySaverMode.NORMAL.key))
    )
    val batterySaverMode: StateFlow<BatterySaverMode> = _batterySaverMode.asStateFlow()

    private val _screenTimeoutMs = MutableStateFlow(prefs.getInt(KEY_SCREEN_TIMEOUT_MS, 60_000))
    val screenTimeoutMs: StateFlow<Int> = _screenTimeoutMs.asStateFlow()

    private val _controlPanelBarConfig = MutableStateFlow(readControlPanelBarConfig())
    val controlPanelBarConfig: StateFlow<ControlPanelBarConfig> = _controlPanelBarConfig.asStateFlow()

    private val _recentsConfig = MutableStateFlow(readRecentsConfig())
    val recentsConfig: StateFlow<RecentsConfig> = _recentsConfig.asStateFlow()

    private val _recentApps = MutableStateFlow(readRecentApps())
    val recentApps: StateFlow<List<RecentAppEntry>> = _recentApps.asStateFlow()

    private val _fingerprintLockConfig = MutableStateFlow(readFingerprintLockConfig())
    val fingerprintLockConfig: StateFlow<FingerprintLockConfig> = _fingerprintLockConfig.asStateFlow()

    private val _lockCollections = MutableStateFlow(readLockCollections())
    val lockCollections: StateFlow<List<LockScreenCollectionPreset>> = _lockCollections.asStateFlow()

    private val _activeLockCollectionId = MutableStateFlow(
        prefs.getString(KEY_ACTIVE_LOCK_PRESET_ID, null) ?: _lockCollections.value.first().id
    )
    val activeLockCollectionId: StateFlow<String> = _activeLockCollectionId.asStateFlow()

    private val _dynamicIslandConfig = MutableStateFlow(readDynamicIslandConfig())
    val dynamicIslandConfig: StateFlow<DynamicIslandConfig> = _dynamicIslandConfig.asStateFlow()

    private val _appWidgetConfigs = MutableStateFlow(readAppWidgetConfigs())
    val appWidgetConfigs: StateFlow<Map<String, AppWidgetTileConfig>> = _appWidgetConfigs.asStateFlow()

    private val _hasInitializedDefaults = MutableStateFlow(prefs.getBoolean(KEY_INITIALIZED_HOME, false))

    fun hasInitializedHomeDefaults(): Boolean = _hasInitializedDefaults.value

    fun setInitialHomeAndDock(home: List<String>, dock: List<String>) {
        writePackageList(KEY_HOME_PACKAGES, home)
        writePackageList(KEY_DOCK_PACKAGES, dock)
        prefs.edit()
            .putBoolean(KEY_INITIALIZED_HOME, true)
            .putBoolean(KEY_SEEDED_MINI_APPS, true)
            .apply()
        _hasInitializedDefaults.value = true
        _homePackages.value = home
        _dockPackages.value = dock
    }

    fun seedMiniAppsOnHomeIfNeeded(miniAppPackages: List<String>) {
        if (prefs.getBoolean(KEY_SEEDED_MINI_APPS, false) || miniAppPackages.isEmpty()) return
        val existing = _homePackages.value
        val combined = (miniAppPackages + existing).distinct()
        writePackageList(KEY_HOME_PACKAGES, combined)
        prefs.edit().putBoolean(KEY_SEEDED_MINI_APPS, true).apply()
        _homePackages.value = combined
    }

    fun ensureEssentialAppsRestored(
        essentialHomePackages: List<String>,
        preferredDockPackages: List<String>,
        validPackages: Set<String>
    ) {
        if (validPackages.isEmpty()) return
        var currentHome = _homePackages.value.filter { it in validPackages }.toMutableList()
        var currentDock = _dockPackages.value.filter { it in validPackages }.distinct().toMutableList()

        var homeChanged = currentHome.size != _homePackages.value.size
        var dockChanged = currentDock.size != _dockPackages.value.size

        if (!prefs.getBoolean(KEY_RESTORED_ESSENTIALS_V3, false)) {
            val missingHome = essentialHomePackages.filter { it in validPackages && it !in currentHome }
            if (missingHome.isNotEmpty()) {
                currentHome = (missingHome + currentHome).distinct().toMutableList()
                homeChanged = true
            }
            for (pkg in preferredDockPackages) {
                if (currentDock.size >= 4) break
                if (pkg in validPackages && pkg !in currentDock) {
                    currentDock.add(pkg)
                    dockChanged = true
                }
            }
            // Guarantee Chrome is prominently available in Dock if fewer than 4 or if Chrome wasn't docked yet
            val chromePkg = preferredDockPackages.firstOrNull()
            if (chromePkg != null && chromePkg in validPackages && chromePkg !in currentDock) {
                if (currentDock.size >= 4) {
                    currentDock[currentDock.lastIndex] = chromePkg
                } else {
                    currentDock.add(0, chromePkg)
                }
                dockChanged = true
            }
            prefs.edit().putBoolean(KEY_RESTORED_ESSENTIALS_V3, true).apply()
        }

        // Never allow stale/uninstalled packages to leave fewer than 4 slots in Dock when apps exist
        if (currentDock.size < 4) {
            val candidates = (preferredDockPackages + validPackages.toList()).distinct()
            for (pkg in candidates) {
                if (currentDock.size >= 4) break
                if (pkg in validPackages && pkg !in currentDock) {
                    currentDock.add(pkg)
                    dockChanged = true
                }
            }
        }

        if (homeChanged) {
            writePackageList(KEY_HOME_PACKAGES, currentHome)
            _homePackages.value = currentHome
        }
        if (dockChanged) {
            writePackageList(KEY_DOCK_PACKAGES, currentDock)
            _dockPackages.value = currentDock
        }
    }

    fun updateGlassTheme(transform: (GlassThemeConfig) -> GlassThemeConfig) {
        val next = transform(_glassTheme.value)
        prefs.edit()
            .putFloat(KEY_PANEL_OPACITY, next.panelOpacity)
            .putInt(KEY_PANEL_TINT, next.panelTintColor)
            .putFloat(KEY_PANEL_GLOW, next.panelGlowIntensity)
            .putFloat(KEY_PANEL_BLUR, next.panelBlurRadius)
            .putString(KEY_SLIDER_STYLE, next.sliderStyle.key)
            .putBoolean(KEY_SHOW_TICKS, next.showSliderTicks)
            .putBoolean(KEY_SHOW_READOUT, next.showSliderReadout)
            .putString(KEY_GLOBAL_ICON_STYLE, next.globalIconStyle.key)
            .putFloat(KEY_ICON_GLOW, next.iconGlowIntensity)
            .putFloat(KEY_ICON_SPECULAR, next.iconSpecularGloss)
            .apply()
        _glassTheme.value = next
    }

    fun updateLayoutConfig(transform: (LauncherLayoutConfig) -> LauncherLayoutConfig) {
        val raw = transform(_layoutConfig.value)
        val next = raw.copy(
            homeClockScale = raw.homeClockScale.coerceIn(0.72f, 1.55f),
            homeClockHeightScale = raw.homeClockHeightScale.coerceIn(0.65f, 1.85f),
            homeClockOffsetX = raw.homeClockOffsetX.coerceIn(-400f, 400f),
            homeClockOffsetY = raw.homeClockOffsetY.coerceIn(-300f, 900f)
        )
        prefs.edit()
            .putInt(KEY_GRID_COLUMNS, next.gridColumns)
            .putInt(KEY_GRID_ROWS, next.gridRows)
            .putBoolean(KEY_SHOW_DOCK, next.showDock)
            .putBoolean(KEY_SHOW_LABELS, next.showIconLabels)
            .putInt(KEY_ICON_SIZE_DP, next.iconSizeDp)
            .putString(KEY_SWIPE_DOWN_ACTION, next.swipeDownAction.key)
            .putString(KEY_DOUBLE_TAP_ACTION, next.doubleTapAction.key)
            .putBoolean(KEY_SHOW_EDGE_HANDLE, next.showEdgeHandle)
            .putBoolean(KEY_WALLPAPER_PARALLAX_ENABLED, next.wallpaperParallaxEnabled)
            .putFloat(KEY_WALLPAPER_PARALLAX_INTENSITY, next.wallpaperParallaxIntensity)
            .putBoolean(KEY_CLOCK_SUBJECT_DEPTH_ENABLED, next.clockSubjectDepthEnabled)
            .putFloat(KEY_HOME_CLOCK_SCALE, next.homeClockScale)
            .putFloat(KEY_HOME_CLOCK_HEIGHT_SCALE, next.homeClockHeightScale)
            .putFloat(KEY_HOME_CLOCK_OFFSET_X, next.homeClockOffsetX)
            .putFloat(KEY_HOME_CLOCK_OFFSET_Y, next.homeClockOffsetY)
            .putBoolean(KEY_SHOW_HOME_CLOCK_WIDGET, next.showHomeClockWidget)
            .putBoolean(KEY_SHOW_HOME_WIDGETS, next.showHomeWidgets)
            .apply()
        _layoutConfig.value = next
    }

    fun updateControlPanelBarConfig(transform: (ControlPanelBarConfig) -> ControlPanelBarConfig) {
        val raw = transform(_controlPanelBarConfig.value)
        val next = raw.copy(
            thicknessDp = raw.thicknessDp.coerceIn(6, 64),
            lengthPercent = raw.lengthPercent.coerceIn(25, 100),
            opacityPercent = raw.opacityPercent.coerceIn(0, 100)
        )
        prefs.edit()
            .putBoolean(KEY_CP_BAR_ENABLED, next.enabled)
            .putString(KEY_CP_BAR_PLACEMENT, next.placement.key)
            .putInt(KEY_CP_BAR_THICKNESS_DP, next.thicknessDp)
            .putInt(KEY_CP_BAR_LENGTH_PCT, next.lengthPercent)
            .putInt(KEY_CP_BAR_OPACITY_PCT, next.opacityPercent)
            .putBoolean(KEY_CP_BAR_OPEN_ON_LOCK_SCREEN, next.openControlCenterOnLockScreen)
            .putBoolean(KEY_CP_BAR_SHOW_STATUS_BAR, next.showStatusBar)
            .putBoolean(KEY_CP_BAR_LOCK_NOTIFICATIONS, next.showNotificationsOnLockScreen)
            .putString(KEY_CP_BAR_NOTIF_STYLE, next.notificationStyle.key)
            .apply()
        _controlPanelBarConfig.value = next
    }

    fun updateRecentsConfig(transform: (RecentsConfig) -> RecentsConfig) {
        val prev = _recentsConfig.value
        val raw = transform(prev).sanitized()
        // Keep legacy blurAppPreviews quick toggle strictly synced with previewMode
        val next = when {
            raw.previewMode != prev.previewMode -> raw.copy(
                blurAppPreviews = raw.previewMode == RecentsPreviewMode.ALL_BLURRED
            )
            raw.blurAppPreviews != prev.blurAppPreviews -> raw.copy(
                previewMode = when {
                    raw.blurAppPreviews -> RecentsPreviewMode.ALL_BLURRED
                    raw.blurredPackages.isNotEmpty() -> RecentsPreviewMode.SELECTED_APPS_BLURRED
                    else -> RecentsPreviewMode.ALL_CLEAR
                }
            )
            else -> raw
        }.sanitized()
        writeRecentsConfig(next)
        _recentsConfig.value = next
    }

    /**
     * Switches Recent Apps preview privacy mode and seeds default sensitive apps
     * (IMO, WhatsApp, Messenger) when enabling Selective App Blur with no prior selection.
     */
    fun setRecentsPreviewMode(mode: RecentsPreviewMode) {
        updateRecentsConfig { current ->
            val seededPackages = if (
                mode == RecentsPreviewMode.SELECTED_APPS_BLURRED &&
                current.blurredPackages.isEmpty()
            ) {
                RecentsConfig.DEFAULT_SENSITIVE_APPS.keys
            } else {
                current.blurredPackages
            }
            current.copy(
                previewMode = mode,
                blurAppPreviews = mode == RecentsPreviewMode.ALL_BLURRED,
                blurredPackages = seededPackages
            )
        }
    }

    fun updateFingerprintLockConfig(transform: (FingerprintLockConfig) -> FingerprintLockConfig) {
        val raw = transform(_fingerprintLockConfig.value)
        val next = raw.copy(
            placementNormX = raw.placementNormX.coerceIn(0f, 1f),
            placementNormY = raw.placementNormY.coerceIn(0f, 1f)
        )
        writeFingerprintLockConfig(next)
        _fingerprintLockConfig.value = next
    }

    fun getActiveLockCollection(): LockScreenCollectionPreset {
        val list = _lockCollections.value
        val activeId = _activeLockCollectionId.value
        return list.firstOrNull { it.id == activeId } ?: list.first()
    }

    fun setActiveLockCollectionId(id: String) {
        if (_lockCollections.value.none { it.id == id }) return
        prefs.edit().putString(KEY_ACTIVE_LOCK_PRESET_ID, id).apply()
        _activeLockCollectionId.value = id
    }

    fun updateLockCollectionPreset(updated: LockScreenCollectionPreset) {
        val safeUpdated = updated.clampedSplitClock()
        val nextList = _lockCollections.value.map {
            if (it.id == safeUpdated.id) safeUpdated else it
        }.let { mapped ->
            if (mapped.any { it.id == safeUpdated.id }) mapped else mapped + safeUpdated
        }
        writeLockCollections(nextList)
        _lockCollections.value = nextList
    }

    fun addLockCollectionPreset(newPreset: LockScreenCollectionPreset, activate: Boolean = true) {
        val safePreset = newPreset.clampedSplitClock()
        val nextList = _lockCollections.value + safePreset
        writeLockCollections(nextList)
        _lockCollections.value = nextList
        if (activate) {
            setActiveLockCollectionId(safePreset.id)
        }
    }

    fun updateDynamicIslandConfig(transform: (DynamicIslandConfig) -> DynamicIslandConfig) {
        val raw = transform(_dynamicIslandConfig.value)
        val next = raw.copy(
            offsetXDp = raw.offsetXDp.coerceIn(-80, 80),
            offsetYDp = raw.offsetYDp.coerceIn(-16, 40)
        )
        writeDynamicIslandConfig(next)
        _dynamicIslandConfig.value = next
    }

    fun toggleBlurredRecentPackage(packageName: String, blurred: Boolean) {
        updateRecentsConfig { current ->
            val updated = current.blurredPackages.toMutableSet()
            if (blurred) updated.add(packageName) else updated.remove(packageName)
            val nextMode = when {
                blurred && current.previewMode == RecentsPreviewMode.ALL_CLEAR ->
                    RecentsPreviewMode.SELECTED_APPS_BLURRED
                !blurred && current.previewMode == RecentsPreviewMode.SELECTED_APPS_BLURRED && updated.isEmpty() ->
                    RecentsPreviewMode.ALL_CLEAR
                else -> current.previewMode
            }
            current.copy(
                blurredPackages = updated,
                previewMode = nextMode,
                blurAppPreviews = nextMode == RecentsPreviewMode.ALL_BLURRED
            )
        }
    }

    fun recordRecentApp(
        item: AppItem,
        resolved: ResolvedMiniApp? = null,
        launchModeTag: String = RecentAppEntry.MODE_FULLSCREEN,
        previewSubtitle: String = ""
    ) {
        val cleanSubtitle = previewSubtitle.ifBlank {
            resolved?.initialUrl?.takeIf { it.isNotBlank() } ?: when (launchModeTag) {
                RecentAppEntry.MODE_POPUP -> "Floating Glass Window"
                RecentAppEntry.MODE_SPLIT -> "Split Workspace"
                else -> "Active App"
            }
        }
        val entry = RecentAppEntry(
            packageName = item.packageName,
            activityName = item.activityName,
            label = resolved?.title?.ifBlank { item.label } ?: item.label,
            lastUsedAtMs = System.currentTimeMillis(),
            miniAppTypeKey = (resolved?.type ?: item.miniAppType)?.key,
            initialUrl = resolved?.initialUrl ?: item.initialUrl,
            launchModeTag = launchModeTag,
            previewSubtitle = cleanSubtitle
        )
        val updated = (listOf(entry) + _recentApps.value.filterNot { it.packageName == item.packageName })
            .take(MAX_RECENT_APPS)
        writeRecentApps(updated)
        _recentApps.value = updated
    }

    fun removeRecentApp(packageName: String) {
        val updated = _recentApps.value.filterNot { it.packageName == packageName }
        writeRecentApps(updated)
        _recentApps.value = updated
    }

    fun toggleCaptureAllowedPackage(packageName: String, allowed: Boolean) {
        if (packageName.isBlank()) return
        updateRecentsConfig { current ->
            val updated = current.captureAllowedPackages.toMutableSet()
            if (allowed) updated.add(packageName) else updated.remove(packageName)
            current.copy(captureAllowedPackages = updated)
        }
    }

    fun recordExternalRecentApp(packageName: String, label: String) {
        if (packageName.isBlank()) return
        val cleanLabel = label.ifBlank { packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() } }
        val entry = RecentAppEntry(
            packageName = packageName,
            activityName = "",
            label = cleanLabel,
            lastUsedAtMs = System.currentTimeMillis(),
            launchModeTag = RecentAppEntry.MODE_EXTERNAL,
            previewSubtitle = "Recent App"
        )
        val updated = (listOf(entry) + _recentApps.value.filterNot { it.packageName == packageName })
            .take(MAX_RECENT_APPS)
        writeRecentApps(updated)
        _recentApps.value = updated
    }

    fun clearRecentApps() {
        writeRecentApps(emptyList())
        _recentApps.value = emptyList()
    }

    fun updateControlTiles(tiles: List<ControlTileConfig>) {
        val normalized = tiles.mapIndexed { index, config -> config.copy(order = index) }
        val json = JSONArray()
        normalized.forEach { tile ->
            json.put(
                JSONObject().apply {
                    put("key", tile.type.key)
                    put("enabled", tile.enabled)
                    put("order", tile.order)
                }
            )
        }
        prefs.edit().putString(KEY_CONTROL_TILES, json.toString()).apply()
        _controlTiles.value = normalized
    }

    fun resetControlTilesToDefaults() {
        val defaults = defaultControlTiles()
        updateControlTiles(defaults)
    }

    fun updateControlModules(modules: List<ControlPanelModuleConfig>) {
        val normalized = modules.mapIndexed { index, config ->
            val sanitizedOrient = if (config.supportsOrientationToggle()) config.sliderOrientation else null
            config.copy(
                order = index,
                spanCols = config.spanCols.coerceIn(1, 4),
                sizeTier = config.sizeTier.coerceIn(0, 2),
                sliderOrientation = sanitizedOrient
            )
        }
        val json = JSONArray()
        normalized.forEach { mod ->
            json.put(
                JSONObject().apply {
                    put("key", mod.type.key)
                    put("enabled", mod.enabled)
                    put("order", mod.order)
                    put("span", mod.spanCols)
                    put("size", mod.sizeTier)
                    put("row", mod.gridRow)
                    put("col", mod.gridCol)
                    if (mod.sliderOrientation != null) {
                        put("orient", mod.sliderOrientation.key)
                    }
                }
            )
        }
        prefs.edit().putString(KEY_CONTROL_MODULES, json.toString()).apply()
        _controlModules.value = normalized
    }

    fun resetControlModulesToDefaults() {
        updateControlModules(defaultControlModules())
    }

    fun togglePinHome(packageName: String) {
        val current = _homePackages.value.toMutableList()
        if (current.contains(packageName)) {
            current.remove(packageName)
        } else {
            current.add(packageName)
        }
        writePackageList(KEY_HOME_PACKAGES, current)
        _homePackages.value = current
    }

    fun addToHome(packageName: String, targetIndex: Int = -1): Boolean {
        val current = _homePackages.value.toMutableList()
        if (current.contains(packageName)) {
            if (targetIndex in 0..current.size) {
                current.remove(packageName)
                val clamped = targetIndex.coerceIn(0, current.size)
                current.add(clamped, packageName)
                writePackageList(KEY_HOME_PACKAGES, current)
                _homePackages.value = current
            }
            return false
        }
        val insertAt = if (targetIndex in 0..current.size) targetIndex else current.size
        current.add(insertAt, packageName)
        writePackageList(KEY_HOME_PACKAGES, current)
        _homePackages.value = current
        return true
    }

    fun removeFromHome(packageName: String): Boolean {
        val current = _homePackages.value.toMutableList()
        if (!current.remove(packageName)) return false
        writePackageList(KEY_HOME_PACKAGES, current)
        _homePackages.value = current
        return true
    }

    fun removeFromDock(packageName: String): Boolean {
        val current = _dockPackages.value.toMutableList()
        if (!current.remove(packageName)) return false
        writePackageList(KEY_DOCK_PACKAGES, current)
        _dockPackages.value = current
        return true
    }

    fun swapOrMoveHomePackage(fromIndex: Int, toIndex: Int) {
        val current = _homePackages.value.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val moved = current.removeAt(fromIndex)
        current.add(toIndex, moved)
        writePackageList(KEY_HOME_PACKAGES, current)
        _homePackages.value = current
    }

    // ---- Auxiliary Home Pages (Page 1, 2, ...; Page 0 remains untouched in homePackages) ----

    fun addHomeExtraPage(): Int {
        val updated = _homeExtraPages.value.toMutableList()
        if (updated.size < MAX_EXTRA_HOME_PAGES) {
            updated.add(emptyList())
            writeHomeExtraPages(updated)
            _homeExtraPages.value = updated
        }
        return updated.size
    }

    fun removeHomeExtraPage(pageIndex: Int): Boolean {
        val listIdx = pageIndex - 1
        val updated = _homeExtraPages.value.toMutableList()
        if (listIdx !in updated.indices) return false
        updated.removeAt(listIdx)
        writeHomeExtraPages(updated)
        _homeExtraPages.value = updated
        return true
    }

    fun getPackagesForHomePage(pageIndex: Int): List<String> {
        return if (pageIndex <= 0) {
            _homePackages.value
        } else {
            _homeExtraPages.value.getOrNull(pageIndex - 1).orEmpty()
        }
    }

    fun addPackageToHomePage(pageIndex: Int, packageName: String, targetIndex: Int = -1): Boolean {
        if (pageIndex <= 0) {
            // Ensure removed from auxiliary pages when dropped back onto Page 0
            removePackageFromAllExtraPages(packageName)
            return addToHome(packageName, targetIndex)
        }
        val listIdx = (pageIndex - 1).coerceIn(0, MAX_EXTRA_HOME_PAGES - 1)
        val updated = _homeExtraPages.value.map { it.toMutableList() }.toMutableList()
        while (updated.size <= listIdx) {
            updated.add(mutableListOf())
        }
        // Remove duplicates across other pages cleanly
        removeFromHome(packageName)
        updated.forEachIndexed { idx, list ->
            if (idx != listIdx) list.remove(packageName)
        }
        val targetList = updated[listIdx]
        if (targetList.contains(packageName)) {
            if (targetIndex in 0..targetList.size) {
                targetList.remove(packageName)
                targetList.add(targetIndex.coerceIn(0, targetList.size), packageName)
            }
            writeHomeExtraPages(updated)
            _homeExtraPages.value = updated
            return false
        }
        val insertAt = if (targetIndex in 0..targetList.size) targetIndex else targetList.size
        targetList.add(insertAt, packageName)
        writeHomeExtraPages(updated)
        _homeExtraPages.value = updated
        return true
    }

    fun removePackageFromHomePage(pageIndex: Int, packageName: String): Boolean {
        if (pageIndex <= 0) return removeFromHome(packageName)
        val listIdx = pageIndex - 1
        val updated = _homeExtraPages.value.map { it.toMutableList() }.toMutableList()
        if (listIdx !in updated.indices) return false
        val removed = updated[listIdx].remove(packageName)
        if (!removed) return false
        writeHomeExtraPages(updated)
        _homeExtraPages.value = updated
        return true
    }

    fun swapOrMovePackageInHomePage(pageIndex: Int, fromIndex: Int, toIndex: Int) {
        if (pageIndex <= 0) {
            swapOrMoveHomePackage(fromIndex, toIndex)
            return
        }
        val listIdx = pageIndex - 1
        val updated = _homeExtraPages.value.map { it.toMutableList() }.toMutableList()
        val page = updated.getOrNull(listIdx) ?: return
        if (fromIndex !in page.indices || toIndex !in page.indices || fromIndex == toIndex) return
        val moved = page.removeAt(fromIndex)
        page.add(toIndex, moved)
        writeHomeExtraPages(updated)
        _homeExtraPages.value = updated
    }

    private fun removePackageFromAllExtraPages(packageName: String) {
        val current = _homeExtraPages.value
        if (current.none { it.contains(packageName) }) return
        val updated = current.map { it.filterNot { pkg -> pkg == packageName } }
        writeHomeExtraPages(updated)
        _homeExtraPages.value = updated
    }

    private fun readHomeExtraPages(): List<List<String>> {
        val raw = prefs.getString(KEY_HOME_EXTRA_PAGES, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(PAGE_SEPARATOR).map { pageRaw ->
            if (pageRaw.isBlank()) emptyList() else pageRaw.split(",").filter { it.isNotBlank() }
        }.take(MAX_EXTRA_HOME_PAGES)
    }

    fun replacePage0AndPage1Packages(newPage0: List<String>, newPage1: List<String>) {
        val cleanPage0 = newPage0.distinct()
        val page0Set = cleanPage0.toSet()
        val cleanPage1 = newPage1.distinct().filterNot { it in page0Set }
        writePackageList(KEY_HOME_PACKAGES, cleanPage0)
        _homePackages.value = cleanPage0

        val updated = _homeExtraPages.value.map { it.toMutableList() }.toMutableList()
        if (cleanPage1.isEmpty() && updated.isEmpty()) {
            return
        }
        if (updated.isEmpty()) {
            updated.add(cleanPage1.toMutableList())
        } else {
            updated[0] = cleanPage1.toMutableList()
            for (i in 1 until updated.size) {
                updated[i].removeAll { it in page0Set || it in cleanPage1 }
            }
        }
        writeHomeExtraPages(updated)
        _homeExtraPages.value = updated
    }

    fun addPlacedAppWidget(widget: PlacedAppWidget) {
        val updated = _placedAppWidgets.value.filterNot { it.appWidgetId == widget.appWidgetId } + widget
        writePlacedAppWidgets(updated)
        _placedAppWidgets.value = updated
    }

    fun updatePlacedAppWidget(appWidgetId: Int, transform: (PlacedAppWidget) -> PlacedAppWidget) {
        val current = _placedAppWidgets.value
        var changed = false
        val updated = current.map { item ->
            if (item.appWidgetId == appWidgetId) {
                changed = true
                val next = transform(item)
                next.copy(
                    colSpan = next.colSpan.coerceIn(1, 4),
                    rowSpan = next.rowSpan.coerceIn(1, 5),
                    heightDp = next.heightDp.coerceIn(88, 320),
                    pageIndex = next.pageIndex.coerceAtLeast(0)
                )
            } else item
        }
        if (changed) {
            writePlacedAppWidgets(updated)
            _placedAppWidgets.value = updated
        }
    }

    fun removePlacedAppWidget(appWidgetId: Int): Boolean {
        val current = _placedAppWidgets.value
        val updated = current.filterNot { it.appWidgetId == appWidgetId }
        if (updated.size == current.size) return false
        writePlacedAppWidgets(updated)
        _placedAppWidgets.value = updated
        return true
    }

    private fun readPlacedAppWidgets(): List<PlacedAppWidget> {
        val raw = prefs.getString(KEY_PLACED_APP_WIDGETS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optInt("id", -1)
                    val component = obj.optString("component", "")
                    if (id < 0 || component.isBlank()) continue
                    add(
                        PlacedAppWidget(
                            appWidgetId = id,
                            providerComponent = component,
                            label = obj.optString("label", ""),
                            colSpan = obj.optInt("colSpan", 2).coerceIn(1, 4),
                            rowSpan = obj.optInt("rowSpan", 2).coerceIn(1, 5),
                            heightDp = obj.optInt("heightDp", 140).coerceIn(88, 320),
                            pageIndex = obj.optInt("pageIndex", 0).coerceAtLeast(0)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writePlacedAppWidgets(widgets: List<PlacedAppWidget>) {
        val arr = JSONArray()
        widgets.forEach { w ->
            arr.put(
                JSONObject().apply {
                    put("id", w.appWidgetId)
                    put("component", w.providerComponent)
                    put("label", w.label)
                    put("colSpan", w.colSpan.coerceIn(1, 4))
                    put("rowSpan", w.rowSpan.coerceIn(1, 5))
                    put("heightDp", w.heightDp.coerceIn(88, 320))
                    put("pageIndex", w.pageIndex.coerceAtLeast(0))
                }
            )
        }
        prefs.edit().putString(KEY_PLACED_APP_WIDGETS, arr.toString()).apply()
    }

    private fun writeHomeExtraPages(pages: List<List<String>>) {
        val encoded = pages.take(MAX_EXTRA_HOME_PAGES).joinToString(PAGE_SEPARATOR) { list ->
            list.distinct().joinToString(",")
        }
        prefs.edit().putString(KEY_HOME_EXTRA_PAGES, encoded).apply()
    }

    fun toggleHiddenPackage(packageName: String): Boolean {
        val current = _hiddenPackages.value.toMutableSet()
        val nowHidden = if (current.contains(packageName)) {
            current.remove(packageName)
            false
        } else {
            current.add(packageName)
            true
        }
        writePackageList(KEY_HIDDEN_PACKAGES, current.toList())
        _hiddenPackages.value = current
        return nowHidden
    }

    fun toggleLockedPackage(packageName: String): Boolean {
        val current = _lockedPackages.value.toMutableSet()
        val nowLocked = if (current.contains(packageName)) {
            current.remove(packageName)
            false
        } else {
            current.add(packageName)
            true
        }
        writePackageList(KEY_LOCKED_PACKAGES, current.toList())
        _lockedPackages.value = current
        return nowLocked
    }

    fun togglePinDock(packageName: String) {
        val current = _dockPackages.value.toMutableList()
        if (current.contains(packageName)) {
            current.remove(packageName)
        } else {
            if (current.size >= 5) {
                current.removeAt(current.lastIndex)
            }
            current.add(packageName)
        }
        writePackageList(KEY_DOCK_PACKAGES, current)
        _dockPackages.value = current
    }

    fun setPerAppConfig(config: PerAppIconConfig) {
        val map = _perAppConfigs.value.toMutableMap()
        if (config.styleOverride == null && config.tintColorOverride == null && kotlin.math.abs(config.iconScale - 0.64f) < 0.01f) {
            map.remove(config.packageName)
        } else {
            map[config.packageName] = config
        }
        writePerAppConfigs(map)
        _perAppConfigs.value = map
    }

    fun clearPerAppConfig(packageName: String) {
        val map = _perAppConfigs.value.toMutableMap()
        map.remove(packageName)
        writePerAppConfigs(map)
        _perAppConfigs.value = map
    }

    fun clearAllPerAppConfigs() {
        writePerAppConfigs(emptyMap())
        _perAppConfigs.value = emptyMap()
    }

    fun setWallpaperPreset(preset: WallpaperPreset) {
        prefs.edit()
            .putString(KEY_WALLPAPER_PRESET, preset.key)
            .remove(KEY_CUSTOM_WALLPAPER_URI)
            .remove(KEY_ACTIVE_AI_WALLPAPER_ID)
            .apply()
        _wallpaperPreset.value = preset
        _customWallpaperUri.value = null
        _activeGeneratedWallpaperId.value = null
    }

    fun setCustomWallpaperUri(uriString: String?) {
        prefs.edit()
            .putString(KEY_CUSTOM_WALLPAPER_URI, uriString)
            .remove(KEY_ACTIVE_AI_WALLPAPER_ID)
            .apply()
        _customWallpaperUri.value = uriString
        if (uriString != null) {
            _activeGeneratedWallpaperId.value = null
        }
    }

    fun updateDepthWallpaperConfig(transform: (DepthWallpaperConfig) -> DepthWallpaperConfig) {
        val next = transform(_depthWallpaperConfig.value).clamped()
        writeDepthWallpaperConfig(next)
        _depthWallpaperConfig.value = next
    }

    fun addGeneratedWallpaper(item: GeneratedWallpaperItem, setActive: Boolean = false) {
        val current = _generatedWallpaperHistory.value.filterNot { it.id == item.id }
        val updated = (listOf(item) + current).take(24)
        writeGeneratedWallpaperHistory(updated)
        _generatedWallpaperHistory.value = updated
        if (setActive) {
            setActiveGeneratedWallpaper(item.id)
        }
    }

    fun setActiveGeneratedWallpaper(id: String?) {
        val edit = prefs.edit()
        if (id.isNullOrBlank()) {
            edit.remove(KEY_ACTIVE_AI_WALLPAPER_ID)
            edit.apply()
            _activeGeneratedWallpaperId.value = null
        } else {
            edit.putString(KEY_ACTIVE_AI_WALLPAPER_ID, id)
            edit.remove(KEY_CUSTOM_WALLPAPER_URI)
            edit.apply()
            _customWallpaperUri.value = null
            _activeGeneratedWallpaperId.value = id
        }
    }

    fun deleteGeneratedWallpaper(id: String) {
        val updated = _generatedWallpaperHistory.value.filterNot { it.id == id }
        writeGeneratedWallpaperHistory(updated)
        _generatedWallpaperHistory.value = updated
        if (_activeGeneratedWallpaperId.value == id) {
            setActiveGeneratedWallpaper(null)
        }
    }

    fun updatePopupConfig(transform: (PopupWindowConfig) -> PopupWindowConfig) {
        val next = transform(_popupConfig.value)
        writePopupConfig(next)
        _popupConfig.value = next
    }

    fun setPerAppPopupPolicy(packageName: String, policy: PerAppPopupPolicy) {
        updatePopupConfig { current ->
            val updated = current.perAppPolicies.toMutableMap()
            if (policy == PerAppPopupPolicy.AUTO) {
                updated.remove(packageName)
            } else {
                updated[packageName] = policy
            }
            current.copy(perAppPolicies = updated)
        }
    }

    fun setCustomHeavyPackage(packageName: String, isHeavy: Boolean) {
        updatePopupConfig { current ->
            val updated = current.customHeavyPackages.toMutableSet()
            if (isHeavy) {
                updated.add(packageName)
            } else {
                updated.remove(packageName)
            }
            current.copy(customHeavyPackages = updated)
        }
    }

    fun clearAllPopupExceptions() {
        updatePopupConfig { current ->
            current.copy(
                customHeavyPackages = emptySet(),
                perAppPolicies = emptyMap()
            )
        }
    }

    fun getQuickNoteTitle(): String = prefs.getString(KEY_QUICK_NOTE_TITLE, "Floating Glass Note").orEmpty()

    fun getQuickNoteBody(): String = prefs.getString(KEY_QUICK_NOTE_BODY, "").orEmpty()

    fun setQuickNote(title: String, body: String) {
        prefs.edit()
            .putString(KEY_QUICK_NOTE_TITLE, title)
            .putString(KEY_QUICK_NOTE_BODY, body)
            .apply()
    }

    fun setBatterySaverMode(mode: BatterySaverMode) {
        prefs.edit().putString(KEY_BATTERY_SAVER_MODE, mode.key).apply()
        _batterySaverMode.value = mode
    }

    fun setScreenTimeoutMs(timeoutMs: Int) {
        prefs.edit().putInt(KEY_SCREEN_TIMEOUT_MS, timeoutMs).apply()
        _screenTimeoutMs.value = timeoutMs
    }

    fun getHotspotCustomSsid(): String = prefs.getString(KEY_HOTSPOT_SSID, "").orEmpty()

    fun getHotspotCustomPassword(): String = prefs.getString(KEY_HOTSPOT_PASS, "glasshome24").orEmpty()

    fun setHotspotConfig(ssid: String, password: String) {
        prefs.edit()
            .putString(KEY_HOTSPOT_SSID, ssid.trim())
            .putString(KEY_HOTSPOT_PASS, password)
            .apply()
    }

    fun getNullableBooleanPref(key: String): Boolean? {
        return if (prefs.contains(key)) prefs.getBoolean(key, false) else null
    }

    fun setNullableBooleanPref(key: String, value: Boolean?) {
        val edit = prefs.edit()
        if (value == null) edit.remove(key) else edit.putBoolean(key, value)
        edit.apply()
    }

    fun getControlStringPref(key: String): String? = prefs.getString(key, null)

    fun setControlStringPref(key: String, value: String?) {
        val edit = prefs.edit()
        if (value == null) edit.remove(key) else edit.putString(key, value)
        edit.apply()
    }

    fun getControlFloatPref(key: String, defaultValue: Float): Float {
        return if (prefs.contains(key)) prefs.getFloat(key, defaultValue) else defaultValue
    }

    fun setControlFloatPref(key: String, value: Float) {
        prefs.edit().putFloat(key, value).apply()
    }

    fun resetAllToDefaults() {
        prefs.edit().clear().apply()
        _glassTheme.value = GlassThemeConfig()
        _layoutConfig.value = LauncherLayoutConfig()
        _controlTiles.value = defaultControlTiles()
        _controlModules.value = defaultControlModules()
        _homePackages.value = emptyList()
        _homeExtraPages.value = emptyList()
        _dockPackages.value = emptyList()
        _hiddenPackages.value = emptySet()
        _lockedPackages.value = emptySet()
        _perAppConfigs.value = emptyMap()
        _wallpaperPreset.value = WallpaperPreset.AURORA_PRISM
        _customWallpaperUri.value = null
        _depthWallpaperConfig.value = DepthWallpaperConfig()
        _activeGeneratedWallpaperId.value = null
        _generatedWallpaperHistory.value = emptyList()
        _popupConfig.value = PopupWindowConfig()
        _batterySaverMode.value = BatterySaverMode.NORMAL
        _screenTimeoutMs.value = 60_000
        _controlPanelBarConfig.value = ControlPanelBarConfig()
        _recentsConfig.value = RecentsConfig()
        _recentApps.value = emptyList()
        _fingerprintLockConfig.value = FingerprintLockConfig()
        val defaults = LockScreenCollectionPreset.defaultCollections()
        _lockCollections.value = defaults
        _activeLockCollectionId.value = defaults.first().id
        _dynamicIslandConfig.value = DynamicIslandConfig()
        _appWidgetConfigs.value = emptyMap()
        _placedAppWidgets.value = emptyList()
        _hasInitializedDefaults.value = false
    }

    fun setAppWidgetSize(packageName: String, sizePreset: AppWidgetSizePreset) {
        val current = _appWidgetConfigs.value.toMutableMap()
        if (sizePreset == AppWidgetSizePreset.SIZE_1X1) {
            current.remove(packageName)
        } else {
            val prev = current[packageName]
            val resizedSlots = List(sizePreset.slotCount) { idx ->
                prev?.slotActionIds?.getOrNull(idx)
            }
            current[packageName] = AppWidgetTileConfig(
                packageName = packageName,
                sizePreset = sizePreset,
                slotActionIds = resizedSlots
            )
        }
        writeAppWidgetConfigs(current)
        _appWidgetConfigs.value = current
    }

    fun assignAppWidgetShortcut(packageName: String, slotIndex: Int, actionId: String?) {
        val current = _appWidgetConfigs.value.toMutableMap()
        val existing = current[packageName] ?: return
        if (slotIndex !in 0 until existing.sizePreset.slotCount) return
        val updatedSlots = MutableList(existing.sizePreset.slotCount) { idx ->
            existing.slotActionIds.getOrNull(idx)
        }
        updatedSlots[slotIndex] = actionId
        current[packageName] = existing.copy(slotActionIds = updatedSlots)
        writeAppWidgetConfigs(current)
        _appWidgetConfigs.value = current
    }

    fun removeAppWidgetConfig(packageName: String) {
        val current = _appWidgetConfigs.value
        if (!current.containsKey(packageName)) return
        val next = current.toMutableMap().apply { remove(packageName) }
        writeAppWidgetConfigs(next)
        _appWidgetConfigs.value = next
    }

    private fun readControlPanelBarConfig(): ControlPanelBarConfig {
        return ControlPanelBarConfig(
            enabled = prefs.getBoolean(KEY_CP_BAR_ENABLED, true),
            placement = ControlPanelBarPlacement.fromKey(
                prefs.getString(KEY_CP_BAR_PLACEMENT, ControlPanelBarPlacement.TOP_RIGHT.key)
            ),
            thicknessDp = prefs.getInt(KEY_CP_BAR_THICKNESS_DP, 18).coerceIn(6, 64),
            lengthPercent = prefs.getInt(KEY_CP_BAR_LENGTH_PCT, 100).coerceIn(25, 100),
            opacityPercent = prefs.getInt(KEY_CP_BAR_OPACITY_PCT, 28).coerceIn(0, 100),
            openControlCenterOnLockScreen = prefs.getBoolean(KEY_CP_BAR_OPEN_ON_LOCK_SCREEN, true),
            showStatusBar = prefs.getBoolean(KEY_CP_BAR_SHOW_STATUS_BAR, true),
            showNotificationsOnLockScreen = prefs.getBoolean(KEY_CP_BAR_LOCK_NOTIFICATIONS, true),
            notificationStyle = com.example.model.NotificationDisplayStyle.fromKey(
                prefs.getString(KEY_CP_BAR_NOTIF_STYLE, null)
            )
        )
    }

    private fun readRecentsConfig(): RecentsConfig {
        val layoutMode = RecentsLayoutMode.fromKey(
            prefs.getString(KEY_RECENTS_LAYOUT_MODE, RecentsLayoutMode.STACK.key)
        )
        val showMemory = prefs.getBoolean(KEY_RECENTS_SHOW_MEMORY, true)
        val blurAll = prefs.getBoolean(KEY_RECENTS_BLUR_PREVIEWS, false)
        val blurredSet = readPackageList(KEY_RECENTS_BLURRED_PACKAGES).toSet()
        val captureAllowedSet = readPackageList(KEY_RECENTS_CAPTURE_ALLOWED_PACKAGES).toSet()
        // Safe migration from legacy boolean/set prefs to explicit RecentsPreviewMode
        val previewMode = RecentsPreviewMode.fromKey(prefs.getString(KEY_RECENTS_PREVIEW_MODE, null))
            ?: when {
                blurAll -> RecentsPreviewMode.ALL_BLURRED
                blurredSet.isNotEmpty() -> RecentsPreviewMode.SELECTED_APPS_BLURRED
                else -> RecentsPreviewMode.ALL_CLEAR
            }
        return RecentsConfig(
            layoutMode = layoutMode,
            showMemoryStatus = showMemory,
            blurAppPreviews = previewMode == RecentsPreviewMode.ALL_BLURRED,
            blurredPackages = blurredSet,
            previewMode = previewMode,
            coexistenceOverlayEnabled = prefs.getBoolean(KEY_RECENTS_COEXIST_OVERLAY, false),
            navMode = com.example.model.RecentsNavMode.fromKey(
                prefs.getString(KEY_RECENTS_NAV_MODE, com.example.model.RecentsNavMode.THREE_BUTTON.key)
            ),
            realThumbnailLimit = prefs.getInt(
                KEY_RECENTS_REAL_LIMIT,
                RecentsConfig.DEFAULT_REAL_THUMBNAIL_LIMIT
            ),
            animationSpeed = com.example.model.RecentsAnimationSpeed.fromKey(
                prefs.getString(KEY_RECENTS_ANIM_SPEED, com.example.model.RecentsAnimationSpeed.SMOOTH.key)
            ),
            captureAllowedPackages = captureAllowedSet,
            gestureLineOffsetBottomDp = prefs.getInt(
                KEY_RECENTS_GESTURE_OFFSET_DP,
                RecentsConfig.DEFAULT_GESTURE_OFFSET_DP
            )
        ).sanitized()
    }

    private fun readFingerprintLockConfig(): FingerprintLockConfig {
        val presetPlacement = FingerprintPlacementPreset.fromKey(
            prefs.getString(KEY_FP_PLACEMENT_PRESET, FingerprintPlacementPreset.CENTER_LOWER.key)
        )
        return FingerprintLockConfig(
            enabled = prefs.getBoolean(KEY_FINGERPRINT_ENABLED, true),
            preset = FingerprintAnimationPreset.fromKey(
                prefs.getString(KEY_FINGERPRINT_PRESET, FingerprintAnimationPreset.NEON_PULSE_GLOW.key)
            ),
            lockOnLaunch = prefs.getBoolean(KEY_LOCK_ON_LAUNCH, false),
            weatherCity = prefs.getString(KEY_WEATHER_CITY, "Sapporo").orEmpty().ifBlank { "Sapporo" },
            weatherTempC = prefs.getInt(KEY_WEATHER_TEMP_C, -8),
            weatherCondition = prefs.getString(KEY_WEATHER_CONDITION, "Snow Showers").orEmpty().ifBlank { "Snow Showers" },
            weatherHighC = prefs.getInt(KEY_WEATHER_HIGH_C, -3),
            weatherLowC = prefs.getInt(KEY_WEATHER_LOW_C, -12),
            placementPreset = presetPlacement,
            placementNormX = prefs.getFloat(KEY_FP_PLACEMENT_X, presetPlacement.normX).coerceIn(0f, 1f),
            placementNormY = prefs.getFloat(KEY_FP_PLACEMENT_Y, presetPlacement.normY).coerceIn(0f, 1f),
            editLockScreenEnabled = prefs.getBoolean(KEY_EDIT_LOCK_SCREEN_ENABLED, true),
            useSystemBiometricPrompt = prefs.getBoolean(KEY_USE_SYSTEM_BIOMETRIC, true)
        )
    }

    private fun writeFingerprintLockConfig(config: FingerprintLockConfig) {
        prefs.edit()
            .putBoolean(KEY_FINGERPRINT_ENABLED, config.enabled)
            .putString(KEY_FINGERPRINT_PRESET, config.preset.key)
            .putBoolean(KEY_LOCK_ON_LAUNCH, config.lockOnLaunch)
            .putString(KEY_WEATHER_CITY, config.weatherCity)
            .putInt(KEY_WEATHER_TEMP_C, config.weatherTempC)
            .putString(KEY_WEATHER_CONDITION, config.weatherCondition)
            .putInt(KEY_WEATHER_HIGH_C, config.weatherHighC)
            .putInt(KEY_WEATHER_LOW_C, config.weatherLowC)
            .putString(KEY_FP_PLACEMENT_PRESET, config.placementPreset.key)
            .putFloat(KEY_FP_PLACEMENT_X, config.placementNormX.coerceIn(0f, 1f))
            .putFloat(KEY_FP_PLACEMENT_Y, config.placementNormY.coerceIn(0f, 1f))
            .putBoolean(KEY_EDIT_LOCK_SCREEN_ENABLED, config.editLockScreenEnabled)
            .putBoolean(KEY_USE_SYSTEM_BIOMETRIC, config.useSystemBiometricPrompt)
            .apply()
    }

    private fun readLockCollections(): List<LockScreenCollectionPreset> {
        val raw = prefs.getString(KEY_LOCK_COLLECTIONS, null)
            ?: return LockScreenCollectionPreset.defaultCollections()
        return try {
            val arr = JSONArray(raw)
            val parsed = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("id")
                    if (id.isBlank()) continue
                    add(
                        LockScreenCollectionPreset(
                            id = id,
                            name = obj.optString("name").ifBlank { "Custom Lock" },
                            wallpaperPreset = WallpaperPreset.fromKey(obj.optString("wallpaper")),
                            clockFont = LockClockFontPreset.fromKey(obj.optString("font")),
                            clockStyle = LockClockStyle.fromKey(obj.optString("style")),
                            clockColor = obj.optInt("color", LockScreenCollectionPreset.AUTO_GLASS_COLOR),
                            clockOpacity = obj.optDouble("opacity", 0.90).toFloat().coerceIn(0.30f, 1f),
                            clockScale = obj.optDouble("scale", 1.0).toFloat().coerceIn(0.45f, 1.45f),
                            clockHeightStretch = obj.optDouble("heightStretch", 1.0).toFloat(),
                            clockTonePreset = LockClockTonePreset.fromKey(obj.optString("tonePreset", LockClockTonePreset.AUTO.key)),
                            clockOutlineEnabled = obj.optBoolean("outlineEnabled", true),
                            clockOffsetYFraction = obj.optDouble("offsetY", 0.0).toFloat().coerceIn(-0.08f, 0.14f),
                            hourScale = obj.optDouble("hourScale", 1.0).toFloat(),
                            minuteScale = obj.optDouble("minuteScale", 1.0).toFloat(),
                            hourOffsetXFraction = obj.optDouble("hourOffX", 0.0).toFloat(),
                            hourOffsetYFraction = obj.optDouble("hourOffY", 0.0).toFloat(),
                            minuteOffsetXFraction = obj.optDouble("minOffX", 0.0).toFloat(),
                            minuteOffsetYFraction = obj.optDouble("minOffY", 0.0).toFloat(),
                            showFlashlight = obj.optBoolean("flashlight", true),
                            showCamera = obj.optBoolean("camera", true),
                            shortcutsSwapped = obj.optBoolean("shortcutsSwapped", false),
                            shortcutScale = obj.optDouble("shortcutScale", 1.0).toFloat(),
                            showStatusWidgets = obj.optBoolean("widgets", true),
                            widgetStripVariant = LockWidgetStripVariant.fromKey(obj.optString("widgetVariant", LockWidgetStripVariant.BATTERY_AND_GREETING.key)),
                            greetingLabel = obj.optString("greeting").ifBlank { "hello" }
                        ).clampedSplitClock()
                    )
                }
            }
            if (parsed.isEmpty()) LockScreenCollectionPreset.defaultCollections() else parsed
        } catch (_: Exception) {
            LockScreenCollectionPreset.defaultCollections()
        }
    }

    private fun readDepthWallpaperConfig(): DepthWallpaperConfig {
        return DepthWallpaperConfig(
            mode = DepthLayerMode.fromKey(prefs.getString(KEY_DEPTH_LAYER_MODE, DepthLayerMode.THREE_LAYER.key)),
            subjectUri = prefs.getString(KEY_DEPTH_SUBJECT_URI, null),
            subjectScale = prefs.getFloat(KEY_DEPTH_SUBJECT_SCALE, 1.0f),
            subjectRotationDeg = prefs.getFloat(KEY_DEPTH_SUBJECT_ROTATION, 0f),
            subjectOffsetXFraction = prefs.getFloat(KEY_DEPTH_SUBJECT_OFFSET_X, 0f),
            subjectOffsetYFraction = prefs.getFloat(KEY_DEPTH_SUBJECT_OFFSET_Y, 0f),
            allowNotificationOverlapClock = prefs.getBoolean(KEY_DEPTH_ALLOW_NOTIF_OVERLAP, true),
            upperCustomizationBudgetFraction = prefs.getFloat(
                KEY_DEPTH_UPPER_BUDGET,
                DepthWallpaperConfig.MAX_UPPER_CUSTOMIZATION_BUDGET
            )
        ).clamped()
    }

    private fun writeDepthWallpaperConfig(config: DepthWallpaperConfig) {
        val safe = config.clamped()
        val edit = prefs.edit()
            .putString(KEY_DEPTH_LAYER_MODE, safe.mode.key)
            .putFloat(KEY_DEPTH_SUBJECT_SCALE, safe.subjectScale)
            .putFloat(KEY_DEPTH_SUBJECT_ROTATION, safe.subjectRotationDeg)
            .putFloat(KEY_DEPTH_SUBJECT_OFFSET_X, safe.subjectOffsetXFraction)
            .putFloat(KEY_DEPTH_SUBJECT_OFFSET_Y, safe.subjectOffsetYFraction)
            .putBoolean(KEY_DEPTH_ALLOW_NOTIF_OVERLAP, safe.allowNotificationOverlapClock)
            .putFloat(KEY_DEPTH_UPPER_BUDGET, safe.upperCustomizationBudgetFraction)
        if (safe.subjectUri.isNullOrBlank()) {
            edit.remove(KEY_DEPTH_SUBJECT_URI)
        } else {
            edit.putString(KEY_DEPTH_SUBJECT_URI, safe.subjectUri)
        }
        edit.apply()
    }

    private fun writeLockCollections(list: List<LockScreenCollectionPreset>) {
        val arr = JSONArray()
        list.forEach { rawPreset ->
            val p = rawPreset.clampedSplitClock()
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("wallpaper", p.wallpaperPreset.key)
                    put("font", p.clockFont.key)
                    put("style", p.clockStyle.key)
                    put("color", p.clockColor)
                    put("opacity", p.clockOpacity.toDouble())
                    put("scale", p.clockScale.toDouble())
                    put("heightStretch", p.clockHeightStretch.toDouble())
                    put("tonePreset", p.clockTonePreset.key)
                    put("outlineEnabled", p.clockOutlineEnabled)
                    put("offsetY", p.clockOffsetYFraction.toDouble())
                    put("hourScale", p.hourScale.toDouble())
                    put("minuteScale", p.minuteScale.toDouble())
                    put("hourOffX", p.hourOffsetXFraction.toDouble())
                    put("hourOffY", p.hourOffsetYFraction.toDouble())
                    put("minOffX", p.minuteOffsetXFraction.toDouble())
                    put("minOffY", p.minuteOffsetYFraction.toDouble())
                    put("flashlight", p.showFlashlight)
                    put("camera", p.showCamera)
                    put("shortcutsSwapped", p.shortcutsSwapped)
                    put("shortcutScale", p.shortcutScale.toDouble())
                    put("widgets", p.showStatusWidgets)
                    put("widgetVariant", p.widgetStripVariant.key)
                    put("greeting", p.greetingLabel)
                }
            )
        }
        prefs.edit().putString(KEY_LOCK_COLLECTIONS, arr.toString()).apply()
    }

    private fun readDynamicIslandConfig(): DynamicIslandConfig {
        return DynamicIslandConfig(
            enabled = prefs.getBoolean(KEY_DI_ENABLED, true),
            offsetXDp = prefs.getInt(KEY_DI_OFFSET_X, 0).coerceIn(-80, 80),
            offsetYDp = prefs.getInt(KEY_DI_OFFSET_Y, 0).coerceIn(-16, 40),
            triggerMusic = prefs.getBoolean(KEY_DI_TRIGGER_MUSIC, true),
            triggerConnectivity = prefs.getBoolean(KEY_DI_TRIGGER_CONNECTIVITY, true),
            triggerTorchDnd = prefs.getBoolean(KEY_DI_TRIGGER_TORCH_DND, true),
            triggerBattery = prefs.getBoolean(KEY_DI_TRIGGER_BATTERY, true),
            triggerLiveActivities = prefs.getBoolean(KEY_DI_TRIGGER_LIVE_ACTIVITIES, true),
            tapToExpand = prefs.getBoolean(KEY_DI_TAP_TO_EXPAND, true),
            showIdleCutoutPill = prefs.getBoolean(KEY_DI_SHOW_IDLE_PILL, true)
        )
    }

    private fun writeDynamicIslandConfig(config: DynamicIslandConfig) {
        prefs.edit()
            .putBoolean(KEY_DI_ENABLED, config.enabled)
            .putInt(KEY_DI_OFFSET_X, config.offsetXDp.coerceIn(-80, 80))
            .putInt(KEY_DI_OFFSET_Y, config.offsetYDp.coerceIn(-16, 40))
            .putBoolean(KEY_DI_TRIGGER_MUSIC, config.triggerMusic)
            .putBoolean(KEY_DI_TRIGGER_CONNECTIVITY, config.triggerConnectivity)
            .putBoolean(KEY_DI_TRIGGER_TORCH_DND, config.triggerTorchDnd)
            .putBoolean(KEY_DI_TRIGGER_BATTERY, config.triggerBattery)
            .putBoolean(KEY_DI_TRIGGER_LIVE_ACTIVITIES, config.triggerLiveActivities)
            .putBoolean(KEY_DI_TAP_TO_EXPAND, config.tapToExpand)
            .putBoolean(KEY_DI_SHOW_IDLE_PILL, config.showIdleCutoutPill)
            .apply()
    }

    private fun writeRecentsConfig(config: RecentsConfig) {
        val safe = config.sanitized()
        val blurredArr = JSONArray().apply {
            safe.blurredPackages.forEach { put(it) }
        }
        val allowedArr = JSONArray().apply {
            safe.captureAllowedPackages.forEach { put(it) }
        }
        prefs.edit()
            .putString(KEY_RECENTS_LAYOUT_MODE, safe.layoutMode.key)
            .putBoolean(KEY_RECENTS_SHOW_MEMORY, safe.showMemoryStatus)
            .putBoolean(KEY_RECENTS_BLUR_PREVIEWS, safe.previewMode == RecentsPreviewMode.ALL_BLURRED)
            .putString(KEY_RECENTS_PREVIEW_MODE, safe.previewMode.key)
            .putString(KEY_RECENTS_BLURRED_PACKAGES, blurredArr.toString())
            .putBoolean(KEY_RECENTS_COEXIST_OVERLAY, safe.coexistenceOverlayEnabled)
            .putString(KEY_RECENTS_NAV_MODE, safe.navMode.key)
            .putInt(KEY_RECENTS_REAL_LIMIT, safe.realThumbnailLimit)
            .putString(KEY_RECENTS_ANIM_SPEED, safe.animationSpeed.key)
            .putString(KEY_RECENTS_CAPTURE_ALLOWED_PACKAGES, allowedArr.toString())
            .putInt(KEY_RECENTS_GESTURE_OFFSET_DP, safe.gestureLineOffsetBottomDp)
            .apply()
    }

    private fun readRecentApps(): List<RecentAppEntry> {
        val raw = prefs.getString(KEY_RECENT_APPS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val pkg = obj.optString("pkg")
                    if (pkg.isBlank()) continue
                    add(
                        RecentAppEntry(
                            packageName = pkg,
                            activityName = obj.optString("activity"),
                            label = obj.optString("label").ifBlank { pkg },
                            lastUsedAtMs = obj.optLong("ts", 0L),
                            miniAppTypeKey = obj.optString("miniType").takeIf { it.isNotBlank() },
                            initialUrl = obj.optString("url").takeIf { it.isNotBlank() },
                            launchModeTag = obj.optString("mode", RecentAppEntry.MODE_FULLSCREEN),
                            previewSubtitle = obj.optString("sub")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeRecentApps(items: List<RecentAppEntry>) {
        val arr = JSONArray()
        items.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("pkg", entry.packageName)
                    put("activity", entry.activityName)
                    put("label", entry.label)
                    put("ts", entry.lastUsedAtMs)
                    if (!entry.miniAppTypeKey.isNullOrBlank()) put("miniType", entry.miniAppTypeKey)
                    if (!entry.initialUrl.isNullOrBlank()) put("url", entry.initialUrl)
                    put("mode", entry.launchModeTag)
                    put("sub", entry.previewSubtitle)
                }
            )
        }
        prefs.edit().putString(KEY_RECENT_APPS, arr.toString()).apply()
    }

    private fun readGlassTheme(): GlassThemeConfig {
        if (!prefs.getBoolean(KEY_MIGRATED_BLACK_3D_V1, false)) {
            prefs.edit()
                .putString(KEY_GLOBAL_ICON_STYLE, IconStylePreset.BLACK_3D.key)
                .putBoolean(KEY_MIGRATED_BLACK_3D_V1, true)
                .apply()
        }
        return GlassThemeConfig(
            panelOpacity = prefs.getFloat(KEY_PANEL_OPACITY, 0.16f),
            panelTintColor = prefs.getInt(KEY_PANEL_TINT, 0xFFFFFFFF.toInt()),
            panelGlowIntensity = prefs.getFloat(KEY_PANEL_GLOW, 0.72f),
            panelBlurRadius = prefs.getFloat(KEY_PANEL_BLUR, 28f),
            sliderStyle = SliderStylePreset.fromKey(prefs.getString(KEY_SLIDER_STYLE, null)),
            showSliderTicks = prefs.getBoolean(KEY_SHOW_TICKS, true),
            showSliderReadout = prefs.getBoolean(KEY_SHOW_READOUT, true),
            globalIconStyle = IconStylePreset.fromKey(prefs.getString(KEY_GLOBAL_ICON_STYLE, IconStylePreset.BLACK_3D.key)),
            iconGlowIntensity = prefs.getFloat(KEY_ICON_GLOW, 0.65f),
            iconSpecularGloss = prefs.getFloat(KEY_ICON_SPECULAR, 0.80f)
        )
    }

    private fun readLayoutConfig(): LauncherLayoutConfig {
        return LauncherLayoutConfig(
            gridColumns = prefs.getInt(KEY_GRID_COLUMNS, 4),
            gridRows = prefs.getInt(KEY_GRID_ROWS, 5),
            showDock = prefs.getBoolean(KEY_SHOW_DOCK, true),
            showIconLabels = prefs.getBoolean(KEY_SHOW_LABELS, true),
            iconSizeDp = prefs.getInt(KEY_ICON_SIZE_DP, 60),
            swipeDownAction = GestureAction.fromKey(prefs.getString(KEY_SWIPE_DOWN_ACTION, GestureAction.CONTROL_PANEL.key)),
            doubleTapAction = GestureAction.fromKey(prefs.getString(KEY_DOUBLE_TAP_ACTION, GestureAction.CONTROL_PANEL.key)),
            showEdgeHandle = prefs.getBoolean(KEY_SHOW_EDGE_HANDLE, true),
            wallpaperParallaxEnabled = prefs.getBoolean(KEY_WALLPAPER_PARALLAX_ENABLED, true),
            wallpaperParallaxIntensity = prefs.getFloat(KEY_WALLPAPER_PARALLAX_INTENSITY, 0.78f).coerceIn(0f, 1f),
            clockSubjectDepthEnabled = prefs.getBoolean(KEY_CLOCK_SUBJECT_DEPTH_ENABLED, true),
            homeClockScale = prefs.getFloat(KEY_HOME_CLOCK_SCALE, 1.0f).coerceIn(0.72f, 1.55f),
            homeClockHeightScale = prefs.getFloat(KEY_HOME_CLOCK_HEIGHT_SCALE, 1.0f).coerceIn(0.65f, 1.85f),
            homeClockOffsetX = prefs.getFloat(KEY_HOME_CLOCK_OFFSET_X, 0f).coerceIn(-400f, 400f),
            homeClockOffsetY = prefs.getFloat(KEY_HOME_CLOCK_OFFSET_Y, 0f).coerceIn(-300f, 900f),
            showHomeClockWidget = prefs.getBoolean(KEY_SHOW_HOME_CLOCK_WIDGET, true),
            showHomeWidgets = prefs.getBoolean(KEY_SHOW_HOME_WIDGETS, true)
        )
    }

    private fun readControlTiles(): List<ControlTileConfig> {
        val raw = prefs.getString(KEY_CONTROL_TILES, null) ?: return defaultControlTiles()
        return try {
            val array = JSONArray(raw)
            val parsed = mutableListOf<ControlTileConfig>()
            val seenTypes = mutableSetOf<ControlTileType>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val type = ControlTileType.fromKey(obj.optString("key")) ?: continue
                if (seenTypes.add(type)) {
                    parsed.add(
                        ControlTileConfig(
                            type = type,
                            enabled = obj.optBoolean("enabled", type.defaultEnabled),
                            order = obj.optInt("order", i)
                        )
                    )
                }
            }
            ControlTileType.entries.forEach { type ->
                if (seenTypes.add(type)) {
                    parsed.add(ControlTileConfig(type, type.defaultEnabled, parsed.size))
                }
            }
            parsed.sortedBy { it.order }
        } catch (_: Exception) {
            defaultControlTiles()
        }
    }

    private fun defaultControlTiles(): List<ControlTileConfig> {
        return ControlTileType.entries.mapIndexed { index, type ->
            ControlTileConfig(type = type, enabled = type.defaultEnabled, order = index)
        }
    }

    private fun readControlModules(): List<ControlPanelModuleConfig> {
        val raw = prefs.getString(KEY_CONTROL_MODULES, null) ?: return defaultControlModules()
        return try {
            val array = JSONArray(raw)
            val parsed = mutableListOf<ControlPanelModuleConfig>()
            val seen = mutableSetOf<ControlModuleType>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val type = ControlModuleType.fromKey(obj.optString("key")) ?: continue
                if (seen.add(type)) {
                    val orient = if (type == ControlModuleType.BRIGHTNESS_SLIDER || type == ControlModuleType.VOLUME_SLIDER) {
                        SliderOrientation.fromKey(if (obj.has("orient") && !obj.isNull("orient")) obj.optString("orient") else null)
                    } else {
                        null
                    }
                    parsed.add(
                        ControlPanelModuleConfig(
                            type = type,
                            enabled = obj.optBoolean("enabled", type.defaultEnabled),
                            order = obj.optInt("order", i),
                            spanCols = obj.optInt("span", type.defaultSpanCols).coerceIn(1, 4),
                            sizeTier = obj.optInt("size", type.defaultSizeTier).coerceIn(0, 2),
                            gridRow = obj.optInt("row", -1),
                            gridCol = obj.optInt("col", -1),
                            sliderOrientation = orient
                        )
                    )
                }
            }
            ControlModuleType.entries.forEach { type ->
                if (seen.add(type)) {
                    parsed.add(
                        ControlPanelModuleConfig(
                            type = type,
                            enabled = type.defaultEnabled,
                            order = parsed.size,
                            spanCols = type.defaultSpanCols,
                            sizeTier = type.defaultSizeTier
                        )
                    )
                }
            }
            parsed.sortedBy { it.order }
        } catch (_: Exception) {
            defaultControlModules()
        }
    }

    private fun defaultControlModules(): List<ControlPanelModuleConfig> {
        return ControlModuleType.entries.mapIndexed { index, type ->
            ControlPanelModuleConfig(
                type = type,
                enabled = type.defaultEnabled,
                order = index,
                spanCols = type.defaultSpanCols,
                sizeTier = type.defaultSizeTier
            )
        }
    }

    private fun readPackageList(key: String): List<String> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i)
                    if (pkg.isNotBlank()) add(pkg)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writePackageList(key: String, list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun readPerAppConfigs(): Map<String, PerAppIconConfig> {
        val raw = prefs.getString(KEY_PER_APP_CONFIGS, null) ?: return emptyMap()
        return try {
            val arr = JSONArray(raw)
            val result = mutableMapOf<String, PerAppIconConfig>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val pkg = obj.optString("pkg")
                if (pkg.isBlank()) continue
                val styleKey = if (obj.has("style") && !obj.isNull("style")) obj.optString("style") else null
                val tint = if (obj.has("tint") && !obj.isNull("tint")) obj.getInt("tint") else null
                val scale = obj.optDouble("scale", 0.64).toFloat()
                result[pkg] = PerAppIconConfig(
                    packageName = pkg,
                    styleOverride = styleKey?.let { IconStylePreset.fromKey(it) },
                    tintColorOverride = tint,
                    iconScale = scale
                )
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun writePerAppConfigs(map: Map<String, PerAppIconConfig>) {
        val arr = JSONArray()
        map.values.forEach { cfg ->
            arr.put(
                JSONObject().apply {
                    put("pkg", cfg.packageName)
                    if (cfg.styleOverride != null) put("style", cfg.styleOverride.key)
                    if (cfg.tintColorOverride != null) put("tint", cfg.tintColorOverride)
                    put("scale", cfg.iconScale.toDouble())
                }
            )
        }
        prefs.edit().putString(KEY_PER_APP_CONFIGS, arr.toString()).apply()
    }

    private fun readWallpaperPreset(): WallpaperPreset {
        return WallpaperPreset.fromKey(prefs.getString(KEY_WALLPAPER_PRESET, WallpaperPreset.BLUE_SILK_WAVE.key))
    }

    private fun readGeneratedWallpaperHistory(): List<GeneratedWallpaperItem> {
        val raw = prefs.getString(KEY_AI_WALLPAPER_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("id")
                    val bg = obj.optString("bg")
                    val fg = obj.optString("fg")
                    if (id.isNotBlank() && bg.isNotBlank() && fg.isNotBlank()) {
                        add(
                            GeneratedWallpaperItem(
                                id = id,
                                prompt = obj.optString("prompt"),
                                styleTag = obj.optString("style"),
                                backgroundPath = bg,
                                foregroundPath = fg,
                                createdAtMs = obj.optLong("created", 0L)
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeGeneratedWallpaperHistory(items: List<GeneratedWallpaperItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("prompt", item.prompt)
                    put("style", item.styleTag)
                    put("bg", item.backgroundPath)
                    put("fg", item.foregroundPath)
                    put("created", item.createdAtMs)
                }
            )
        }
        prefs.edit().putString(KEY_AI_WALLPAPER_HISTORY, arr.toString()).apply()
    }

    private fun readPopupConfig(): PopupWindowConfig {
        val defaultMode = LaunchMode.fromKey(prefs.getString(KEY_POPUP_DEFAULT_LAUNCH_MODE, LaunchMode.FULLSCREEN.key))
        val sizePreset = PopupSizePreset.fromKey(prefs.getString(KEY_POPUP_SIZE_PRESET, PopupSizePreset.MEDIUM.key))
        val anchorCorner = PopupAnchorCorner.fromKey(prefs.getString(KEY_POPUP_ANCHOR_CORNER, PopupAnchorCorner.CENTER.key))
        val guardMode = HeavyAppProtectionMode.fromKey(prefs.getString(KEY_HEAVY_GUARD_MODE, HeavyAppProtectionMode.AUTO_WARN.key))
        val fallbackPolicy = PopupFallbackPolicy.fromKey(
            prefs.getString(KEY_POPUP_FALLBACK_POLICY, PopupFallbackPolicy.ADJACENT_SPLIT_THEN_QUICK_VIEW.key)
        )
        val heavyPkgs = readPackageList(KEY_CUSTOM_HEAVY_PACKAGES).toSet()
        val policiesRaw = prefs.getString(KEY_PER_APP_POPUP_POLICIES, null)
        val policies = mutableMapOf<String, PerAppPopupPolicy>()
        if (!policiesRaw.isNullOrBlank()) {
            try {
                val obj = JSONObject(policiesRaw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val pkg = keys.next()
                    val policy = PerAppPopupPolicy.fromKey(obj.optString(pkg))
                    if (policy != PerAppPopupPolicy.AUTO) {
                        policies[pkg] = policy
                    }
                }
            } catch (_: Exception) {
            }
        }
        return PopupWindowConfig(
            defaultLaunchMode = defaultMode,
            defaultSizePreset = sizePreset,
            defaultAnchorCorner = anchorCorner,
            heavyAppProtectionMode = guardMode,
            fallbackPolicy = fallbackPolicy,
            customHeavyPackages = heavyPkgs,
            perAppPolicies = policies
        )
    }

    private fun writePopupConfig(config: PopupWindowConfig) {
        val heavyArr = JSONArray().apply {
            config.customHeavyPackages.forEach { put(it) }
        }
        val policiesObj = JSONObject().apply {
            config.perAppPolicies.forEach { (pkg, policy) ->
                if (policy != PerAppPopupPolicy.AUTO) {
                    put(pkg, policy.key)
                }
            }
        }
        prefs.edit()
            .putString(KEY_POPUP_DEFAULT_LAUNCH_MODE, config.defaultLaunchMode.key)
            .putString(KEY_POPUP_SIZE_PRESET, config.defaultSizePreset.key)
            .putString(KEY_POPUP_ANCHOR_CORNER, config.defaultAnchorCorner.key)
            .putString(KEY_HEAVY_GUARD_MODE, config.heavyAppProtectionMode.key)
            .putString(KEY_POPUP_FALLBACK_POLICY, config.fallbackPolicy.key)
            .putString(KEY_CUSTOM_HEAVY_PACKAGES, heavyArr.toString())
            .putString(KEY_PER_APP_POPUP_POLICIES, policiesObj.toString())
            .apply()
    }

    private fun readAppWidgetConfigs(): Map<String, AppWidgetTileConfig> {
        val raw = prefs.getString(KEY_APP_WIDGET_CONFIGS, null) ?: return emptyMap()
        return try {
            val arr = JSONArray(raw)
            val result = mutableMapOf<String, AppWidgetTileConfig>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val pkg = obj.optString("pkg")
                if (pkg.isBlank()) continue
                val size = AppWidgetSizePreset.fromKey(obj.optString("size"))
                val slotsArr = obj.optJSONArray("slots")
                val slots = List(size.slotCount) { idx ->
                    val rawVal = if (slotsArr != null && idx < slotsArr.length() && !slotsArr.isNull(idx)) {
                        slotsArr.optString(idx).takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                    rawVal
                }
                if (size != AppWidgetSizePreset.SIZE_1X1) {
                    result[pkg] = AppWidgetTileConfig(pkg, size, slots)
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun writeAppWidgetConfigs(map: Map<String, AppWidgetTileConfig>) {
        val arr = JSONArray()
        map.values.forEach { cfg ->
            if (cfg.sizePreset != AppWidgetSizePreset.SIZE_1X1) {
                arr.put(
                    JSONObject().apply {
                        put("pkg", cfg.packageName)
                        put("size", cfg.sizePreset.key)
                        put(
                            "slots",
                            JSONArray().apply {
                                cfg.slotActionIds.forEach { slot -> put(slot ?: JSONObject.NULL) }
                            }
                        )
                    }
                )
            }
        }
        prefs.edit().putString(KEY_APP_WIDGET_CONFIGS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "glass_home_prefs"
        private const val KEY_INITIALIZED_HOME = "initialized_home"
        private const val KEY_PANEL_OPACITY = "panel_opacity"
        private const val KEY_PANEL_TINT = "panel_tint"
        private const val KEY_PANEL_GLOW = "panel_glow"
        private const val KEY_PANEL_BLUR = "panel_blur"
        private const val KEY_SLIDER_STYLE = "slider_style"
        private const val KEY_SHOW_TICKS = "show_ticks"
        private const val KEY_SHOW_READOUT = "show_readout"
        private const val KEY_GLOBAL_ICON_STYLE = "global_icon_style"
        private const val KEY_ICON_GLOW = "icon_glow"
        private const val KEY_ICON_SPECULAR = "icon_specular"
        private const val KEY_GRID_COLUMNS = "grid_columns"
        private const val KEY_GRID_ROWS = "grid_rows"
        private const val KEY_SHOW_DOCK = "show_dock"
        private const val KEY_SHOW_LABELS = "show_labels"
        private const val KEY_ICON_SIZE_DP = "icon_size_dp"
        private const val KEY_SWIPE_DOWN_ACTION = "swipe_down_action"
        private const val KEY_DOUBLE_TAP_ACTION = "double_tap_action"
        private const val KEY_SHOW_EDGE_HANDLE = "show_edge_handle"
        private const val KEY_CONTROL_TILES = "control_tiles_v2"
        private const val KEY_CONTROL_MODULES = "control_modules_v2"
        private const val KEY_HOME_PACKAGES = "home_packages"
        private const val KEY_HOME_EXTRA_PAGES = "home_extra_pages"
        private const val PAGE_SEPARATOR = "\u001E"
        const val MAX_EXTRA_HOME_PAGES = 6
        private const val KEY_DOCK_PACKAGES = "dock_packages"
        private const val KEY_PER_APP_CONFIGS = "per_app_configs"
        private const val KEY_WALLPAPER_PRESET = "wallpaper_preset"
        private const val KEY_CUSTOM_WALLPAPER_URI = "custom_wallpaper_uri"
        private const val KEY_POPUP_DEFAULT_LAUNCH_MODE = "popup_default_launch_mode"
        private const val KEY_POPUP_SIZE_PRESET = "popup_size_preset"
        private const val KEY_POPUP_ANCHOR_CORNER = "popup_anchor_corner"
        private const val KEY_HEAVY_GUARD_MODE = "heavy_guard_mode"
        private const val KEY_POPUP_FALLBACK_POLICY = "popup_fallback_policy"
        private const val KEY_CUSTOM_HEAVY_PACKAGES = "custom_heavy_packages"
        private const val KEY_PER_APP_POPUP_POLICIES = "per_app_popup_policies"
        private const val KEY_QUICK_NOTE_TITLE = "quick_note_title"
        private const val KEY_QUICK_NOTE_BODY = "quick_note_body"
        private const val KEY_SEEDED_MINI_APPS = "seeded_mini_apps_v2"
        private const val KEY_MIGRATED_BLACK_3D_V1 = "migrated_black_3d_v1"
        private const val KEY_RESTORED_ESSENTIALS_V3 = "restored_essentials_v3"
        private const val KEY_WALLPAPER_PARALLAX_ENABLED = "wallpaper_parallax_enabled"
        private const val KEY_WALLPAPER_PARALLAX_INTENSITY = "wallpaper_parallax_intensity"
        private const val KEY_CLOCK_SUBJECT_DEPTH_ENABLED = "clock_subject_depth_enabled"
        private const val KEY_ACTIVE_AI_WALLPAPER_ID = "active_ai_wallpaper_id"
        private const val KEY_AI_WALLPAPER_HISTORY = "ai_wallpaper_history_v1"
        private const val KEY_BATTERY_SAVER_MODE = "battery_saver_mode"
        private const val KEY_SCREEN_TIMEOUT_MS = "screen_timeout_ms"
        private const val KEY_HOTSPOT_SSID = "hotspot_custom_ssid"
        private const val KEY_HOTSPOT_PASS = "hotspot_custom_pass"
        const val KEY_STATE_WIFI = "cp_state_wifi"
        const val KEY_STATE_MOBILE_DATA = "cp_state_mobile_data"
        const val KEY_STATE_DATA_SAVER = "cp_state_data_saver"
        const val KEY_STATE_HOTSPOT = "cp_state_hotspot"
        const val KEY_STATE_AIRPLANE = "cp_state_airplane"
        const val KEY_STATE_LOCATION = "cp_state_location"
        const val KEY_STATE_DARK_MODE = "cp_state_dark_mode"
        const val KEY_STATE_BT_OVERRIDE = "cp_state_bluetooth"
        const val KEY_STATE_QUICK_SHARE = "cp_state_quick_share"
        const val KEY_STATE_PRIVACY_DISPLAY = "cp_state_privacy_display"
        const val KEY_CONNECTED_WIFI_SSID = "cp_connected_wifi_ssid"
        const val KEY_CONNECTED_BT_DEVICE = "cp_connected_bt_device"
        const val KEY_STATE_AUTO_BRIGHTNESS = "cp_state_auto_brightness"
        const val KEY_LAST_NON_ZERO_VOLUME = "cp_last_non_zero_volume"
        const val KEY_LAST_MANUAL_BRIGHTNESS = "cp_last_manual_brightness"
        private const val KEY_CP_BAR_ENABLED = "cp_bar_enabled"
        private const val KEY_CP_BAR_PLACEMENT = "cp_bar_placement"
        private const val KEY_CP_BAR_THICKNESS_DP = "cp_bar_thickness_dp"
        private const val KEY_CP_BAR_LENGTH_PCT = "cp_bar_length_pct"
        private const val KEY_CP_BAR_OPACITY_PCT = "cp_bar_opacity_pct"
        private const val KEY_CP_BAR_OPEN_ON_LOCK_SCREEN = "cp_bar_open_on_lock_screen"
        private const val KEY_CP_BAR_SHOW_STATUS_BAR = "cp_bar_show_status_bar"
        private const val KEY_CP_BAR_LOCK_NOTIFICATIONS = "cp_bar_lock_notifications"
        private const val KEY_CP_BAR_NOTIF_STYLE = "cp_bar_notif_style"
        private const val KEY_RECENTS_LAYOUT_MODE = "recents_layout_mode"
        private const val KEY_RECENTS_SHOW_MEMORY = "recents_show_memory"
        private const val KEY_RECENTS_BLUR_PREVIEWS = "recents_blur_previews"
        private const val KEY_RECENTS_PREVIEW_MODE = "recents_preview_mode"
        private const val KEY_RECENTS_BLURRED_PACKAGES = "recents_blurred_packages"
        private const val KEY_RECENTS_COEXIST_OVERLAY = "recents_coexist_overlay_v1"
        private const val KEY_RECENTS_NAV_MODE = "recents_nav_mode_v1"
        private const val KEY_RECENTS_REAL_LIMIT = "recents_real_thumbnail_limit_v1"
        private const val KEY_RECENTS_ANIM_SPEED = "recents_anim_speed_v1"
        private const val KEY_RECENTS_CAPTURE_ALLOWED_PACKAGES = "recents_capture_allowed_pkgs_v1"
        private const val KEY_RECENTS_GESTURE_OFFSET_DP = "recents_gesture_offset_dp_v1"
        private const val KEY_RECENT_APPS = "recent_apps_history_v1"
        private const val KEY_FINGERPRINT_ENABLED = "fp_enabled_v1"
        private const val KEY_FINGERPRINT_PRESET = "fp_preset_v1"
        private const val KEY_LOCK_ON_LAUNCH = "lock_on_launch_v1"
        private const val KEY_WEATHER_CITY = "weather_city_v1"
        private const val KEY_WEATHER_TEMP_C = "weather_temp_c_v1"
        private const val KEY_WEATHER_CONDITION = "weather_condition_v1"
        private const val KEY_WEATHER_HIGH_C = "weather_high_c_v1"
        private const val KEY_WEATHER_LOW_C = "weather_low_c_v1"
        private const val KEY_FP_PLACEMENT_PRESET = "fp_placement_preset_v1"
        private const val KEY_FP_PLACEMENT_X = "fp_placement_norm_x_v1"
        private const val KEY_FP_PLACEMENT_Y = "fp_placement_norm_y_v1"
        private const val KEY_EDIT_LOCK_SCREEN_ENABLED = "edit_lock_screen_enabled_v1"
        private const val KEY_USE_SYSTEM_BIOMETRIC = "use_system_biometric_prompt_v1"
        private const val KEY_LOCK_COLLECTIONS = "lock_screen_collections_v1"
        private const val KEY_ACTIVE_LOCK_PRESET_ID = "lock_screen_active_preset_id_v1"
        private const val KEY_DI_ENABLED = "di_enabled_v1"
        private const val KEY_DI_OFFSET_X = "di_offset_x_v1"
        private const val KEY_DI_OFFSET_Y = "di_offset_y_v1"
        private const val KEY_DI_TRIGGER_MUSIC = "di_trigger_music_v1"
        private const val KEY_DI_TRIGGER_CONNECTIVITY = "di_trigger_conn_v1"
        private const val KEY_DI_TRIGGER_TORCH_DND = "di_trigger_torch_dnd_v1"
        private const val KEY_DI_TRIGGER_BATTERY = "di_trigger_battery_v1"
        private const val KEY_DI_TRIGGER_LIVE_ACTIVITIES = "di_trigger_live_v1"
        private const val KEY_DI_TAP_TO_EXPAND = "di_tap_to_expand_v1"
        private const val KEY_DI_SHOW_IDLE_PILL = "di_show_idle_pill_v1"
        private const val KEY_HOME_CLOCK_SCALE = "home_clock_scale_v1"
        private const val KEY_HOME_CLOCK_HEIGHT_SCALE = "home_clock_height_scale_v1"
        private const val KEY_HOME_CLOCK_OFFSET_X = "home_clock_offset_x_v1"
        private const val KEY_HOME_CLOCK_OFFSET_Y = "home_clock_offset_y_v1"
        private const val KEY_SHOW_HOME_CLOCK_WIDGET = "show_home_clock_widget_v1"
        private const val KEY_SHOW_HOME_WIDGETS = "show_home_widgets_v1"
        private const val KEY_HIDDEN_PACKAGES = "hidden_packages_v1"
        private const val KEY_LOCKED_PACKAGES = "locked_packages_v1"
        private const val KEY_APP_WIDGET_CONFIGS = "app_widget_configs_v1"
        private const val KEY_PLACED_APP_WIDGETS = "placed_app_widgets_v1"
        private const val KEY_DEPTH_LAYER_MODE = "depth_layer_mode_v1"
        private const val KEY_DEPTH_SUBJECT_URI = "depth_subject_uri_v1"
        private const val KEY_DEPTH_SUBJECT_SCALE = "depth_subject_scale_v1"
        private const val KEY_DEPTH_SUBJECT_ROTATION = "depth_subject_rotation_v1"
        private const val KEY_DEPTH_SUBJECT_OFFSET_X = "depth_subject_offset_x_v1"
        private const val KEY_DEPTH_SUBJECT_OFFSET_Y = "depth_subject_offset_y_v1"
        private const val KEY_DEPTH_ALLOW_NOTIF_OVERLAP = "depth_allow_notif_overlap_v1"
        private const val KEY_DEPTH_UPPER_BUDGET = "depth_upper_budget_v1"
        private const val MAX_RECENT_APPS = 20

        @Volatile
        private var instance: LauncherPreferences? = null

        fun getInstance(context: Context): LauncherPreferences {
            return instance ?: synchronized(this) {
                instance ?: LauncherPreferences(context).also { instance = it }
            }
        }
    }
}
