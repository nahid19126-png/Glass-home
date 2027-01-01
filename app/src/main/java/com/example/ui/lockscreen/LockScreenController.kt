package com.example.ui.lockscreen

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.CancellationSignal
import android.text.format.DateFormat
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import com.example.R
import com.example.ai.DepthWallpaperComposer
import com.example.data.AodRepository
import com.example.data.AutoDepthWallpaperRepository
import com.example.data.DynamicIslandEventBus
import com.example.data.GlassNotificationListenerService
import com.example.data.LauncherPreferences
import com.example.data.SystemControlRepository
import com.example.databinding.ViewLockScreenBinding
import com.example.model.AutoDepthProcessingState
import com.example.model.AutoDepthWallpaperState
import com.example.model.ClampedFingerprintPlacement
import com.example.model.ControlPanelBarConfig
import com.example.model.DepthLayerMode
import com.example.model.DepthWallpaperConfig
import com.example.model.DynamicIslandAlertKind
import com.example.model.FingerprintLockConfig
import com.example.model.GeneratedWallpaperItem
import com.example.model.GlassThemeConfig
import com.example.model.IconStylePreset
import com.example.model.LockClockFontPreset
import com.example.model.LockClockStyle
import com.example.model.LockClockToneMath
import com.example.model.LockClockTonePreset
import com.example.model.LockDepthGeometryMath
import com.example.model.LockFingerprintPlacementMath
import com.example.model.LockScreenCollectionPreset
import com.example.model.LockWidgetStripVariant
import com.example.model.NotificationDisplayStyle
import com.example.model.NotificationTimeFormatter
import com.example.model.WallpaperPreset
import com.example.ui.fingerprint.VirtualFingerprintView
import com.example.ui.glass.Black3dGlyphDrawableFactory
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import com.example.ui.glass.WallpaperParallaxController
import com.example.ui.glass.WallpaperRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Manages the Depth-Effect Lock Screen overlay:
 * - Blue Silk Glass Wave / Depth wallpaper layers strictly behind/in front of GlassmorphicDepthClockView
 * - Safe-zone clamped interactive VirtualFingerprintView + optional Android BiometricPrompt bridge
 * - Gated Lock Screen Editor (Collections Carousel + Customize Mode with '-' badges & Font/Color Sheet)
 * - Silky frosted reveal transition on unlock
 */
