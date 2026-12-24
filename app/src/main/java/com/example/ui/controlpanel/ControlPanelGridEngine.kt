package com.example.ui.controlpanel

import com.example.model.ControlModuleType
import com.example.model.ControlPanelModuleConfig
import com.example.model.SliderOrientation

sealed class ControlGridCell {
    abstract val row: Int
    abstract val col: Int
    abstract val stableKey: String

    data class ModuleCell(
        val config: ControlPanelModuleConfig,
        override val row: Int,
        override val col: Int,
        val colSpan: Int,
        val rowSpan: Int
    ) : ControlGridCell() {
        override val stableKey: String = "mod_${config.type.key}"
    }

    data class EmptySlotCell(
        override val row: Int,
        override val col: Int
    ) : ControlGridCell() {
        override val stableKey: String = "empty_${row}_$col"
    }
}

/**
 * Deterministic 4-column 2D occupancy grid engine for Control Panel modules and Edit Mode empty drop slots.
 */
object ControlPanelGridEngine {

    const val GRID_COLUMNS = 4
    private const val MIN_EDIT_ROWS = 4

    fun buildGridCells(
        modules: List<ControlPanelModuleConfig>,
        isEditMode: Boolean
    ): List<ControlGridCell> {
        val resolved = resolveAndNormalize(modules)
        val enabled = resolved.filter { it.enabled }

        if (!isEditMode) {
            // Collapse completely empty rows while preserving multi-row side-by-side placements
            val nonEmptyRows = sortedSetOf<Int>()
            enabled.forEach { cfg ->
                val startRow = cfg.gridRow.coerceAtLeast(0)
                val rowSpan = cfg.effectiveRowSpan().coerceIn(1, 3)
                for (r in startRow until (startRow + rowSpan)) {
                    nonEmptyRows.add(r)
                }
            }
            val rowRemap = nonEmptyRows.withIndex().associate { (compactIdx, originalRow) ->
                originalRow to compactIdx
            }
            return enabled.map { cfg ->
                val spanCols = cfg.spanCols.coerceIn(1, GRID_COLUMNS)
                val rowSpan = cfg.effectiveRowSpan().coerceIn(1, 3)
                val col = cfg.gridCol.coerceIn(0, GRID_COLUMNS - spanCols)
                val compactRow = rowRemap[cfg.gridRow.coerceAtLeast(0)] ?: 0
                ControlGridCell.ModuleCell(
                    config = cfg,
                    row = compactRow,
                    col = col,
                    colSpan = spanCols,
                    rowSpan = rowSpan
                )
            }.sortedWith(compareBy<ControlGridCell.ModuleCell> { it.row }.thenBy { it.col })
        }

        val maxRowExclusive = maxOf(
            (enabled.maxOfOrNull { it.gridRow.coerceAtLeast(0) + it.effectiveRowSpan().coerceIn(1, 3) } ?: 0) + 1,
            MIN_EDIT_ROWS
        )
        val occupied = Array(maxRowExclusive + 4) { BooleanArray(GRID_COLUMNS) }
        val cells = mutableListOf<ControlGridCell>()

        enabled.forEach { cfg ->
            val colSpan = cfg.spanCols.coerceIn(1, GRID_COLUMNS)
            val rowSpan = cfg.effectiveRowSpan().coerceIn(1, 3)
            val row = cfg.gridRow.coerceAtLeast(0)
            val col = cfg.gridCol.coerceIn(0, GRID_COLUMNS - colSpan)
            for (r in row until (row + rowSpan)) {
                if (r < occupied.size) {
                    for (c in col until (col + colSpan)) {
                        occupied[r][c] = true
                    }
                }
            }
            cells.add(
                ControlGridCell.ModuleCell(
                    config = cfg,
                    row = row,
                    col = col,
                    colSpan = colSpan,
                    rowSpan = rowSpan
                )
            )
        }

        for (r in 0 until maxRowExclusive) {
            for (c in 0 until GRID_COLUMNS) {
                if (!occupied[r][c]) {
                    cells.add(ControlGridCell.EmptySlotCell(row = r, col = c))
                }
            }
        }

        return cells.sortedWith(compareBy<ControlGridCell> { it.row }.thenBy { it.col })
    }

