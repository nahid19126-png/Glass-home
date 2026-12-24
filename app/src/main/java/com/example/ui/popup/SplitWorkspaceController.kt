package com.example.ui.popup

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import com.example.data.AppRepository
import com.example.data.LauncherPreferences
import com.example.data.SystemControlRepository
import com.example.databinding.ViewSplitWorkspaceBinding
import com.example.model.AppItem
import com.example.model.GlassThemeConfig
import com.example.model.MiniAppType
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import com.example.ui.miniapp.MiniAppContentFactory
import com.example.ui.miniapp.MiniAppSession
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

class SplitWorkspaceController(
    private val binding: ViewSplitWorkspaceBinding,
    private val prefs: LauncherPreferences,
    private val systemControl: SystemControlRepository,
    private val appRepo: AppRepository,
    private val installedAppsProvider: () -> List<AppItem>,
    private val onVisibilityChanged: (Boolean) -> Unit,
    private val onPopOutToFloating: (MiniAppType, String?, String) -> Unit,
    private val onRequestCameraPermission: ((onGranted: () -> Unit) -> Unit)? = null
) {

    private var topType: MiniAppType = MiniAppType.MINI_BROWSER
    private var topUrl: String? = null
    private var topTitle: String = ""
    private var topSession: MiniAppSession? = null

    private var bottomType: MiniAppType = MiniAppType.QUICK_NOTES
    private var bottomUrl: String? = null
    private var bottomTitle: String = ""
    private var bottomSession: MiniAppSession? = null

    private var topWeight = 0.50f
    private var isOpen = false

    init {
        setupInteractions()
        applyTheme(prefs.glassTheme.value)
    }

    fun isSplitOpen(): Boolean = isOpen

    fun openSplit(
        primaryType: MiniAppType,
        primaryUrl: String?,
        primaryTitle: String,
        secondaryType: MiniAppType = primaryType.suggestedCompanion()
    ) {
        val ctx = binding.root.context
        topType = primaryType
        topUrl = primaryUrl
        topTitle = primaryTitle
        bottomType = secondaryType
        bottomUrl = secondaryType.defaultUrl
        bottomTitle = ctx.getString(secondaryType.titleRes)
        topWeight = 0.50f

        bindTopPane()
        bindBottomPane()
        applySplitRatio(topWeight)

        if (!isOpen) {
            isOpen = true
            onVisibilityChanged(true)
            binding.splitWorkspaceRoot.visibility = View.VISIBLE
            binding.splitWorkspaceRoot.bringToFront()
            binding.splitWorkspaceRoot.alpha = 0f
            binding.splitWorkspaceRoot.animate().cancel()
            binding.splitWorkspaceRoot.animate()
                .alpha(1f)
                .setDuration(190L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        binding.splitWorkspaceRoot.animate().cancel()
        binding.splitWorkspaceRoot.animate()
            .alpha(0f)
            .setDuration(150L)
            .withEndAction {
                if (!isOpen) {
                    binding.splitWorkspaceRoot.visibility = View.GONE
                    disposeSessions()
                    onVisibilityChanged(false)
                }
            }
            .start()
    }

    fun closeImmediate() {
        isOpen = false
        binding.splitWorkspaceRoot.animate().cancel()
        binding.splitWorkspaceRoot.visibility = View.GONE
        disposeSessions()
        onVisibilityChanged(false)
    }

    fun applyTheme(theme: GlassThemeConfig) {
        val ctx = binding.root.context
        binding.splitTopPaneCard.background = LiquidGlassSurfaceHelper.createPopupShellDrawable(
            context = ctx,
            config = theme,
            cornerRadiusDp = 22f
        )
        binding.splitBottomPaneCard.background = LiquidGlassSurfaceHelper.createPopupShellDrawable(
            context = ctx,
            config = theme,
            cornerRadiusDp = 22f
        )
        applyPaneRoundedOutline(binding.splitTopPaneCard, 22f)
        applyPaneRoundedOutline(binding.splitBottomPaneCard, 22f)

        binding.btnSplitExit.background = LiquidGlassSurfaceHelper.createPopupShellDrawable(
            context = ctx,
            config = theme,
            cornerRadiusDp = 99f
        )
        binding.btnSplitTopSwitch.background = LiquidGlassSurfaceHelper.createPopupShellDrawable(
            context = ctx,
            config = theme,
            cornerRadiusDp = 99f
        )
        binding.btnSplitBottomSwitch.background = LiquidGlassSurfaceHelper.createPopupShellDrawable(
            context = ctx,
            config = theme,
            cornerRadiusDp = 99f
        )
    }

    private fun applyPaneRoundedOutline(view: View, cornerRadiusDp: Float) {
        val radiusPx = cornerRadiusDp * view.resources.displayMetrics.density
        view.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
            }
        }
        view.clipToOutline = true
        view.invalidateOutline()
    }

    private fun bindTopPane() {
        topSession?.onDispose?.invoke()
        binding.splitTopContentHost.removeAllViews()
        binding.splitTopTitle.text = topTitle
        val session = MiniAppContentFactory.create(
            context = binding.root.context,
            parent = binding.splitTopContentHost,
            type = topType,
            initialUrl = topUrl,
            prefs = prefs,
            systemControl = systemControl,
            appRepo = appRepo,
            installedAppsProvider = installedAppsProvider,
            requestCameraPermission = onRequestCameraPermission
        )
        topSession = session
        binding.splitTopContentHost.addView(session.rootView)
    }

    private fun bindBottomPane() {
        bottomSession?.onDispose?.invoke()
        binding.splitBottomContentHost.removeAllViews()
        binding.splitBottomTitle.text = bottomTitle
        val session = MiniAppContentFactory.create(
            context = binding.root.context,
            parent = binding.splitBottomContentHost,
            type = bottomType,
            initialUrl = bottomUrl,
            prefs = prefs,
            systemControl = systemControl,
            appRepo = appRepo,
            installedAppsProvider = installedAppsProvider,
            requestCameraPermission = onRequestCameraPermission
        )
        bottomSession = session
        binding.splitBottomContentHost.addView(session.rootView)
    }

    private fun disposeSessions() {
        topSession?.onDispose?.invoke()
        topSession = null
        bottomSession?.onDispose?.invoke()
        bottomSession = null
        binding.splitTopContentHost.removeAllViews()
        binding.splitBottomContentHost.removeAllViews()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupInteractions() {
        LiquidGlassTouchHelper.attachPressEffect(binding.btnSplitExit, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnSplitTopSwitch, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnSplitBottomSwitch, cornerRadiusDp = 99f, pressedScale = 0.95f)

        binding.btnSplitExit.setOnClickListener { close() }

        binding.btnSplitTopSwitch.setOnClickListener {
            showToolPickerDialog(isTopPane = true, current = topType)
        }
        binding.btnSplitBottomSwitch.setOnClickListener {
            showToolPickerDialog(isTopPane = false, current = bottomType)
        }

        binding.btnSplitTopPopout.setOnClickListener {
            val type = topType
            val url = topUrl
            val title = topTitle
            closeImmediate()
            onPopOutToFloating(type, url, title)
        }
        binding.btnSplitBottomPopout.setOnClickListener {
            val type = bottomType
            val url = bottomUrl
            val title = bottomTitle
            closeImmediate()
            onPopOutToFloating(type, url, title)
        }

        var startRawY = 0f
        var startWeight = 0.50f
        binding.splitDividerHandle.setOnTouchListener { _, event ->
            val containerH = binding.splitPanesContainer.height
                .minus(binding.splitDividerHandle.height)
                .coerceAtLeast(1)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawY = event.rawY
                    startWeight = topWeight
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaFraction = (event.rawY - startRawY) / containerH.toFloat()
                    applySplitRatio(startWeight + deltaFraction)
                    true
                }
                else -> false
            }
        }
    }

    private fun showToolPickerDialog(isTopPane: Boolean, current: MiniAppType) {
        val ctx = binding.root.context
        val tools = MiniAppType.entries.toTypedArray()
        val labels = tools.map { ctx.getString(it.titleRes) }.toTypedArray()
        val checkedIndex = tools.indexOf(current).coerceAtLeast(0)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(com.example.R.string.split_workspace_switch_tool)
            .setSingleChoiceItems(labels, checkedIndex) { dialog, which ->
                val chosen = tools[which]
                if (isTopPane) {
                    topType = chosen
                    topUrl = chosen.defaultUrl
                    topTitle = ctx.getString(chosen.titleRes)
                    bindTopPane()
                } else {
                    bottomType = chosen
                    bottomUrl = chosen.defaultUrl
                    bottomTitle = ctx.getString(chosen.titleRes)
                    bindBottomPane()
                }
                dialog.dismiss()
            }
            .setNegativeButton(com.example.R.string.action_cancel, null)
            .show()
    }

    private fun applySplitRatio(fraction: Float) {
        topWeight = fraction.coerceIn(0.25f, 0.75f)
        val bottomWeight = 1f - topWeight

        (binding.splitTopPaneCard.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.weight = topWeight
            binding.splitTopPaneCard.layoutParams = lp
        }
        (binding.splitBottomPaneCard.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.weight = bottomWeight
            binding.splitBottomPaneCard.layoutParams = lp
        }

        val topPct = (topWeight * 100f).roundToInt()
        val bottomPct = 100 - topPct
        binding.splitRatioText.text = "$topPct% / $bottomPct%"
    }
}