class LockScreenController(
    private val context: Context,
    private val binding: ViewLockScreenBinding,
    private val prefs: LauncherPreferences,
    private val systemControl: SystemControlRepository,
    private val coroutineScope: CoroutineScope,
    private val onUnlocked: () -> Unit,
    private val onCameraShortcutRequested: () -> Unit,
    private val onVisibilityChanged: (Boolean) -> Unit,
    private val onOpenNotificationCenterRequested: () -> Unit = {},
    private val onUnlockTransitionStarted: () -> Unit = {},
    private val onPickAutoDepthPhotoRequested: () -> Unit = {}
) {

    private enum class EditorMode {
        NONE,
        COLLECTIONS,
        CUSTOMIZE
    }

    private val timeFormat = SimpleDateFormat("h:mm", Locale.getDefault())
    private val secondsFormat = SimpleDateFormat("ss", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("EEE, d MMMM", Locale.getDefault())
    private val aodRepo: AodRepository by lazy { AodRepository.getInstance(context) }
    private val smoothUnlockInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private var locked = false
    private var editorMode = EditorMode.NONE
    private var currentTheme = GlassThemeConfig()
    private var currentFpConfig = prefs.fingerprintLockConfig.value
    private var currentBarConfig = prefs.controlPanelBarConfig.value
    private var activeCollection = prefs.getActiveLockCollection()
    private var allCollections = prefs.lockCollections.value
    private var draftCollection: LockScreenCollectionPreset? = null

    private var lastWallpaperPreset: WallpaperPreset = WallpaperPreset.SYSTEM_LIVE
    private var lastCustomWallpaperUri: String? = null
    private var lastActiveAiWallpaper: GeneratedWallpaperItem? = null

    private var swipeStartY = 0f
    private var activeBiometricSignal: CancellationSignal? = null
    private var lastClampedPlacement: ClampedFingerprintPlacement? = null
    private var isSyncingEditorSheet = false
    private var isSheetExpanded = false
    private var subjectDepthEnabled = true
    private var depthConfig: DepthWallpaperConfig = prefs.depthWallpaperConfig.value.clamped()
    private var lastStatusBarTopPx: Int = 0
    private var lastAppliedSubjectSource: String? = null
    private var cachedCustomSubjectBitmap: Bitmap? = null
    private var lastLoadedPresetWallpaper: WallpaperPreset? = null
    private var clockResizeStartX = 0f
    private var clockResizeStartY = 0f
    private var clockResizeStartScale = 1f
    private var swatchViews: List<Pair<Int, FrameLayout>> = emptyList()
    private val autoDepthRepo = AutoDepthWallpaperRepository.getInstance(context)
    private var currentAutoDepthState: AutoDepthWallpaperState = autoDepthRepo.livePreviewState.value
    private var lastAutoDepthWallpaperId: String? = null
    private var lastAutoDepthSubjectShown: Boolean? = null
    private var isSyncingAutoDepthSheet = false
    private val lockParallaxController = WallpaperParallaxController(
        context = context,
        farLayer = binding.lockWallpaperFar,
        midLayer = binding.lockWallpaperMid,
        foreLayer = binding.lockWallpaperFore
    )
    private var lockParallaxExternalPaused = false
    private var wallpaperUpperLuma: Float = 0.42f
    private var lastShortcutsSwappedApplied: Boolean = false

    private val carouselAdapter = LockCollectionCarouselAdapter { chosen ->
        prefs.setActiveLockCollectionId(chosen.id)
        syncCollections(prefs.lockCollections.value, chosen.id)
    }

    init {
        setupNotificationCardIcon()
        setupFingerprintInteractions()
        setupQuickActions()
        setupSafeZoneLayoutListener()
        setupEditorControls()
        setupFallbackSwipeAndLongPress()

        applyTheme(currentTheme)
        applyFingerprintConfig(currentFpConfig)
        applyNotificationBarConfig(currentBarConfig)
        updateDepthWallpaperConfig(depthConfig)
        applyCollectionVisuals(activeCollection)
        bindAutoDepthState(currentAutoDepthState)
        refreshClock()
        refreshFlashlightUi()
        syncLockParallaxState()
    }

    fun isLocked(): Boolean = locked

    fun isInEditMode(): Boolean = editorMode != EditorMode.NONE

    fun getLastClampedPlacement(): ClampedFingerprintPlacement? = lastClampedPlacement

    fun updateSystemInsets(statusBarTopPx: Int, navBarBottomPx: Int) {
        lastStatusBarTopPx = statusBarTopPx
        val density = context.resources.displayMetrics.density
        binding.lockCustomizeTopBar.updatePadding(
            top = statusBarTopPx + (8 * density).toInt()
        )
        // Strictly clear Cancel/Done top bar (48dp + 8dp + 6dp breathing room) so clock/date never clip
        binding.lockClockContainer.updatePadding(
            top = statusBarTopPx + (62 * density).toInt()
        )
        binding.lockForegroundUi.updatePadding(
            bottom = navBarBottomPx + (14 * density).toInt()
        )
        binding.lockBottomDockLayer.updatePadding(
            bottom = navBarBottomPx + (14 * density).toInt()
        )
        binding.lockFontColorSheet.updatePadding(
            bottom = navBarBottomPx + (22 * density).toInt()
        )
        binding.lockCollectionsOverlay.updatePadding(
            top = statusBarTopPx
        )
        binding.lockScreenRoot.post {
            applySubjectLayerTransform()
            syncClockEditOverlayPosition()
            positionFingerprintInSafeZone()
        }
    }

    fun showLockScreen(animated: Boolean = true) {
        if (locked && binding.lockScreenRoot.visibility == View.VISIBLE) return
        locked = true
        exitEditorMode(saveChanges = false)
        refreshClock()
        refreshBatteryWidget()
        refreshFlashlightUi()
        applyNotificationBarConfig(currentBarConfig)
        refreshLatestNotificationSummary()
        applyCollectionVisuals(activeCollection)
        binding.lockFingerprintScanner.resetState()
        binding.lockFingerprintHintText.setText(R.string.lock_fp_hold_hint)

        val root = binding.lockScreenRoot
        root.animate().cancel()
        binding.lockForegroundUi.animate().cancel()
        binding.lockBottomDockLayer.animate().cancel()
        binding.lockForegroundUi.translationY = 0f
        binding.lockForegroundUi.alpha = 1f
        binding.lockBottomDockLayer.translationY = 0f
        binding.lockBottomDockLayer.alpha = 1f
        root.visibility = View.VISIBLE
        if (animated) {
            root.alpha = 0f
            root.scaleX = 1.035f
            root.scaleY = 1.035f
            root.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(240L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            root.alpha = 1f
            root.scaleX = 1f
            root.scaleY = 1f
        }
        root.post {
            syncClockEditOverlayPosition()
            positionFingerprintInSafeZone()
            clampSheetMaxHeight()
        }
        syncLockParallaxState()
        onVisibilityChanged(true)
    }

    fun unlockToHome(animated: Boolean = true, afterUnlockAction: (() -> Unit)? = null) {
        if (!locked) {
            afterUnlockAction?.invoke()
            return
        }
        cancelActiveBiometricPrompt()
        exitEditorMode(saveChanges = false)
        locked = false

        val root = binding.lockScreenRoot
        root.animate().cancel()
        binding.lockForegroundUi.animate().cancel()
        binding.lockBottomDockLayer.animate().cancel()
        onUnlockTransitionStarted()

        if (animated) {
            root.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            binding.lockForegroundUi.animate()
                .translationY(-18f * context.resources.displayMetrics.density)
                .alpha(0f)
                .setDuration(220L)
                .setInterpolator(smoothUnlockInterpolator)
                .start()
            binding.lockBottomDockLayer.animate()
                .translationY(-12f * context.resources.displayMetrics.density)
                .alpha(0f)
                .setDuration(220L)
                .setInterpolator(smoothUnlockInterpolator)
                .start()
            root.animate()
                .alpha(0f)
                .scaleX(1.06f)
                .scaleY(1.06f)
                .setDuration(280L)
                .setInterpolator(smoothUnlockInterpolator)
                .withEndAction {
                    root.setLayerType(View.LAYER_TYPE_NONE, null)
                    if (!locked) {
                        root.visibility = View.GONE
                        root.alpha = 1f
                        root.scaleX = 1f
                        root.scaleY = 1f
                        binding.lockForegroundUi.translationY = 0f
                        binding.lockForegroundUi.alpha = 1f
                        binding.lockBottomDockLayer.translationY = 0f
                        binding.lockBottomDockLayer.alpha = 1f
                    }
                    onVisibilityChanged(false)
                    onUnlocked()
                    afterUnlockAction?.invoke()
                }
                .start()
        } else {
            root.visibility = View.GONE
            root.alpha = 1f
            root.scaleX = 1f
            root.scaleY = 1f
            binding.lockForegroundUi.translationY = 0f
            binding.lockForegroundUi.alpha = 1f
            binding.lockBottomDockLayer.translationY = 0f
            binding.lockBottomDockLayer.alpha = 1f
            onVisibilityChanged(false)
            onUnlocked()
            afterUnlockAction?.invoke()
        }
        syncLockParallaxState()
    }

    fun onHostResume() {
        syncLockParallaxState()
        if (locked && !lockParallaxExternalPaused && editorMode == EditorMode.NONE) {
            lockParallaxController.onHostResume()
        }
    }

    fun onHostPause() {
        lockParallaxController.onHostPause()
    }

    fun onHostDestroy() {
        try {
            cancelActiveBiometricPrompt()
            lockParallaxController.onHostPause()
            binding.lockScreenRoot.animate().cancel()
            binding.lockForegroundUi.animate().cancel()
            binding.lockBottomDockLayer.animate().cancel()
            binding.lockFontColorSheet.animate().cancel()
            binding.lockEditorScrim.animate().cancel()
        } catch (_: Throwable) {
        }
    }

    fun setParallaxPaused(paused: Boolean) {
        lockParallaxExternalPaused = paused
        syncLockParallaxState()
    }

    fun syncGravityParallaxFromSettings() {
        syncLockParallaxState()
        if (editorMode == EditorMode.CUSTOMIZE) {
            isSyncingEditorSheet = true
            binding.switchLockGravityParallax.isChecked = isGravityParallaxEnabled()
            isSyncingEditorSheet = false
        }
    }

    private fun isGravityParallaxEnabled(): Boolean =
        currentAutoDepthState.parallaxEnabled && prefs.layoutConfig.value.wallpaperParallaxEnabled

    private fun syncLockParallaxState() {
        val allowParallax = currentAutoDepthState.parallaxEnabled &&
            prefs.layoutConfig.value.wallpaperParallaxEnabled
        lockParallaxController.setConfig(
            enabled = allowParallax,
            intensity = prefs.layoutConfig.value.wallpaperParallaxIntensity
        )
        lockParallaxController.setPaused(!locked || lockParallaxExternalPaused || editorMode != EditorMode.NONE)
    }

    private fun clampSheetMaxHeight() {
        val rootH = binding.lockScreenRoot.height
        if (rootH <= 0) return
        val maxScrollH = (rootH * 0.42f).roundToInt().coerceAtLeast(220)
        val lp = binding.lockFontColorScroll.layoutParams ?: return
        if (lp.height != maxScrollH) {
            lp.height = maxScrollH
            binding.lockFontColorScroll.layoutParams = lp
        }
    }

    fun handleBackPressed(): Boolean {
        return when (editorMode) {
            EditorMode.CUSTOMIZE -> {
                exitEditorMode(saveChanges = false)
                true
            }
            EditorMode.COLLECTIONS -> {
                exitEditorMode(saveChanges = false)
                true
            }
            EditorMode.NONE -> false
        }
    }

    fun enterCollectionsEditor(): Boolean {
        if (!currentFpConfig.editLockScreenEnabled) {
            Toast.makeText(context, R.string.lock_edit_disabled_toast, Toast.LENGTH_SHORT).show()
            return false
        }
        editorMode = EditorMode.COLLECTIONS
        isSheetExpanded = false
        binding.lockCollectionsOverlay.visibility = View.VISIBLE
        binding.lockCustomizeTopBar.visibility = View.GONE
        binding.lockFontColorSheet.visibility = View.GONE
        binding.lockEditorScrim.visibility = View.GONE
        binding.lockEditCanvasControls.visibility = View.GONE
        updateCustomizeBadgesVisibility(false)
        applyEditorLayerIsolation()
        refreshCollectionsCarouselUi()
        onVisibilityChanged(true)
        return true
    }

    fun enterCustomizeEditor() {
        if (!currentFpConfig.editLockScreenEnabled) return
        val working = activeCollection.copy()
        draftCollection = working
        editorMode = EditorMode.CUSTOMIZE
        isSheetExpanded = true
        binding.lockCollectionsOverlay.visibility = View.GONE
        binding.lockCustomizeTopBar.visibility = View.VISIBLE
        binding.lockFontColorSheet.animate().cancel()
        binding.lockFontColorSheet.translationY = 0f
        binding.lockFontColorSheet.visibility = View.VISIBLE
        binding.lockEditorScrim.animate().cancel()
        binding.lockEditorScrim.alpha = 1f
        binding.lockEditorScrim.visibility = View.VISIBLE
        updateCustomizeBadgesVisibility(true)
        applyCollectionVisuals(working)
        syncFontColorSheetUi(working)
        syncAutoDepthSheetUi(autoDepthRepo.livePreviewState.value)
        syncAutoDepthProcessingUi(autoDepthRepo.processingState.value)
        applyEditorLayerIsolation()
        syncLockParallaxState()
        binding.lockScreenRoot.post {
            syncClockEditOverlayPosition()
            clampSheetMaxHeight()
        }
        onVisibilityChanged(true)
    }

    private fun setFontColorSheetExpanded(expanded: Boolean, animated: Boolean = true) {
        if (editorMode != EditorMode.CUSTOMIZE) return
        isSheetExpanded = expanded
        val sheet = binding.lockFontColorSheet
        val scrim = binding.lockEditorScrim
        sheet.animate().cancel()
        scrim.animate().cancel()

        if (expanded) {
            sheet.visibility = View.VISIBLE
            scrim.visibility = View.VISIBLE
            if (animated) {
                if (sheet.translationY <= 1f) {
                    sheet.translationY = sheet.height.takeIf { it > 0 }?.toFloat()
                        ?: (420f * context.resources.displayMetrics.density)
                }
                scrim.alpha = 0f
                sheet.animate()
                    .translationY(0f)
                    .setDuration(260L)
                    .setInterpolator(smoothUnlockInterpolator)
                    .start()
                scrim.animate()
                    .alpha(1f)
                    .setDuration(220L)
                    .start()
            } else {
                sheet.translationY = 0f
                scrim.alpha = 1f
            }
            applyEditorLayerIsolation()
        } else {
            val targetY = sheet.height.takeIf { it > 0 }?.toFloat()
                ?: (420f * context.resources.displayMetrics.density)
            if (animated) {
                sheet.animate()
                    .translationY(targetY)
                    .setDuration(240L)
                    .setInterpolator(DecelerateInterpolator())
                    .withEndAction {
                        if (!isSheetExpanded) {
                            sheet.visibility = View.GONE
                            sheet.translationY = 0f
                        }
                    }
                    .start()
                scrim.animate()
                    .alpha(0f)
                    .setDuration(200L)
                    .withEndAction {
                        if (!isSheetExpanded) {
                            scrim.visibility = View.GONE
                        }
                    }
                    .start()
            } else {
                sheet.visibility = View.GONE
                sheet.translationY = 0f
                scrim.visibility = View.GONE
                scrim.alpha = 0f
            }
            applyEditorLayerIsolation()
        }
    }

    /**
     * Hard layer isolation when Font & Color sheet is open vs collapsed Edit canvas vs locked state.
     * Prevents swatches/sliders from ever colliding with notifications, battery pill, 'hello', or fingerprint ring.
     */
    private fun applyEditorLayerIsolation() {
        when (editorMode) {
            EditorMode.CUSTOMIZE -> {
                if (isSheetExpanded) {
                    // Sheet open: completely hide background text/widgets/notifications/fingerprint behind dark scrim
                    binding.lockNotificationStackContainer.visibility = View.INVISIBLE
                    binding.lockNotificationStackContainer.alpha = 0f
                    binding.lockNotificationStackContainer.isEnabled = false
                    binding.lockLowerWidgetsContainer.visibility = View.INVISIBLE
                    binding.lockLowerWidgetsContainer.alpha = 0f
                    binding.lockFingerprintContainer.visibility = View.INVISIBLE
                    binding.lockFingerprintContainer.alpha = 0f
                    binding.btnLockFallbackUnlock.visibility = View.GONE
                    binding.lockEditCanvasControls.visibility = View.GONE
                    binding.lockEditColorIndicator.visibility = View.GONE
                    // Keep lockBottomShortcutsBar + badgeRemoveLockFlashlight VISIBLE (under scrim) with alpha=0f
                    binding.lockBottomShortcutsBar.visibility = View.VISIBLE
                    binding.lockBottomShortcutsBar.alpha = 0f
                } else {
                    // Collapsed Edit Canvas (matching reference 20261222102546.jpg): show widgets, controls & '-' badges
                    binding.lockNotificationStackContainer.visibility = View.INVISIBLE
                    binding.lockNotificationStackContainer.alpha = 0f
                    binding.lockNotificationStackContainer.isEnabled = false
                    binding.lockLowerWidgetsContainer.visibility = View.VISIBLE
                    binding.lockLowerWidgetsContainer.alpha = 1f
                    binding.lockFingerprintContainer.visibility = View.INVISIBLE
                    binding.lockFingerprintContainer.alpha = 0f
                    binding.btnLockFallbackUnlock.visibility = View.GONE
                    binding.lockEditCanvasControls.visibility = View.VISIBLE
                    binding.lockBottomShortcutsBar.visibility = View.VISIBLE
                    binding.lockBottomShortcutsBar.alpha = 1f
                    val preset = draftCollection ?: activeCollection
                    val anyHidden = !preset.showFlashlight || !preset.showCamera || !preset.showStatusWidgets
                    binding.lockEditColorIndicator.visibility = if (anyHidden) View.GONE else View.VISIBLE
                    binding.btnLockRestoreShortcuts.visibility = if (anyHidden) View.VISIBLE else View.GONE
                    binding.lockBottomIndicator.visibility = View.VISIBLE
                }
            }
            EditorMode.COLLECTIONS -> {
                binding.lockNotificationStackContainer.visibility = View.INVISIBLE
                binding.lockNotificationStackContainer.alpha = 0f
                binding.lockEditCanvasControls.visibility = View.GONE
                binding.lockEditColorIndicator.visibility = View.GONE
            }
            EditorMode.NONE -> {
                binding.lockNotificationStackContainer.visibility =
                    if (currentBarConfig.showNotificationsOnLockScreen) View.VISIBLE else View.GONE
                binding.lockNotificationStackContainer.alpha = 1f
                binding.lockNotificationStackContainer.isEnabled = true
                binding.lockLowerWidgetsContainer.visibility = View.VISIBLE
                binding.lockLowerWidgetsContainer.alpha = 1f
                binding.lockFingerprintContainer.visibility =
                    if (currentFpConfig.enabled) View.VISIBLE else View.GONE
                binding.lockFingerprintContainer.alpha = 1f
                binding.btnLockFallbackUnlock.visibility =
                    if (currentFpConfig.enabled) View.GONE else View.VISIBLE
                binding.lockEditCanvasControls.visibility = View.GONE
                binding.lockEditColorIndicator.visibility = View.GONE
                binding.lockBottomShortcutsBar.visibility = View.VISIBLE
                binding.lockBottomShortcutsBar.alpha = 1f
                binding.btnLockQuickEditBar.visibility =
                    if (currentFpConfig.editLockScreenEnabled) View.VISIBLE else View.GONE
            }
        }
        if (editorMode != EditorMode.NONE) {
            binding.btnLockQuickEditBar.visibility = View.GONE
        }
    }

    private fun exitEditorMode(saveChanges: Boolean) {
        if (editorMode == EditorMode.NONE) return
        if (saveChanges) {
            draftCollection?.let { edited ->
                prefs.updateLockCollectionPreset(edited)
                activeCollection = edited
                try {
                    aodRepo.update { it.copy(lockWidgetStripEnabled = edited.showStatusWidgets) }
                } catch (_: Throwable) {
                }
            }
            autoDepthRepo.applyLiveDraft()
        } else {
            val prevWidgets = draftCollection?.showStatusWidgets
            if (prevWidgets != null && prevWidgets != activeCollection.showStatusWidgets) {
                try {
                    aodRepo.update { it.copy(lockWidgetStripEnabled = activeCollection.showStatusWidgets) }
                } catch (_: Throwable) {
                }
            }
            autoDepthRepo.discardLiveDraft()
        }
        draftCollection = null
        editorMode = EditorMode.NONE
        isSheetExpanded = false
        binding.lockFontColorSheet.animate().cancel()
        binding.lockFontColorSheet.translationY = 0f
        binding.lockEditorScrim.animate().cancel()
        binding.lockEditorScrim.alpha = 0f
        binding.lockEditorScrim.visibility = View.GONE
        binding.lockCollectionsOverlay.visibility = View.GONE
        binding.lockCustomizeTopBar.visibility = View.GONE
        binding.lockFontColorSheet.visibility = View.GONE
        updateCustomizeBadgesVisibility(false)
        applyCollectionVisuals(activeCollection)
        applyEditorLayerIsolation()
        syncLockParallaxState()
        onVisibilityChanged(locked)
    }

    fun syncCollections(collections: List<LockScreenCollectionPreset>, activeId: String) {
        allCollections = collections
        activeCollection = collections.firstOrNull { it.id == activeId } ?: collections.first()
        if (editorMode != EditorMode.CUSTOMIZE) {
            applyCollectionVisuals(activeCollection)
        }
        if (editorMode == EditorMode.COLLECTIONS) {
            refreshCollectionsCarouselUi()
        }
    }

    fun refreshClock() {
        val now = Date()
        val aodCfg = try { aodRepo.currentConfig } catch (_: Throwable) { null }
        val split = LockDepthGeometryMath.formatSplitClock(
            date = now,
            is24Hour = DateFormat.is24HourFormat(context)
        )
        val combinedText = if (aodCfg?.lockShowSeconds == true) {
            "${split.combinedText}:${secondsFormat.format(now)}"
        } else {
            split.combinedText
        }
        val dateStr = dateFormat.format(now)
        binding.lockDepthClockView.setTimeText(combinedText)
        binding.lockHourClockView.setTimeText(split.hourText)
        binding.lockMinuteClockView.setTimeText(split.minuteText)
        binding.lockDateText.text = dateStr
        val dateScale = aodCfg?.lockDateScale ?: 1.0f
        binding.lockDateText.scaleX = dateScale
        binding.lockDateText.scaleY = dateScale
        binding.lockCollapsedTimeText.text = combinedText
        binding.lockCollapsedDateText.text = dateStr
        if (aodCfg != null) {
            val activeOrDraft = draftCollection ?: activeCollection
            binding.lockStatusWidgetsRow.visibility =
                if (activeOrDraft.showStatusWidgets && aodCfg.lockWidgetStripEnabled) View.VISIBLE else View.GONE
            binding.lockFingerprintContainer.scaleX = aodCfg.fingerprintScale
            binding.lockFingerprintContainer.scaleY = aodCfg.fingerprintScale
        }
    }

    private fun refreshBatteryWidget() {
        val level = readBatteryPercent()
        binding.lockBatteryPercentText.text = "$level%"
        binding.lockBatteryProgress.progress = level
        val model = Build.MODEL?.takeIf { it.isNotBlank() && it.length <= 16 }
            ?: context.getString(R.string.lock_battery_device_label)
        binding.lockBatteryDeviceText.text = model
    }

    private fun readBatteryPercent(): Int {
        return try {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val prop = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (prop in 1..100) {
                prop
            } else {
                val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val lvl = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                if (lvl >= 0 && scale > 0) ((lvl * 100f) / scale).roundToInt().coerceIn(1, 100) else 75
            }
        } catch (_: Throwable) {
            75
        }
    }

    fun applyTheme(theme: GlassThemeConfig) {
        currentTheme = theme
        val cardTheme = theme.copy(
            panelOpacity = 0.24f,
            panelTintColor = 0xFFF8FAFC.toInt(),
            panelGlowIntensity = 0.84f
        )
        val notifCorner = if (currentBarConfig.notificationStyle == NotificationDisplayStyle.COMPACT_PILL) 99f else 22f
        binding.lockNotificationCard.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = context,
            config = cardTheme,
            cornerRadiusDp = notifCorner
        )
        binding.lockBatteryWidgetCard.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = context,
            config = cardTheme,
            cornerRadiusDp = 18f
        )
        binding.lockWeatherWidgetCard.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = context,
            config = cardTheme,
            cornerRadiusDp = 18f
        )
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnLockFallbackUnlock, isPrimary = false)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnLockCustomize, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnLockEditDone, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnLockEditCancel, isPrimary = false)
        refreshFlashlightUi()
        binding.btnLockCamera.background = LiquidGlassSurfaceHelper.createCircleToggleDrawable(
            context = context,
            config = cardTheme,
            isActive = false
        )
    }

    fun applyNotificationBarConfig(config: ControlPanelBarConfig) {
        currentBarConfig = config
        binding.lockNotificationCard.visibility =
            if (config.showNotificationsOnLockScreen) View.VISIBLE else View.GONE
        if (editorMode == EditorMode.NONE) {
            binding.lockNotificationStackContainer.visibility =
                if (config.showNotificationsOnLockScreen) View.VISIBLE else View.GONE
        }

        val density = context.resources.displayMetrics.density
        val compact = config.notificationStyle == NotificationDisplayStyle.COMPACT_PILL
        val cardTheme = currentTheme.copy(
            panelOpacity = 0.24f,
            panelTintColor = 0xFFF8FAFC.toInt(),
            panelGlowIntensity = 0.84f
        )
        binding.lockNotificationCard.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = context,
            config = cardTheme,
            cornerRadiusDp = if (compact) 99f else 22f
        )
        val horizPad = (14f * density).roundToInt()
        val vertPad = ((if (compact) 8f else 12f) * density).roundToInt()
        binding.lockNotificationCard.setPadding(horizPad, vertPad, horizPad, vertPad)
        binding.lockNotificationAppName.visibility = if (compact) View.GONE else View.VISIBLE
        binding.lockNotificationBody.maxLines = if (compact) 1 else 2
        val iconSizePx = ((if (compact) 30f else 38f) * density).roundToInt()
        val iconLp = binding.lockNotificationIcon.layoutParams
        if (iconLp.width != iconSizePx || iconLp.height != iconSizePx) {
            iconLp.width = iconSizePx
            iconLp.height = iconSizePx
            binding.lockNotificationIcon.layoutParams = iconLp
        }
        refreshLatestNotificationSummary()
        binding.lockScreenRoot.post { positionFingerprintInSafeZone() }
    }

    fun refreshLatestNotificationSummary() {
        val latest = GlassNotificationListenerService.notifications.value.firstOrNull()
        if (latest != null) {
            binding.lockNotificationAppName.text = latest.appName
            binding.lockNotificationTitle.text = latest.title
            binding.lockNotificationBody.text = latest.summary
            binding.lockNotificationTime.text = NotificationTimeFormatter.formatRelative(latest.timestampMs)
            binding.lockNotificationIcon.bindIcon(
                key = "lock_notif_${latest.packageName}",
                drawable = latest.iconDrawable ?: Black3dGlyphDrawableFactory.createPhotosFlowerDrawable(),
                style = IconStylePreset.FROSTED_SQUIRCLE,
                tintOverride = null,
                iconScale = 0.72f,
                themeConfig = GlassThemeConfig(globalIconStyle = IconStylePreset.FROSTED_SQUIRCLE)
            )
        } else if (!GlassNotificationListenerService.isNotificationAccessEnabled(context)) {
            binding.lockNotificationAppName.setText(R.string.lock_notification_app)
            binding.lockNotificationTitle.setText(R.string.notif_access_needed_title)
            binding.lockNotificationBody.setText(R.string.notif_access_needed_body)
            binding.lockNotificationTime.text = ""
            binding.lockNotificationIcon.bindIcon(
                key = "lock_notif_access_needed",
                drawable = Black3dGlyphDrawableFactory.createPhotosFlowerDrawable(),
                style = IconStylePreset.FROSTED_SQUIRCLE,
                tintOverride = null,
                iconScale = 0.72f,
                themeConfig = GlassThemeConfig(globalIconStyle = IconStylePreset.FROSTED_SQUIRCLE)
            )
        } else {
            binding.lockNotificationAppName.setText(R.string.lock_notification_app)
            binding.lockNotificationTitle.setText(R.string.lock_notification_title)
            binding.lockNotificationBody.setText(R.string.lock_notification_body)
            binding.lockNotificationTime.setText(R.string.lock_notification_time)
            binding.lockNotificationIcon.bindIcon(
                key = "lock_notif_photos",
                drawable = Black3dGlyphDrawableFactory.createPhotosFlowerDrawable(),
                style = IconStylePreset.FROSTED_SQUIRCLE,
                tintOverride = null,
                iconScale = 0.72f,
                themeConfig = GlassThemeConfig(globalIconStyle = IconStylePreset.FROSTED_SQUIRCLE)
            )
        }
    }

    fun applyFingerprintConfig(config: FingerprintLockConfig) {
        currentFpConfig = config
        binding.lockFingerprintScanner.setPreset(config.preset)
        if (editorMode == EditorMode.NONE) {
            binding.lockFingerprintContainer.visibility = if (config.enabled) View.VISIBLE else View.GONE
            binding.btnLockFallbackUnlock.visibility = if (config.enabled) View.GONE else View.VISIBLE
        }

        val canUseSystemBiometric = config.enabled &&
            config.useSystemBiometricPrompt &&
            LockBiometricBridge.queryStatus(context).canAuthenticate
        binding.btnLockSystemBiometric.visibility = if (canUseSystemBiometric) View.VISIBLE else View.GONE

        if (!config.editLockScreenEnabled && editorMode != EditorMode.NONE) {
            exitEditorMode(saveChanges = false)
        }

        if (editorMode == EditorMode.NONE) {
            binding.btnLockQuickEditBar.visibility =
                if (config.editLockScreenEnabled) View.VISIBLE else View.GONE
        }
        binding.lockWeatherTempText.text = "${config.weatherTempC}°C"
        binding.lockWeatherCityText.text = "${config.weatherCity} · ${config.weatherCondition}"
        positionFingerprintInSafeZone()
    }

    fun setSubjectDepthEnabled(enabled: Boolean) {
        subjectDepthEnabled = enabled
        applyDepthLayerElevations()
        binding.btnLockToggleDepth.alpha = if (enabled) 1f else 0.45f
    }

    fun updateDepthWallpaperConfig(config: DepthWallpaperConfig) {
        val safe = config.clamped()
        val subjectSourceChanged = safe.subjectUri != lastAppliedSubjectSource
        depthConfig = safe
        applyDepthLayerElevations()
        applySubjectLayerTransform()
        if (subjectSourceChanged) {
            lastAppliedSubjectSource = safe.subjectUri
            cachedCustomSubjectBitmap = null
            if (!safe.subjectUri.isNullOrBlank()) {
                coroutineScope.launch(Dispatchers.IO) {
                    val customSubject = DepthWallpaperComposer.loadSubjectBitmap(context, safe.subjectUri)
                    withContext(Dispatchers.Main) {
                        cachedCustomSubjectBitmap = customSubject
                        if (customSubject != null) {
                            binding.lockWallpaperFore.setImageBitmap(customSubject)
                            applySubjectLayerTransform()
                        } else {
                            bindWallpaper(lastWallpaperPreset, lastCustomWallpaperUri, lastActiveAiWallpaper)
                        }
                    }
                }
            } else {
                bindWallpaper(lastWallpaperPreset, lastCustomWallpaperUri, lastActiveAiWallpaper)
            }
        }
        val activeOrDraft = draftCollection ?: activeCollection
        applyCollectionVisuals(activeOrDraft)
        if (editorMode == EditorMode.CUSTOMIZE) {
            updateCustomizeBadgesVisibility(true)
            syncFontColorSheetUi(activeOrDraft)
        }
        binding.lockScreenRoot.post {
            syncClockEditOverlayPosition()
            positionFingerprintInSafeZone()
        }
    }

    private fun applyDepthLayerElevations() {
        val density = context.resources.displayMetrics.density
        // Exact Z-Order: Background (0dp) < Minute/Combined (2dp) < Subject (4dp) < Hour (5dp) < Edit (5.5dp) < UI (6dp) < Bottom/FP (8dp)
        // Strict Depth Honesty: Minute stays strictly at 2dp (never auto-unmasked above Subject even when scaled tiny).
        val effectiveSubjectEnabled = subjectDepthEnabled &&
            (!currentAutoDepthState.isCustomWallpaperActiveForLock || currentAutoDepthState.isDepthActiveForLock)
        binding.lockWallpaperBackContainer.elevation = LockDepthGeometryMath.Z_WALLPAPER_BACKGROUND_DP * density
        binding.lockClockContainer.elevation = LockDepthGeometryMath.Z_MINUTE_CLOCK_OR_COMBINED_DP * density
        binding.lockWallpaperForeContainer.elevation = if (effectiveSubjectEnabled) {
            LockDepthGeometryMath.Z_FOREGROUND_SUBJECT_DP * density
        } else {
            LockDepthGeometryMath.Z_SUBJECT_DISABLED_BELOW_CLOCK_DP * density
        }
        binding.lockClockHourContainer.elevation = LockDepthGeometryMath.Z_HOUR_CLOCK_TOP_DP * density
        binding.lockClockEditOverlay.elevation = LockDepthGeometryMath.Z_CLOCK_EDIT_OVERLAY_DP * density
        binding.lockForegroundUi.elevation = LockDepthGeometryMath.Z_LOCK_FOREGROUND_UI_DP * density
        binding.lockBottomDockLayer.elevation = LockDepthGeometryMath.Z_LOCK_BOTTOM_DOCK_AND_FP_DP * density
    }

    /**
     * Binds shared offline Auto 3-Layer Depth Wallpaper state from cache ONLY.
     * NEVER invokes ML Kit segmentation on unlock, resume, or swipe.
     */
    fun bindAutoDepthState(state: AutoDepthWallpaperState) {
        val safe = state.clamped()
        currentAutoDepthState = safe
        applyDepthLayerElevations()
        syncLockParallaxState()

        if (safe.isCustomWallpaperActiveForLock && !safe.wallpaperId.isNullOrBlank()) {
            val needReload = lastAutoDepthWallpaperId != safe.wallpaperId ||
                lastAutoDepthSubjectShown != safe.isDepthActiveForLock
            if (needReload) {
                lastAutoDepthWallpaperId = safe.wallpaperId
                lastAutoDepthSubjectShown = safe.isDepthActiveForLock
                val targetId = safe.wallpaperId
                val showSubject = safe.isDepthActiveForLock
                coroutineScope.launch(Dispatchers.IO) {
                    val cached = autoDepthRepo.loadCachedBitmaps(targetId)
                    withContext(Dispatchers.Main) {
                        if (currentAutoDepthState.wallpaperId != targetId || !currentAutoDepthState.applyToLockScreen) {
                            return@withContext
                        }
                        if (cached?.original != null) {
                            wallpaperUpperLuma = LockClockToneMath.sampleUpperBandLuminance(cached.original)
                            cachedCustomSubjectBitmap = null
                            binding.lockWallpaperFar.setImageBitmap(cached.original)
                            binding.lockWallpaperMid.setImageDrawable(null)
                            if (showSubject && cached.subject != null) {
                                binding.lockWallpaperFore.setImageBitmap(cached.subject)
                                binding.lockWallpaperFore.visibility = View.VISIBLE
                                binding.lockWallpaperFore.scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                            } else {
                                binding.lockWallpaperFore.setImageDrawable(null)
                                binding.lockWallpaperFore.visibility = View.GONE
                            }
                            applyCollectionVisuals(draftCollection ?: activeCollection)
                        } else {
                            bindWallpaper(lastWallpaperPreset, lastCustomWallpaperUri, lastActiveAiWallpaper)
                        }
                    }
                }
            } else {
                binding.lockWallpaperFore.visibility = if (safe.isDepthActiveForLock) View.VISIBLE else View.GONE
            }
        } else if (lastAutoDepthWallpaperId != null) {
            lastAutoDepthWallpaperId = null
            lastAutoDepthSubjectShown = null
            binding.lockWallpaperFore.visibility = View.VISIBLE
            bindWallpaper(lastWallpaperPreset, lastCustomWallpaperUri, lastActiveAiWallpaper)
        }

        // Apply live clockOffsetY & clockScale from shared state
        val rootH = binding.lockScreenRoot.height.takeIf { it > 0 }?.toFloat()
            ?: context.resources.displayMetrics.heightPixels.toFloat()
        if (safe.isCustomWallpaperActiveForLock) {
            binding.lockClockContainer.translationY = safe.clockOffsetY * rootH
            val activeOrDraft = draftCollection ?: activeCollection
            if (depthConfig.mode != DepthLayerMode.FOUR_LAYER) {
                val clockView = binding.lockDepthClockView
                clockView.pivotX = clockView.width * 0.5f
                clockView.pivotY = 0f
                clockView.scaleX = safe.clockScale
                clockView.scaleY = safe.clockScale
            } else {
                applyCollectionVisuals(activeOrDraft)
            }
        } else {
            binding.lockClockContainer.translationY = 0f
        }

        if (editorMode == EditorMode.CUSTOMIZE) {
            syncAutoDepthSheetUi(safe)
        }
        binding.lockScreenRoot.post {
            syncClockEditOverlayPosition()
            positionFingerprintInSafeZone()
        }
    }

    fun syncAutoDepthProcessingUi(proc: AutoDepthProcessingState) {
        binding.lockAutoDepthProgressRow.visibility = if (proc.isProcessing) View.VISIBLE else View.GONE
        binding.tvLockAutoDepthProgress.text = proc.message.orEmpty()
        binding.btnLockPickAutoDepth.isEnabled = !proc.isProcessing
    }

    private fun syncAutoDepthSheetUi(state: AutoDepthWallpaperState) {
        isSyncingAutoDepthSheet = true
        val safe = state.clamped()
        val density = context.resources.displayMetrics.density

        binding.switchLockAutoDepth.isEnabled = safe.hasSubject
        binding.switchLockAutoDepth.isChecked = safe.depthEnabled && safe.hasSubject
        binding.btnLockRemoveAutoDepth.isEnabled = safe.hasSubject && safe.depthEnabled
        binding.btnLockRevertNormalWallpaper.isEnabled = !safe.wallpaperId.isNullOrBlank()

        binding.tvLockAutoDepthStatus.setText(
            when {
                safe.wallpaperId.isNullOrBlank() -> R.string.auto_depth_status_none
                safe.hasSubject && safe.depthEnabled -> R.string.auto_depth_status_ready
                else -> R.string.auto_depth_status_normal
            }
        )

        fun pillBg(selected: Boolean) = if (selected) {
            GradientDrawable().apply {
                cornerRadius = 999f
                setColor(0x48FFFFFF)
                setStroke((1f * density).toInt().coerceAtLeast(1), 0x66FFFFFF)
            }
        } else null

        binding.tabLockAutoDepthTargetLock.background = pillBg(safe.applyToLockScreen)
        binding.tabLockAutoDepthTargetHome.background = pillBg(safe.applyToHomeScreen)
        binding.tabLockAutoDepthParallax.background = pillBg(safe.parallaxEnabled)

        val snappedOffY = ((safe.clockOffsetY * 100f).roundToInt() / 100f)
            .coerceIn(AutoDepthWallpaperState.MIN_CLOCK_OFFSET_Y, AutoDepthWallpaperState.MAX_CLOCK_OFFSET_Y)
        binding.sliderLockAutoDepthOffsetY.value = snappedOffY
        binding.labelLockAutoDepthOffsetY.text =
            "${context.getString(R.string.auto_depth_clock_offset_y_label)}: ${(snappedOffY * 100f).roundToInt()}%"

        if (safe.isCustomWallpaperActiveForLock && depthConfig.mode != DepthLayerMode.FOUR_LAYER) {
            binding.sliderLockClockSize.value = safe.clockScale.coerceIn(
                AutoDepthWallpaperState.MIN_CLOCK_SCALE,
                AutoDepthWallpaperState.MAX_CLOCK_SCALE
            )
        }
        isSyncingAutoDepthSheet = false
    }

    private fun applySubjectLayerTransform() {
        val fore = binding.lockWallpaperFore
        val safe = depthConfig.clamped()
        val hasCustomSubject = !safe.subjectUri.isNullOrBlank() && cachedCustomSubjectBitmap != null
        fore.scaleType = if (hasCustomSubject) {
            android.widget.ImageView.ScaleType.FIT_CENTER
        } else {
            android.widget.ImageView.ScaleType.CENTER_CROP
        }
        val w = binding.lockScreenRoot.width.takeIf { it > 0 }?.toFloat()
            ?: context.resources.displayMetrics.widthPixels.toFloat()
        val h = binding.lockScreenRoot.height.takeIf { it > 0 }?.toFloat()
            ?: context.resources.displayMetrics.heightPixels.toFloat()
        fore.pivotX = (fore.width.takeIf { it > 0 }?.toFloat() ?: w) * 0.5f
        fore.pivotY = (fore.height.takeIf { it > 0 }?.toFloat() ?: h) * 0.5f
        fore.scaleX = safe.subjectScale
        fore.scaleY = safe.subjectScale
        fore.rotation = safe.subjectRotationDeg
        fore.translationX = w * safe.subjectOffsetXFraction
        fore.translationY = h * safe.subjectOffsetYFraction
    }

    fun bindWallpaper(
        preset: WallpaperPreset,
        customUri: String?,
        activeAiItem: GeneratedWallpaperItem?
    ) {
        lastWallpaperPreset = preset
        lastCustomWallpaperUri = customUri
        lastActiveAiWallpaper = activeAiItem
        lastLoadedPresetWallpaper = null

        // If an offline Auto 3-Layer Depth wallpaper is assigned to Lock Screen, keep displaying it from cache.
        if (currentAutoDepthState.isCustomWallpaperActiveForLock) {
            bindAutoDepthState(currentAutoDepthState)
            return
        }

        // Default Lock Screen aesthetic showcases Blue Silk Wave (or active collection's wallpaper preset)
        val effectivePreset = if (preset == WallpaperPreset.SYSTEM_LIVE) {
            (draftCollection ?: activeCollection).wallpaperPreset
        } else {
            preset
        }

        val customSubjectUri = depthConfig.subjectUri

        if (activeAiItem != null) {
            coroutineScope.launch(Dispatchers.IO) {
                val bgBmp = DepthWallpaperComposer.loadBitmap(activeAiItem.backgroundPath)
                val customSubject = DepthWallpaperComposer.loadSubjectBitmap(context, customSubjectUri)
                val fgBmp = customSubject ?: DepthWallpaperComposer.loadBitmap(activeAiItem.foregroundPath)
                if (bgBmp != null && fgBmp != null) {
                    withContext(Dispatchers.Main) {
                        cachedCustomSubjectBitmap = customSubject
                        binding.lockWallpaperFar.setImageBitmap(bgBmp)
                        binding.lockWallpaperMid.setImageDrawable(null)
                        binding.lockWallpaperFore.setImageBitmap(fgBmp)
                        applySubjectLayerTransform()
                    }
                    return@launch
                }
                loadPresetBitmaps(effectivePreset, customSubjectUri)
            }
            return
        }

        if (customUri != null) {
            coroutineScope.launch(Dispatchers.IO) {
                val decoded = DepthWallpaperComposer.decodeSampledBitmapFromUri(context, customUri, maxDim = 1440)
                val customSubject = DepthWallpaperComposer.loadSubjectBitmap(context, customSubjectUri)
                if (decoded != null) {
                    val farBitmap: Bitmap
                    val foreBitmap: Bitmap
                    if (customSubject != null) {
                        farBitmap = DepthWallpaperComposer.normalizeCenterCrop(decoded, 720, 1280)
                        foreBitmap = customSubject
                    } else {
                        val depthPair = DepthWallpaperComposer.composeDepthPair(decoded)
                        farBitmap = depthPair.background
                        foreBitmap = depthPair.foregroundSubject
                    }
                    withContext(Dispatchers.Main) {
                        cachedCustomSubjectBitmap = customSubject
                        binding.lockWallpaperFar.setImageBitmap(farBitmap)
                        binding.lockWallpaperMid.setImageDrawable(null)
                        binding.lockWallpaperFore.setImageBitmap(foreBitmap)
                        applySubjectLayerTransform()
                    }
                } else {
                    loadPresetBitmaps(effectivePreset, customSubjectUri)
                }
            }
            return
        }

        coroutineScope.launch(Dispatchers.IO) {
            loadPresetBitmaps(effectivePreset, customSubjectUri)
        }
    }

    private suspend fun loadPresetBitmaps(
        preset: WallpaperPreset,
        customSubjectSource: String? = depthConfig.subjectUri
    ) {
        lastLoadedPresetWallpaper = preset
        val layered = WallpaperRenderer.generateLayeredPreset(preset)
        val sampledLuma = LockClockToneMath.sampleUpperBandLuminance(layered.farLayer)
        val customSubject = DepthWallpaperComposer.loadSubjectBitmap(context, customSubjectSource)
        withContext(Dispatchers.Main) {
            wallpaperUpperLuma = sampledLuma
            cachedCustomSubjectBitmap = customSubject
            binding.lockWallpaperFar.setImageBitmap(layered.farLayer)
            binding.lockWallpaperMid.setImageBitmap(layered.midLayer)
            binding.lockWallpaperFore.setImageBitmap(customSubject ?: layered.foreLayer)
            applySubjectLayerTransform()
            applyCollectionVisuals(draftCollection ?: activeCollection)
        }
    }

    fun refreshFlashlightUi() {
        val torchOn = systemControl.isFlashlightOn()
        val circleTheme = currentTheme.copy(
            panelOpacity = 0.24f,
            panelTintColor = 0xFFF8FAFC.toInt(),
            panelGlowIntensity = 0.84f
        )
        binding.btnLockFlashlight.background = LiquidGlassSurfaceHelper.createCircleToggleDrawable(
            context = context,
            config = circleTheme,
            isActive = torchOn,
            activeColor = 0xFF38BDF8.toInt()
        )
    }

    private fun applyCollectionVisuals(rawPreset: LockScreenCollectionPreset) {
        val preset = rawPreset.clampedSplitClock()
        val effectiveColor = LockClockToneMath.resolveTintColor(
            tonePreset = preset.clockTonePreset,
            selectedColor = preset.clockColor,
            wallpaperUpperLuma = wallpaperUpperLuma
        )
        val effectiveOpacity = LockClockToneMath.resolveEffectiveOpacity(
            tonePreset = preset.clockTonePreset,
            baseOpacity = preset.clockOpacity
        )
        binding.lockDepthClockView.setClockAppearance(
            font = preset.clockFont,
            style = preset.clockStyle,
            color = effectiveColor,
            opacity = effectiveOpacity,
            heightStretch = preset.clockHeightStretch,
            outlineEnabled = preset.clockOutlineEnabled
        )
        binding.lockHourClockView.setClockAppearance(
            font = preset.clockFont,
            style = preset.clockStyle,
            color = effectiveColor,
            opacity = effectiveOpacity,
            heightStretch = preset.clockHeightStretch,
            outlineEnabled = preset.clockOutlineEnabled
        )
        binding.lockMinuteClockView.setClockAppearance(
            font = preset.clockFont,
            style = preset.clockStyle,
            color = effectiveColor,
            opacity = effectiveOpacity,
            heightStretch = preset.clockHeightStretch,
            outlineEnabled = preset.clockOutlineEnabled
        )

        val isFourLayer = depthConfig.mode == DepthLayerMode.FOUR_LAYER
        val collapsedPillMode = !isFourLayer && preset.clockScale < 0.56f
        binding.lockCollapsedClockPill.visibility = if (collapsedPillMode) View.VISIBLE else View.GONE
        binding.lockDateText.visibility = if (collapsedPillMode) View.GONE else View.VISIBLE
        binding.lockClockInteractiveFrame.visibility =
            if (collapsedPillMode && editorMode != EditorMode.CUSTOMIZE) View.GONE else View.VISIBLE

        if (isFourLayer) {
            binding.lockDepthClockView.visibility = View.GONE
            binding.lockMinuteClockView.visibility = View.VISIBLE
            binding.lockClockHourContainer.visibility = View.VISIBLE
            syncSplitClockTransforms(preset)
        } else {
            binding.lockDepthClockView.visibility = View.VISIBLE
            binding.lockMinuteClockView.visibility = View.GONE
            binding.lockClockHourContainer.visibility = View.GONE
            val effectiveScale = preset.clockScale.coerceIn(
                LockScreenCollectionPreset.MIN_CLOCK_SCALE,
                LockScreenCollectionPreset.MAX_CLOCK_SCALE
            )
            val clockView = binding.lockDepthClockView
            clockView.pivotX = clockView.width * 0.5f
            clockView.pivotY = 0f
            clockView.scaleX = effectiveScale
            clockView.scaleY = effectiveScale
        }
        binding.lockClockEditFrame.scaleX = 1f
        binding.lockClockEditFrame.scaleY = 1f

        // Swap Left/Right bottom lock shortcuts safely without recreating views
        if (preset.shortcutsSwapped != lastShortcutsSwappedApplied) {
            applyShortcutOrder(preset.shortcutsSwapped)
        }
        val shortcutScale = preset.shortcutScale.coerceIn(
            LockScreenCollectionPreset.MIN_SHORTCUT_SCALE,
            LockScreenCollectionPreset.MAX_SHORTCUT_SCALE
        )
        binding.lockFlashlightSlot.scaleX = shortcutScale
        binding.lockFlashlightSlot.scaleY = shortcutScale
        binding.lockCameraSlot.scaleX = shortcutScale
        binding.lockCameraSlot.scaleY = shortcutScale
        binding.lockFlashlightSlot.visibility = if (preset.showFlashlight) View.VISIBLE else View.INVISIBLE
        binding.lockCameraSlot.visibility = if (preset.showCamera) View.VISIBLE else View.INVISIBLE

        // Lock Widget Strip visibility & variant card swap
        binding.lockStatusWidgetsRow.visibility = if (preset.showStatusWidgets) View.VISIBLE else View.GONE
        binding.lockWeatherTempText.text = "${currentFpConfig.weatherTempC}°C"
        binding.lockWeatherCityText.text = "${currentFpConfig.weatherCity} · ${currentFpConfig.weatherCondition}"
        when (preset.widgetStripVariant) {
            LockWidgetStripVariant.BATTERY_AND_GREETING -> {
                binding.lockBatteryWidgetCard.visibility = View.VISIBLE
                binding.lockWeatherWidgetCard.visibility = View.GONE
                binding.lockGreetingSignature.visibility = View.VISIBLE
            }
            LockWidgetStripVariant.WEATHER_AND_BATTERY -> {
                binding.lockBatteryWidgetCard.visibility = View.VISIBLE
                binding.lockWeatherWidgetCard.visibility = View.VISIBLE
                binding.lockGreetingSignature.visibility = View.GONE
            }
            LockWidgetStripVariant.MINIMAL_GREETING -> {
                binding.lockBatteryWidgetCard.visibility = View.GONE
                binding.lockWeatherWidgetCard.visibility = View.GONE
                binding.lockGreetingSignature.visibility = View.VISIBLE
            }
        }
        binding.lockGreetingSignature.text = preset.greetingLabel

        val anyHidden = !preset.showFlashlight || !preset.showCamera || !preset.showStatusWidgets
        if (editorMode == EditorMode.CUSTOMIZE) {
            binding.btnLockRestoreShortcuts.visibility = if (anyHidden) View.VISIBLE else View.GONE
            binding.lockEditColorIndicator.visibility =
                if (!isSheetExpanded && !anyHidden) View.VISIBLE else View.GONE
        } else {
            binding.btnLockRestoreShortcuts.visibility = View.GONE
            binding.lockEditColorIndicator.visibility = View.GONE
        }

        if (!currentAutoDepthState.isCustomWallpaperActiveForLock &&
            lastCustomWallpaperUri == null &&
            lastActiveAiWallpaper == null
        ) {
            val targetPreset = if (lastWallpaperPreset == WallpaperPreset.SYSTEM_LIVE) {
                preset.wallpaperPreset
            } else {
                lastWallpaperPreset
            }
            if (lastLoadedPresetWallpaper != targetPreset) {
                coroutineScope.launch(Dispatchers.IO) {
                    loadPresetBitmaps(targetPreset)
                }
            }
        }
        binding.lockScreenRoot.post {
            syncClockEditOverlayPosition()
            positionFingerprintInSafeZone()
        }
    }

    private fun syncSplitClockTransforms(preset: LockScreenCollectionPreset) {
        val density = context.resources.displayMetrics.density
        val rootW = binding.lockScreenRoot.width.takeIf { it > 0 }?.toFloat()
            ?: context.resources.displayMetrics.widthPixels.toFloat()
        val rootH = binding.lockScreenRoot.height.takeIf { it > 0 }?.toFloat()
            ?: context.resources.displayMetrics.heightPixels.toFloat()

        val hourView = binding.lockHourClockView
        val minuteView = binding.lockMinuteClockView

        val baseFrameTopInRoot = (binding.lockClockContainer.top + binding.lockClockInteractiveFrame.top)
            .toFloat()
            .coerceAtLeast(lastStatusBarTopPx + 74f * density)

        val fallbackHourW = if (hourView.getTimeText().length <= 1) 96f * density else 184f * density
        val hourW = (hourView.width.takeIf { it > 0 }?.toFloat()
            ?: hourView.measuredWidth.takeIf { it > 0 }?.toFloat()
            ?: fallbackHourW)
        val hourH = (hourView.height.takeIf { it > 0 }?.toFloat() ?: (168f * density))
        val minW = (minuteView.width.takeIf { it > 0 }?.toFloat()
            ?: minuteView.measuredWidth.takeIf { it > 0 }?.toFloat()
            ?: (184f * density))
        val minH = (minuteView.height.takeIf { it > 0 }?.toFloat() ?: (168f * density))

        val hourScale = preset.hourScale.coerceIn(
            LockScreenCollectionPreset.MIN_HOUR_SCALE,
            LockScreenCollectionPreset.MAX_HOUR_SCALE
        )
        val minuteScale = preset.minuteScale.coerceIn(
            LockScreenCollectionPreset.MIN_MINUTE_SCALE,
            LockScreenCollectionPreset.MAX_MINUTE_SCALE
        )

        val budget = depthConfig.upperCustomizationBudgetFraction
        val topFloor = lastStatusBarTopPx + 58f * density
        val defaultMinuteStackGapPx = (96f * density)

        val clampedHourOffY = LockDepthGeometryMath.clampElementOffsetYFraction(
            requestedFraction = preset.hourOffsetYFraction,
            containerHeightPx = rootH,
            baseTopPx = baseFrameTopInRoot,
            scaledElementHeightPx = hourH * hourScale,
            topSafeFloorPx = topFloor,
            upperBudgetFraction = budget,
            minFraction = LockScreenCollectionPreset.MIN_SPLIT_OFFSET_Y,
            maxFraction = LockScreenCollectionPreset.MAX_HOUR_OFFSET_Y
        )
        val clampedMinuteOffY = LockDepthGeometryMath.clampElementOffsetYFraction(
            requestedFraction = preset.minuteOffsetYFraction,
            containerHeightPx = rootH,
            baseTopPx = baseFrameTopInRoot + defaultMinuteStackGapPx,
            scaledElementHeightPx = minH * minuteScale,
            topSafeFloorPx = topFloor,
            upperBudgetFraction = budget,
            minFraction = LockScreenCollectionPreset.MIN_SPLIT_OFFSET_Y,
            maxFraction = LockScreenCollectionPreset.MAX_MINUTE_OFFSET_Y
        )

        val maxHorizPx = ((rootW - minOf(hourW * hourScale, rootW * 0.85f)) * 0.45f).coerceAtLeast(24f * density)
        val hourTx = (preset.hourOffsetXFraction * rootW).coerceIn(-maxHorizPx, maxHorizPx)
        val hourTy = baseFrameTopInRoot + (clampedHourOffY * rootH)

        hourView.pivotX = hourW * 0.5f
        hourView.pivotY = 0f
        hourView.scaleX = hourScale
        hourView.scaleY = hourScale
        hourView.translationX = hourTx
        hourView.translationY = hourTy

        val maxMinHorizPx = ((rootW - minOf(minW * minuteScale, rootW * 0.85f)) * 0.45f).coerceAtLeast(24f * density)
        val minTx = (preset.minuteOffsetXFraction * rootW).coerceIn(-maxMinHorizPx, maxMinHorizPx)
        val minTy = defaultMinuteStackGapPx + (clampedMinuteOffY * rootH)

        minuteView.pivotX = minW * 0.5f
        minuteView.pivotY = 0f
        minuteView.scaleX = minuteScale
        minuteView.scaleY = minuteScale
        minuteView.translationX = minTx
        minuteView.translationY = minTy
    }

    private fun setupSafeZoneLayoutListener() {
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            applySubjectLayerTransform()
            syncClockEditOverlayPosition()
            positionFingerprintInSafeZone()
        }
        binding.lockScreenRoot.addOnLayoutChangeListener(listener)
        binding.lockClockContainer.addOnLayoutChangeListener(listener)
        binding.lockClockInteractiveFrame.addOnLayoutChangeListener(listener)
        binding.lockBottomShortcutsBar.addOnLayoutChangeListener(listener)
        binding.lockLowerWidgetsContainer.addOnLayoutChangeListener(listener)
    }

    /**
     * Aligns the sibling edit border & resize handle overlay (z = 5.5dp, ABOVE foreground wave mask & Hour)
     * precisely to either the 3-Layer clock bounds or the independent 4-Layer Hour & Minute bounds.
     */
    private fun syncClockEditOverlayPosition() {
        val rootW = binding.lockScreenRoot.width
        if (rootW <= 0) return
        val preset = (draftCollection ?: activeCollection).clampedSplitClock()
        val density = context.resources.displayMetrics.density

        if (depthConfig.mode == DepthLayerMode.FOUR_LAYER) {
            syncSplitClockTransforms(preset)

            val hourView = binding.lockHourClockView
            val hourOverlay = binding.lockHourEditFrameContainer
            val hourScale = preset.hourScale
            val rawHourW = hourView.width.takeIf { it > 0 }
                ?: hourView.measuredWidth.takeIf { it > 0 }
                ?: (if (hourView.getTimeText().length <= 1) (96 * density).roundToInt() else (184 * density).roundToInt())
            val hourW = (rawHourW * hourScale)
                .roundToInt().coerceIn((52 * density).roundToInt(), (rootW - 16 * density).roundToInt())
            val hourH = ((hourView.height.takeIf { it > 0 } ?: (168 * density).roundToInt()) * hourScale)
                .roundToInt().coerceAtLeast((52 * density).roundToInt())
            val hLp = hourOverlay.layoutParams as? FrameLayout.LayoutParams
            if (hLp != null && (hLp.width != hourW || hLp.height != hourH || hLp.topMargin != 0)) {
                hLp.width = hourW
                hLp.height = hourH
                hLp.topMargin = 0
                hourOverlay.layoutParams = hLp
            }
            hourOverlay.translationX = hourView.translationX
            hourOverlay.translationY = hourView.translationY

            val minView = binding.lockMinuteClockView
            val minOverlay = binding.lockMinuteEditFrameContainer
            val minScale = preset.minuteScale
            val rawMinW = minView.width.takeIf { it > 0 }
                ?: minView.measuredWidth.takeIf { it > 0 }
                ?: (184 * density).roundToInt()
            val minW = (rawMinW * minScale)
                .roundToInt().coerceIn((64 * density).roundToInt(), (rootW - 16 * density).roundToInt())
            val minH = ((minView.height.takeIf { it > 0 } ?: (168 * density).roundToInt()) * minScale)
                .roundToInt().coerceAtLeast((48 * density).roundToInt())
            val frameTopInRoot = (binding.lockClockContainer.top + binding.lockClockInteractiveFrame.top).coerceAtLeast(0)
            val mLp = minOverlay.layoutParams as? FrameLayout.LayoutParams
            if (mLp != null && (mLp.width != minW || mLp.height != minH || mLp.topMargin != frameTopInRoot)) {
                mLp.width = minW
                mLp.height = minH
                mLp.topMargin = frameTopInRoot
                minOverlay.layoutParams = mLp
            }
            minOverlay.translationX = minView.translationX
            minOverlay.translationY = minView.translationY
            return
        }

        val frame = binding.lockClockInteractiveFrame
        val clockView = binding.lockDepthClockView
        val overlayContainer = binding.lockClockEditFrameContainer
        val effectiveScale = preset.clockScale.coerceIn(
            LockScreenCollectionPreset.MIN_CLOCK_SCALE,
            LockScreenCollectionPreset.MAX_CLOCK_SCALE
        )

        clockView.pivotX = clockView.width * 0.5f
        clockView.pivotY = 0f

        val topInRoot = binding.lockClockContainer.top + frame.top
        val baseH = frame.height.takeIf { it > 0 } ?: clockView.layoutParams.height
        val baseW = frame.width.takeIf { it > 0 } ?: (rootW - (32 * density).roundToInt()).coerceAtLeast(1)
        val scaledH = (baseH * effectiveScale).roundToInt().coerceAtLeast((56 * density).roundToInt())
        val minOverlayW = (120 * density).roundToInt()
        val maxOverlayW = (rootW - (20 * density).roundToInt()).coerceAtLeast(minOverlayW)
        val scaledW = (baseW * effectiveScale).roundToInt().coerceIn(minOverlayW, maxOverlayW)

        val lp = overlayContainer.layoutParams as? FrameLayout.LayoutParams ?: return
        var changed = false
        if (lp.topMargin != topInRoot.coerceAtLeast(0)) {
            lp.topMargin = topInRoot.coerceAtLeast(0)
            changed = true
        }
        if (scaledH > 0 && lp.height != scaledH) {
            lp.height = scaledH
            changed = true
        }
        if (scaledW > 0 && lp.width != scaledW) {
            lp.width = scaledW
            changed = true
        }
        if (changed) {
            overlayContainer.layoutParams = lp
        }
    }

    private fun positionFingerprintInSafeZone() {
        val dockW = binding.lockBottomDockLayer.width.toFloat()
        val dockH = binding.lockBottomDockLayer.height.toFloat()
        val fpView = binding.lockFingerprintContainer
        if (dockW <= 0f || dockH <= 0f) return

        val density = context.resources.displayMetrics.density
        val padLeft = binding.lockBottomDockLayer.paddingLeft.toFloat()
        val padBottom = binding.lockBottomDockLayer.paddingBottom.toFloat()
        val dockBarH = binding.lockBottomShortcutsBar.height.takeIf { it > 0 }?.toFloat() ?: (58f * density)
        val bottomBarTop = (dockH - padBottom - dockBarH).coerceAtLeast(dockH * 0.65f)

        val scannerW = fpView.width.takeIf { it > 0 }?.toFloat() ?: (108f * density)
        val scannerH = fpView.height.takeIf { it > 0 }?.toFloat() ?: (106f * density)

        val preset = (draftCollection ?: activeCollection).clampedSplitClock()
        val effectiveClockScale = preset.clockScale.coerceIn(0.45f, 1.45f)
        val baseClockH = binding.lockClockInteractiveFrame.height.takeIf { it > 0 }?.toFloat() ?: (268f * density)
        val rawClockBottom = if (depthConfig.mode == DepthLayerMode.FOUR_LAYER) {
            val minBottom = binding.lockClockContainer.top + binding.lockClockInteractiveFrame.top +
                binding.lockMinuteClockView.translationY +
                (binding.lockMinuteClockView.height.takeIf { it > 0 }?.toFloat() ?: 168f * density) * preset.minuteScale
            val hourBottom = binding.lockHourClockView.translationY +
                (binding.lockHourClockView.height.takeIf { it > 0 }?.toFloat() ?: 168f * density) * preset.hourScale
            maxOf(minBottom, hourBottom)
        } else {
            val scaledClockBottom = binding.lockClockContainer.top +
                binding.lockClockInteractiveFrame.top +
                baseClockH * effectiveClockScale
            maxOf(binding.lockClockContainer.bottom.toFloat(), scaledClockBottom)
        }.coerceAtLeast(binding.lockClockContainer.paddingTop + 180f * density)

        // Cap effective clockBottom passed to Fingerprint safe-zone so expanding upper clock/depth (up to 80%)
        // never pushes or alters the bottom Fingerprint sensor area.
        val maxFingerprintClearBottom = (dockH - padBottom - dockBarH - scannerH - 28f * density)
            .coerceAtLeast(binding.lockClockContainer.paddingTop + 120f * density)
        val clockBottomForFp = rawClockBottom.coerceAtMost(maxFingerprintClearBottom)

        // Default lower-center ergonomic placement matches reference dock row (Torch | FP | Camera)
        val inBottomDockCenter = currentFpConfig.enabled &&
            currentFpConfig.placementNormY >= 0.80f &&
            abs(currentFpConfig.placementNormX - 0.5f) <= 0.14f

        val fpTopInDock: Float
        if (currentFpConfig.enabled && fpView.visibility == View.VISIBLE) {
            val placed = LockFingerprintPlacementMath.computeClampedCenterPx(
                containerWidthPx = dockW,
                containerHeightPx = dockH,
                clockBottomPx = clockBottomForFp,
                bottomBarTopPx = if (inBottomDockCenter) dockH - padBottom else bottomBarTop,
                scannerWidthPx = scannerW,
                scannerHeightPx = scannerH,
                normX = currentFpConfig.placementNormX,
                normY = currentFpConfig.placementNormY,
                horizontalPaddingPx = 20f * density,
                topGapPx = 12f * density,
                bottomGapPx = if (inBottomDockCenter) 0f else 8f * density
            )
            lastClampedPlacement = placed

            val targetX = if (inBottomDockCenter) {
                (dockW * 0.5f - scannerW * 0.5f - padLeft).coerceAtLeast(0f)
            } else {
                (placed.centerX - scannerW * 0.5f - padLeft).coerceAtLeast(0f)
            }
            val quickEditClearancePx = if (currentFpConfig.editLockScreenEnabled && editorMode == EditorMode.NONE) {
                26f * density
            } else {
                0f
            }
            val targetY = if (inBottomDockCenter) {
                (bottomBarTop + (dockBarH - scannerH) * 0.5f - 6f * density - quickEditClearancePx)
                    .coerceAtLeast(clockBottomForFp + 12f * density)
            } else {
                (placed.centerY - scannerH * 0.5f).coerceAtLeast(clockBottomForFp + 12f * density)
            }
            fpView.translationX = targetX
            fpView.translationY = targetY
            fpTopInDock = targetY
        } else {
            fpTopInDock = bottomBarTop
        }

        // Compute hard lower-zone clearance so Lower Widgets & Notifications NEVER overlap the Fingerprint ring
        val dockContentHeightFromBottom = (dockH - padBottom - fpTopInDock).coerceAtLeast(dockBarH)
        val widgetsBottomMarginPx = (dockContentHeightFromBottom + 18f * density).roundToInt()
        val widgetsLp = binding.lockLowerWidgetsContainer.layoutParams as? FrameLayout.LayoutParams
        if (widgetsLp != null && widgetsLp.bottomMargin != widgetsBottomMarginPx) {
            widgetsLp.bottomMargin = widgetsBottomMarginPx
            binding.lockLowerWidgetsContainer.layoutParams = widgetsLp
        }

        val widgetsHeightPx = if (binding.lockStatusWidgetsRow.visibility == View.VISIBLE) {
            binding.lockLowerWidgetsContainer.height.takeIf { it > 0 } ?: (78f * density).roundToInt()
        } else {
            0
        }
        val editControlsLp = binding.lockEditCanvasControls.layoutParams as? FrameLayout.LayoutParams
        val editControlsBottom = widgetsBottomMarginPx + widgetsHeightPx + (14f * density).roundToInt()
        if (editControlsLp != null && editControlsLp.bottomMargin != editControlsBottom) {
            editControlsLp.bottomMargin = editControlsBottom
            binding.lockEditCanvasControls.layoutParams = editControlsLp
        }

        // Notification stack strictly ends >= 24dp ABOVE the fingerprint ring AND above lower widgets,
        // while allowing overlap with upper clock/depth layers when allowNotificationOverlapClock is ON.
        val minClearanceGapPx = (24f * density).roundToInt()
        val notifBottomMarginPx = (widgetsBottomMarginPx + widgetsHeightPx + minClearanceGapPx)
        val dockClearanceTopPx = (dockH - padBottom - notifBottomMarginPx).coerceAtLeast(120f * density)
        val notifBounds = LockDepthGeometryMath.computeNotificationBounds(
            containerHeightPx = dockH,
            statusBarTopPx = lastStatusBarTopPx.toFloat(),
            clockBottomPx = rawClockBottom,
            dockClearanceTopPx = dockClearanceTopPx,
            allowOverlapClock = depthConfig.allowNotificationOverlapClock,
            density = density
        )
        val notifLp = binding.lockNotificationStackContainer.layoutParams as? FrameLayout.LayoutParams
        if (notifLp != null) {
            val availableHeight = notifBounds.maxAvailableHeightPx
            var notifChanged = false
            if (notifLp.bottomMargin != notifBottomMarginPx) {
                notifLp.bottomMargin = notifBottomMarginPx
                notifChanged = true
            }
            val desiredHeight = ViewGroup.LayoutParams.WRAP_CONTENT
            if (notifLp.height != desiredHeight && binding.lockNotificationStackContainer.measuredHeight < availableHeight) {
                notifLp.height = desiredHeight
                notifChanged = true
            } else if (binding.lockNotificationStackContainer.measuredHeight > availableHeight && notifLp.height != availableHeight) {
                notifLp.height = availableHeight
                notifChanged = true
            }
            if (notifChanged) {
                binding.lockNotificationStackContainer.layoutParams = notifLp
            }
        }
    }

    private fun setupNotificationCardIcon() {
        val flower = Black3dGlyphDrawableFactory.createPhotosFlowerDrawable()
        binding.lockNotificationIcon.bindIcon(
            key = "lock_notif_photos",
            drawable = flower,
            style = IconStylePreset.FROSTED_SQUIRCLE,
            tintOverride = null,
            iconScale = 0.72f,
            themeConfig = GlassThemeConfig(globalIconStyle = IconStylePreset.FROSTED_SQUIRCLE)
        )
        LiquidGlassTouchHelper.attachPressEffect(binding.lockNotificationCard, cornerRadiusDp = 22f, pressedScale = 0.97f)
        binding.lockNotificationCard.setOnClickListener {
            val latest = GlassNotificationListenerService.notifications.value.firstOrNull()
            when {
                latest != null -> {
                    val opened = GlassNotificationListenerService.openNotificationItem(context, latest)
                    if (!opened && currentBarConfig.openControlCenterOnLockScreen) {
                        onOpenNotificationCenterRequested()
                    } else if (!opened) {
                        Toast.makeText(context, R.string.notif_open_fallback_toast, Toast.LENGTH_SHORT).show()
                    }
                }
                !GlassNotificationListenerService.isNotificationAccessEnabled(context) -> {
                    GlassNotificationListenerService.openNotificationAccessSettings(context)
                }
                currentBarConfig.openControlCenterOnLockScreen -> {
                    onOpenNotificationCenterRequested()
                }
                else -> {
                    Toast.makeText(context, R.string.lock_notification_body, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun setupFingerprintInteractions() {
        binding.lockFingerprintScanner.setOnScanStateListener { phase, _ ->
            when (phase) {
                VirtualFingerprintView.ScanPhase.IDLE ->
                    binding.lockFingerprintHintText.setText(R.string.lock_fp_hold_hint)
                VirtualFingerprintView.ScanPhase.SCANNING ->
                    binding.lockFingerprintHintText.setText(R.string.lock_fp_scanning_hint)
                VirtualFingerprintView.ScanPhase.UNLOCKED ->
                    binding.lockFingerprintHintText.setText(R.string.lock_fp_unlocked_hint)
            }
        }
        binding.lockFingerprintScanner.setOnUnlockCompleteListener {
            binding.lockScreenRoot.postDelayed({
                unlockToHome(animated = true)
            }, 120L)
        }
        binding.btnLockSystemBiometric.setOnClickListener {
            launchSystemBiometricPrompt()
        }
    }

    private fun launchSystemBiometricPrompt() {
        cancelActiveBiometricPrompt()
        activeBiometricSignal = LockBiometricBridge.authenticate(
            context = context,
            title = context.getString(R.string.lock_biometric_prompt_title),
            subtitle = context.getString(R.string.lock_biometric_prompt_sub),
            negativeLabel = context.getString(R.string.lock_biometric_prompt_negative),
            onSuccess = {
                activeBiometricSignal = null
                binding.lockFingerprintHintText.setText(R.string.lock_fp_unlocked_hint)
                unlockToHome(animated = true)
            },
            onFallbackToUi = {
                activeBiometricSignal = null
                binding.lockFingerprintHintText.setText(R.string.lock_fp_hold_hint)
            },
            onError = { err ->
                activeBiometricSignal = null
                if (err.isNotBlank()) {
                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun cancelActiveBiometricPrompt() {
        try {
            activeBiometricSignal?.cancel()
        } catch (_: Throwable) {
        }
        activeBiometricSignal = null
    }

    private fun setupQuickActions() {
        LiquidGlassTouchHelper.attachPressEffect(binding.btnLockFlashlight, cornerRadiusDp = 99f, pressedScale = 0.92f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnLockCamera, cornerRadiusDp = 99f, pressedScale = 0.92f)

        binding.btnLockFlashlight.setOnClickListener {
            if (editorMode == EditorMode.CUSTOMIZE) return@setOnClickListener
            val result = systemControl.toggleFlashlight()
            if (result == null) {
                Toast.makeText(context, R.string.cp_torch_unavailable, Toast.LENGTH_SHORT).show()
            } else {
                DynamicIslandEventBus.emit(
                    DynamicIslandEventBus.Command.PostSystemToggle(
                        kind = DynamicIslandAlertKind.FLASHLIGHT,
                        title = context.getString(R.string.cp_flashlight),
                        badgeText = context.getString(if (result) R.string.cp_on else R.string.cp_off),
                        isActive = result,
                        accentColor = if (result) 0xFFF59E0B.toInt() else 0xFF9CA3AF.toInt()
                    )
                )
            }
            refreshFlashlightUi()
        }
        binding.btnLockCamera.setOnClickListener {
            if (editorMode == EditorMode.CUSTOMIZE) return@setOnClickListener
            unlockToHome(animated = true) {
                onCameraShortcutRequested()
            }
        }
    }

    private fun setupFallbackSwipeAndLongPress() {
        binding.btnLockFallbackUnlock.setOnClickListener {
            unlockToHome(animated = true)
        }
        val longPressDetector = GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onLongPress(e: MotionEvent) {
                    if (!locked || editorMode != EditorMode.NONE) return
                    binding.lockScreenRoot.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    enterCollectionsEditor()
                }
            }
        )
        binding.lockScreenRoot.setOnTouchListener { _, event ->
            if (editorMode == EditorMode.NONE) {
                longPressDetector.onTouchEvent(event)
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> swipeStartY = event.rawY
                MotionEvent.ACTION_UP -> {
                    val dy = swipeStartY - event.rawY
                    if (editorMode == EditorMode.NONE && !currentFpConfig.enabled && abs(dy) > 120f && dy > 0f) {
                        unlockToHome(animated = true)
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }
    }

    private fun setupEditorControls() {
        binding.recyclerLockCollections.apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = carouselAdapter
            PagerSnapHelper().attachToRecyclerView(this)
        }
        binding.btnLockCollectionsClose.setOnClickListener { exitEditorMode(saveChanges = false) }
        binding.btnLockAddCollection.setOnClickListener { addNewCollectionPreset() }
        binding.btnLockCustomize.setOnClickListener { enterCustomizeEditor() }

        binding.btnLockEditCancel.setOnClickListener { exitEditorMode(saveChanges = false) }
        binding.btnLockEditDone.setOnClickListener { exitEditorMode(saveChanges = true) }
        binding.btnLockSheetCollapse.setOnClickListener { exitEditorMode(saveChanges = true) }

        binding.btnLockToggleDepth.setOnClickListener {
            setSubjectDepthEnabled(!subjectDepthEnabled)
        }
        binding.btnLockOpenSheet.setOnClickListener {
            setFontColorSheetExpanded(expanded = true, animated = true)
        }
        binding.btnLockQuickEditBar.setOnClickListener {
            if (!locked || editorMode != EditorMode.NONE) return@setOnClickListener
            binding.btnLockQuickEditBar.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            enterCustomizeEditor()
        }
        binding.lockEditorScrim.setOnClickListener {
            setFontColorSheetExpanded(expanded = false, animated = true)
        }

        // Smooth 1:1 drag-to-collapse gesture on Font & Color sheet (collapses into Edit Canvas, keeping Done/Cancel alive)
        var sheetDownY = 0f
        var sheetStartY = 0f
        binding.lockFontColorSheet.setOnTouchListener { v, event ->
            val dismissThresholdPx = 110f * context.resources.displayMetrics.density
            val fullTravel = v.height.takeIf { it > 0 }?.toFloat()
                ?: (380f * context.resources.displayMetrics.density)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    binding.lockEditorScrim.animate().cancel()
                    sheetDownY = event.rawY
                    sheetStartY = v.translationY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (event.rawY - sheetDownY).coerceAtLeast(0f)
                    v.translationY = sheetStartY + dy
                    val progress = (v.translationY / fullTravel).coerceIn(0f, 1f)
                    binding.lockEditorScrim.alpha = 1f - progress
                    binding.lockLowerWidgetsContainer.visibility = View.VISIBLE
                    binding.lockLowerWidgetsContainer.alpha = progress
                    binding.lockBottomShortcutsBar.alpha = progress
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dy = event.rawY - sheetDownY
                    if (dy > dismissThresholdPx) {
                        setFontColorSheetExpanded(expanded = false, animated = true)
                    } else {
                        v.animate().translationY(0f).setDuration(200L).setInterpolator(smoothUnlockInterpolator).start()
                        binding.lockEditorScrim.animate().alpha(1f).setDuration(200L).start()
                        binding.lockLowerWidgetsContainer.alpha = 0f
                        binding.lockLowerWidgetsContainer.visibility = View.INVISIBLE
                        binding.lockBottomShortcutsBar.alpha = 0f
                    }
                    true
                }
                else -> false
            }
        }

        binding.badgeRemoveLockFlashlight.setOnClickListener {
            updateDraft { it.copy(showFlashlight = false) }
        }
        binding.badgeRemoveLockCamera.setOnClickListener {
            updateDraft { it.copy(showCamera = false) }
        }
        binding.badgeRemoveLockWidgets.setOnClickListener {
            updateDraft { it.copy(showStatusWidgets = false) }
        }
        binding.btnLockRestoreShortcuts.setOnClickListener {
            updateDraft { it.copy(showFlashlight = true, showCamera = true, showStatusWidgets = true) }
        }

        binding.lockClockResizeHandle.setOnTouchListener { handle, event ->
            val draft = draftCollection ?: return@setOnTouchListener false
            val density = context.resources.displayMetrics.density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    clockResizeStartX = event.rawX
                    clockResizeStartY = event.rawY
                    clockResizeStartScale = draft.clockScale.coerceIn(0.75f, 1.45f)
                    handle.parent?.requestDisallowInterceptTouchEvent(true)
                    binding.lockClockEditOverlay.requestDisallowInterceptTouchEvent(true)
                    binding.lockScreenRoot.requestDisallowInterceptTouchEvent(true)
                    handle.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    handle.parent?.requestDisallowInterceptTouchEvent(true)
                    val dxDp = (event.rawX - clockResizeStartX) / density
                    val dyDp = (event.rawY - clockResizeStartY) / density
                    val deltaDp = dyDp * 0.72f + dxDp * 0.28f
                    val nextScale = (clockResizeStartScale + deltaDp / 180f).coerceIn(0.75f, 1.45f)
                    updateDraft { it.copy(clockScale = nextScale) }
                    syncClockEditOverlayPosition()
                    positionFingerprintInSafeZone()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handle.parent?.requestDisallowInterceptTouchEvent(false)
                    binding.lockClockEditOverlay.requestDisallowInterceptTouchEvent(false)
                    binding.lockScreenRoot.requestDisallowInterceptTouchEvent(false)
                    syncClockEditOverlayPosition()
                    positionFingerprintInSafeZone()
                    true
                }
                else -> true
            }
        }

        // Independent 4-Layer Hour drag & resize handlers
        attachSplitClockHandlers()

        val fontCards = listOf(
            LockClockFontPreset.CONDENSED to binding.cardLockFontCondensed,
            LockClockFontPreset.ROUNDED to binding.cardLockFontRounded,
            LockClockFontPreset.CLASSIC to binding.cardLockFontClassic,
            LockClockFontPreset.SERIF to binding.cardLockFontSerif,
            LockClockFontPreset.MONO to binding.cardLockFontMono
        )
        fontCards.forEach { (fontPreset, view) ->
            view.setOnClickListener {
                updateDraft { it.copy(clockFont = fontPreset) }
            }
        }

        buildColorSwatches()

        binding.tabLockDepth3Layer.setOnClickListener {
            prefs.updateDepthWallpaperConfig { it.copy(mode = DepthLayerMode.THREE_LAYER) }
        }
        binding.tabLockDepth4Layer.setOnClickListener {
            prefs.updateDepthWallpaperConfig { it.copy(mode = DepthLayerMode.FOUR_LAYER) }
        }

        binding.sliderLockClockSize.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingEditorSheet) {
                val clamped = value.coerceIn(0.45f, 1.45f)
                updateDraft { it.copy(clockScale = clamped) }
                if (currentAutoDepthState.isCustomWallpaperActiveForLock) {
                    autoDepthRepo.updateLiveDraft { it.copy(clockScale = clamped) }
                }
            }
        }
        binding.sliderLockHourSize.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingEditorSheet) {
                updateDraft {
                    it.copy(
                        hourScale = value.coerceIn(
                            LockScreenCollectionPreset.MIN_HOUR_SCALE,
                            LockScreenCollectionPreset.MAX_HOUR_SCALE
                        )
                    )
                }
            }
        }
        binding.sliderLockMinuteSize.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingEditorSheet) {
                updateDraft {
                    it.copy(
                        minuteScale = value.coerceIn(
                            LockScreenCollectionPreset.MIN_MINUTE_SCALE,
                            LockScreenCollectionPreset.MAX_MINUTE_SCALE
                        )
                    )
                }
            }
        }
        binding.btnLockResetSplitPositions.setOnClickListener {
            updateDraft {
                it.copy(
                    hourScale = 1.0f,
                    minuteScale = 1.0f,
                    hourOffsetXFraction = 0f,
                    hourOffsetYFraction = 0f,
                    minuteOffsetXFraction = 0f,
                    minuteOffsetYFraction = 0f
                )
            }
        }
        binding.sliderLockClockOpacity.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingEditorSheet) {
                updateDraft { it.copy(clockOpacity = value.coerceIn(0.35f, 1.0f)) }
            }
        }

        binding.tabLockClockGlass.setOnClickListener {
            updateDraft { it.copy(clockStyle = LockClockStyle.GLASS) }
        }
        binding.tabLockClockSolid.setOnClickListener {
            updateDraft { it.copy(clockStyle = LockClockStyle.SOLID) }
        }

        // Tone Preset Strip (Light | Mid | Dark | Auto)
        val toneTabs = listOf(
            LockClockTonePreset.LIGHT to binding.tabLockToneLight,
            LockClockTonePreset.MID to binding.tabLockToneMid,
            LockClockTonePreset.DARK to binding.tabLockToneDark,
            LockClockTonePreset.AUTO to binding.tabLockToneAuto
        )
        toneTabs.forEach { (tone, view) ->
            view.setOnClickListener {
                updateDraft { it.copy(clockTonePreset = tone) }
            }
        }

        // Vertical Clock Height Stretch slider (crisp vector transform, zero blur/pixelation)
        binding.sliderLockClockHeightStretch.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingEditorSheet) {
                val clamped = value.coerceIn(
                    LockScreenCollectionPreset.MIN_CLOCK_HEIGHT_STRETCH,
                    LockScreenCollectionPreset.MAX_CLOCK_HEIGHT_STRETCH
                )
                updateDraft { it.copy(clockHeightStretch = clamped) }
            }
        }

        // Outline & 3D Gravity / Parallax Toggles (two-way synced with Launcher Settings)
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchLockClockOutline)
        binding.switchLockClockOutline.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingEditorSheet) {
                updateDraft { it.copy(clockOutlineEnabled = isChecked) }
            }
        }

        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchLockGravityParallax)
        binding.switchLockGravityParallax.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingEditorSheet) {
                prefs.updateLayoutConfig { it.copy(wallpaperParallaxEnabled = isChecked) }
                autoDepthRepo.updateLiveDraft { it.copy(parallaxEnabled = isChecked) }
                syncLockParallaxState()
            }
        }

        // Bottom Shortcuts hide/show, swap L/R, and resize
        binding.btnLockToggleLeftShortcut.setOnClickListener {
            updateDraft { it.copy(showFlashlight = !it.showFlashlight) }
        }
        binding.btnLockToggleRightShortcut.setOnClickListener {
            updateDraft { it.copy(showCamera = !it.showCamera) }
        }
        binding.btnLockSwapShortcuts.setOnClickListener {
            updateDraft { it.copy(shortcutsSwapped = !it.shortcutsSwapped) }
        }
        binding.sliderLockShortcutSize.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingEditorSheet) {
                val clamped = value.coerceIn(
                    LockScreenCollectionPreset.MIN_SHORTCUT_SCALE,
                    LockScreenCollectionPreset.MAX_SHORTCUT_SCALE
                )
                updateDraft { it.copy(shortcutScale = clamped) }
            }
        }

        // Widget Strip visibility (two-way synced with AodRepository) & Quick Card Swap
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchLockWidgetStrip)
        binding.switchLockWidgetStrip.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingEditorSheet) {
                updateDraft { it.copy(showStatusWidgets = isChecked) }
                try {
                    aodRepo.update { it.copy(lockWidgetStripEnabled = isChecked) }
                } catch (_: Throwable) {
                }
            }
        }
        binding.btnLockSwapWidgetStrip.setOnClickListener {
            updateDraft { it.copy(widgetStripVariant = it.widgetStripVariant.next()) }
        }

        binding.btnLockCycleWallpaper.setOnClickListener {
            val cycleOrder = listOf(
                WallpaperPreset.BLUE_SILK_WAVE,
                WallpaperPreset.ALPINE_SUN,
                WallpaperPreset.AURORA_PRISM,
                WallpaperPreset.COBALT_WAVE,
                WallpaperPreset.OBSIDIAN_NEBULA,
                WallpaperPreset.SUNSET_BOKEH
            )
            updateDraft { current ->
                val idx = cycleOrder.indexOf(current.wallpaperPreset)
                val nextWp = cycleOrder[(idx + 1) % cycleOrder.size]
                current.copy(wallpaperPreset = nextWp)
            }
            if (lastWallpaperPreset != WallpaperPreset.SYSTEM_LIVE) {
                lastWallpaperPreset = WallpaperPreset.SYSTEM_LIVE
            }
        }

        // Auto 3-Layer Depth Wallpaper controls (two-way synced with Launcher Settings)
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchLockAutoDepth)
        binding.switchLockAutoDepth.setOnCheckedChangeListener { _, isChecked ->
            if (isSyncingAutoDepthSheet) return@setOnCheckedChangeListener
            autoDepthRepo.updateLiveDraft { current ->
                current.copy(depthEnabled = isChecked && current.hasSubject)
            }
        }
        binding.btnLockPickAutoDepth.setOnClickListener {
            onPickAutoDepthPhotoRequested()
        }
        binding.btnLockRemoveAutoDepth.setOnClickListener {
            autoDepthRepo.removeDepth()
        }
        binding.btnLockRevertNormalWallpaper.setOnClickListener {
            autoDepthRepo.revertToNormalWallpaper()
        }
        binding.tabLockAutoDepthTargetLock.setOnClickListener {
            autoDepthRepo.updateLiveDraft { cur ->
                val nextLock = !cur.applyToLockScreen
                cur.copy(applyToLockScreen = nextLock || !cur.applyToHomeScreen)
            }
        }
        binding.tabLockAutoDepthTargetHome.setOnClickListener {
            autoDepthRepo.updateLiveDraft { cur ->
                val nextHome = !cur.applyToHomeScreen
                cur.copy(
                    applyToHomeScreen = nextHome,
                    applyToLockScreen = if (!nextHome && !cur.applyToLockScreen) true else cur.applyToLockScreen
                )
            }
        }
        binding.tabLockAutoDepthParallax.setOnClickListener {
            autoDepthRepo.updateLiveDraft { cur -> cur.copy(parallaxEnabled = !cur.parallaxEnabled) }
        }
        binding.sliderLockAutoDepthOffsetY.setOnValueChangedListener { value, fromUser ->
            if (fromUser && !isSyncingAutoDepthSheet) {
                val snapped = ((value.coerceIn(
                    AutoDepthWallpaperState.MIN_CLOCK_OFFSET_Y,
                    AutoDepthWallpaperState.MAX_CLOCK_OFFSET_Y
                ) * 100f).roundToInt() / 100f)
                autoDepthRepo.updateLiveDraft { it.copy(clockOffsetY = snapped) }
            }
        }
        binding.btnLockApplyAutoDepth.setOnClickListener {
            autoDepthRepo.applyLiveDraft()
            Toast.makeText(context, R.string.auto_depth_applied_toast, Toast.LENGTH_SHORT).show()
        }
    }

    private fun attachSplitClockHandlers() {
        var hResizeDownX = 0f
        var hResizeDownY = 0f
        var hResizeStartScale = 1f
        binding.lockHourResizeHandle.setOnTouchListener { handle, event ->
            val draft = draftCollection ?: return@setOnTouchListener false
            val density = context.resources.displayMetrics.density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    hResizeDownX = event.rawX
                    hResizeDownY = event.rawY
                    hResizeStartScale = draft.hourScale.coerceIn(
                        LockScreenCollectionPreset.MIN_HOUR_SCALE,
                        LockScreenCollectionPreset.MAX_HOUR_SCALE
                    )
                    handle.parent?.requestDisallowInterceptTouchEvent(true)
                    binding.lockClockEditOverlay.requestDisallowInterceptTouchEvent(true)
                    binding.lockScreenRoot.requestDisallowInterceptTouchEvent(true)
                    handle.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaDp = ((event.rawY - hResizeDownY) * 0.72f + (event.rawX - hResizeDownX) * 0.28f) / density
                    val next = (hResizeStartScale + deltaDp / 160f).coerceIn(
                        LockScreenCollectionPreset.MIN_HOUR_SCALE,
                        LockScreenCollectionPreset.MAX_HOUR_SCALE
                    )
                    updateDraft { it.copy(hourScale = next) }
                    syncClockEditOverlayPosition()
                    positionFingerprintInSafeZone()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handle.parent?.requestDisallowInterceptTouchEvent(false)
                    binding.lockClockEditOverlay.requestDisallowInterceptTouchEvent(false)
                    binding.lockScreenRoot.requestDisallowInterceptTouchEvent(false)
                    true
                }
                else -> true
            }
        }

        var mResizeDownX = 0f
        var mResizeDownY = 0f
        var mResizeStartScale = 1f
        binding.lockMinuteResizeHandle.setOnTouchListener { handle, event ->
            val draft = draftCollection ?: return@setOnTouchListener false
            val density = context.resources.displayMetrics.density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    mResizeDownX = event.rawX
                    mResizeDownY = event.rawY
                    mResizeStartScale = draft.minuteScale.coerceIn(
                        LockScreenCollectionPreset.MIN_MINUTE_SCALE,
                        LockScreenCollectionPreset.MAX_MINUTE_SCALE
                    )
                    handle.parent?.requestDisallowInterceptTouchEvent(true)
                    binding.lockClockEditOverlay.requestDisallowInterceptTouchEvent(true)
                    binding.lockScreenRoot.requestDisallowInterceptTouchEvent(true)
                    handle.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaDp = ((event.rawY - mResizeDownY) * 0.72f + (event.rawX - mResizeDownX) * 0.28f) / density
                    val next = (mResizeStartScale + deltaDp / 160f).coerceIn(
                        LockScreenCollectionPreset.MIN_MINUTE_SCALE,
                        LockScreenCollectionPreset.MAX_MINUTE_SCALE
                    )
                    updateDraft { it.copy(minuteScale = next) }
                    syncClockEditOverlayPosition()
                    positionFingerprintInSafeZone()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handle.parent?.requestDisallowInterceptTouchEvent(false)
                    binding.lockClockEditOverlay.requestDisallowInterceptTouchEvent(false)
                    binding.lockScreenRoot.requestDisallowInterceptTouchEvent(false)
                    true
                }
                else -> true
            }
        }

        var hDragDownX = 0f
        var hDragDownY = 0f
        var hDragStartOffX = 0f
        var hDragStartOffY = 0f
        binding.lockHourEditFrameContainer.setOnTouchListener { v, event ->
            if (depthConfig.mode != DepthLayerMode.FOUR_LAYER || editorMode != EditorMode.CUSTOMIZE) {
                return@setOnTouchListener false
            }
            val draft = draftCollection ?: return@setOnTouchListener false
            val rootW = binding.lockScreenRoot.width.takeIf { it > 0 }?.toFloat()
                ?: context.resources.displayMetrics.widthPixels.toFloat()
            val rootH = binding.lockScreenRoot.height.takeIf { it > 0 }?.toFloat()
                ?: context.resources.displayMetrics.heightPixels.toFloat()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    hDragDownX = event.rawX
                    hDragDownY = event.rawY
                    hDragStartOffX = draft.hourOffsetXFraction
                    hDragStartOffY = draft.hourOffsetYFraction
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val nx = (hDragStartOffX + (event.rawX - hDragDownX) / rootW).coerceIn(
                        LockScreenCollectionPreset.MIN_SPLIT_OFFSET_X,
                        LockScreenCollectionPreset.MAX_SPLIT_OFFSET_X
                    )
                    val ny = (hDragStartOffY + (event.rawY - hDragDownY) / rootH).coerceIn(
                        LockScreenCollectionPreset.MIN_SPLIT_OFFSET_Y,
                        LockScreenCollectionPreset.MAX_HOUR_OFFSET_Y
                    )
                    updateDraft { it.copy(hourOffsetXFraction = nx, hourOffsetYFraction = ny) }
                    syncClockEditOverlayPosition()
                    positionFingerprintInSafeZone()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    true
                }
                else -> true
            }
        }

        var mDragDownX = 0f
        var mDragDownY = 0f
        var mDragStartOffX = 0f
        var mDragStartOffY = 0f
        binding.lockMinuteEditFrameContainer.setOnTouchListener { v, event ->
            if (depthConfig.mode != DepthLayerMode.FOUR_LAYER || editorMode != EditorMode.CUSTOMIZE) {
                return@setOnTouchListener false
            }
            val draft = draftCollection ?: return@setOnTouchListener false
            val rootW = binding.lockScreenRoot.width.takeIf { it > 0 }?.toFloat()
                ?: context.resources.displayMetrics.widthPixels.toFloat()
            val rootH = binding.lockScreenRoot.height.takeIf { it > 0 }?.toFloat()
                ?: context.resources.displayMetrics.heightPixels.toFloat()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    mDragDownX = event.rawX
                    mDragDownY = event.rawY
                    mDragStartOffX = draft.minuteOffsetXFraction
                    mDragStartOffY = draft.minuteOffsetYFraction
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val nx = (mDragStartOffX + (event.rawX - mDragDownX) / rootW).coerceIn(
                        LockScreenCollectionPreset.MIN_SPLIT_OFFSET_X,
                        LockScreenCollectionPreset.MAX_SPLIT_OFFSET_X
                    )
                    val ny = (mDragStartOffY + (event.rawY - mDragDownY) / rootH).coerceIn(
                        LockScreenCollectionPreset.MIN_SPLIT_OFFSET_Y,
                        LockScreenCollectionPreset.MAX_MINUTE_OFFSET_Y
                    )
                    updateDraft { it.copy(minuteOffsetXFraction = nx, minuteOffsetYFraction = ny) }
                    syncClockEditOverlayPosition()
                    positionFingerprintInSafeZone()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    true
                }
                else -> true
            }
        }
    }

    private fun buildColorSwatches() {
        val density = context.resources.displayMetrics.density
        binding.containerLockColorSwatches.removeAllViews()
        val list = mutableListOf<Pair<Int, FrameLayout>>()

        LockScreenCollectionPreset.PALETTE_SWATCHES.forEach { colorInt ->
            val holder = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    (48 * density).toInt(),
                    (48 * density).toInt()
                )
                isClickable = true
                isFocusable = true
                contentDescription = context.getString(R.string.lock_font_color_title)
            }
            val dot = View(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    (28 * density).toInt(),
                    (28 * density).toInt(),
                    Gravity.CENTER
                )
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colorInt)
                    setStroke((1.5f * density).toInt().coerceAtLeast(1), 0x88FFFFFF.toInt())
                }
            }
            holder.addView(dot)
            holder.setOnClickListener {
                updateDraft { it.copy(clockColor = colorInt) }
            }
            binding.containerLockColorSwatches.addView(holder)
            list.add(colorInt to holder)
        }
        swatchViews = list
    }

    private fun updateDraft(transform: (LockScreenCollectionPreset) -> LockScreenCollectionPreset) {
        val current = draftCollection ?: return
        val next = transform(current)
        draftCollection = next
        applyCollectionVisuals(next)
        syncFontColorSheetUi(next)
    }

    private fun syncFontColorSheetUi(preset: LockScreenCollectionPreset) {
        isSyncingEditorSheet = true
        val density = context.resources.displayMetrics.density

        val fontCards = listOf(
            LockClockFontPreset.CONDENSED to binding.cardLockFontCondensed,
            LockClockFontPreset.ROUNDED to binding.cardLockFontRounded,
            LockClockFontPreset.CLASSIC to binding.cardLockFontClassic,
            LockClockFontPreset.SERIF to binding.cardLockFontSerif,
            LockClockFontPreset.MONO to binding.cardLockFontMono
        )
        fontCards.forEach { (fp, view) ->
            val selected = fp == preset.clockFont
            view.background = GradientDrawable().apply {
                cornerRadius = 14f * density
                setColor(if (selected) 0x3838BDF8 else 0x1EFFFFFF)
                setStroke(
                    ((if (selected) 2.2f else 1f) * density).toInt().coerceAtLeast(1),
                    if (selected) 0xFFFFFFFF.toInt() else 0x44FFFFFF
                )
            }
        }

        swatchViews.forEach { (colorInt, holder) ->
            val selected = colorInt == preset.clockColor
            holder.background = if (selected) {
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0x28FFFFFF)
                    setStroke((2f * density).toInt().coerceAtLeast(1), 0xFFFFFFFF.toInt())
                }
            } else {
                null
            }
        }

        val isFourLayer = depthConfig.mode == DepthLayerMode.FOUR_LAYER
        binding.sliderLockClockSize.visibility = if (isFourLayer) View.GONE else View.VISIBLE
        binding.lockSplitSizeControlsContainer.visibility = if (isFourLayer) View.VISIBLE else View.GONE
        binding.tabLockDepth3Layer.background = if (!isFourLayer) {
            GradientDrawable().apply {
                cornerRadius = 999f
                setColor(0x48FFFFFF)
            }
        } else null
        binding.tabLockDepth4Layer.background = if (isFourLayer) {
            GradientDrawable().apply {
                cornerRadius = 999f
                setColor(0x48FFFFFF)
            }
        } else null

        binding.sliderLockClockSize.value = preset.clockScale.coerceIn(0.45f, 1.45f)
        binding.sliderLockHourSize.value = preset.hourScale.coerceIn(
            LockScreenCollectionPreset.MIN_HOUR_SCALE,
            LockScreenCollectionPreset.MAX_HOUR_SCALE
        )
        binding.sliderLockMinuteSize.value = preset.minuteScale.coerceIn(
            LockScreenCollectionPreset.MIN_MINUTE_SCALE,
            LockScreenCollectionPreset.MAX_MINUTE_SCALE
        )
        binding.labelLockHourSize.text =
            "${context.getString(R.string.lock_hour_size_label)}: ${(preset.hourScale * 100f).roundToInt()}%"
        binding.labelLockMinuteSize.text =
            "${context.getString(R.string.lock_minute_size_label)}: ${(preset.minuteScale * 100f).roundToInt()}%"
        binding.sliderLockClockOpacity.value = preset.clockOpacity.coerceIn(0.35f, 1.0f)

        val glassSelected = preset.clockStyle == LockClockStyle.GLASS
        binding.tabLockClockGlass.background = if (glassSelected) {
            GradientDrawable().apply {
                cornerRadius = 999f
                setColor(0x48FFFFFF)
            }
        } else null
        binding.tabLockClockSolid.background = if (!glassSelected) {
            GradientDrawable().apply {
                cornerRadius = 999f
                setColor(0x48FFFFFF)
            }
        } else null

        val toneTabs = listOf(
            LockClockTonePreset.LIGHT to binding.tabLockToneLight,
            LockClockTonePreset.MID to binding.tabLockToneMid,
            LockClockTonePreset.DARK to binding.tabLockToneDark,
            LockClockTonePreset.AUTO to binding.tabLockToneAuto
        )
        toneTabs.forEach { (tone, view) ->
            val selected = tone == preset.clockTonePreset
            view.background = if (selected) {
                GradientDrawable().apply {
                    cornerRadius = 999f
                    setColor(0x48FFFFFF)
                }
            } else null
            view.alpha = if (selected) 1f else 0.72f
        }

        val clampedHeight = preset.clockHeightStretch.coerceIn(
            LockScreenCollectionPreset.MIN_CLOCK_HEIGHT_STRETCH,
            LockScreenCollectionPreset.MAX_CLOCK_HEIGHT_STRETCH
        )
        binding.sliderLockClockHeightStretch.value = clampedHeight
        binding.labelLockClockHeightStretch.text =
            "${context.getString(R.string.lock_height_stretch_label)}: ${(clampedHeight * 100f).roundToInt()}%"
        binding.labelLockClockScale.text =
            "${context.getString(R.string.lock_clock_size_label)}: ${(preset.clockScale * 100f).roundToInt()}%"

        binding.switchLockClockOutline.isChecked = preset.clockOutlineEnabled
        binding.switchLockGravityParallax.isChecked = isGravityParallaxEnabled()

        val shortcutScale = preset.shortcutScale.coerceIn(
            LockScreenCollectionPreset.MIN_SHORTCUT_SCALE,
            LockScreenCollectionPreset.MAX_SHORTCUT_SCALE
        )
        binding.sliderLockShortcutSize.value = shortcutScale
        binding.labelLockShortcutSize.text =
            "${context.getString(R.string.lock_shortcut_size_label)}: ${(shortcutScale * 100f).roundToInt()}%"
        binding.btnLockToggleLeftShortcut.alpha = if (preset.showFlashlight) 1f else 0.45f
        binding.btnLockToggleRightShortcut.alpha = if (preset.showCamera) 1f else 0.45f

        binding.switchLockWidgetStrip.isChecked = preset.showStatusWidgets
        binding.btnLockSwapWidgetStrip.isEnabled = preset.showStatusWidgets
        binding.tvLockWidgetVariantLabel.setText(preset.widgetStripVariant.labelRes)

        isSyncingEditorSheet = false
    }

    private fun applyShortcutOrder(swapped: Boolean) {
        try {
            val bar = binding.lockBottomShortcutsBar
            val flash = binding.lockFlashlightSlot
            val cam = binding.lockCameraSlot
            val firstIdx = bar.indexOfChild(flash)
            val secondIdx = bar.indexOfChild(cam)
            if (firstIdx < 0 || secondIdx < 0) return
            val desiredFirst = if (swapped) cam else flash
            val currentFirst = if (firstIdx < secondIdx) flash else cam
            if (currentFirst !== desiredFirst) {
                val centerView = bar.getChildAt(1)
                bar.removeAllViews()
                if (swapped) {
                    bar.addView(cam)
                    if (centerView != null) bar.addView(centerView)
                    bar.addView(flash)
                } else {
                    bar.addView(flash)
                    if (centerView != null) bar.addView(centerView)
                    bar.addView(cam)
                }
            }
            lastShortcutsSwappedApplied = swapped
        } catch (_: Throwable) {
        }
    }

    private fun updateCustomizeBadgesVisibility(show: Boolean) {
        val v = if (show) View.VISIBLE else View.GONE
        val isFourLayer = depthConfig.mode == DepthLayerMode.FOUR_LAYER
        binding.lockClockEditOverlay.visibility = v
        binding.lockClockEditFrameContainer.visibility = if (show && !isFourLayer) View.VISIBLE else View.GONE
        binding.lockClockEditFrame.visibility = if (show && !isFourLayer) View.VISIBLE else View.GONE
        binding.lockClockResizeHandle.visibility = if (show && !isFourLayer) View.VISIBLE else View.GONE
        binding.lockHourEditFrameContainer.visibility = if (show && isFourLayer) View.VISIBLE else View.GONE
        binding.lockMinuteEditFrameContainer.visibility = if (show && isFourLayer) View.VISIBLE else View.GONE
        binding.badgeRemoveLockFlashlight.visibility = v
        binding.badgeRemoveLockCamera.visibility = v
        binding.badgeRemoveLockWidgets.visibility = v
        if (show) {
            binding.lockDateText.setBackgroundResource(R.drawable.lock_date_selection_frame)
            binding.btnLockToggleDepth.alpha = if (subjectDepthEnabled) 1f else 0.45f
        } else {
            binding.lockDateText.background = null
            binding.btnLockRestoreShortcuts.visibility = View.GONE
            binding.lockEditColorIndicator.visibility = View.GONE
            binding.lockEditCanvasControls.visibility = View.GONE
        }
    }

    private fun addNewCollectionPreset() {
        val count = allCollections.size + 1
        val cycleOrder = listOf(
            WallpaperPreset.BLUE_SILK_WAVE,
            WallpaperPreset.ALPINE_SUN,
            WallpaperPreset.AURORA_PRISM,
            WallpaperPreset.COBALT_WAVE,
            WallpaperPreset.OBSIDIAN_NEBULA
        )
        val nextWallpaper = cycleOrder[(count - 1) % cycleOrder.size]
        val created = activeCollection.copy(
            id = "preset_custom_${System.currentTimeMillis()}",
            name = context.getString(R.string.lock_collections_custom_name_fmt, count),
            wallpaperPreset = nextWallpaper
        )
        prefs.addLockCollectionPreset(created, activate = true)
        syncCollections(prefs.lockCollections.value, created.id)
        refreshCollectionsCarouselUi()
        binding.recyclerLockCollections.smoothScrollToPosition((allCollections.size - 1).coerceAtLeast(0))
    }

    private fun refreshCollectionsCarouselUi() {
        carouselAdapter.submitList(
            presets = allCollections,
            selectedId = activeCollection.id,
            timeText = binding.lockDepthClockView.getTimeText(),
            dateText = binding.lockDateText.text?.toString().orEmpty()
        )
        val density = context.resources.displayMetrics.density
        binding.lockCollectionsDots.removeAllViews()
        allCollections.forEach { preset ->
            val selected = preset.id == activeCollection.id
            val dot = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ((if (selected) 8 else 6) * density).toInt(),
                    ((if (selected) 8 else 6) * density).toInt()
                ).apply {
                    marginStart = (4 * density).toInt()
                    marginEnd = (4 * density).toInt()
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (selected) 0xFFFFFFFF.toInt() else 0x66FFFFFF)
                }
            }
            binding.lockCollectionsDots.addView(dot)
        }
    }
}