    fun resolveAndNormalize(
        modules: List<ControlPanelModuleConfig>,
        pinnedPriorityOrder: List<ControlModuleType> = emptyList()
    ): List<ControlPanelModuleConfig> {
        val enabled = modules.filter { it.enabled }
        val disabled = modules.filter { !it.enabled }.sortedBy { it.order }
        val occupied = mutableListOf<BooleanArray>()

        fun ensureRows(neededRows: Int) {
            while (occupied.size < neededRows) {
                occupied.add(BooleanArray(GRID_COLUMNS))
            }
        }

        fun canPlaceAt(row: Int, col: Int, colSpan: Int, rowSpan: Int): Boolean {
            if (row < 0 || col < 0 || col + colSpan > GRID_COLUMNS) return false
            ensureRows(row + rowSpan)
            for (r in row until (row + rowSpan)) {
                for (c in col until (col + colSpan)) {
                    if (occupied[r][c]) return false
                }
            }
            return true
        }

        fun markOccupied(row: Int, col: Int, colSpan: Int, rowSpan: Int) {
            ensureRows(row + rowSpan)
            for (r in row until (row + rowSpan)) {
                for (c in col until (col + colSpan)) {
                    occupied[r][c] = true
                }
            }
        }

        fun findFirstFreeFrom(startRow: Int, colSpan: Int, rowSpan: Int): Pair<Int, Int> {
            var r = startRow.coerceAtLeast(0)
            while (true) {
                for (c in 0..(GRID_COLUMNS - colSpan)) {
                    if (canPlaceAt(r, c, colSpan, rowSpan)) return r to c
                }
                r++
            }
        }

        val placedMap = LinkedHashMap<ControlModuleType, ControlPanelModuleConfig>()
        val deferred = mutableListOf<ControlPanelModuleConfig>()

        val pinnedSet = pinnedPriorityOrder.toSet()
        val orderedPinned = pinnedPriorityOrder.mapNotNull { t -> enabled.firstOrNull { it.type == t } }
        val explicitPositioned = enabled
            .filter { it.type !in pinnedSet && it.gridRow >= 0 && it.gridCol >= 0 }
            .sortedWith(compareBy<ControlPanelModuleConfig> { it.gridRow }.thenBy { it.gridCol }.thenBy { it.order })
        val unassigned = enabled
            .filter { it.type !in pinnedSet && (it.gridRow < 0 || it.gridCol < 0) }
            .sortedBy { it.order }

        // 1. Place explicitly pinned modules first (the user's active move/resize/rotate target)
        orderedPinned.forEach { mod ->
            val colSpan = mod.spanCols.coerceIn(1, GRID_COLUMNS)
            val rowSpan = mod.effectiveRowSpan().coerceIn(1, 3)
            val prefRow = mod.gridRow.coerceAtLeast(0)
            val prefCol = mod.gridCol.coerceIn(0, GRID_COLUMNS - colSpan)
            val (r, c) = if (canPlaceAt(prefRow, prefCol, colSpan, rowSpan)) {
                prefRow to prefCol
            } else {
                findFirstFreeFrom(prefRow, colSpan, rowSpan)
            }
            markOccupied(r, c, colSpan, rowSpan)
            placedMap[mod.type] = sanitizeOrientation(mod).copy(
                spanCols = colSpan,
                gridRow = r,
                gridCol = c
            )
        }

        // 2. Keep all non-colliding previously placed modules pinned where they are
        explicitPositioned.forEach { mod ->
            val colSpan = mod.spanCols.coerceIn(1, GRID_COLUMNS)
            val rowSpan = mod.effectiveRowSpan().coerceIn(1, 3)
            val row = mod.gridRow.coerceAtLeast(0)
            val col = mod.gridCol.coerceIn(0, GRID_COLUMNS - colSpan)
            if (canPlaceAt(row, col, colSpan, rowSpan)) {
                markOccupied(row, col, colSpan, rowSpan)
                placedMap[mod.type] = sanitizeOrientation(mod).copy(
                    spanCols = colSpan,
                    gridRow = row,
                    gridCol = col
                )
            } else {
                deferred.add(mod)
            }
        }

        // 3. Reflow displaced and unassigned modules into the nearest available grid cells
        (deferred + unassigned).forEach { mod ->
            val colSpan = mod.spanCols.coerceIn(1, GRID_COLUMNS)
            val rowSpan = mod.effectiveRowSpan().coerceIn(1, 3)
            val searchStart = if (mod.gridRow >= 0) mod.gridRow else 0
            val (r, c) = findFirstFreeFrom(searchStart, colSpan, rowSpan)
            markOccupied(r, c, colSpan, rowSpan)
            placedMap[mod.type] = sanitizeOrientation(mod).copy(
                spanCols = colSpan,
                gridRow = r,
                gridCol = c
            )
        }

        val sortedEnabled = placedMap.values
            .sortedWith(compareBy<ControlPanelModuleConfig> { it.gridRow }.thenBy { it.gridCol }.thenBy { it.order })
            .mapIndexed { idx, cfg -> cfg.copy(order = idx) }

        val sortedDisabled = disabled.mapIndexed { idx, cfg ->
            sanitizeOrientation(cfg).copy(
                order = sortedEnabled.size + idx,
                gridRow = -1,
                gridCol = -1
            )
        }
        return sortedEnabled + sortedDisabled
    }

