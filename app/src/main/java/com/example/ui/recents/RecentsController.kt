package com.example.ui.recents

import android.app.ActivityManager
import android.content.Context
import android.text.format.Formatter
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import androidx.core.view.updatePadding
import com.example.R
import com.example.data.LauncherPreferences
import com.example.databinding.ViewRecentsOverlayBinding
import com.example.model.AppItem
import com.example.model.GlassThemeConfig
import com.example.model.RecentAppEntry
import com.example.model.RecentsConfig
import com.example.model.RecentsLayoutMode
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper

class RecentsController(
    private val context: Context,
    private val binding: ViewRecentsOverlayBinding,
    private val prefs: LauncherPreferences,
    private val installedAppsProvider: () -> List<AppItem>,
    private val onVisibilityChanged: (Boolean) -> Unit,
    private val onRestoreRecent: (RecentAppEntry) -> Unit,
    private val onOpenSettings: () -> Unit
) {

    private val smoothInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private var isOpenState = false
    private var isClearingCascade = false
    private var currentTheme = GlassThemeConfig()
    private var currentConfig = RecentsConfig()
    private var currentEntries: List<RecentAppEntry> = emptyList()

    private val adapter: RecentsAdapter = RecentsAdapter(context) { entry, position, cardView ->
        if (isClearingCascade) return@RecentsAdapter
        if (currentConfig.layoutMode != RecentsLayoutMode.VERTICALLY && !stackHelper.isCardFocused(cardView)) {
            stackHelper.focusCard(position)
            return@RecentsAdapter
        }
        // Crisp GPU scale-up & fade handoff when tapping the active card
        cardView.animate().cancel()
        cardView.animate()
            .scaleX(1.07f)
            .scaleY(1.07f)
            .alpha(0f)
            .setDuration(currentConfig.durationMs(150L))
            .setInterpolator(smoothInterpolator)
            .withEndAction {
                cardView.scaleX = 1f
                cardView.scaleY = 1f
                cardView.alpha = 1f
                close()
                onRestoreRecent(entry)
            }
            .start()
    }

    private val stackHelper: RecentsStackHelper = RecentsStackHelper(
        context = context,
        recyclerView = binding.recentsRecyclerView,
        adapter = adapter,
        onScrollIdleVisiblePackages = { visible ->
            RecentsSnapshotStore.trimOffScreen(visible)
        }
    ) { position ->
        val item = adapter.getItemAt(position) ?: return@RecentsStackHelper
        RecentsSnapshotStore.remove(context, item.packageName)
        prefs.removeRecentApp(item.packageName)
    }

    init {
        binding.recentsRecyclerView.adapter = adapter
        binding.recentsRecyclerView.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            val w = r - l
            val h = b - t
            if (w > 0 && h > 0 && (w != (oldR - oldL) || h != (oldB - oldT))) {
                binding.recentsRecyclerView.post {
                    adapter.updateViewportSize(w, h)
                    stackHelper.applyLayoutMode(currentConfig.layoutMode)
                }
            }
        }

        binding.recentsRecyclerView.addOnItemTouchListener(object : androidx.recyclerview.widget.RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: androidx.recyclerview.widget.RecyclerView, e: android.view.MotionEvent): Boolean {
                if (e.action == android.view.MotionEvent.ACTION_DOWN && !isClearingCascade) {
                    val child = rv.findChildViewUnder(e.x, e.y)
                    if (child == null) {
                        close()
                        return true
                    }
                }
                return false
            }
        })

        LiquidGlassTouchHelper.attachPressEffect(binding.btnRecentsClearAll, isCircle = true, pressedScale = 0.90f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnRecentsSettings, isCircle = true, pressedScale = 0.90f)

        binding.recentsOverlayRoot.setOnClickListener {
            if (!isClearingCascade) close()
        }
        binding.recentsTopBar.setOnClickListener {
            if (!isClearingCascade) close()
        }
        binding.recentsClearAllBar.setOnClickListener {
            if (!isClearingCascade) close()
        }
        binding.btnRecentsClearAll.setOnClickListener {
            performStaggeredClearAll()
        }
        binding.btnRecentsSettings.setOnClickListener {
            if (isClearingCascade) return@setOnClickListener
            close()
            onOpenSettings()
        }

        applyTheme(prefs.glassTheme.value)
        updateState(prefs.recentsConfig.value, prefs.recentApps.value)
    }

    fun isOpen(): Boolean = isOpenState

    fun updateSystemInsets(topPx: Int, bottomPx: Int) {
        val density = context.resources.displayMetrics.density
        binding.recentsTopBar.updatePadding(
            top = topPx + (14f * density).toInt()
        )
        binding.recentsClearAllBar.updatePadding(
            bottom = bottomPx + (22f * density).toInt()
        )
    }

    fun applyTheme(theme: GlassThemeConfig) {
        currentTheme = theme
        binding.btnRecentsClearAll.background = LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(
            context = context,
            config = theme,
            isActive = false
        )
        binding.btnRecentsSettings.background = LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(
            context = context,
            config = theme,
            isActive = false
        )
        refreshAdapter()
    }

    fun updateState(config: RecentsConfig, entries: List<RecentAppEntry>) {
        val safeConfig = config.sanitized()
        val modeChanged = safeConfig.layoutMode != currentConfig.layoutMode
        if (safeConfig.realThumbnailLimit < currentConfig.realThumbnailLimit) {
            RecentsSnapshotStore.enforceLimit(context, safeConfig.realThumbnailLimit)
        }
        currentConfig = safeConfig
        currentEntries = entries
        stackHelper.setAnimationDurationScale(safeConfig.animationSpeed.durationScale)

        binding.recentMemoryStatusText.visibility =
            if (safeConfig.showMemoryStatus) View.VISIBLE else View.GONE
        if (safeConfig.showMemoryStatus) {
            refreshMemoryStatus()
        }

        val hasItems = entries.isNotEmpty()
        binding.recentsRecyclerView.visibility = if (hasItems) View.VISIBLE else View.GONE
        binding.recentsEmptyState.visibility = if (hasItems) View.GONE else View.VISIBLE
        binding.btnRecentsClearAll.visibility = if (hasItems) View.VISIBLE else View.GONE

        if (modeChanged) {
            stackHelper.applyLayoutMode(safeConfig.layoutMode)
        }
        refreshAdapter()
        binding.recentsRecyclerView.post {
            if (isOpenState) {
                stackHelper.applyScrollTransforms()
            }
        }
    }

    fun refreshAppsLookup() {
        refreshAdapter()
    }

    fun open() {
        if (isOpenState) return
        isOpenState = true
        isClearingCascade = false
        if (currentConfig.showMemoryStatus) {
            refreshMemoryStatus()
        }
        stackHelper.applyLayoutMode(currentConfig.layoutMode)
        refreshAdapter()

        val root = binding.recentsOverlayRoot
        root.visibility = View.VISIBLE
        root.bringToFront()
        root.animate().cancel()
        root.alpha = 0f
        root.scaleX = 1.03f
        root.scaleY = 1.03f
        root.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(currentConfig.durationMs(220L))
            .setInterpolator(smoothInterpolator)
            .start()

        binding.recentsRecyclerView.post {
            stackHelper.applyScrollTransforms()
        }
        onVisibilityChanged(true)
    }

    fun close() {
        if (!isOpenState) return
        isOpenState = false
        isClearingCascade = false
        val root = binding.recentsOverlayRoot
        root.animate().cancel()
        root.animate()
            .alpha(0f)
            .scaleX(0.97f)
            .scaleY(0.97f)
            .setDuration(currentConfig.durationMs(160L))
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!isOpenState) {
                    root.visibility = View.GONE
                    root.scaleX = 1f
                    root.scaleY = 1f
                    binding.recentsRecyclerView.translationX = 0f
                }
            }
            .start()
        onVisibilityChanged(false)
    }

    /**
     * Staggered per-card exit cascade upward with fade & scale-down, then deletes all cached
     * thumbnails from filesDir/recents_cache/, clears recent entries, and returns to Home.
     */
    private fun performStaggeredClearAll() {
        if (isClearingCascade) return
        val rv = binding.recentsRecyclerView
        val childCount = rv.childCount
        if (childCount == 0 || currentEntries.isEmpty()) {
            RecentsSnapshotStore.clear(context)
            prefs.clearRecentApps()
            close()
            return
        }

        isClearingCascade = true
        val density = context.resources.displayMetrics.density
        val exitOffsetY = -56f * density
        val maxAnimCount = minOf(childCount, 4)
        val stepDelay = currentConfig.durationMs(42L)
        val cardDuration = currentConfig.durationMs(150L)

        for (i in 0 until childCount) {
            val child = rv.getChildAt(i) ?: continue
            val delayMs = i.coerceAtMost(maxAnimCount - 1) * stepDelay
            child.animate().cancel()
            child.animate()
                .translationY(exitOffsetY)
                .scaleX(0.90f)
                .scaleY(0.90f)
                .alpha(0f)
                .setStartDelay(delayMs)
                .setDuration(cardDuration)
                .setInterpolator(smoothInterpolator)
                .start()
        }

        val totalWaitMs = ((maxAnimCount - 1) * stepDelay + currentConfig.durationMs(110L)).coerceAtMost(260L)
        rv.postDelayed({
            RecentsSnapshotStore.clear(context)
            prefs.clearRecentApps()
            for (i in 0 until rv.childCount) {
                val child = rv.getChildAt(i) ?: continue
                (rv.getChildViewHolder(child) as? RecentsAdapter.RecentViewHolder)?.resetInteractiveState()
            }
            isClearingCascade = false
            close()
        }, totalWaitMs)
    }

    private fun refreshAdapter() {
        val appsByPkg = installedAppsProvider().associateBy { it.packageName }
        adapter.submitData(
            newEntries = currentEntries,
            appsByPackage = appsByPkg,
            config = currentConfig,
            theme = currentTheme
        )
    }

    private fun refreshMemoryStatus() {
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val info = ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                val avail = Formatter.formatShortFileSize(context, info.availMem.coerceAtLeast(0L))
                val total = Formatter.formatShortFileSize(context, info.totalMem.coerceAtLeast(1L))
                binding.recentMemoryStatusText.text = context.getString(R.string.recents_memory_fmt, avail, total)
                return
            }
        } catch (_: Throwable) {
        }
        binding.recentMemoryStatusText.text = context.getString(R.string.recents_memory_fmt, "3.2 GB", "8.0 GB")
    }
}
