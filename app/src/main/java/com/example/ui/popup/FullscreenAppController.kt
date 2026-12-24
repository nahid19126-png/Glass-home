package com.example.ui.popup

import android.view.View
import android.view.animation.DecelerateInterpolator
import com.example.data.AppRepository
import com.example.data.LauncherPreferences
import com.example.data.SystemControlRepository
import com.example.databinding.ViewFullscreenAppBinding
import com.example.model.AppItem
import com.example.model.GlassThemeConfig
import com.example.model.ResolvedMiniApp
import com.example.ui.glass.LiquidGlassTouchHelper
import com.example.ui.miniapp.MiniAppContentFactory
import com.example.ui.miniapp.MiniAppSession

/**
 * Displays an in-launcher fullscreen app (e.g., Mini Browser / Chrome web fallback or Fullscreen mini-app)
 * at Z-elevation strictly below [FloatingPopupWindowController] so any open floating popups remain
 * visible and interactive on top when switching or launching apps underneath.
 */
class FullscreenAppController(
    private val binding: ViewFullscreenAppBinding,
    private val prefs: LauncherPreferences,
    private val systemControl: SystemControlRepository,
    private val appRepo: AppRepository,
    private val installedAppsProvider: () -> List<AppItem>,
    private val onVisibilityChanged: (Boolean) -> Unit,
    private val onPopOutToFloating: (AppItem, ResolvedMiniApp) -> Unit,
    private val onRequestCameraPermission: ((onGranted: () -> Unit) -> Unit)? = null
) {

    private var activeItem: AppItem? = null
    private var activeResolved: ResolvedMiniApp? = null
    private var activeSession: MiniAppSession? = null
    private var isOpenState = false

    init {
        LiquidGlassTouchHelper.attachPressEffect(binding.btnFullscreenAppBack, isCircle = true, pressedScale = 0.90f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnFullscreenAppPopout, isCircle = true, pressedScale = 0.90f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnFullscreenAppClose, isCircle = true, pressedScale = 0.90f)

        binding.btnFullscreenAppBack.setOnClickListener { close() }
        binding.btnFullscreenAppClose.setOnClickListener { close() }
        binding.btnFullscreenAppPopout.setOnClickListener {
            val item = activeItem ?: return@setOnClickListener
            val resolved = activeResolved ?: return@setOnClickListener
            closeImmediate()
            onPopOutToFloating(item, resolved)
        }

        applyTheme(prefs.glassTheme.value)
    }

    fun isOpen(): Boolean = isOpenState

    fun getCurrentPackageName(): String? = if (isOpenState) activeItem?.packageName else null

    fun open(item: AppItem, resolved: ResolvedMiniApp) {
        disposeSession()
        activeItem = item
        activeResolved = resolved
        binding.fullscreenAppTitle.text = resolved.title

        val session = MiniAppContentFactory.create(
            context = binding.root.context,
            parent = binding.fullscreenAppContentHost,
            type = resolved.type,
            initialUrl = resolved.initialUrl,
            prefs = prefs,
            systemControl = systemControl,
            appRepo = appRepo,
            installedAppsProvider = installedAppsProvider,
            requestCameraPermission = onRequestCameraPermission
        )
        activeSession = session
        binding.fullscreenAppContentHost.addView(session.rootView)

        val wasOpen = isOpenState
        isOpenState = true
        binding.fullscreenAppRoot.visibility = View.VISIBLE
        if (!wasOpen) {
            binding.fullscreenAppRoot.alpha = 0f
            binding.fullscreenAppRoot.animate().cancel()
            binding.fullscreenAppRoot.animate()
                .alpha(1f)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            binding.fullscreenAppRoot.alpha = 1f
        }
        onVisibilityChanged(true)
    }

    fun close() {
        if (!isOpenState) return
        isOpenState = false
        binding.fullscreenAppRoot.animate().cancel()
        binding.fullscreenAppRoot.animate()
            .alpha(0f)
            .setDuration(150L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!isOpenState) {
                    binding.fullscreenAppRoot.visibility = View.GONE
                    disposeSession()
                    onVisibilityChanged(false)
                }
            }
            .start()
    }

    fun closeImmediate() {
        isOpenState = false
        binding.fullscreenAppRoot.animate().cancel()
        binding.fullscreenAppRoot.visibility = View.GONE
        disposeSession()
        onVisibilityChanged(false)
    }

    fun applyTheme(theme: GlassThemeConfig) {
        val barAlpha = ((0.48f + theme.panelOpacity * 0.25f) * 255).toInt().coerceIn(90, 210)
        val topBarColor = (barAlpha shl 24) or (0x0A1326)
        binding.fullscreenAppTopBar.setBackgroundColor(topBarColor)
    }

    private fun disposeSession() {
        activeSession?.onDispose?.invoke()
        activeSession = null
        activeItem = null
        activeResolved = null
        binding.fullscreenAppContentHost.removeAllViews()
    }
}