    fun moveModuleToSlot(
        modules: List<ControlPanelModuleConfig>,
        type: ControlModuleType,
        targetRow: Int,
        targetCol: Int
    ): List<ControlPanelModuleConfig> {
        val base = resolveAndNormalize(modules)
        val updated = base.map { cfg ->
            if (cfg.type == type && cfg.enabled) {
                val colSpan = cfg.spanCols.coerceIn(1, GRID_COLUMNS)
                cfg.copy(
                    gridRow = targetRow.coerceAtLeast(0),
                    gridCol = targetCol.coerceIn(0, GRID_COLUMNS - colSpan)
                )
            } else {
                cfg
            }
        }
        return resolveAndNormalize(updated, pinnedPriorityOrder = listOf(type))
    }

    fun swapModules(
        modules: List<ControlPanelModuleConfig>,
        fromType: ControlModuleType,
        toType: ControlModuleType
    ): List<ControlPanelModuleConfig> {
        if (fromType == toType) return resolveAndNormalize(modules)
        val base = resolveAndNormalize(modules)
        val fromCfg = base.firstOrNull { it.type == fromType && it.enabled } ?: return base
        val toCfg = base.firstOrNull { it.type == toType && it.enabled } ?: return base

        val fromSpan = fromCfg.spanCols.coerceIn(1, GRID_COLUMNS)
        val toSpan = toCfg.spanCols.coerceIn(1, GRID_COLUMNS)

        val updated = base.map { cfg ->
            when (cfg.type) {
                fromType -> cfg.copy(
                    gridRow = toCfg.gridRow.coerceAtLeast(0),
                    gridCol = toCfg.gridCol.coerceIn(0, GRID_COLUMNS - fromSpan)
                )
                toType -> cfg.copy(
                    gridRow = fromCfg.gridRow.coerceAtLeast(0),
                    gridCol = fromCfg.gridCol.coerceIn(0, GRID_COLUMNS - toSpan)
                )
                else -> cfg
            }
        }
        return resolveAndNormalize(updated, pinnedPriorityOrder = listOf(fromType, toType))
    }

    fun removeModule(
        modules: List<ControlPanelModuleConfig>,
        type: ControlModuleType
    ): List<ControlPanelModuleConfig> {
        // Resolve current coordinates first so remaining tiles stay anchored and leave vacated empty slots
        val base = resolveAndNormalize(modules)
        val updated = base.map { cfg ->
            if (cfg.type == type) {
                cfg.copy(enabled = false, gridRow = -1, gridCol = -1)
            } else {
                cfg
            }
        }
        return resolveAndNormalize(updated)
    }

