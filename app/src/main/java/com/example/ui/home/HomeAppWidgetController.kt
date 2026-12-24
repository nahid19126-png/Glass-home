package com.example.ui.home

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.R
import com.example.model.GlassThemeConfig
import com.example.model.PlacedAppWidget
import com.example.ui.glass.LiquidGlassSurfaceHelper
import kotlin.math.roundToInt

/**
 * Isolated controller for real Android AppWidgetHost / AppWidgetManager integration.
 * Guarded with try/catch so preview/restricted environments and API < 31 never crash.
 */
class HomeAppWidgetController(
    private val context: Context,
    private val onLaunchBindPermission: (Intent) -> Unit,
    private val onWidgetBound: (PlacedAppWidget) -> Unit,
    private val onWidgetBindFailed: (String) -> Unit
) {

    data class ProviderGroup(
        val packageName: String,
        val appLabel: String,
        val appIcon: Drawable?,
        val providers: List<AppWidgetProviderInfo>
    )

    data class ClockOverflowResult(
        val newPage0: List<String>,
        val newPage1: List<String>,
        val movedCount: Int
    )

    private val appWidgetManager: AppWidgetManager? = try {
        AppWidgetManager.getInstance(context.applicationContext)
    } catch (_: Throwable) {
        null
    }

    private val appWidgetHost: AppWidgetHost? = try {
        AppWidgetHost(context.applicationContext, HOST_ID)
    } catch (_: Throwable) {
        null
    }

    private var pendingAppWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var pendingProvider: AppWidgetProviderInfo? = null
    private var pendingPageIndex: Int = 0
    private var isListening = false

    fun startListening() {
        if (isListening) return
        try {
            appWidgetHost?.startListening()
            isListening = true
        } catch (_: Throwable) {
            isListening = false
        }
    }

    fun stopListening() {
        if (!isListening) return
        try {
            appWidgetHost?.stopListening()
        } catch (_: Throwable) {
        } finally {
            isListening = false
        }
    }

    fun loadInstalledProviderGroups(query: String = ""): List<ProviderGroup> {
        val rawProviders = try {
            appWidgetManager?.installedProviders.orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
        return groupProvidersByApp(context, rawProviders, query)
    }

    fun requestAddWidget(provider: AppWidgetProviderInfo, targetPage: Int) {
        val host = appWidgetHost
        val manager = appWidgetManager
        if (host == null || manager == null) {
            onWidgetBindFailed(resolveProviderLabel(provider))
            return
        }
        val widgetId = try {
            host.allocateAppWidgetId()
        } catch (_: Throwable) {
            AppWidgetManager.INVALID_APPWIDGET_ID
        }
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            onWidgetBindFailed(resolveProviderLabel(provider))
            return
        }
        val allowed = try {
            manager.bindAppWidgetIdIfAllowed(widgetId, provider.provider)
        } catch (_: Throwable) {
            false
        }
        if (allowed) {
            emitBoundWidget(widgetId, provider, targetPage)
        } else {
            pendingAppWidgetId = widgetId
            pendingProvider = provider
            pendingPageIndex = targetPage
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider.provider)
            }
            try {
                onLaunchBindPermission(intent)
            } catch (_: Throwable) {
                safeDeleteWidgetId(widgetId)
                clearPending()
                onWidgetBindFailed(resolveProviderLabel(provider))
            }
        }
    }

    fun handleBindResult(granted: Boolean, returnedWidgetId: Int) {
        val widgetId = if (returnedWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            returnedWidgetId
        } else {
            pendingAppWidgetId
        }
        val provider = pendingProvider
        val targetPage = pendingPageIndex
        clearPending()
        if (!granted || provider == null || widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                safeDeleteWidgetId(widgetId)
            }
            onWidgetBindFailed(provider?.let { resolveProviderLabel(it) }.orEmpty())
            return
        }
        emitBoundWidget(widgetId, provider, targetPage)
    }

    fun releaseWidget(appWidgetId: Int) {
        safeDeleteWidgetId(appWidgetId)
    }

    private fun safeDeleteWidgetId(appWidgetId: Int) {
        try {
            appWidgetHost?.deleteAppWidgetId(appWidgetId)
        } catch (_: Throwable) {
        }
    }

    private fun clearPending() {
        pendingAppWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        pendingProvider = null
        pendingPageIndex = 0
    }

    private fun emitBoundWidget(
        widgetId: Int,
        provider: AppWidgetProviderInfo,
        targetPage: Int
    ) {
        val density = context.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val minWdp = (provider.minWidth / density).roundToInt().coerceAtLeast(110)
        val minHdp = (provider.minHeight / density).roundToInt().coerceIn(96, 220)
        val colSpan = when {
            minWdp >= 250 -> 4
            minWdp >= 180 -> 3
            else -> 2
        }
        val rowSpan = (minHdp / 72f).roundToInt().coerceIn(1, 3)
        onWidgetBound(
            PlacedAppWidget(
                appWidgetId = widgetId,
                providerComponent = provider.provider.flattenToString(),
                label = resolveProviderLabel(provider),
                colSpan = colSpan,
                rowSpan = rowSpan,
                heightDp = minHdp,
                pageIndex = targetPage.coerceAtLeast(0)
            )
        )
    }

    fun resolveProviderLabel(info: AppWidgetProviderInfo): String {
        return try {
            val loaded = info.loadLabel(context.packageManager)
            if (!loaded.isNullOrBlank()) loaded.toString() else info.provider.shortClassName
        } catch (_: Throwable) {
            info.provider.shortClassName
        }
    }

    fun renderPlacedWidgets(
        container: LinearLayout,
        allWidgets: List<PlacedAppWidget>,
        currentPage: Int,
        gridColumns: Int,
        isEditMode: Boolean,
        theme: GlassThemeConfig,
        onRemove: (PlacedAppWidget) -> Unit,
        onResizeCommit: (Int, Int, Int) -> Unit
    ) {
        val pageWidgets = allWidgets.filter { it.pageIndex == currentPage }
        container.removeAllViews()
        if (pageWidgets.isEmpty()) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE
        val density = context.resources.displayMetrics.density
        val parentWidth = container.width.takeIf { it > 0 }
            ?: (context.resources.displayMetrics.widthPixels - (36 * density).roundToInt())

        pageWidgets.forEach { placed ->
            val maxCols = gridColumns.coerceIn(1, 4)
            val widthFraction = placed.colSpan.coerceIn(1, maxCols).toFloat() / maxCols.toFloat()
            val targetW = (parentWidth * widthFraction).roundToInt().coerceAtLeast((120 * density).roundToInt())
            val targetH = (placed.heightDp.coerceIn(88, 320) * density).roundToInt()

            val frame = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    if (placed.colSpan >= maxCols) LinearLayout.LayoutParams.MATCH_PARENT else targetW,
                    targetH
                ).apply {
                    bottomMargin = (8 * density).roundToInt()
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
                    context, theme, cornerRadiusDp = 24f
                )
                clipChildren = false
                clipToPadding = false
                tag = "placed_widget_${placed.appWidgetId}"
            }

            val hostContent = createHostViewOrFallback(placed, targetW, targetH)
            val contentWrap = FrameLayout(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                clipToOutline = true
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                background = GradientDrawable().apply {
                    cornerRadius = 24f * density
                    setColor(0x00000000)
                }
                addView(
                    hostContent,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            }
            frame.addView(contentWrap)

            if (isEditMode) {
                val border = View(context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                    background = LiquidGlassSurfaceHelper.createEditSelectionFrameDrawable(context)
                    isClickable = false
                }
                frame.addView(border)

                val removeBtn = ImageButton(context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        (48 * density).roundToInt(),
                        (48 * density).roundToInt(),
                        Gravity.TOP or Gravity.START
                    ).apply {
                        marginStart = (-6 * density).roundToInt()
                        topMargin = (-6 * density).roundToInt()
                    }
                    background = null
                    setImageDrawable(LiquidGlassSurfaceHelper.createRemoveBadgeDrawable(context))
                    setPadding(
                        (13 * density).roundToInt(),
                        (13 * density).roundToInt(),
                        (13 * density).roundToInt(),
                        (13 * density).roundToInt()
                    )
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    contentDescription = context.getString(R.string.action_remove_widget)
                    setOnClickListener {
                        it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onRemove(placed)
                    }
                }
                frame.addView(removeBtn)

                val resizeHandle = ImageView(context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        (48 * density).roundToInt(),
                        (48 * density).roundToInt(),
                        Gravity.BOTTOM or Gravity.END
                    ).apply {
                        marginEnd = (-4 * density).roundToInt()
                        bottomMargin = (-4 * density).roundToInt()
                    }
                    setImageResource(R.drawable.edit_resize_handle_bottom_right)
                    setPadding(
                        (10 * density).roundToInt(),
                        (10 * density).roundToInt(),
                        (10 * density).roundToInt(),
                        (10 * density).roundToInt()
                    )
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    contentDescription = context.getString(R.string.clock_resize_cd)
                    isClickable = true
                    isFocusable = true
                }
                attachWidgetResizeDrag(
                    handle = resizeHandle,
                    frame = frame,
                    container = container,
                    placed = placed,
                    maxCols = maxCols,
                    parentWidth = parentWidth,
                    density = density,
                    onCommit = onResizeCommit
                )
                frame.addView(resizeHandle)
            }

            container.addView(frame)
        }
    }

    private fun computeMaxWidgetHeightPx(
        frame: FrameLayout,
        container: LinearLayout,
        density: Float
    ): Float {
        val defaultMax = 320f * density
        val minHeight = 88f * density
        val workspace = container.parent as? View ?: return defaultMax
        val workspaceH = workspace.height
        if (workspaceH <= 0) return defaultMax
        var otherSiblingsH = workspace.paddingTop + workspace.paddingBottom
        if (workspace is android.view.ViewGroup) {
            for (i in 0 until workspace.childCount) {
                val child = workspace.getChildAt(i)
                if (child.visibility == View.GONE) continue
                if (child === container) continue
                if (child.id == R.id.homePagesViewport) {
                    otherSiblingsH += (96f * density).roundToInt() // preserve Dock & minimum grid clearance
                } else {
                    otherSiblingsH += child.height.coerceAtLeast(0)
                }
            }
        }
        var otherWidgetsH = 0
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child !== frame) {
                otherWidgetsH += child.height + (8f * density).roundToInt()
            }
        }
        val avail = (workspaceH - otherSiblingsH - otherWidgetsH).toFloat()
        return avail.coerceIn(minHeight, defaultMax)
    }

    private fun attachWidgetResizeDrag(
        handle: View,
        frame: FrameLayout,
        container: LinearLayout,
        placed: PlacedAppWidget,
        maxCols: Int,
        parentWidth: Int,
        density: Float,
        onCommit: (Int, Int, Int) -> Unit
    ) {
        var downX = 0f
        var downY = 0f
        var startW = 0
        var startH = 0
        var maxH = 320f * density
        var liveCols = placed.colSpan
        var liveHeightDp = placed.heightDp
        handle.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    downX = ev.rawX
                    downY = ev.rawY
                    startW = frame.width.takeIf { it > 0 }
                        ?: ((parentWidth * placed.colSpan) / maxCols)
                    startH = frame.height.takeIf { it > 0 } ?: (placed.heightDp * density).roundToInt()
                    maxH = computeMaxWidgetHeightPx(frame, container, density)
                    liveCols = placed.colSpan
                    liveHeightDp = placed.heightDp
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    val targetW = (startW + dx).coerceIn(120 * density, parentWidth.toFloat())
                    val targetH = (startH + dy).coerceIn(88 * density, maxH)
                    liveCols = ((targetW / parentWidth.toFloat()) * maxCols).roundToInt().coerceIn(1, maxCols)
                    liveHeightDp = (targetH / density).roundToInt().coerceIn(88, 320)
                    val lp = frame.layoutParams
                    lp.width = targetW.roundToInt()
                    lp.height = targetH.roundToInt()
                    frame.layoutParams = lp
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    onCommit(placed.appWidgetId, liveCols, liveHeightDp)
                    true
                }
                else -> false
            }
        }
    }

    private fun createHostViewOrFallback(
        placed: PlacedAppWidget,
        widthPx: Int,
        heightPx: Int
    ): View {
        val manager = appWidgetManager
        val host = appWidgetHost
        val component = ComponentName.unflattenFromString(placed.providerComponent)
        val info = try {
            manager?.getAppWidgetInfo(placed.appWidgetId)
                ?: manager?.installedProviders?.firstOrNull { it.provider == component }
        } catch (_: Throwable) {
            null
        }
        if (host != null && info != null) {
            try {
                val hostView = host.createView(context, placed.appWidgetId, info)
                hostView.setAppWidget(placed.appWidgetId, info)
                val density = context.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
                val wDp = (widthPx / density).roundToInt().coerceAtLeast(80)
                val hDp = (heightPx / density).roundToInt().coerceAtLeast(80)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    hostView.updateAppWidgetOptions(
                        Bundle().apply {
                            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wDp)
                            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wDp)
                            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hDp)
                            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hDp)
                        }
                    )
                }
                return hostView
            } catch (_: Throwable) {
                // Fall through to safe preview fallback card
            }
        }
        return createFallbackCard(placed.label)
    }

    private fun createFallbackCard(label: String): View {
        val density = context.resources.displayMetrics.density
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(
                (14 * density).roundToInt(),
                (12 * density).roundToInt(),
                (14 * density).roundToInt(),
                (12 * density).roundToInt()
            )
            addView(
                TextView(context).apply {
                    text = label.ifBlank { context.getString(R.string.widgets_picker_title) }
                    textSize = 14f
                    setTextColor(0xFFFFFFFF.toInt())
                    gravity = Gravity.CENTER
                    maxLines = 1
                }
            )
            addView(
                TextView(context).apply {
                    text = context.getString(R.string.widgets_preview_fallback)
                    textSize = 11.5f
                    setTextColor(0xB3FFFFFF.toInt())
                    gravity = Gravity.CENTER
                    maxLines = 2
                    setPadding(0, (4 * density).roundToInt(), 0, 0)
                }
            )
        }
    }

    companion object {
        const val HOST_ID = 0x474C4153 // "GLAS"

        fun groupProvidersByApp(
            context: Context,
            providers: List<AppWidgetProviderInfo>,
            query: String = ""
        ): List<ProviderGroup> {
            val pm = context.packageManager
            val needle = query.trim().lowercase()
            val byPkg = linkedMapOf<String, MutableList<AppWidgetProviderInfo>>()
            providers.forEach { info ->
                val pkg = info.provider?.packageName ?: return@forEach
                byPkg.getOrPut(pkg) { mutableListOf() }.add(info)
            }
            return byPkg.mapNotNull { (pkg, list) ->
                val appLabel = try {
                    val appInfo = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(appInfo).toString()
                } catch (_: Throwable) {
                    pkg.substringAfterLast('.')
                }
                val filteredList = if (needle.isEmpty()) {
                    list
                } else {
                    val appMatches = appLabel.lowercase().contains(needle) || pkg.lowercase().contains(needle)
                    list.filter { info ->
                        val widgetLabel = try {
                            info.loadLabel(pm)?.toString().orEmpty()
                        } catch (_: Throwable) {
                            ""
                        }
                        appMatches || widgetLabel.lowercase().contains(needle)
                    }
                }
                if (filteredList.isEmpty()) return@mapNotNull null
                val appIcon = try {
                    pm.getApplicationIcon(pkg)
                } catch (_: Throwable) {
                    null
                }
                ProviderGroup(
                    packageName = pkg,
                    appLabel = appLabel,
                    appIcon = appIcon,
                    providers = filteredList
                )
            }.sortedBy { it.appLabel.lowercase() }
        }

        /**
         * Pure capacity helper combining vertical Clock height scale and placed Page 0 AppWidgets
         * so downward expansion computes the exact number of Page 0 app icons to keep above Dock.
         */
        fun computePage0KeepCapacity(
            gridColumns: Int,
            gridRows: Int,
            clockHeightScale: Float,
            page0Widgets: List<PlacedAppWidget>
        ): Int {
            val cols = gridColumns.coerceIn(1, 5)
            val rows = gridRows.coerceIn(2, 6)
            val safeClockHeight = if (clockHeightScale.isFinite()) clockHeightScale else 1.0f
            val clockDisplacedRows = when {
                safeClockHeight >= 1.65f -> 2
                safeClockHeight >= 1.32f -> 1
                else -> 0
            }
            val widgetHeightDpSum = page0Widgets.sumOf { it.heightDp.coerceIn(88, 320) }
            val widgetDisplacedRows = when {
                widgetHeightDpSum >= 250 -> 2
                widgetHeightDpSum >= 120 -> 1
                else -> 0
            }
            val totalDisplaced = (clockDisplacedRows + widgetDisplacedRows).coerceIn(0, rows - 1)
            return cols * (rows - totalDisplaced).coerceAtLeast(1)
        }

        /**
         * Pure idempotent helper: when the Home Clock or placed widgets expand vertically and
         * collide with Page 0 rows, overflow excess icons onto Page 1 without duplicating pages or icons.
         */
        fun computeOverflowAfterClockExpand(
            page0Packages: List<String>,
            existingPage1Packages: List<String>,
            maxKeepCount: Int
        ): ClockOverflowResult {
            val safeKeep = maxKeepCount.coerceAtLeast(0)
            val distinctPage0 = page0Packages.distinct()
            val distinctPage1 = existingPage1Packages.distinct()
            if (distinctPage0.size <= safeKeep) {
                val p0Set = distinctPage0.toSet()
                return ClockOverflowResult(
                    newPage0 = distinctPage0,
                    newPage1 = distinctPage1.filterNot { it in p0Set },
                    movedCount = 0
                )
            }
            val keep = distinctPage0.take(safeKeep)
            val overflow = distinctPage0.drop(safeKeep)
            val keepSet = keep.toSet()
            val mergedPage1 = (overflow + distinctPage1).distinct().filterNot { it in keepSet }
            return ClockOverflowResult(
                newPage0 = keep,
                newPage1 = mergedPage1,
                movedCount = overflow.size
            )
        }
    }
}
