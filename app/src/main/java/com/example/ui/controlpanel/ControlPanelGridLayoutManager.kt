package com.example.ui.controlpanel

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.model.ControlModuleType
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Custom 4-column 2D grid LayoutManager supporting:
 * - True multi-row cells (e.g., 1x2 Portrait sliders and 2x2 Media cards beside stacked 1x1 tiles)
 * - Exact pixel-aligned empty drop slots matching Edit Mode chrome insets
 * - Live non-clipping corner resize expansion across 1..4 columns without RecyclerView snap-back
 */
class ControlPanelGridLayoutManager(
    context: Context,
    private val cellProvider: (Int) -> ControlGridCell?,
    private val editModeProvider: () -> Boolean
) : RecyclerView.LayoutManager() {

    private val density = context.resources.displayMetrics.density
    private var verticalScrollOffset = 0
    private var totalContentHeight = 0

    private var activeResizeType: ControlModuleType? = null
    private var liveResizeWidthPx: Int = 0
    private var liveResizeHeightPx: Int = 0

    init {
        isAutoMeasureEnabled = false
    }

    fun setLiveResizeBounds(type: ControlModuleType?, widthPx: Int, heightPx: Int) {
        activeResizeType = type
        liveResizeWidthPx = widthPx
        liveResizeHeightPx = heightPx
    }

    fun getColumnWidthPx(): Float {
        val availW = (width - paddingLeft - paddingRight).coerceAtLeast((220f * density).roundToInt())
        return availW / ControlPanelGridEngine.GRID_COLUMNS.toFloat()
    }

    fun getUnitRowHeightPx(): Int {
        val dp = if (editModeProvider()) 84f else 88f
        return (dp * density).roundToInt().coerceAtLeast(1)
    }

    override fun generateDefaultLayoutParams(): RecyclerView.LayoutParams {
        return RecyclerView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    override fun onMeasure(
        recycler: RecyclerView.Recycler,
        state: RecyclerView.State,
        widthSpec: Int,
        heightSpec: Int
    ) {
        val widthMode = View.MeasureSpec.getMode(widthSpec)
        val widthSize = View.MeasureSpec.getSize(widthSpec)
        val heightMode = View.MeasureSpec.getMode(heightSpec)
        val heightSize = View.MeasureSpec.getSize(heightSpec)

        val measuredW = when (widthMode) {
            View.MeasureSpec.EXACTLY -> widthSize
            View.MeasureSpec.AT_MOST -> widthSize
            else -> (360f * density).roundToInt()
        }

        val totalRows = computeTotalGridRows(state.itemCount)
        val gridContentH = totalRows * getUnitRowHeightPx() + paddingTop + paddingBottom
        val measuredH = when (heightMode) {
            View.MeasureSpec.EXACTLY -> heightSize
            View.MeasureSpec.AT_MOST -> min(gridContentH, heightSize)
            else -> gridContentH
        }

        setMeasuredDimension(measuredW, measuredH)
    }

    private fun computeTotalGridRows(itemCount: Int): Int {
        var maxRowExclusive = 0
        for (i in 0 until itemCount) {
            val cell = cellProvider(i) ?: continue
            val rowEnd = when (cell) {
                is ControlGridCell.ModuleCell -> cell.row + cell.rowSpan
                is ControlGridCell.EmptySlotCell -> cell.row + 1
            }
            if (rowEnd > maxRowExclusive) maxRowExclusive = rowEnd
        }
        return maxRowExclusive
    }

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        if (state.itemCount == 0) {
            removeAndRecycleAllViews(recycler)
            totalContentHeight = 0
            verticalScrollOffset = 0
            return
        }

        detachAndScrapAttachedViews(recycler)

        val availW = (width - paddingLeft - paddingRight).coerceAtLeast(1)
        val colW = availW / ControlPanelGridEngine.GRID_COLUMNS.toFloat()
        val unitRowH = getUnitRowHeightPx()
        val totalRows = computeTotalGridRows(state.itemCount)
        totalContentHeight = totalRows * unitRowH

        val maxScroll = computeMaxScrollOffset()
        verticalScrollOffset = verticalScrollOffset.coerceIn(0, maxScroll)

        var activeResizedView: View? = null

        for (i in 0 until state.itemCount) {
            val cell = cellProvider(i) ?: continue
            val colSpan = when (cell) {
                is ControlGridCell.ModuleCell -> cell.colSpan
                is ControlGridCell.EmptySlotCell -> 1
            }
            val rowSpan = when (cell) {
                is ControlGridCell.ModuleCell -> cell.rowSpan
                is ControlGridCell.EmptySlotCell -> 1
            }

            val cellLeft = paddingLeft + (cell.col * colW).roundToInt()
            val cellRight = if (cell.col + colSpan >= ControlPanelGridEngine.GRID_COLUMNS) {
                paddingLeft + availW
            } else {
                paddingLeft + ((cell.col + colSpan) * colW).roundToInt()
            }
            val cellTop = paddingTop + cell.row * unitRowH - verticalScrollOffset
            val cellBottom = paddingTop + (cell.row + rowSpan) * unitRowH - verticalScrollOffset

            val isBeingResized = cell is ControlGridCell.ModuleCell &&
                cell.config.type == activeResizeType &&
                liveResizeWidthPx > 0 &&
                liveResizeHeightPx > 0

            val targetRight = if (isBeingResized) {
                (cellLeft + liveResizeWidthPx).coerceAtLeast(cellLeft + 1)
            } else {
                cellRight
            }
            val targetBottom = if (isBeingResized) {
                (cellTop + liveResizeHeightPx).coerceAtLeast(cellTop + 1)
            } else {
                cellBottom
            }

            val view = recycler.getViewForPosition(i)
            addView(view)

            val lp = view.layoutParams as RecyclerView.LayoutParams
            val horizontalMargins = lp.leftMargin + lp.rightMargin
            val verticalMargins = lp.topMargin + lp.bottomMargin

            val desiredW = (targetRight - cellLeft - horizontalMargins).coerceAtLeast(1)
            val desiredH = (targetBottom - cellTop - verticalMargins).coerceAtLeast(1)

            view.measure(
                View.MeasureSpec.makeMeasureSpec(desiredW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(desiredH, View.MeasureSpec.EXACTLY)
            )
            layoutDecoratedWithMargins(view, cellLeft, cellTop, targetRight, targetBottom)

            if (isBeingResized) {
                activeResizedView = view
            }
        }

        // Keep actively resized tile drawn above neighbor slots
        activeResizedView?.bringToFront()
    }

    override fun canScrollVertically(): Boolean = true

    override fun scrollVerticallyBy(
        dy: Int,
        recycler: RecyclerView.Recycler,
        state: RecyclerView.State
    ): Int {
        if (childCount == 0 || dy == 0) return 0
        val maxScroll = computeMaxScrollOffset()
        val prevOffset = verticalScrollOffset
        val nextOffset = (prevOffset + dy).coerceIn(0, maxScroll)
        val delta = nextOffset - prevOffset
        if (delta == 0) return 0
        verticalScrollOffset = nextOffset
        offsetChildrenVertical(-delta)
        return delta
    }

    override fun scrollToPosition(position: Int) {
        val cell = cellProvider(position) ?: return
        val unitRowH = getUnitRowHeightPx()
        val cellTop = paddingTop + cell.row * unitRowH
        val rowSpan = if (cell is ControlGridCell.ModuleCell) cell.rowSpan else 1
        val cellBottom = cellTop + rowSpan * unitRowH
        val visibleTop = verticalScrollOffset + paddingTop
        val visibleBottom = verticalScrollOffset + height - paddingBottom

        if (cellTop < visibleTop) {
            verticalScrollOffset = (cellTop - paddingTop).coerceIn(0, computeMaxScrollOffset())
            requestLayout()
        } else if (cellBottom > visibleBottom) {
            verticalScrollOffset = (cellBottom - height + paddingBottom).coerceIn(0, computeMaxScrollOffset())
            requestLayout()
        }
    }

    override fun computeVerticalScrollExtent(state: RecyclerView.State): Int {
        return (height - paddingTop - paddingBottom).coerceAtLeast(0)
    }

    override fun computeVerticalScrollOffset(state: RecyclerView.State): Int = verticalScrollOffset

    override fun computeVerticalScrollRange(state: RecyclerView.State): Int {
        return max(totalContentHeight, computeVerticalScrollExtent(state))
    }

    private fun computeMaxScrollOffset(): Int {
        val visibleHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
        return (totalContentHeight - visibleHeight).coerceAtLeast(0)
    }
}