    fun resizeModule(
        modules: List<ControlPanelModuleConfig>,
        type: ControlModuleType,
        newSpanCols: Int,
        newSizeTier: Int
    ): List<ControlPanelModuleConfig> {
        val base = resolveAndNormalize(modules)
        val clampedSpan = newSpanCols.coerceIn(1, GRID_COLUMNS)
        val clampedTier = newSizeTier.coerceIn(0, 2)
        val updated = base.map { cfg ->
            if (cfg.type == type) {
                val nextOrient = if (cfg.supportsOrientationToggle()) {
                    if (clampedSpan <= 1 || clampedTier >= 1) SliderOrientation.PORTRAIT else SliderOrientation.LANDSCAPE
                } else {
                    null
                }
                val nextCol = if (cfg.gridCol >= 0) cfg.gridCol.coerceIn(0, GRID_COLUMNS - clampedSpan) else -1
                cfg.copy(
                    spanCols = clampedSpan,
                    sizeTier = clampedTier,
                    gridCol = nextCol,
                    sliderOrientation = nextOrient
                )
            } else {
                cfg
            }
        }
        return resolveAndNormalize(updated, pinnedPriorityOrder = listOf(type))
    }

    /**
     * Strictly toggles Portrait ("P") vs Landscape ("L") orientation ONLY for BRIGHTNESS_SLIDER and VOLUME_SLIDER.
     * Any other tile type returns the normalized list completely unchanged.
     */
    fun setSliderOrientation(
        modules: List<ControlPanelModuleConfig>,
        type: ControlModuleType,
        isPortrait: Boolean
    ): List<ControlPanelModuleConfig> {
        if (type != ControlModuleType.BRIGHTNESS_SLIDER && type != ControlModuleType.VOLUME_SLIDER) {
            return resolveAndNormalize(modules)
        }
        val base = resolveAndNormalize(modules)
        val updated = base.map { cfg ->
            if (cfg.type == type) {
                if (isPortrait) {
                    cfg.copy(
                        spanCols = 1,
                        sizeTier = 1,
                        sliderOrientation = SliderOrientation.PORTRAIT,
                        gridCol = cfg.gridCol.coerceIn(0, GRID_COLUMNS - 1)
                    )
                } else {
                    val landscapeCols = if (cfg.spanCols in 2..4) cfg.spanCols else 3
                    cfg.copy(
                        spanCols = landscapeCols,
                        sizeTier = 0,
                        sliderOrientation = SliderOrientation.LANDSCAPE,
                        gridCol = cfg.gridCol.coerceIn(0, GRID_COLUMNS - landscapeCols)
                    )
                }
            } else {
                cfg
            }
        }
        return resolveAndNormalize(updated, pinnedPriorityOrder = listOf(type))
    }

    fun addModuleAtSlot(
        modules: List<ControlPanelModuleConfig>,
        type: ControlModuleType,
        targetRow: Int = -1,
        targetCol: Int = -1
    ): List<ControlPanelModuleConfig> {
        val base = resolveAndNormalize(modules)
        val updated = base.map { cfg ->
            if (cfg.type == type) {
                val colSpan = cfg.spanCols.coerceIn(1, GRID_COLUMNS)
                val row = if (targetRow >= 0) targetRow else -1
                val col = if (targetRow >= 0 && targetCol >= 0) targetCol.coerceIn(0, GRID_COLUMNS - colSpan) else -1
                cfg.copy(enabled = true, gridRow = row, gridCol = col)
            } else {
                cfg
            }
        }
        val pinned = if (targetRow >= 0 && targetCol >= 0) listOf(type) else emptyList()
        return resolveAndNormalize(updated, pinnedPriorityOrder = pinned)
    }

    private fun sanitizeOrientation(cfg: ControlPanelModuleConfig): ControlPanelModuleConfig {
        return if (cfg.supportsOrientationToggle()) cfg else cfg.copy(sliderOrientation = null)
    }
}
