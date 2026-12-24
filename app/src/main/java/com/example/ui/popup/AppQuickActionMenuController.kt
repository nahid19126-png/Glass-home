package com.example.ui.popup

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.graphics.PointF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import com.example.R
import com.example.data.AppShortcutCatalog
import com.example.data.HeavyAppGuard
import com.example.data.LauncherPreferences
import com.example.databinding.ViewAppQuickMenuBinding
import com.example.model.AppItem
import com.example.model.AppWidgetSizePreset
import com.example.model.GlassThemeConfig
import com.example.model.LaunchMode
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import kotlin.math.roundToInt

enum class HomeWidgetKind {
    CLOCK,
    WEATHER,
    ANALOG_CLOCK
}

class AppQuickActionMenuController(
    private val binding: ViewAppQuickMenuBinding,
    private val prefs: LauncherPreferences,
    private val onLaunchRequested: (AppItem, LaunchMode) -> Unit,
    private val onCustomizeRequested: (AppItem) -> Unit,
    private val onEditHomeRequested: () -> Unit = {},
    private val onAppInfoRequested: (AppItem) -> Unit = {},
    private val onHideToggled: (AppItem, Boolean) -> Unit = { _, _ -> },
    private val onLockToggled: (AppItem, Boolean) -> Unit = { _, _ -> },
    private val onRemoveOrUninstallRequested: (AppItem, Boolean) -> Unit = { _, _ -> },
    private val onWidgetSettingsRequested: (HomeWidgetKind) -> Unit = {},
    private val onWidgetRemoveRequested: (HomeWidgetKind) -> Unit = {},
    private val onAppWidgetSizeSelected: (AppItem, AppWidgetSizePreset) -> Unit = { _, _ -> },
    private val onVisibilityChanged: (Boolean) -> Unit = {}
) {

    private var activeApp: AppItem? = null
    private var activeAppFromDrawer: Boolean = false
    private var activeWidget: HomeWidgetKind? = null
    private var currentTheme = GlassThemeConfig()
    private var isOpen = false
    private var topInsetPx = 0
    private var bottomInsetPx = 0
    private var hiddenAnchorView: View? = null

    init {
        setupInteractions()
        applyTheme(prefs.glassTheme.value)
    }

    fun isMenuOpen(): Boolean = isOpen

    fun updateSystemInsets(topPx: Int, bottomPx: Int) {
        topInsetPx = topPx
        bottomInsetPx = bottomPx
    }

    fun showForAnchor(
        item: AppItem,
        anchorView: View,
        isDrawerSource: Boolean = false
    ) {
        activeApp = item
        activeAppFromDrawer = isDrawerSource
        activeWidget = null
        anchorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

        binding.quickMenuAppRowsGroup.visibility = View.VISIBLE
        binding.quickMenuWidgetRowsGroup.visibility = View.GONE
        binding.quickMenuAppIcon.visibility = View.VISIBLE
        binding.quickMenuWidgetIcon.visibility = View.GONE

        binding.quickMenuAppLabel.text = item.label
        binding.quickMenuAppIcon.bindIcon(
            key = "qmenu_${item.packageName}",
            drawable = item.icon,
            style = item.styleOverride ?: currentTheme.globalIconStyle,
            tintOverride = item.tintOverride,
            iconScale = item.iconScale,
            themeConfig = currentTheme
        )

        val isHeavy = HeavyAppGuard.isHeavyOrGameApp(item, prefs.popupConfig.value)
        binding.quickMenuHeavyBadge.visibility = if (isHeavy) View.VISIBLE else View.GONE

        val isHidden = prefs.hiddenPackages.value.contains(item.packageName)
        binding.tvQuickMenuHideLabel.setText(
            if (isHidden) R.string.action_unhide_app else R.string.action_hide_app
        )

        val isLocked = prefs.lockedPackages.value.contains(item.packageName)
        binding.tvQuickMenuLockLabel.setText(
            if (isLocked) R.string.action_unlock_app else R.string.action_lock_app
        )

        val isHomeOrDock = prefs.homePackages.value.contains(item.packageName) ||
            prefs.dockPackages.value.contains(item.packageName)
        val isBuiltIn = item.isBuiltInMiniApp || item.isLauncherSettingsApp
        when {
            !isDrawerSource && isHomeOrDock -> {
                binding.btnQuickMenuRemoveUninstall.visibility = View.VISIBLE
                binding.tvQuickMenuRemoveLabel.setText(R.string.action_remove_from_home)
            }
            isDrawerSource && !isBuiltIn -> {
                binding.btnQuickMenuRemoveUninstall.visibility = View.VISIBLE
                binding.tvQuickMenuRemoveLabel.setText(R.string.action_uninstall_app)
            }
            isHomeOrDock -> {
                binding.btnQuickMenuRemoveUninstall.visibility = View.VISIBLE
                binding.tvQuickMenuRemoveLabel.setText(R.string.action_remove_from_home)
            }
            else -> {
                binding.btnQuickMenuRemoveUninstall.visibility = View.GONE
            }
        }

        val showSizeBar = !isDrawerSource &&
            prefs.homePackages.value.contains(item.packageName) &&
            AppShortcutCatalog.isResizableSupported(item)
        binding.quickMenuWidgetSizeRow.visibility = if (showSizeBar) View.VISIBLE else View.GONE
        if (showSizeBar) {
            updateWidgetSizeChips(item.packageName)
        }

        updatePinButtons(item.packageName)
        bindSharpAnchorMirror(item, anchorView)
        showAnchoredCard(anchorView)
    }

    fun showForWidget(
        kind: HomeWidgetKind,
        title: String,
        anchorView: View
    ) {
        restoreHiddenAnchor()
        binding.quickMenuAnchorMirror.visibility = View.GONE
        binding.quickMenuWidgetSizeRow.visibility = View.GONE
        activeApp = null
        activeAppFromDrawer = false
        activeWidget = kind
        anchorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

        binding.quickMenuAppRowsGroup.visibility = View.GONE
        binding.quickMenuWidgetRowsGroup.visibility = View.VISIBLE
        binding.quickMenuAppIcon.visibility = View.GONE
        binding.quickMenuWidgetIcon.visibility = View.VISIBLE
        binding.quickMenuHeavyBadge.visibility = View.GONE

        binding.quickMenuAppLabel.text = title
        val iconRes = when (kind) {
            HomeWidgetKind.WEATHER -> R.drawable.ic_weather_snow
            HomeWidgetKind.CLOCK, HomeWidgetKind.ANALOG_CLOCK -> R.drawable.ic_alarm
        }
        binding.quickMenuWidgetIcon.setImageResource(iconRes)
        binding.tvWidgetMenuSettingsLabel.setText(
            if (kind == HomeWidgetKind.CLOCK) R.string.action_resize_clock else R.string.action_widget_settings
        )

        showAnchoredCard(anchorView)
    }

    private fun bindSharpAnchorMirror(item: AppItem, anchorView: View) {
        restoreHiddenAnchor()
        val iconTarget = anchorView.findViewById<View>(R.id.appIconView) ?: anchorView
        val labelView = anchorView.findViewById<android.widget.TextView>(R.id.appLabelText)

        binding.quickMenuAnchorMirrorIcon.bindIcon(
            key = "mirror_${item.packageName}",
            drawable = item.icon,
            style = item.styleOverride ?: currentTheme.globalIconStyle,
            tintOverride = item.tintOverride,
            iconScale = item.iconScale,
            themeConfig = currentTheme
        )
        val iconW = iconTarget.width.takeIf { it > 0 }
            ?: (60f * binding.root.resources.displayMetrics.density).roundToInt()
        val iconH = iconTarget.height.takeIf { it > 0 } ?: iconW
        binding.quickMenuAnchorMirrorIcon.layoutParams =
            binding.quickMenuAnchorMirrorIcon.layoutParams.apply {
                width = iconW
                height = iconH
            }

        if (labelView != null && labelView.visibility == View.VISIBLE && !labelView.text.isNullOrBlank()) {
            binding.quickMenuAnchorMirrorLabel.visibility = View.VISIBLE
            binding.quickMenuAnchorMirrorLabel.text = labelView.text
        } else {
            binding.quickMenuAnchorMirrorLabel.visibility = View.GONE
        }

        val overlay = binding.appQuickMenuOverlay
        val positionMirror = {
            if (isOpen && activeApp != null) {
                val overlayLoc = IntArray(2)
                val targetLoc = IntArray(2)
                overlay.getLocationInWindow(overlayLoc)
                iconTarget.getLocationInWindow(targetLoc)
                val mirror = binding.quickMenuAnchorMirror
                mirror.measure(
                    View.MeasureSpec.makeMeasureSpec(overlay.width.coerceAtLeast(200), View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(overlay.height.coerceAtLeast(200), View.MeasureSpec.AT_MOST)
                )
                val mirrorW = mirror.measuredWidth.coerceAtLeast(iconW)
                mirror.translationX = (targetLoc[0] - overlayLoc[0]) - ((mirrorW - iconW) / 2f)
                mirror.translationY = (targetLoc[1] - overlayLoc[1]).toFloat()
                mirror.visibility = View.VISIBLE
                hiddenAnchorView = anchorView
                anchorView.alpha = 0f
            }
        }
        if (overlay.width > 0 && overlay.height > 0 && iconTarget.width > 0) {
            positionMirror()
        } else {
            overlay.post { positionMirror() }
        }
    }

    private fun restoreHiddenAnchor() {
        hiddenAnchorView?.alpha = 1f
        hiddenAnchorView = null
    }

    private fun showAnchoredCard(anchorView: View) {
        binding.appQuickMenuOverlay.visibility = View.VISIBLE
        binding.appQuickMenuOverlay.bringToFront()
        binding.appQuickMenuOverlay.alpha = 1f

        val overlay = binding.appQuickMenuOverlay
        val card = binding.appQuickMenuCard

        val positionAction = {
            val density = overlay.resources.displayMetrics.density
            val overlayW = overlay.width.takeIf { it > 0 } ?: overlay.resources.displayMetrics.widthPixels
            val overlayH = overlay.height.takeIf { it > 0 } ?: overlay.resources.displayMetrics.heightPixels

            val cardWidthPx = (256f * density).roundToInt()
                .coerceAtMost((overlayW - 24f * density).roundToInt().coerceAtLeast(200))
            val safeTop = topInsetPx + (12f * density)
            val safeBottom = bottomInsetPx + (12f * density)
            val maxCardH = (overlayH - safeTop - safeBottom).roundToInt().coerceAtLeast(240)

            card.measure(
                View.MeasureSpec.makeMeasureSpec(cardWidthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(maxCardH, View.MeasureSpec.AT_MOST)
            )
            val measuredW = card.measuredWidth.coerceAtLeast(cardWidthPx)
            val measuredH = card.measuredHeight.coerceAtMost(maxCardH)

            val overlayLoc = IntArray(2)
            val anchorLoc = IntArray(2)
            overlay.getLocationInWindow(overlayLoc)
            anchorView.getLocationInWindow(anchorLoc)

            val anchorLeft = (anchorLoc[0] - overlayLoc[0]).toFloat()
            val anchorTop = (anchorLoc[1] - overlayLoc[1]).toFloat()
            val anchorW = anchorView.width.toFloat().coerceAtLeast(48f * density)
            val anchorH = anchorView.height.toFloat().coerceAtLeast(48f * density)

            val pos = computeMenuPosition(
                overlayWidth = overlayW.toFloat(),
                overlayHeight = overlayH.toFloat(),
                menuWidth = measuredW.toFloat(),
                menuHeight = measuredH.toFloat(),
                anchorLeft = anchorLeft,
                anchorTop = anchorTop,
                anchorWidth = anchorW,
                anchorHeight = anchorH,
                safeTop = safeTop,
                safeBottom = safeBottom,
                sideMargin = 12f * density,
                gap = 10f * density
            )

            card.translationX = pos.x
            card.translationY = pos.y
            card.pivotX = ((anchorLeft + anchorW / 2f) - pos.x).coerceIn(0f, measuredW.toFloat())
            card.pivotY = if (pos.y < anchorTop) measuredH.toFloat() else 0f

            card.animate().cancel()
            card.alpha = 0f
            card.scaleX = 0.86f
            card.scaleY = 0.86f
            card.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(190L)
                .setInterpolator(OvershootInterpolator(1.15f))
                .start()
        }

        val wasOpen = isOpen
        isOpen = true
        if (!wasOpen) {
            onVisibilityChanged(true)
        }
        if (overlay.width > 0 && overlay.height > 0) {
            positionAction()
        } else {
            overlay.post { if (isOpen) positionAction() }
        }
    }

    fun close(immediate: Boolean = false) {
        restoreHiddenAnchor()
        binding.quickMenuAnchorMirror.visibility = View.GONE
        if (!isOpen) return
        isOpen = false
        onVisibilityChanged(false)
        val card = binding.appQuickMenuCard
        card.animate().cancel()
        if (immediate) {
            binding.appQuickMenuOverlay.visibility = View.GONE
            return
        }
        card.animate()
            .alpha(0f)
            .scaleX(0.90f)
            .scaleY(0.90f)
            .setDuration(130L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!isOpen) {
                    binding.appQuickMenuOverlay.visibility = View.GONE
                }
            }
            .start()
    }

    private fun hasBackdropBlurSupport(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val isLowRam = try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.isLowRamDevice == true
        } catch (_: Exception) {
            false
        }
        return !isLowRam
    }

    fun applyTheme(theme: GlassThemeConfig) {
        currentTheme = theme
        val ctx = binding.root.context
        val useOpaqueFallback = !hasBackdropBlurSupport(ctx)
        binding.appQuickMenuOverlay.setBackgroundColor(
            if (useOpaqueFallback) 0x38060B18 else 0x08060B18
        )
        binding.appQuickMenuCard.background = LiquidGlassSurfaceHelper.createLiquidGlassContextMenuDrawable(
            context = ctx,
            config = theme,
            cornerRadiusDp = 26f,
            useOpaqueFallback = useOpaqueFallback
        )
        binding.btnQuickMenuClose.background = LiquidGlassSurfaceHelper.createBorderlessMenuRowRipple(
            context = ctx,
            cornerRadiusDp = 99f
        )

        listOf(
            binding.btnQuickMenuPopup,
            binding.btnQuickMenuNormal,
            binding.btnQuickMenuSplit,
            binding.btnQuickMenuEditHome,
            binding.btnQuickMenuAppInfo,
            binding.btnQuickMenuHide,
            binding.btnQuickMenuLock,
            binding.btnWidgetMenuEditHome,
            binding.btnWidgetMenuSettings,
            binding.btnQuickMenuPinHome,
            binding.btnQuickMenuPinDock,
            binding.btnQuickMenuCustomize
        ).forEach { row ->
            row.background = LiquidGlassSurfaceHelper.createBorderlessMenuRowRipple(
                context = ctx,
                cornerRadiusDp = 14f,
                isDestructive = false
            )
        }

        listOf(
            binding.btnQuickMenuRemoveUninstall,
            binding.btnWidgetMenuRemove
        ).forEach { row ->
            row.background = LiquidGlassSurfaceHelper.createBorderlessMenuRowRipple(
                context = ctx,
                cornerRadiusDp = 14f,
                isDestructive = true
            )
        }

        activeApp?.let { updateWidgetSizeChips(it.packageName) }
    }

    private fun setupInteractions() {
        binding.appQuickMenuOverlay.setOnClickListener { close() }
        binding.btnQuickMenuClose.setOnClickListener { close() }

        listOf(
            binding.btnQuickMenuPopup,
            binding.btnQuickMenuNormal,
            binding.btnQuickMenuSplit,
            binding.btnQuickMenuEditHome,
            binding.btnQuickMenuAppInfo,
            binding.btnQuickMenuHide,
            binding.btnQuickMenuLock,
            binding.btnQuickMenuRemoveUninstall,
            binding.btnWidgetMenuEditHome,
            binding.btnWidgetMenuSettings,
            binding.btnWidgetMenuRemove
        ).forEach { row ->
            LiquidGlassTouchHelper.attachPressEffect(row, cornerRadiusDp = 16f, pressedScale = 0.96f)
        }
        LiquidGlassTouchHelper.attachPressEffect(binding.btnQuickMenuPinHome, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnQuickMenuPinDock, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnQuickMenuCustomize, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnQuickMenuClose, isCircle = true, pressedScale = 0.92f)

        binding.btnQuickMenuPopup.setOnClickListener {
            val app = activeApp ?: return@setOnClickListener
            close()
            onLaunchRequested(app, LaunchMode.POPUP)
        }
        binding.btnQuickMenuNormal.setOnClickListener {
            val app = activeApp ?: return@setOnClickListener
            close()
            onLaunchRequested(app, LaunchMode.FULLSCREEN)
        }
        binding.btnQuickMenuSplit.setOnClickListener {
            val app = activeApp ?: return@setOnClickListener
            close()
            onLaunchRequested(app, LaunchMode.SPLIT)
        }
        binding.btnQuickMenuEditHome.setOnClickListener {
            close()
            onEditHomeRequested()
        }
        binding.btnQuickMenuAppInfo.setOnClickListener {
            val app = activeApp ?: return@setOnClickListener
            close()
            onAppInfoRequested(app)
        }
        binding.btnQuickMenuHide.setOnClickListener {
            val app = activeApp ?: return@setOnClickListener
            val nowHidden = prefs.toggleHiddenPackage(app.packageName)
            close()
            onHideToggled(app, nowHidden)
        }
        binding.btnQuickMenuLock.setOnClickListener {
            val app = activeApp ?: return@setOnClickListener
            val nowLocked = prefs.toggleLockedPackage(app.packageName)
            close()
            onLockToggled(app, nowLocked)
        }
        binding.btnQuickMenuPinHome.setOnClickListener {
            val app = activeApp ?: return@setOnClickListener
            prefs.togglePinHome(app.packageName)
            updatePinButtons(app.packageName)
        }
        binding.btnQuickMenuPinDock.setOnClickListener {
            val app = activeApp ?: return@setOnClickListener
            prefs.togglePinDock(app.packageName)
            updatePinButtons(app.packageName)
        }
        binding.btnQuickMenuCustomize.setOnClickListener {
            val app = activeApp ?: return@setOnClickListener
            close()
            onCustomizeRequested(app)
        }
        binding.btnQuickMenuRemoveUninstall.setOnClickListener {
            val app = activeApp ?: return@setOnClickListener
            val fromDrawer = activeAppFromDrawer
            close()
            onRemoveOrUninstallRequested(app, fromDrawer)
        }

        binding.btnWidgetMenuEditHome.setOnClickListener {
            close()
            onEditHomeRequested()
        }
        binding.btnWidgetMenuSettings.setOnClickListener {
            val kind = activeWidget ?: return@setOnClickListener
            close()
            onWidgetSettingsRequested(kind)
        }
        binding.btnWidgetMenuRemove.setOnClickListener {
            val kind = activeWidget ?: return@setOnClickListener
            close()
            onWidgetRemoveRequested(kind)
        }

        val sizeChipMap = mapOf(
            binding.btnQuickSize1x1 to AppWidgetSizePreset.SIZE_1X1,
            binding.btnQuickSize2x1 to AppWidgetSizePreset.SIZE_2X1,
            binding.btnQuickSize3x1 to AppWidgetSizePreset.SIZE_3X1,
            binding.btnQuickSize2x2 to AppWidgetSizePreset.SIZE_2X2
        )
        sizeChipMap.forEach { (chip, preset) ->
            LiquidGlassTouchHelper.attachPressEffect(chip, cornerRadiusDp = 99f, pressedScale = 0.94f)
            chip.setOnClickListener {
                val app = activeApp ?: return@setOnClickListener
                close()
                onAppWidgetSizeSelected(app, preset)
            }
        }
    }

    private fun updateWidgetSizeChips(packageName: String) {
        val ctx = binding.root.context
        val density = ctx.resources.displayMetrics.density
        val currentSize = prefs.appWidgetConfigs.value[packageName]?.sizePreset ?: AppWidgetSizePreset.SIZE_1X1
        mapOf(
            binding.btnQuickSize1x1 to AppWidgetSizePreset.SIZE_1X1,
            binding.btnQuickSize2x1 to AppWidgetSizePreset.SIZE_2X1,
            binding.btnQuickSize3x1 to AppWidgetSizePreset.SIZE_3X1,
            binding.btnQuickSize2x2 to AppWidgetSizePreset.SIZE_2X2
        ).forEach { (chip, preset) ->
            val selected = preset == currentSize
            chip.background = if (selected) {
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 14f * density
                    setColor(0x47FFFFFF)
                }
            } else {
                LiquidGlassSurfaceHelper.createBorderlessMenuRowRipple(
                    context = ctx,
                    cornerRadiusDp = 14f
                )
            }
            chip.setTextColor(if (selected) Color.WHITE else 0xCCF8FAFC.toInt())
        }
    }

    private fun updatePinButtons(packageName: String) {
        val isHome = prefs.homePackages.value.contains(packageName)
        val isDock = prefs.dockPackages.value.contains(packageName)
        binding.btnQuickMenuPinHome.setText(
            if (isHome) R.string.quick_menu_unpin_home else R.string.quick_menu_pin_home
        )
        binding.btnQuickMenuPinDock.setText(
            if (isDock) R.string.quick_menu_unpin_dock else R.string.quick_menu_pin_dock
        )
    }

    companion object {
        fun computeMenuPosition(
            overlayWidth: Float,
            overlayHeight: Float,
            menuWidth: Float,
            menuHeight: Float,
            anchorLeft: Float,
            anchorTop: Float,
            anchorWidth: Float,
            anchorHeight: Float,
            safeTop: Float,
            safeBottom: Float,
            sideMargin: Float,
            gap: Float
        ): PointF {
            val maxX = (overlayWidth - sideMargin - menuWidth).coerceAtLeast(sideMargin)
            val centeredX = anchorLeft + anchorWidth / 2f - menuWidth / 2f
            val finalX = centeredX.coerceIn(sideMargin, maxX)

            val spaceAbove = anchorTop - safeTop - gap
            val spaceBelow = (overlayHeight - safeBottom) - (anchorTop + anchorHeight) - gap
            val placeAbove = spaceAbove >= menuHeight || spaceAbove >= spaceBelow

            val rawY = if (placeAbove) {
                anchorTop - gap - menuHeight
            } else {
                anchorTop + anchorHeight + gap
            }
            val maxY = (overlayHeight - safeBottom - menuHeight).coerceAtLeast(safeTop)
            val finalY = rawY.coerceIn(safeTop, maxY)

            return PointF(finalX, finalY)
        }
    }
}
