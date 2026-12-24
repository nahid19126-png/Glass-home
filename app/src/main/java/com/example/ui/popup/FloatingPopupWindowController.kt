package com.example.ui.popup

import android.annotation.SuppressLint
import android.graphics.Outline
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.R
import com.example.data.AppRepository
import com.example.data.LauncherPreferences
import com.example.data.PopupLaunchEngine
import com.example.data.SystemControlRepository
import com.example.databinding.ViewFloatingPopupBinding
import com.example.databinding.ViewFloatingPopupCardBinding
import com.example.model.AppItem
import com.example.model.GlassThemeConfig
import com.example.model.MiniAppType
import com.example.model.PopupAnchorCorner
import com.example.model.PopupSizePreset
import com.example.model.ResolvedMiniApp
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import com.example.ui.miniapp.MiniAppContentFactory
import com.example.ui.miniapp.MiniAppMenuAction
import com.example.ui.miniapp.MiniAppSession
import kotlin.math.roundToInt

class FloatingPopupWindowController(
    private val binding: ViewFloatingPopupBinding,
    private val prefs: LauncherPreferences,
    private val systemControl: SystemControlRepository,
    private val appRepo: AppRepository,
    private val installedAppsProvider: () -> List<AppItem>,
    private val onSwitchToSplit: (MiniAppType, String?, String) -> Unit,
    private val onRequestCameraPermission: ((onGranted: () -> Unit) -> Unit)? = null,
    private val onVisibilityOrModeChanged: ((isOpen: Boolean, isFullscreen: Boolean) -> Unit)? = null
) {

    enum class WindowSizeMode(val widthFrac: Float, val heightFrac: Float) {
        COMPACT(0.70f, 0.48f),
        MEDIUM(0.86f, 0.60f),
        TALL(0.94f, 0.80f)
    }

    private data class PopupWindowEntry(
        val windowId: String,
        val windowKey: String,
        var appItem: AppItem,
        var resolved: ResolvedMiniApp,
        val cardBinding: ViewFloatingPopupCardBinding,
        val session: MiniAppSession,
        var sizeMode: WindowSizeMode,
        var isFullscreen: Boolean,
        val lockedAspectRatio: Float,
        var isClosing: Boolean = false
    )

    private val openWindows = mutableListOf<PopupWindowEntry>()
    private var focusedWindowId: String? = null
    private var windowCounter = 0

    private var currentTheme = GlassThemeConfig()
    private var topInsetPx = 0
    private var bottomInsetPx = 0

    private val mainHandler = Handler(Looper.getMainLooper())
    private var holdingWindowEntry: PopupWindowEntry? = null
    private var isHoldingBottomZone = false
    private var isReadyForFullscreen = false
    private val holdFullscreenRunnable = Runnable {
        val entry = holdingWindowEntry ?: return@Runnable
        if (entry.isClosing || entry.isFullscreen || !isHoldingBottomZone) return@Runnable
        isReadyForFullscreen = true
        entry.cardBinding.popupDragHandle.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        showReleaseFullscreenPill()
    }

    init {
        applyTheme(prefs.glassTheme.value)
    }

    fun isFloatingOpen(): Boolean = openWindows.any { !it.isClosing }

    fun isFullscreen(): Boolean = openWindows.any { !it.isClosing && it.isFullscreen }

    fun isWindowExpandedOrVisible(): Boolean = isFloatingOpen()

    fun isTopWindowFullscreen(): Boolean = topActiveWindow()?.isFullscreen == true

    fun getOpenWindowCount(): Int = openWindows.count { !it.isClosing }

    fun getOpenWindowPackages(): List<String> =
        openWindows.filter { !it.isClosing }.map { it.windowKey }

    fun getFocusedWindowPackage(): String? = topActiveWindow()?.windowKey

    fun getWindowCardView(packageName: String): View? =
        openWindows.firstOrNull { !it.isClosing && it.windowKey == packageName }
            ?.cardBinding?.floatingPopupCard

    fun updateSystemInsets(topPx: Int, bottomPx: Int) {
        topInsetPx = topPx
        bottomInsetPx = bottomPx
        openWindows.forEach { entry ->
            if (!entry.isClosing && entry.isFullscreen) {
                applyFullscreenBounds(entry, animate = false)
            }
        }
    }

    fun isPointInsideAnyWindow(rawX: Float, rawY: Float): Boolean {
        val active = openWindows.filter { !it.isClosing }
        if (active.isEmpty()) return false
        if (active.any { it.isFullscreen }) return true
        val loc = IntArray(2)
        for (entry in active) {
            val card = entry.cardBinding.floatingPopupCard
            if (card.visibility != View.VISIBLE || card.width <= 0 || card.height <= 0) continue
            card.getLocationOnScreen(loc)
            val left = loc[0].toFloat()
            val top = loc[1].toFloat()
            if (rawX >= left && rawX <= left + card.width && rawY >= top && rawY <= top + card.height) {
                return true
            }
        }
        return false
    }

    fun showMiniApp(
        sourceItem: AppItem,
        resolved: ResolvedMiniApp,
        startExpanded: Boolean = false
    ) {
        val existing = openWindows.firstOrNull { !it.isClosing && it.windowKey == sourceItem.packageName }
        if (existing != null) {
            existing.appItem = sourceItem
            existing.resolved = resolved
            binding.floatingPopupOverlay.visibility = View.VISIBLE
            binding.floatingPopupOverlay.bringToFront()
            bringWindowToFront(existing)
            if (startExpanded && !existing.isFullscreen) {
                enterFullscreenMode(existing)
            } else if (!startExpanded && existing.isFullscreen) {
                restoreFloatingSizeMode(existing)
            } else {
                val card = existing.cardBinding.floatingPopupCard
                card.animate().cancel()
                card.scaleX = 0.96f
                card.scaleY = 0.96f
                card.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(150L)
                    .setInterpolator(OvershootInterpolator(1.06f))
                    .start()
            }
            onVisibilityOrModeChanged?.invoke(isFloatingOpen(), isFullscreen())
            return
        }

        // Cap concurrent popups cleanly to keep memory bounded
        while (openWindows.count { !it.isClosing } >= MAX_CONCURRENT_WINDOWS) {
            val oldest = openWindows.firstOrNull { !it.isClosing } ?: break
            disposeWindowImmediately(oldest)
        }

        val ctx = binding.root.context
        val cardBinding = ViewFloatingPopupCardBinding.inflate(
            LayoutInflater.from(ctx),
            binding.floatingWindowsContainer,
            false
        )

        val popupCfg = prefs.popupConfig.value
        val sizeMode = when (popupCfg.defaultSizePreset) {
            PopupSizePreset.COMPACT -> WindowSizeMode.COMPACT
            PopupSizePreset.MEDIUM -> WindowSizeMode.MEDIUM
            PopupSizePreset.TALL -> WindowSizeMode.TALL
        }

        val session = MiniAppContentFactory.create(
            context = ctx,
            parent = cardBinding.popupContentHost,
            type = resolved.type,
            initialUrl = resolved.initialUrl,
            prefs = prefs,
            systemControl = systemControl,
            appRepo = appRepo,
            installedAppsProvider = installedAppsProvider,
            requestCameraPermission = onRequestCameraPermission
        )
        cardBinding.popupContentHost.addView(session.rootView)
        binding.floatingWindowsContainer.addView(cardBinding.root)

        val lockedRatio = PopupLaunchEngine.resolveFloatingAspectRatio()

        val windowId = "win_${++windowCounter}_${sourceItem.packageName}"
        val entry = PopupWindowEntry(
            windowId = windowId,
            windowKey = sourceItem.packageName,
            appItem = sourceItem,
            resolved = resolved,
            cardBinding = cardBinding,
            session = session,
            sizeMode = sizeMode,
            isFullscreen = startExpanded,
            lockedAspectRatio = lockedRatio
        )

        cardBinding.floatingPopupCard.onWindowActivated = {
            if (!entry.isClosing) {
                bringWindowToFront(entry)
            }
        }
        setupCardControls(entry)

        openWindows.add(entry)
        focusedWindowId = entry.windowId

        binding.floatingPopupOverlay.visibility = View.VISIBLE
        binding.floatingPopupOverlay.bringToFront()
        cardBinding.floatingPopupCard.visibility = View.VISIBLE
        cardBinding.popupResizeHandle.visibility = if (entry.isFullscreen) View.GONE else View.VISIBLE
        cardBinding.popupBottomIndicator.visibility = if (entry.isFullscreen) View.GONE else View.VISIBLE
        binding.releaseFullscreenPill.visibility = View.GONE

        val cascadeIndex = (openWindows.count { !it.isClosing } - 1).coerceAtLeast(0)
        val placeWindow = {
            if (!entry.isClosing) {
                if (entry.isFullscreen) {
                    applyFullscreenBounds(entry, animate = false)
                } else {
                    applySizeModeDimensions(entry, entry.sizeMode)
                    positionCardWithSmartCascade(entry, popupCfg.defaultAnchorCorner, cascadeIndex)
                }
                applyThemeToCard(entry, currentTheme)
                updateZOrderingAndVisualFocus()
                cardBinding.floatingPopupCard.bringToFront()
                binding.releaseFullscreenPill.bringToFront()

                cardBinding.floatingPopupCard.alpha = 0f
                cardBinding.floatingPopupCard.scaleX = if (entry.isFullscreen) 0.96f else 0.88f
                cardBinding.floatingPopupCard.scaleY = if (entry.isFullscreen) 0.96f else 0.88f
                cardBinding.floatingPopupCard.animate().cancel()
                cardBinding.floatingPopupCard.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(200L)
                    .setInterpolator(OvershootInterpolator(1.06f))
                    .start()
            }
        }

        if (binding.floatingPopupOverlay.width > 0) {
            placeWindow()
        } else {
            // Apply initial layoutParams & elevations immediately so Robolectric/sync callers see valid state
            if (entry.isFullscreen) {
                applyFullscreenBounds(entry, animate = false)
            } else {
                applySizeModeDimensions(entry, entry.sizeMode)
                positionCardWithSmartCascade(entry, popupCfg.defaultAnchorCorner, cascadeIndex)
            }
            applyThemeToCard(entry, currentTheme)
            updateZOrderingAndVisualFocus()
            binding.floatingPopupOverlay.post { if (!entry.isClosing) placeWindow() }
        }
        onVisibilityOrModeChanged?.invoke(isFloatingOpen(), isFullscreen())
    }

    fun bringWindowToFront(packageName: String) {
        val entry = openWindows.firstOrNull { !it.isClosing && it.windowKey == packageName } ?: return
        bringWindowToFront(entry)
    }

    private fun bringWindowToFront(entry: PopupWindowEntry) {
        if (entry.isClosing) return
        val wasTop = openWindows.lastOrNull()?.windowId == entry.windowId
        if (!wasTop) {
            openWindows.remove(entry)
            openWindows.add(entry)
        }
        focusedWindowId = entry.windowId
        updateZOrderingAndVisualFocus()
        val card = entry.cardBinding.floatingPopupCard
        // Defer child-order mutation until after current dispatchTouchEvent frame to keep touch delivery intact
        card.post {
            if (!entry.isClosing && card.parent === binding.floatingWindowsContainer) {
                card.bringToFront()
                binding.releaseFullscreenPill.bringToFront()
            }
        }
    }

    fun dismissTopOverflowMenuIfOpen(): Boolean {
        for (entry in openWindows.asReversed()) {
            if (!entry.isClosing && entry.cardBinding.popupOverflowScrim.visibility == View.VISIBLE) {
                hideOverflowMenu(entry, animate = true)
                return true
            }
        }
        return false
    }

    fun restoreTopFullscreenToFloating(): Boolean {
        val top = topActiveWindow() ?: return false
        if (!top.isFullscreen) return false
        restoreFloatingSizeMode(top)
        return true
    }

    fun enterFullscreenMode() {
        topActiveWindow()?.let { enterFullscreenMode(it) }
    }

    fun restoreFloatingSizeMode() {
        topActiveWindow()?.let { restoreFloatingSizeMode(it) }
    }

    fun close() {
        val top = topActiveWindow() ?: return
        closeWindow(top)
    }

    fun closeWindowByPackage(packageName: String) {
        val entry = openWindows.firstOrNull { !it.isClosing && it.windowKey == packageName } ?: return
        closeWindow(entry)
    }

    fun closeImmediate() {
        cancelFullscreenHold()
        val snapshot = openWindows.toList()
        openWindows.clear()
        focusedWindowId = null
        snapshot.forEach { entry ->
            entry.isClosing = true
            entry.cardBinding.floatingPopupCard.animate().cancel()
            entry.session.onDispose.invoke()
            entry.cardBinding.popupContentHost.removeAllViews()
            binding.floatingWindowsContainer.removeView(entry.cardBinding.floatingPopupCard)
        }
        binding.floatingPopupOverlay.visibility = View.GONE
        onVisibilityOrModeChanged?.invoke(false, false)
    }

    fun applyTheme(theme: GlassThemeConfig) {
        currentTheme = theme
        val ctx = binding.root.context
        binding.releaseFullscreenPill.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = ctx,
            config = theme,
            cornerRadiusDp = 99f,
            isActive = true,
            activeAccentColor = 0xFF2563EB.toInt()
        )
        openWindows.forEach { entry ->
            if (!entry.isClosing) {
                applyThemeToCard(entry, theme)
            }
        }
        updateZOrderingAndVisualFocus()
    }

    private fun topActiveWindow(): PopupWindowEntry? =
        openWindows.lastOrNull { !it.isClosing }

    private fun enterFullscreenMode(entry: PopupWindowEntry) {
        if (entry.isClosing || entry.isFullscreen) return
        entry.isFullscreen = true
        hideOverflowMenu(entry, animate = false)
        entry.cardBinding.popupResizeHandle.visibility = View.GONE
        entry.cardBinding.popupBottomIndicator.visibility = View.GONE
        applyThemeToCard(entry, currentTheme)
        updateZOrderingAndVisualFocus()
        applyFullscreenBounds(entry, animate = true)
        onVisibilityOrModeChanged?.invoke(isFloatingOpen(), isFullscreen())
    }

    private fun restoreFloatingSizeMode(entry: PopupWindowEntry) {
        if (entry.isClosing || !entry.isFullscreen) return
        entry.isFullscreen = false
        hideOverflowMenu(entry, animate = false)
        entry.cardBinding.popupResizeHandle.visibility = View.VISIBLE
        entry.cardBinding.popupBottomIndicator.visibility = View.VISIBLE
        applyThemeToCard(entry, currentTheme)
        updateZOrderingAndVisualFocus()
        applySizeModeDimensions(entry, entry.sizeMode)
        val idx = openWindows.indexOf(entry).coerceAtLeast(0)
        positionCardWithSmartCascade(entry, prefs.popupConfig.value.defaultAnchorCorner, idx)
        onVisibilityOrModeChanged?.invoke(isFloatingOpen(), isFullscreen())
    }

    private fun closeWindow(entry: PopupWindowEntry) {
        if (entry.isClosing) return
        entry.isClosing = true
        if (holdingWindowEntry === entry) {
            cancelFullscreenHold()
        }
        hideOverflowMenu(entry, animate = false)
        openWindows.remove(entry)
        focusedWindowId = openWindows.lastOrNull { !it.isClosing }?.windowId
        updateZOrderingAndVisualFocus()
        onVisibilityOrModeChanged?.invoke(isFloatingOpen(), isFullscreen())

        val card = entry.cardBinding.floatingPopupCard
        card.animate().cancel()
        card.animate()
            .alpha(0f)
            .scaleX(0.90f)
            .scaleY(0.90f)
            .setDuration(150L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                entry.session.onDispose.invoke()
                entry.cardBinding.popupContentHost.removeAllViews()
                binding.floatingWindowsContainer.removeView(card)
                if (openWindows.isEmpty()) {
                    binding.floatingPopupOverlay.visibility = View.GONE
                }
            }
            .start()
    }

    private fun disposeWindowImmediately(entry: PopupWindowEntry) {
        entry.isClosing = true
        if (holdingWindowEntry === entry) {
            cancelFullscreenHold()
        }
        openWindows.remove(entry)
        entry.cardBinding.floatingPopupCard.animate().cancel()
        entry.session.onDispose.invoke()
        entry.cardBinding.popupContentHost.removeAllViews()
        binding.floatingWindowsContainer.removeView(entry.cardBinding.floatingPopupCard)
    }

    private fun applyThemeToCard(entry: PopupWindowEntry, theme: GlassThemeConfig) {
        val ctx = binding.root.context
        val cardBinding = entry.cardBinding
        val cardCornerDp = if (entry.isFullscreen) 0f else 24f

        cardBinding.floatingPopupCard.background = LiquidGlassSurfaceHelper.createPopupShellDrawable(
            context = ctx,
            config = theme,
            cornerRadiusDp = cardCornerDp
        )
        applyRoundedOutline(cardBinding.floatingPopupCard, cardCornerDp)

        cardBinding.popupTopBar.setBackgroundColor(
            if (entry.isFullscreen) 0x80081020.toInt() else 0x5E0A1326
        )

        cardBinding.popupOverflowCard.background = LiquidGlassSurfaceHelper.createPopupPopoverMenuDrawable(
            context = ctx,
            config = theme,
            cornerRadiusDp = 20f
        )
        applyRoundedOutline(cardBinding.popupOverflowCard, 20f)
    }

    private fun updateZOrderingAndVisualFocus() {
        val density = binding.root.resources.displayMetrics.density
        val active = openWindows.filter { !it.isClosing }
        active.forEachIndexed { index, entry ->
            val card = entry.cardBinding.floatingPopupCard
            // Keep floating popups visibly above any fullscreen popup window, ordered bottom -> top
            card.elevation = if (entry.isFullscreen) {
                (8f + index * 2f) * density
            } else {
                (18f + index * 4f) * density
            }
            if (!entry.isClosing) {
                val isFocused = entry.windowId == focusedWindowId
                card.alpha = if (isFocused) 1f else 0.96f
            }
        }
    }

    private fun applyRoundedOutline(view: View, cornerRadiusDp: Float) {
        if (cornerRadiusDp <= 0f) {
            view.clipToOutline = false
            view.outlineProvider = ViewOutlineProvider.BACKGROUND
            return
        }
        val radiusPx = cornerRadiusDp * view.resources.displayMetrics.density
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
            }
        }
        view.clipToOutline = true
        view.invalidateOutline()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupCardControls(entry: PopupWindowEntry) {
        val cardBinding = entry.cardBinding
        LiquidGlassTouchHelper.attachPressEffect(cardBinding.btnPopupMoreMenu, isCircle = true, pressedScale = 0.90f)

        cardBinding.btnPopupMoreMenu.setOnClickListener {
            bringWindowToFront(entry)
            if (cardBinding.popupOverflowScrim.visibility == View.VISIBLE) {
                hideOverflowMenu(entry, animate = true)
            } else {
                showOverflowMenu(entry)
            }
        }
        cardBinding.popupOverflowScrim.setOnClickListener {
            hideOverflowMenu(entry, animate = true)
        }

        // Top-center ••• drag handle moves this floating window independently + supports Hold-at-Bottom Fullscreen
        var dragStartRawX = 0f
        var dragStartRawY = 0f
        var cardStartTransX = 0f
        var cardStartTransY = 0f
        val overlayLoc = IntArray(2)

        cardBinding.popupDragHandle.setOnTouchListener { _, event ->
            val card = cardBinding.floatingPopupCard
            val overlay = binding.floatingPopupOverlay
            val density = binding.root.resources.displayMetrics.density

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    bringWindowToFront(entry)
                    hideOverflowMenu(entry, animate = false)
                    dragStartRawX = event.rawX
                    dragStartRawY = event.rawY
                    cardStartTransX = card.translationX
                    cardStartTransY = card.translationY
                    cancelFullscreenHold()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val overlayW = overlay.width
                    val overlayH = overlay.height
                    if (entry.isFullscreen) {
                        if (event.rawY - dragStartRawY > 54f * density) {
                            restoreFloatingSizeMode(entry)
                            cardStartTransX = ((overlayW - card.width) / 2f).coerceAtLeast(8f * density)
                            cardStartTransY = topInsetPx + 12f * density
                            dragStartRawX = event.rawX
                            dragStartRawY = event.rawY
                        }
                        return@setOnTouchListener true
                    }

                    val minX = 8f * density
                    val maxX = (overlayW - card.width - 8f * density).coerceAtLeast(minX)
                    val minY = topInsetPx + 6f * density
                    val maxY = (overlayH - bottomInsetPx - card.height * 0.35f).coerceAtLeast(minY)

                    card.translationX = (cardStartTransX + (event.rawX - dragStartRawX)).coerceIn(minX, maxX)
                    card.translationY = (cardStartTransY + (event.rawY - dragStartRawY)).coerceIn(minY, maxY)

                    overlay.getLocationOnScreen(overlayLoc)
                    val bottomZonePx = (118f * density) + bottomInsetPx
                    val inBottomZone = isInBottomFullscreenZone(
                        rawY = event.rawY,
                        overlayTopOnScreen = overlayLoc[1].toFloat(),
                        overlayHeight = overlayH.toFloat(),
                        bottomZoneHeightPx = bottomZonePx
                    )

                    if (inBottomZone && !isHoldingBottomZone) {
                        holdingWindowEntry = entry
                        isHoldingBottomZone = true
                        mainHandler.removeCallbacks(holdFullscreenRunnable)
                        mainHandler.postDelayed(holdFullscreenRunnable, FULLSCREEN_HOLD_DELAY_MS)
                    } else if (!inBottomZone && isHoldingBottomZone && holdingWindowEntry === entry) {
                        cancelFullscreenHold()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val triggerFullscreen = (event.actionMasked == MotionEvent.ACTION_UP) &&
                        isReadyForFullscreen &&
                        holdingWindowEntry === entry &&
                        !entry.isFullscreen
                    cancelFullscreenHold()
                    if (triggerFullscreen) {
                        enterFullscreenMode(entry)
                    } else if (!entry.isFullscreen) {
                        clampCardInsideSafeBounds(entry)
                    }
                    true
                }
                else -> false
            }
        }

        // Bottom-right corner aspect-locked resize handle for this specific window
        var resizeStartRawX = 0f
        var resizeStartRawY = 0f
        var startWidth = 0
        var startHeight = 0

        cardBinding.popupResizeHandle.setOnTouchListener { v, event ->
            if (entry.isFullscreen) return@setOnTouchListener false
            val card = cardBinding.floatingPopupCard
            val metrics = binding.root.resources.displayMetrics
            val density = metrics.density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    bringWindowToFront(entry)
                    resizeStartRawX = event.rawX
                    resizeStartRawY = event.rawY
                    startWidth = card.width.takeIf { it > 0 } ?: card.layoutParams.width.coerceAtLeast(1)
                    startHeight = card.height.takeIf { it > 0 } ?: card.layoutParams.height.coerceAtLeast(1)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    val overlayW = binding.floatingPopupOverlay.width.takeIf { it > 0 } ?: metrics.widthPixels
                    val overlayH = binding.floatingPopupOverlay.height.takeIf { it > 0 } ?: metrics.heightPixels
                    val minW = (180f * density).roundToInt().coerceAtMost(overlayW)
                    val minH = (minW / entry.lockedAspectRatio).roundToInt()
                        .coerceAtLeast((100f * density).roundToInt())
                        .coerceAtMost(overlayH)
                    val maxW = (overlayW - card.translationX - 8f * density).roundToInt().coerceAtLeast(minW)
                    val maxH = (overlayH - bottomInsetPx - card.translationY - 8f * density).roundToInt().coerceAtLeast(minH)

                    val reqW = (startWidth + (event.rawX - resizeStartRawX)).roundToInt()
                    val reqH = (startHeight + (event.rawY - resizeStartRawY)).roundToInt()
                    val (lockedW, lockedH) = PopupLaunchEngine.calculateAspectLockedSize(
                        requestedWidth = reqW,
                        requestedHeight = reqH,
                        aspectRatio = entry.lockedAspectRatio,
                        minWidth = minW,
                        minHeight = minH,
                        maxWidth = maxW,
                        maxHeight = maxH
                    )
                    val lp = card.layoutParams
                    lp.width = lockedW
                    lp.height = lockedH
                    card.layoutParams = lp
                    card.invalidateOutline()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    clampCardInsideSafeBounds(entry)
                    card.invalidateOutline()
                    true
                }
                else -> false
            }
        }
    }

    private fun showOverflowMenu(entry: PopupWindowEntry) {
        val ctx = binding.root.context
        val cardBinding = entry.cardBinding
        val container = cardBinding.popupOverflowItemsContainer
        container.removeAllViews()

        val actions = mutableListOf<MiniAppMenuAction>()
        actions.addAll(entry.session.menuActionsProvider.invoke())

        if (entry.isFullscreen) {
            actions.add(
                MiniAppMenuAction(
                    id = "restore_float",
                    label = ctx.getString(R.string.popup_menu_restore_float),
                    iconRes = R.drawable.ic_minimize
                ) {
                    restoreFloatingSizeMode(entry)
                }
            )
        }
        actions.add(
            MiniAppMenuAction(
                id = "open_split",
                label = ctx.getString(R.string.popup_menu_split),
                iconRes = R.drawable.ic_split_screen
            ) {
                // Close only this window and open Split View underneath while keeping other popups on top
                val resolved = entry.resolved
                closeWindow(entry)
                onSwitchToSplit(resolved.type, resolved.initialUrl, resolved.title)
            }
        )
        actions.add(
            MiniAppMenuAction(
                id = "close_win",
                label = ctx.getString(R.string.popup_menu_close),
                iconRes = R.drawable.ic_close
            ) {
                closeWindow(entry)
            }
        )

        val density = ctx.resources.displayMetrics.density
        actions.forEachIndexed { idx, action ->
            val isDestructive = action.id == "close_win"
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = (46 * density).roundToInt()
                setPadding(
                    (12 * density).roundToInt(),
                    (9 * density).roundToInt(),
                    (12 * density).roundToInt(),
                    (9 * density).roundToInt()
                )
                isClickable = true
                isFocusable = true
                background = LiquidGlassSurfaceHelper.createPopupShellDrawable(
                    ctx,
                    currentTheme.copy(panelOpacity = 0.42f, panelGlowIntensity = 0.72f),
                    cornerRadiusDp = 14f
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = if (idx == actions.lastIndex) 0 else (5 * density).roundToInt()
                }
                LiquidGlassTouchHelper.attachPressEffect(this, cornerRadiusDp = 14f, pressedScale = 0.96f)
                setOnClickListener {
                    hideOverflowMenu(entry, animate = false)
                    action.onSelect()
                }
            }

            val icon = ImageView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    (19 * density).roundToInt(),
                    (19 * density).roundToInt()
                )
                setImageResource(action.iconRes)
                setColorFilter(if (isDestructive) 0xFFFCA5A5.toInt() else 0xFFBAE6FD.toInt())
                contentDescription = null
            }
            val label = TextView(ctx).apply {
                text = action.label
                textSize = 13.5f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setTextColor(if (isDestructive) 0xFFFCA5A5.toInt() else 0xFFF8FAFC.toInt())
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = (10 * density).roundToInt()
                }
            }
            row.addView(icon)
            row.addView(label)
            container.addView(row)
        }

        cardBinding.popupOverflowScrim.visibility = View.VISIBLE
        cardBinding.popupOverflowCard.alpha = 0f
        cardBinding.popupOverflowCard.scaleX = 0.90f
        cardBinding.popupOverflowCard.scaleY = 0.90f
        cardBinding.popupOverflowCard.pivotX = cardBinding.popupOverflowCard.width.toFloat().coerceAtLeast(180f)
        cardBinding.popupOverflowCard.pivotY = 0f
        cardBinding.popupOverflowCard.animate().cancel()
        cardBinding.popupOverflowCard.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(150L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun hideOverflowMenu(entry: PopupWindowEntry, animate: Boolean) {
        val cardBinding = entry.cardBinding
        if (cardBinding.popupOverflowScrim.visibility != View.VISIBLE) return
        if (!animate) {
            cardBinding.popupOverflowCard.animate().cancel()
            cardBinding.popupOverflowScrim.visibility = View.GONE
            return
        }
        cardBinding.popupOverflowCard.animate().cancel()
        cardBinding.popupOverflowCard.animate()
            .alpha(0f)
            .scaleX(0.92f)
            .scaleY(0.92f)
            .setDuration(110L)
            .withEndAction {
                cardBinding.popupOverflowScrim.visibility = View.GONE
            }
            .start()
    }

    private fun showReleaseFullscreenPill() {
        val pill = binding.releaseFullscreenPill
        pill.visibility = View.VISIBLE
        pill.bringToFront()
        pill.alpha = 0f
        pill.scaleX = 0.88f
        pill.scaleY = 0.88f
        pill.animate().cancel()
        pill.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(170L)
            .setInterpolator(OvershootInterpolator(1.12f))
            .start()
    }

    private fun cancelFullscreenHold() {
        holdingWindowEntry = null
        isHoldingBottomZone = false
        isReadyForFullscreen = false
        mainHandler.removeCallbacks(holdFullscreenRunnable)
        if (binding.releaseFullscreenPill.visibility == View.VISIBLE) {
            binding.releaseFullscreenPill.animate().cancel()
            binding.releaseFullscreenPill.visibility = View.GONE
        }
    }

    private fun applyFullscreenBounds(entry: PopupWindowEntry, animate: Boolean) {
        val metrics = binding.root.resources.displayMetrics
        val overlayW = binding.floatingPopupOverlay.width.takeIf { it > 0 } ?: metrics.widthPixels
        val overlayH = binding.floatingPopupOverlay.height.takeIf { it > 0 } ?: metrics.heightPixels
        val availH = (overlayH - topInsetPx - bottomInsetPx).coerceAtLeast(320)

        val card = entry.cardBinding.floatingPopupCard
        val lp = card.layoutParams
        lp.width = overlayW
        lp.height = availH
        card.layoutParams = lp

        if (animate) {
            card.animate()
                .translationX(0f)
                .translationY(topInsetPx.toFloat())
                .setDuration(200L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            card.translationX = 0f
            card.translationY = topInsetPx.toFloat()
        }
    }

    private fun applySizeModeDimensions(entry: PopupWindowEntry, mode: WindowSizeMode) {
        val metrics = binding.root.resources.displayMetrics
        val density = metrics.density
        val overlayW = binding.floatingPopupOverlay.width.takeIf { it > 0 } ?: metrics.widthPixels
        val overlayH = binding.floatingPopupOverlay.height.takeIf { it > 0 } ?: metrics.heightPixels
        val availH = (overlayH - topInsetPx - bottomInsetPx - (20f * density).roundToInt()).coerceAtLeast(280)

        val maxW = (overlayW - (16f * density).roundToInt()).coerceAtLeast(1)
        val minW = (180f * density).roundToInt().coerceAtMost(maxW)
        val minH = (minW / entry.lockedAspectRatio).roundToInt()
            .coerceAtLeast((100f * density).roundToInt())
            .coerceAtMost(availH)

        val desiredW = (maxW * mode.widthFrac).roundToInt()
        val desiredH = (desiredW / entry.lockedAspectRatio).roundToInt()
        val (targetW, targetH) = PopupLaunchEngine.calculateAspectLockedSize(
            requestedWidth = desiredW,
            requestedHeight = desiredH,
            aspectRatio = entry.lockedAspectRatio,
            minWidth = minW,
            minHeight = minH,
            maxWidth = maxW,
            maxHeight = availH
        )

        val lp = entry.cardBinding.floatingPopupCard.layoutParams
        lp.width = targetW
        lp.height = targetH
        entry.cardBinding.floatingPopupCard.layoutParams = lp
    }

    private fun positionCardWithSmartCascade(
        entry: PopupWindowEntry,
        corner: PopupAnchorCorner,
        cascadeIndex: Int
    ) {
        val metrics = binding.root.resources.displayMetrics
        val density = metrics.density
        val overlayW = binding.floatingPopupOverlay.width.takeIf { it > 0 } ?: metrics.widthPixels
        val overlayH = binding.floatingPopupOverlay.height.takeIf { it > 0 } ?: metrics.heightPixels
        val card = entry.cardBinding.floatingPopupCard
        val lp = card.layoutParams
        val w = lp.width
        val h = lp.height
        val margin = 12f * density
        val safeTop = topInsetPx + 14f * density
        val safeBottom = overlayH - bottomInsetPx - h - 14f * density

        var tx = when (corner) {
            PopupAnchorCorner.TOP_LEFT, PopupAnchorCorner.BOTTOM_LEFT -> margin
            PopupAnchorCorner.TOP_RIGHT, PopupAnchorCorner.BOTTOM_RIGHT ->
                (overlayW - w - margin).coerceAtLeast(margin)
            PopupAnchorCorner.CENTER -> ((overlayW - w) / 2f).coerceAtLeast(margin)
        }
        var ty = when (corner) {
            PopupAnchorCorner.TOP_LEFT, PopupAnchorCorner.TOP_RIGHT -> safeTop
            PopupAnchorCorner.BOTTOM_LEFT, PopupAnchorCorner.BOTTOM_RIGHT ->
                safeBottom.coerceAtLeast(safeTop)
            PopupAnchorCorner.CENTER ->
                (topInsetPx + (overlayH - topInsetPx - bottomInsetPx - h) / 2f).coerceAtLeast(safeTop)
        }

        val step = cascadeIndex % 5
        if (step > 0) {
            when (corner) {
                PopupAnchorCorner.CENTER -> {
                    val xSign = if (step % 2 == 1) -1f else 1f
                    tx += xSign * 18f * density * ((step + 1) / 2)
                    ty += when (step) {
                        1 -> -42f * density
                        2 -> 44f * density
                        3 -> -76f * density
                        else -> 76f * density
                    }
                }
                PopupAnchorCorner.TOP_RIGHT, PopupAnchorCorner.BOTTOM_RIGHT -> {
                    tx -= step * 20f * density
                    ty += if (corner == PopupAnchorCorner.BOTTOM_RIGHT) -step * 34f * density else step * 34f * density
                }
                PopupAnchorCorner.TOP_LEFT, PopupAnchorCorner.BOTTOM_LEFT -> {
                    tx += step * 20f * density
                    ty += if (corner == PopupAnchorCorner.BOTTOM_LEFT) -step * 34f * density else step * 34f * density
                }
            }
        }

        card.translationX = tx
        card.translationY = ty
        clampCardInsideSafeBounds(entry)
    }

    private fun clampCardInsideSafeBounds(entry: PopupWindowEntry) {
        val metrics = binding.root.resources.displayMetrics
        val density = metrics.density
        val overlayW = binding.floatingPopupOverlay.width.takeIf { it > 0 } ?: metrics.widthPixels
        val overlayH = binding.floatingPopupOverlay.height.takeIf { it > 0 } ?: metrics.heightPixels
        val card = entry.cardBinding.floatingPopupCard
        val lp = card.layoutParams
        val minX = 8f * density
        val maxX = (overlayW - lp.width - 8f * density).coerceAtLeast(minX)
        val minY = topInsetPx + 8f * density
        val maxY = (overlayH - bottomInsetPx - lp.height - 8f * density).coerceAtLeast(minY)
        card.translationX = card.translationX.coerceIn(minX, maxX)
        card.translationY = card.translationY.coerceIn(minY, maxY)
    }

    companion object {
        const val FULLSCREEN_HOLD_DELAY_MS = 1050L
        private const val MAX_CONCURRENT_WINDOWS = 6

        fun isInBottomFullscreenZone(
            rawY: Float,
            overlayTopOnScreen: Float,
            overlayHeight: Float,
            bottomZoneHeightPx: Float
        ): Boolean {
            if (overlayHeight <= 0f) return false
            val localY = rawY - overlayTopOnScreen
            return localY >= (overlayHeight - bottomZoneHeightPx)
        }
    }
}
