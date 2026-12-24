package com.example.ui.controlpanel

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.model.ControlModuleType
import com.example.model.ControlPanelModuleConfig
import com.example.ui.glass.LiquidGlassSurfaceHelper
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Handles live-anchored corner resizing for Control Panel tiles in Edit Mode:
 * - Binds directly to `edit_tile_resize_handle` inside `view_control_panel_edit_tile.xml` (`edit_tile_root`).
 * - Coordinates live bounds with `ControlPanelGridLayoutManager` so dragging across 1..4 columns expands
 *   smoothly in-place without clipping or RecyclerView snap-back.
 */
object ControlPanelResizeHelper {

    @SuppressLint("ClickableViewAccessibility")
    fun bindCornerResizeHandle(
        handle: View,
        surfaceFrame: ViewGroup,
        cardFillChild: View?,
        itemRoot: View,
        module: ControlPanelModuleConfig,
        isEditMode: Boolean,
        onResizingChanged: (Boolean) -> Unit,
        onResized: (ControlModuleType, Int, Int) -> Unit
    ) {
        resetSurfaceBounds(surfaceFrame, cardFillChild)

        if (!isEditMode || !module.type.isResizable) {
            handle.visibility = View.GONE
            handle.setOnTouchListener(null)
            return
        }

        handle.visibility = View.VISIBLE
        if (handle is android.widget.ImageView && handle.id != R.id.edit_tile_resize_handle) {
            handle.setImageDrawable(LiquidGlassSurfaceHelper.createCornerResizeHandleDrawable(handle.context))
        }

        val density = handle.resources.displayMetrics.density
        var downRawX = 0f
        var downRawY = 0f
        var startW = 0
        var startH = 0
        var gridW = 0
        var colW = 0f
        var unitRowH = 94f * density
        var moved = false
        var origCardHeight = ViewGroup.LayoutParams.WRAP_CONTENT

        handle.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    onResizingChanged(true)
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    findRecyclerParent(itemRoot)?.requestDisallowInterceptTouchEvent(true)
                    itemRoot.bringToFront()
                    itemRoot.translationZ = 18f * density

                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    moved = false

                    val rv = findRecyclerParent(itemRoot)
                    val lm = rv?.layoutManager as? ControlPanelGridLayoutManager
                    unitRowH = lm?.getUnitRowHeightPx()?.toFloat() ?: (94f * density)

                    val measuredSurfaceW = surfaceFrame.width.takeIf { it > 0 }
                        ?: itemRoot.width.takeIf { it > 0 }
                        ?: (module.spanCols.coerceIn(1, 4) * (lm?.getColumnWidthPx() ?: (82f * density))).roundToInt()
                    val measuredSurfaceH = surfaceFrame.height.takeIf { it > 0 }
                        ?: itemRoot.height.takeIf { it > 0 }
                        ?: (module.effectiveRowSpan() * unitRowH).roundToInt()

                    gridW = (rv?.width?.takeIf { it > 0 }
                        ?: ((measuredSurfaceW * 4f) / module.spanCols.coerceIn(1, 4)).roundToInt())
                        .coerceAtLeast((240f * density).roundToInt())
                    colW = lm?.getColumnWidthPx()?.takeIf { it > 0f } ?: (gridW / 4f).coerceAtLeast(48f * density)
                    startW = measuredSurfaceW
                    startH = measuredSurfaceH

                    (surfaceFrame.tag as? android.animation.Animator)?.cancel()
                    if (surfaceFrame.tag is android.animation.Animator) {
                        surfaceFrame.tag = null
                    }
                    surfaceFrame.animate().cancel()
                    surfaceFrame.rotation = 0f
                    surfaceFrame.scaleX = 1f
                    surfaceFrame.scaleY = 1f

                    if (surfaceFrame !== itemRoot) {
                        (surfaceFrame.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                            lp.gravity = Gravity.TOP or Gravity.START
                            lp.width = startW
                            lp.height = startH
                            surfaceFrame.layoutParams = lp
                        }
                    } else {
                        lm?.setLiveResizeBounds(module.type, startW, startH)
                        val lp = surfaceFrame.layoutParams
                        if (lp != null) {
                            lp.width = startW
                            lp.height = startH
                            surfaceFrame.layoutParams = lp
                        }
                    }
                    cardFillChild?.let { child ->
                        origCardHeight = child.layoutParams?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT
                        child.layoutParams = child.layoutParams?.apply {
                            height = ViewGroup.LayoutParams.MATCH_PARENT
                        }
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (abs(dx) > 6f * density || abs(dy) > 6f * density) {
                        moved = true
                    }
                    val minW = (colW * 0.85f).roundToInt().coerceAtLeast((64f * density).roundToInt())
                    val maxW = gridW.coerceAtLeast(minW)
                    val minH = (unitRowH * 0.85f).roundToInt().coerceAtLeast((64f * density).roundToInt())
                    val maxH = (unitRowH * 3.15f).roundToInt().coerceAtLeast((240f * density).roundToInt())

                    val liveW = (startW + dx).roundToInt().coerceIn(minW, maxW)
                    val supportsVerticalResize = module.type == ControlModuleType.BRIGHTNESS_SLIDER ||
                        module.type == ControlModuleType.VOLUME_SLIDER ||
                        module.type == ControlModuleType.MEDIA_PLAYER ||
                        module.type == ControlModuleType.QUICK_MATRIX
                    val liveH = if (supportsVerticalResize) {
                        (startH + dy).roundToInt().coerceIn(minH, maxH)
                    } else {
                        startH
                    }

                    val rv = findRecyclerParent(itemRoot)
                    val lm = rv?.layoutManager as? ControlPanelGridLayoutManager
                    if (surfaceFrame === itemRoot) {
                        lm?.setLiveResizeBounds(module.type, liveW, liveH)
                        surfaceFrame.layoutParams?.let { lp ->
                            lp.width = liveW
                            lp.height = liveH
                            surfaceFrame.layoutParams = lp
                        }
                        rv?.requestLayout()
                    } else {
                        (surfaceFrame.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                            lp.width = liveW
                            lp.height = liveH
                            surfaceFrame.layoutParams = lp
                        }
                    }
                    surfaceFrame.requestLayout()
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    onResizingChanged(false)
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    findRecyclerParent(itemRoot)?.requestDisallowInterceptTouchEvent(false)
                    itemRoot.translationZ = 0f

                    val rv = findRecyclerParent(itemRoot)
                    val lm = rv?.layoutManager as? ControlPanelGridLayoutManager
                    lm?.setLiveResizeBounds(null, 0, 0)

                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    val targetW = (startW + dx).coerceAtLeast(1f)
                    val targetH = (startH + dy).coerceAtLeast(1f)

                    cardFillChild?.let { child ->
                        child.layoutParams = child.layoutParams?.apply {
                            height = origCardHeight
                        }
                    }
                    resetSurfaceBounds(surfaceFrame, null)
                    rv?.requestLayout()

                    if (ev.actionMasked == MotionEvent.ACTION_UP) {
                        val dragThreshold = 18f * density
                        val wasTap = !moved || (abs(dx) < dragThreshold && abs(dy) < dragThreshold)
                        val (nextSpan, nextTier) = computeSnappedSize(
                            module = module,
                            liveWidthPx = targetW,
                            liveHeightPx = targetH,
                            colWidthPx = colW.coerceAtLeast(48f),
                            unitRowHeightPx = unitRowH,
                            dxPx = dx,
                            dyPx = dy,
                            wasTap = wasTap
                        )
                        if (nextSpan != module.spanCols || nextTier != module.sizeTier) {
                            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onResized(module.type, nextSpan, nextTier)
                        }
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun resetSurfaceBounds(surfaceFrame: ViewGroup, cardFillChild: View?) {
        surfaceFrame.animate().cancel()
        surfaceFrame.scaleX = 1f
        surfaceFrame.scaleY = 1f
        val lp = surfaceFrame.layoutParams
        if (lp is RecyclerView.LayoutParams) {
            if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                surfaceFrame.layoutParams = lp
            }
        } else if (lp is FrameLayout.LayoutParams) {
            if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                lp.gravity = Gravity.TOP or Gravity.START
                surfaceFrame.layoutParams = lp
            }
        }
        cardFillChild?.requestLayout()
    }

    private fun findRecyclerParent(view: View): RecyclerView? {
        var current = view.parent
        while (current != null) {
            if (current is RecyclerView) return current
            current = current.parent
        }
        return null
    }

    fun computeSnappedSize(
        module: ControlPanelModuleConfig,
        liveWidthPx: Float,
        liveHeightPx: Float,
        colWidthPx: Float,
        unitRowHeightPx: Float = colWidthPx * 1.05f,
        dxPx: Float,
        dyPx: Float,
        wasTap: Boolean
    ): Pair<Int, Int> {
        val colsFromWidth = (liveWidthPx / colWidthPx.coerceAtLeast(1f)).roundToInt().coerceIn(1, 4)

        return when (module.type) {
            ControlModuleType.BRIGHTNESS_SLIDER,
            ControlModuleType.VOLUME_SLIDER -> {
                val currentlyVertical = module.isSliderPortrait()
                if (wasTap) {
                    when {
                        !currentlyVertical && module.spanCols == 2 -> 3 to 0
                        !currentlyVertical && module.spanCols == 3 -> 4 to 0
                        !currentlyVertical && module.spanCols >= 4 -> 1 to 1
                        else -> 2 to 0
                    }
                } else {
                    val draggedDownIntoPortrait = !currentlyVertical &&
                        liveHeightPx >= unitRowHeightPx * 1.42f &&
                        colsFromWidth <= 2
                    val draggedNarrowPortrait = colsFromWidth <= 1
                    val draggedBackLandscape = currentlyVertical &&
                        (colsFromWidth >= 2 || dyPx < -unitRowHeightPx * 0.48f)

                    when {
                        draggedBackLandscape -> colsFromWidth.coerceIn(2, 4) to 0
                        draggedDownIntoPortrait || draggedNarrowPortrait -> 1 to 1
                        currentlyVertical -> 1 to 1
                        else -> colsFromWidth.coerceIn(2, 4) to 0
                    }
                }
            }

            ControlModuleType.MEDIA_PLAYER -> {
                if (wasTap) {
                    when {
                        module.spanCols <= 2 -> 3 to 0
                        module.spanCols == 3 -> 4 to 0
                        module.sizeTier == 0 -> 4 to 1
                        else -> 2 to 1
                    }
                } else {
                    val nextSpan = colsFromWidth.coerceIn(2, 4)
                    val nextTier = when {
                        nextSpan <= 2 -> if (liveHeightPx >= unitRowHeightPx * 1.85f) 2 else 1
                        liveHeightPx < unitRowHeightPx * 1.36f -> 0
                        liveHeightPx > unitRowHeightPx * 1.85f -> 2
                        else -> 1
                    }
                    nextSpan to nextTier
                }
            }

            ControlModuleType.QUICK_MATRIX -> {
                if (wasTap) {
                    when {
                        module.spanCols <= 2 -> 3 to module.sizeTier
                        module.spanCols == 3 -> 4 to module.sizeTier
                        module.sizeTier == 0 -> 4 to 1
                        module.sizeTier == 1 -> 4 to 2
                        else -> 2 to 1
                    }
                } else {
                    val nextSpan = colsFromWidth.coerceIn(2, 4)
                    val nextTier = when {
                        liveHeightPx < unitRowHeightPx * 1.45f -> 0
                        liveHeightPx > unitRowHeightPx * 2.35f -> 2
                        else -> 1
                    }
                    nextSpan to nextTier
                }
            }

            ControlModuleType.BOTTOM_ACTIONS -> {
                if (wasTap) {
                    when {
                        module.spanCols <= 2 -> 3 to 0
                        module.spanCols == 3 -> 4 to 0
                        module.sizeTier == 0 -> 4 to 1
                        else -> 2 to 0
                    }
                } else {
                    val nextSpan = colsFromWidth.coerceIn(2, 4)
                    val nextTier = if (liveHeightPx >= unitRowHeightPx * 1.45f) 1 else 0
                    nextSpan to nextTier
                }
            }

            else -> {
                // Universal service pills & circles: 1 col (1x1 icon), 2 col (pill), 3 col / 4 col (expanded split bar)
                if (wasTap) {
                    val nextSpan = when (module.spanCols) {
                        1 -> 2
                        2 -> 3
                        3 -> 4
                        else -> 1
                    }
                    nextSpan to 0
                } else {
                    colsFromWidth.coerceIn(1, 4) to 0
                }
            }
        }
    }
}
