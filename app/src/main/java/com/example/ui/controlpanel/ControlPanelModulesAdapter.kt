package com.example.ui.controlpanel

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.ClipData
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.DragEvent
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.databinding.ItemCpModuleBottomBarBinding
import com.example.databinding.ItemCpModuleCircleBinding
import com.example.databinding.ItemCpModuleMatrixBinding
import com.example.databinding.ItemCpModuleMediaBinding
import com.example.databinding.ItemCpModulePillBinding
import com.example.databinding.ItemCpModuleSliderBinding
import com.example.model.BatterySaverMode
import com.example.model.ControlModuleType
import com.example.model.ControlPanelModuleConfig
import com.example.model.ControlTileRuntimeState
import com.example.model.ControlTileType
import com.example.model.GlassThemeConfig
import com.example.model.ScreenTimeoutOption
import com.example.ui.glass.LiquidGlassHorizontalSliderView
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import com.example.ui.glass.LiquidGlassVerticalSliderView
import kotlin.math.roundToInt

data class ControlPanelLiveSnapshot(
    val wifiEnabled: Boolean = false,
    val wifiConnected: Boolean = false,
    val wifiLabel: String? = null,
    val bluetoothEnabled: Boolean = false,
    val bluetoothDeviceLabel: String? = null,
    val mobileDataActive: Boolean = false,
    val mobileCarrierLabel: String? = null,
    val hotspotEnabled: Boolean = false,
    val flashlightOn: Boolean = false,
    val airplaneOn: Boolean = false,
    val locationOn: Boolean = false,
    val autoRotateOn: Boolean = false,
    val darkModeOn: Boolean = false,
    val quickShareOn: Boolean = false,
    val privacyDisplayOn: Boolean = false,
    val batterySaverMode: BatterySaverMode = BatterySaverMode.NORMAL,
    val screenTimeoutMs: Int = 60_000,
    val sleepModeActive: Boolean = false,
    val sleepTimerRunning: Boolean = false,
    val sleepTimerRemainingLabel: String? = null,
    val dndOn: Boolean = false,
    val mediaMuted: Boolean = false,
    val mediaPlaying: Boolean = false,
    val autoBrightnessEnabled: Boolean = false,
    val brightnessNormalized: Float = 0.6f,
    val volumeNormalized: Float = 0.5f,
    val matrixTiles: List<ControlTileRuntimeState> = emptyList()
)

interface ControlModuleCallbacks {
    fun onModuleClick(type: ControlModuleType)
    fun onModuleLongClick(type: ControlModuleType)
    fun onExpandedBarIconToggle(type: ControlModuleType)
    fun onExpandedBarOpenPopup(type: ControlModuleType)
    fun onRemoveModule(type: ControlModuleType)
    fun onModuleResized(type: ControlModuleType, newSpanCols: Int, newSizeTier: Int)
    fun onSliderOrientationSelected(type: ControlModuleType, isPortrait: Boolean)
    fun onResizingStateChanged(isResizing: Boolean)
    fun onDropModuleOnEmptySlot(type: ControlModuleType, targetRow: Int, targetCol: Int)
    fun onSwapModules(fromType: ControlModuleType, toType: ControlModuleType)
    fun onModuleDragStateChanged(isDragging: Boolean) {}
    fun onEmptySlotClick(targetRow: Int, targetCol: Int)
    fun onVolumeQuickMuteClick()
    fun onBrightnessQuickAutoClick()
    fun onSliderDragStateChanged(isDragging: Boolean)
    fun onMediaPrev()
    fun onMediaPlayPause()
    fun onMediaNext()
    fun onMediaOutput()
    fun onBrightnessChanged(progress: Float, fromUser: Boolean)
    fun onBrightnessReleased(progress: Float)
    fun onVolumeChanged(progress: Float, fromUser: Boolean)
    fun onMatrixTileClick(tileType: ControlTileType)
    fun onMatrixTileLongClick(tileType: ControlTileType)
    fun onRemoveMatrixTile(tileType: ControlTileType)
    fun onOpenTileEditor()
    fun onBottomActionCalls()
    fun onBottomActionMessages()
    fun onBottomActionSettings()
}

class ControlPanelModulesAdapter(
    private val callbacks: ControlModuleCallbacks
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val VIEW_PILL = 1
        private const val VIEW_CIRCLE = 2
        private const val VIEW_MEDIA = 3
        private const val VIEW_SLIDER = 4
        private const val VIEW_MATRIX = 5
        private const val VIEW_BOTTOM_BAR = 6
        private const val VIEW_EDIT_TILE = 10
        private const val VIEW_EDIT_EMPTY_SLOT = 11
    }

    private var sourceModules: List<ControlPanelModuleConfig> = emptyList()
    private val cells = mutableListOf<ControlGridCell>()
    private var themeConfig = GlassThemeConfig()
    private var snapshot = ControlPanelLiveSnapshot()
    private var isEditMode = false
    private var isResizingAny = false
    private var isDraggingAny = false

    init {
        setHasStableIds(true)
    }

    fun submitModules(modules: List<ControlPanelModuleConfig>) {
        sourceModules = modules
        rebuildCells(forceModuleContentRebind = false)
    }

    fun getCurrentModules(): List<ControlPanelModuleConfig> {
        return cells.filterIsInstance<ControlGridCell.ModuleCell>().map { it.config }
    }

    fun getGridCells(): List<ControlGridCell> = cells.toList()

    fun getCellAt(position: Int): ControlGridCell? = cells.getOrNull(position)

    fun getAdapterPositionForModule(type: ControlModuleType): Int {
        return cells.indexOfFirst { it is ControlGridCell.ModuleCell && it.config.type == type }
    }

    fun getSpanSize(position: Int): Int {
        val cell = cells.getOrNull(position) ?: return 1
        return when (cell) {
            is ControlGridCell.ModuleCell -> cell.colSpan.coerceIn(1, 4)
            is ControlGridCell.EmptySlotCell -> 1
        }
    }

    fun setEditMode(editMode: Boolean) {
        if (isEditMode == editMode) return
        isEditMode = editMode
        isResizingAny = false
        isDraggingAny = false
        rebuildCells(forceModuleContentRebind = true)
    }

    fun clearDragState() {
        isDraggingAny = false
    }

    fun updateThemeConfig(config: GlassThemeConfig) {
        themeConfig = config
        notifyItemRangeChanged(0, cells.size)
    }

    fun updateSnapshot(newSnapshot: ControlPanelLiveSnapshot) {
        snapshot = newSnapshot
        cells.forEachIndexed { index, cell ->
            if (cell is ControlGridCell.ModuleCell) {
                notifyItemChanged(index)
            }
        }
    }

    private fun rebuildCells(forceModuleContentRebind: Boolean) {
        val oldCells = cells.toList()
        val newCells = ControlPanelGridEngine.buildGridCells(sourceModules, isEditMode)
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldCells.size
            override fun getNewListSize(): Int = newCells.size

            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return oldCells[oldItemPosition].stableKey == newCells[newItemPosition].stableKey
            }

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                if (forceModuleContentRebind) return false
                val oldItem = oldCells[oldItemPosition]
                val newItem = newCells[newItemPosition]
                return oldItem == newItem
            }
        })
        cells.clear()
        cells.addAll(newCells)
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount(): Int = cells.size

    override fun getItemId(position: Int): Long {
        val key = cells.getOrNull(position)?.stableKey ?: return RecyclerView.NO_ID
        var hash = -0x340d631b7bdddcdbL
        for (i in key.indices) {
            hash = hash xor key[i].code.toLong()
            hash *= 0x100000001b3L
        }
        return hash
    }

    override fun getItemViewType(position: Int): Int {
        val cell = cells[position]
        if (isEditMode) {
            return when (cell) {
                is ControlGridCell.EmptySlotCell -> VIEW_EDIT_EMPTY_SLOT
                is ControlGridCell.ModuleCell -> VIEW_EDIT_TILE
            }
        }
        val mod = (cell as ControlGridCell.ModuleCell).config
        return when (mod.type) {
            ControlModuleType.DND_CIRCLE,
            ControlModuleType.SOUND_CIRCLE -> if (mod.spanCols <= 1) VIEW_CIRCLE else VIEW_PILL
            ControlModuleType.MEDIA_PLAYER -> VIEW_MEDIA
            ControlModuleType.BRIGHTNESS_SLIDER,
            ControlModuleType.VOLUME_SLIDER -> VIEW_SLIDER
            ControlModuleType.QUICK_MATRIX -> VIEW_MATRIX
            ControlModuleType.BOTTOM_ACTIONS -> VIEW_BOTTOM_BAR
            else -> VIEW_PILL
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_EDIT_TILE -> {
                val root = inflater.inflate(R.layout.view_control_panel_edit_tile, parent, false) as FrameLayout
                EditTileViewHolder(root)
            }
            VIEW_EDIT_EMPTY_SLOT -> {
                val root = inflater.inflate(R.layout.view_control_panel_empty_slot, parent, false) as FrameLayout
                EditEmptySlotViewHolder(root)
            }
            VIEW_CIRCLE -> CircleViewHolder(ItemCpModuleCircleBinding.inflate(inflater, parent, false))
            VIEW_MEDIA -> MediaViewHolder(ItemCpModuleMediaBinding.inflate(inflater, parent, false))
            VIEW_SLIDER -> SliderViewHolder(ItemCpModuleSliderBinding.inflate(inflater, parent, false))
            VIEW_MATRIX -> MatrixViewHolder(ItemCpModuleMatrixBinding.inflate(inflater, parent, false))
            VIEW_BOTTOM_BAR -> BottomBarViewHolder(ItemCpModuleBottomBarBinding.inflate(inflater, parent, false))
            else -> PillViewHolder(ItemCpModulePillBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val cell = cells[position]
        when (holder) {
            is EditTileViewHolder -> holder.bind(cell as ControlGridCell.ModuleCell)
            is EditEmptySlotViewHolder -> holder.bind(cell as ControlGridCell.EmptySlotCell)
            is PillViewHolder -> holder.bind((cell as ControlGridCell.ModuleCell).config)
            is CircleViewHolder -> holder.bind((cell as ControlGridCell.ModuleCell).config)
            is MediaViewHolder -> holder.bind((cell as ControlGridCell.ModuleCell).config)
            is SliderViewHolder -> holder.bind((cell as ControlGridCell.ModuleCell).config)
            is MatrixViewHolder -> holder.bind((cell as ControlGridCell.ModuleCell).config)
            is BottomBarViewHolder -> holder.bind((cell as ControlGridCell.ModuleCell).config)
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        val wiggleTarget = holder.itemView.findViewById<View>(R.id.edit_tile_content)
            ?: holder.itemView.findViewById<View>(R.id.edit_tile_glass_overlay)
            ?: holder.itemView.findViewById<ViewGroup>(R.id.moduleSurfaceFrame)
        if (wiggleTarget != null) {
            stopEditWiggle(wiggleTarget)
        }
    }

    private fun applyEditWiggle(target: View, position: Int) {
        stopEditWiggle(target)
        if (!isEditMode || !target.isAttachedToWindow) return
        val phaseOffset = if (position % 2 == 0) 1f else -1f
        val animator = ObjectAnimator.ofFloat(
            target,
            View.ROTATION,
            -0.65f * phaseOffset,
            0.65f * phaseOffset
        ).apply {
            duration = 175L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            startDelay = (position % 4) * 30L
            start()
        }
        target.setTag(R.id.cpEditTileInnerContainer, animator)
    }

    private fun stopEditWiggle(target: View) {
        (target.getTag(R.id.cpEditTileInnerContainer) as? android.animation.Animator)?.cancel()
        target.setTag(R.id.cpEditTileInnerContainer, null)
        target.rotation = 0f
    }

    private fun bindRemoveBadge(badge: ImageButton, type: ControlModuleType) {
        badge.visibility = View.GONE
        badge.setOnClickListener(null)
        if (!isEditMode) return
        badge.visibility = View.VISIBLE
        badge.setImageDrawable(LiquidGlassSurfaceHelper.createRemoveBadgeDrawable(badge.context))
        badge.setOnClickListener {
            badge.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            callbacks.onRemoveModule(type)
        }
    }

    private data class ModuleVisualState(
        val isActive: Boolean,
        val accentColor: Int,
        val subtitle: String
    )

    private fun resolveModuleVisualState(ctx: Context, type: ControlModuleType): ModuleVisualState {
        return when (type) {
            ControlModuleType.WIFI_PILL -> ModuleVisualState(
                snapshot.wifiEnabled,
                0xFF2563EB.toInt(),
                snapshot.wifiLabel ?: ctx.getString(if (snapshot.wifiEnabled) R.string.cp_on else R.string.cp_off)
            )
            ControlModuleType.BLUETOOTH_PILL -> ModuleVisualState(
                snapshot.bluetoothEnabled,
                0xFF2563EB.toInt(),
                snapshot.bluetoothDeviceLabel ?: ctx.getString(if (snapshot.bluetoothEnabled) R.string.cp_on else R.string.cp_off)
            )
            ControlModuleType.MOBILE_DATA_PILL -> ModuleVisualState(
                snapshot.mobileDataActive,
                0xFF10B981.toInt(),
                snapshot.mobileCarrierLabel ?: ctx.getString(if (snapshot.mobileDataActive) R.string.cp_on else R.string.cp_off)
            )
            ControlModuleType.HOTSPOT_PILL -> ModuleVisualState(
                snapshot.hotspotEnabled,
                0xFF0EA5E9.toInt(),
                ctx.getString(if (snapshot.hotspotEnabled) R.string.cp_on else R.string.cp_hotspot_sub)
            )
            ControlModuleType.FLASHLIGHT_PILL -> ModuleVisualState(
                snapshot.flashlightOn,
                0xFFF59E0B.toInt(),
                ctx.getString(if (snapshot.flashlightOn) R.string.cp_on else R.string.cp_off)
            )
            ControlModuleType.AIRPLANE_PILL -> ModuleVisualState(
                snapshot.airplaneOn,
                0xFFF59E0B.toInt(),
                ctx.getString(if (snapshot.airplaneOn) R.string.cp_on else R.string.cp_off)
            )
            ControlModuleType.LOCATION_PILL -> ModuleVisualState(
                snapshot.locationOn,
                0xFF10B981.toInt(),
                ctx.getString(if (snapshot.locationOn) R.string.cp_on else R.string.cp_off)
            )
            ControlModuleType.AUTO_ROTATE_PILL -> ModuleVisualState(
                snapshot.autoRotateOn,
                0xFF06B6D4.toInt(),
                ctx.getString(if (snapshot.autoRotateOn) R.string.cp_on else R.string.cp_off)
            )
            ControlModuleType.DARK_MODE_PILL -> ModuleVisualState(
                snapshot.darkModeOn,
                0xFF6366F1.toInt(),
                ctx.getString(if (snapshot.darkModeOn) R.string.cp_on else R.string.cp_off)
            )
            ControlModuleType.PRIVACY_DISPLAY_PILL -> ModuleVisualState(
                snapshot.privacyDisplayOn,
                0xFF38BDF8.toInt(),
                if (snapshot.privacyDisplayOn) ctx.getString(R.string.cp_on) else ""
            )
            ControlModuleType.SMART_VIEW_PILL -> ModuleVisualState(
                snapshot.quickShareOn,
                0xFF38BDF8.toInt(),
                ctx.getString(if (snapshot.quickShareOn) R.string.cp_on else R.string.cp_smart_view_sub)
            )
            ControlModuleType.NEARBY_DEVICES_PILL -> ModuleVisualState(
                false,
                0xFF38BDF8.toInt(),
                ""
            )
            ControlModuleType.SMART_THINGS_PILL -> ModuleVisualState(
                false,
                0xFF38BDF8.toInt(),
                ctx.getString(R.string.cp_smart_things_sub)
            )
            ControlModuleType.BATTERY_SAVER_PILL -> {
                val active = snapshot.batterySaverMode != BatterySaverMode.NORMAL
                val accent = if (snapshot.batterySaverMode == BatterySaverMode.SUPER_BATTERY_SAVER) {
                    0xFFF97316.toInt()
                } else {
                    0xFF10B981.toInt()
                }
                ModuleVisualState(active, accent, ctx.getString(snapshot.batterySaverMode.labelRes))
            }
            ControlModuleType.SLEEP_TIMER_PILL -> {
                val active = snapshot.sleepModeActive || snapshot.sleepTimerRunning
                val remaining = snapshot.sleepTimerRemainingLabel
                val sub = when {
                    snapshot.sleepTimerRunning && !remaining.isNullOrBlank() -> remaining
                    snapshot.sleepModeActive -> ctx.getString(R.string.cp_on)
                    else -> ScreenTimeoutOption.fromDurationMs(snapshot.screenTimeoutMs).fullLabel
                }
                ModuleVisualState(active, 0xFF6366F1.toInt(), sub)
            }
            ControlModuleType.DND_CIRCLE -> ModuleVisualState(
                snapshot.dndOn,
                0xFF6366F1.toInt(),
                ctx.getString(if (snapshot.dndOn) R.string.cp_on else R.string.cp_off)
            )
            ControlModuleType.SOUND_CIRCLE -> ModuleVisualState(
                !snapshot.mediaMuted,
                0xFF0EA5E9.toInt(),
                if (snapshot.mediaMuted) ctx.getString(R.string.cp_off) else "${(snapshot.volumeNormalized * 100f).toInt()}%"
            )
            else -> ModuleVisualState(false, 0xFF2563EB.toInt(), "")
        }
    }

    // ---- Shared Content Binders (Used identically in Normal Mode and inside edit_tile_content) ----

    private fun bindPillContent(
        binding: ItemCpModulePillBinding,
        module: ControlPanelModuleConfig,
        forEditMode: Boolean
    ) {
        val ctx = binding.root.context
        val density = ctx.resources.displayMetrics.density
        val type = module.type
        val state = resolveModuleVisualState(ctx, type)

        val isCompact1x1 = module.spanCols <= 1
        val isExpandedSplitBar = module.spanCols >= 3
        val cardHeightDp = when {
            isCompact1x1 -> 58
            module.sizeTier >= 1 -> 84
            else -> 64
        }

        binding.modulePillCard.layoutParams = binding.modulePillCard.layoutParams.apply {
            height = if (forEditMode) ViewGroup.LayoutParams.MATCH_PARENT else (cardHeightDp * density).toInt()
        }
        binding.modulePillCard.gravity = if (isCompact1x1) Gravity.CENTER else Gravity.CENTER_VERTICAL
        binding.modulePillBarZone.visibility = if (isCompact1x1) View.GONE else View.VISIBLE
        binding.modulePillBarDivider.visibility = if (isExpandedSplitBar) View.VISIBLE else View.GONE
        binding.modulePillBarActionHint.visibility = if (isExpandedSplitBar && !forEditMode) View.VISIBLE else View.GONE

        binding.modulePillCard.background = LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(
            context = ctx,
            config = themeConfig,
            cornerRadiusDp = if (isCompact1x1) 34f else 99f,
            isActive = state.isActive,
            activeAccentColor = state.accentColor
        )
        binding.modulePillIconBg.background = LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(
            context = ctx,
            config = themeConfig,
            isActive = state.isActive,
            activeColor = state.accentColor
        )
        binding.modulePillIcon.setImageResource(type.iconRes)
        binding.modulePillIcon.setColorFilter(
            if (state.isActive) 0xFF0F172A.toInt() else Color.WHITE
        )
        binding.modulePillTitle.setTextColor(Color.WHITE)
        binding.modulePillSubtitle.setTextColor(
            if (state.isActive) 0xEDF8FAFC.toInt() else 0xD2E2E8F0.toInt()
        )
        binding.modulePillTitle.setText(type.labelRes)
        binding.modulePillSubtitle.text = state.subtitle
        binding.modulePillSubtitle.visibility = if (state.subtitle.isNotBlank()) View.VISIBLE else View.GONE

        if (forEditMode) {
            binding.root.setPadding(0, 0, 0, 0)
            binding.btnModuleRemove.visibility = View.GONE
            binding.moduleResizeHandle.visibility = View.GONE
            LiquidGlassTouchHelper.attachTapAndHoldEffect(binding.modulePillCard, enabled = false)
            LiquidGlassTouchHelper.attachTapAndHoldEffect(binding.modulePillIconZone, enabled = false)
            LiquidGlassTouchHelper.attachTapAndHoldEffect(binding.modulePillBarZone, enabled = false)
            binding.modulePillCard.isClickable = false
            binding.modulePillCard.isFocusable = false
            binding.modulePillIconZone.isClickable = false
            binding.modulePillIconZone.isFocusable = false
            binding.modulePillBarZone.isClickable = false
            binding.modulePillBarZone.isFocusable = false
        } else if (isExpandedSplitBar) {
            LiquidGlassTouchHelper.attachTapAndHoldEffect(
                view = binding.modulePillCard,
                cornerRadiusDp = 99f,
                enabled = false
            )
            binding.modulePillIconZone.isClickable = true
            binding.modulePillIconZone.isFocusable = true
            binding.modulePillBarZone.isClickable = true
            binding.modulePillBarZone.isFocusable = true

            LiquidGlassTouchHelper.attachTapAndHoldEffect(
                view = binding.modulePillIconZone,
                cornerRadiusDp = 99f,
                pressedScale = 0.90f,
                holdDurationMs = 450L,
                enabled = true,
                onTap = {
                    binding.modulePillIconZone.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    callbacks.onExpandedBarIconToggle(type)
                },
                onHold = null
            )
            LiquidGlassTouchHelper.attachTapAndHoldEffect(
                view = binding.modulePillBarZone,
                cornerRadiusDp = 24f,
                pressedScale = 0.97f,
                holdDurationMs = 450L,
                enabled = true,
                onTap = { callbacks.onExpandedBarOpenPopup(type) },
                onHold = { callbacks.onExpandedBarOpenPopup(type) }
            )
        } else {
            LiquidGlassTouchHelper.attachTapAndHoldEffect(
                view = binding.modulePillIconZone,
                cornerRadiusDp = 99f,
                enabled = false
            )
            LiquidGlassTouchHelper.attachTapAndHoldEffect(
                view = binding.modulePillBarZone,
                cornerRadiusDp = 24f,
                enabled = false
            )
            binding.modulePillIconZone.isFocusable = false
            binding.modulePillBarZone.isFocusable = false

            LiquidGlassTouchHelper.attachTapAndHoldEffect(
                view = binding.modulePillCard,
                cornerRadiusDp = if (isCompact1x1) 24f else 99f,
                pressedScale = 0.96f,
                holdDurationMs = 450L,
                enabled = true,
                onTap = {
                    binding.modulePillCard.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    callbacks.onModuleClick(type)
                },
                onHold = { callbacks.onModuleLongClick(type) }
            )
        }
    }

    private fun bindCircleContent(
        binding: ItemCpModuleCircleBinding,
        module: ControlPanelModuleConfig,
        forEditMode: Boolean
    ) {
        val ctx = binding.root.context
        val type = module.type
        val state = resolveModuleVisualState(ctx, type)

        binding.moduleCircleButton.background = LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(
            context = ctx,
            config = themeConfig,
            isActive = state.isActive,
            activeColor = state.accentColor
        )
        binding.moduleCircleButton.setImageResource(type.iconRes)
        binding.moduleCircleButton.setColorFilter(
            if (state.isActive) 0xFF0F172A.toInt() else Color.WHITE
        )
        binding.moduleCircleButton.contentDescription = ctx.getString(type.labelRes)

        if (forEditMode) {
            binding.root.setPadding(0, 0, 0, 0)
            binding.btnModuleRemove.visibility = View.GONE
            binding.moduleResizeHandle.visibility = View.GONE
            binding.moduleCircleCard.layoutParams = binding.moduleCircleCard.layoutParams.apply {
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
            LiquidGlassTouchHelper.attachTapAndHoldEffect(binding.moduleCircleButton, isCircle = true, enabled = false)
            binding.moduleCircleButton.isClickable = false
            binding.moduleCircleButton.isFocusable = false
        } else {
            LiquidGlassTouchHelper.attachTapAndHoldEffect(
                view = binding.moduleCircleButton,
                isCircle = true,
                pressedScale = 0.92f,
                holdDurationMs = 450L,
                enabled = true,
                onTap = {
                    binding.moduleCircleButton.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    callbacks.onModuleClick(type)
                },
                onHold = { callbacks.onModuleLongClick(type) }
            )
        }
    }

    private fun bindMediaContent(
        binding: ItemCpModuleMediaBinding,
        module: ControlPanelModuleConfig,
        forEditMode: Boolean
    ) {
        val ctx = binding.root.context
        val density = ctx.resources.displayMetrics.density
        val isCompactHalf = module.spanCols <= 2
        val isSingleRowPill = module.spanCols >= 3 && module.sizeTier == 0
        val targetHeightDp = when {
            isCompactHalf && module.sizeTier >= 2 -> 156
            isCompactHalf -> 136
            isSingleRowPill -> 68
            module.sizeTier >= 2 -> 156
            else -> 136
        }
        binding.moduleMediaCard.layoutParams = binding.moduleMediaCard.layoutParams.apply {
            height = if (forEditMode) ViewGroup.LayoutParams.MATCH_PARENT else (targetHeightDp * density).toInt()
        }

        val cornerDp = if (isSingleRowPill) 99f else 26f
        binding.moduleMediaCard.background = LiquidGlassSurfaceHelper.createFrostedMediaCardDrawable(
            context = ctx,
            config = themeConfig,
            cornerRadiusDp = cornerDp
        )

        val titleRes = when {
            snapshot.mediaPlaying -> R.string.cp_playing_audio
            isSingleRowPill -> R.string.cp_play_last_song
            else -> R.string.cp_not_playing
        }
        val playIconRes = if (snapshot.mediaPlaying) R.drawable.ic_pause else R.drawable.ic_play
        val artworkBg = LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(
            context = ctx,
            config = themeConfig,
            cornerRadiusDp = if (isSingleRowPill) 99f else 12f
        )
        val playBg = LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(
            context = ctx,
            config = themeConfig,
            isActive = snapshot.mediaPlaying,
            activeColor = 0xFF2563EB.toInt()
        )

        val playIconTint = if (snapshot.mediaPlaying) 0xFF0F172A.toInt() else Color.WHITE
        if (isSingleRowPill) {
            binding.mediaTwoRowContainer.visibility = View.GONE
            binding.mediaSingleRowBar.visibility = View.VISIBLE
            binding.mediaPillArtwork.background = artworkBg
            binding.btnMediaPillPlayPause.background = playBg
            binding.btnMediaPillOutput.background = LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(
                context = ctx,
                config = themeConfig,
                isActive = false
            )
            binding.mediaPillTitle.setText(titleRes)
            binding.mediaPillSubtitle.visibility = if (snapshot.mediaPlaying) View.VISIBLE else View.GONE
            binding.btnMediaPillPlayPause.setImageResource(playIconRes)
            binding.btnMediaPillPlayPause.setColorFilter(playIconTint)
        } else {
            binding.mediaSingleRowBar.visibility = View.GONE
            binding.mediaTwoRowContainer.visibility = View.VISIBLE
            binding.btnModuleMediaOutput.visibility = if (isCompactHalf) View.GONE else View.VISIBLE
            binding.moduleMediaSubtitle.visibility = if (isCompactHalf) View.GONE else View.VISIBLE
            binding.moduleMediaArtwork.background = artworkBg
            binding.btnModuleMediaOutput.background = LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(
                context = ctx,
                config = themeConfig,
                cornerRadiusDp = 99f
            )
            binding.btnModuleMediaPlayPause.background = playBg
            binding.moduleMediaStatusText.setText(titleRes)
            binding.btnModuleMediaPlayPause.setImageResource(playIconRes)
            binding.btnModuleMediaPlayPause.setColorFilter(playIconTint)
        }

        if (forEditMode) {
            binding.root.setPadding(0, 0, 0, 0)
            binding.btnModuleRemove.visibility = View.GONE
            binding.moduleResizeHandle.visibility = View.GONE
            listOf(
                binding.btnModuleMediaPrev,
                binding.btnModuleMediaPlayPause,
                binding.btnModuleMediaNext,
                binding.btnModuleMediaOutput,
                binding.btnMediaPillPrev,
                binding.btnMediaPillPlayPause,
                binding.btnMediaPillNext,
                binding.btnMediaPillOutput
            ).forEach { v ->
                v.setOnClickListener(null)
                v.isClickable = false
                v.isFocusable = false
            }
        } else {
            LiquidGlassTouchHelper.attachPressEffect(binding.btnModuleMediaPlayPause, isCircle = true, pressedScale = 0.92f)
            LiquidGlassTouchHelper.attachPressEffect(binding.btnModuleMediaOutput, cornerRadiusDp = 99f, pressedScale = 0.95f)
            LiquidGlassTouchHelper.attachPressEffect(binding.btnMediaPillPlayPause, isCircle = true, pressedScale = 0.92f)
            LiquidGlassTouchHelper.attachPressEffect(binding.btnMediaPillOutput, isCircle = true, pressedScale = 0.92f)

            binding.btnModuleMediaPrev.setOnClickListener { callbacks.onMediaPrev() }
            binding.btnModuleMediaPlayPause.setOnClickListener { callbacks.onMediaPlayPause() }
            binding.btnModuleMediaNext.setOnClickListener { callbacks.onMediaNext() }
            binding.btnModuleMediaOutput.setOnClickListener { callbacks.onMediaOutput() }
            binding.btnMediaPillPrev.setOnClickListener { callbacks.onMediaPrev() }
            binding.btnMediaPillPlayPause.setOnClickListener { callbacks.onMediaPlayPause() }
            binding.btnMediaPillNext.setOnClickListener { callbacks.onMediaNext() }
            binding.btnMediaPillOutput.setOnClickListener { callbacks.onMediaOutput() }
        }
    }

    private fun bindSliderContent(
        binding: ItemCpModuleSliderBinding,
        module: ControlPanelModuleConfig,
        forEditMode: Boolean
    ) {
        val isBrightness = module.type == ControlModuleType.BRIGHTNESS_SLIDER
        val isPortrait = module.isSliderPortrait()
        val quickActive = if (isBrightness) {
            snapshot.autoBrightnessEnabled
        } else {
            snapshot.mediaMuted || snapshot.volumeNormalized <= 0.001f
        }
        val iconRes = when {
            isBrightness && quickActive -> R.drawable.ic_brightness_auto
            isBrightness -> R.drawable.ic_sun_brightness
            quickActive -> R.drawable.ic_volume_off
            else -> R.drawable.ic_volume
        }
        val progress = if (isBrightness) snapshot.brightnessNormalized else snapshot.volumeNormalized

        val horiz = binding.moduleHorizontalSlider
        val vert = binding.moduleVerticalSlider

        if (forEditMode) {
            binding.root.setPadding(0, 0, 0, 0)
            binding.btnModuleRemove.visibility = View.GONE
            binding.moduleResizeHandle.visibility = View.GONE
            binding.moduleSurfaceFrame.layoutParams = binding.moduleSurfaceFrame.layoutParams.apply {
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
            horiz.layoutParams = horiz.layoutParams.apply {
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
            vert.layoutParams = vert.layoutParams.apply {
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
        } else {
            val density = binding.root.resources.displayMetrics.density
            val targetHeightDp = if (module.sizeTier >= 1 || module.spanCols >= 2) 156 else 136
            binding.moduleSurfaceFrame.layoutParams = binding.moduleSurfaceFrame.layoutParams.apply {
                height = (targetHeightDp * density).roundToInt()
            }
            horiz.layoutParams = horiz.layoutParams.apply {
                height = (56f * density).roundToInt()
            }
            vert.layoutParams = vert.layoutParams.apply {
                height = (targetHeightDp * density).roundToInt()
            }
        }

        if (isPortrait) {
            horiz.visibility = View.GONE
            horiz.setOnSliderChangeListener(null)
            horiz.setOnIconClickListener(null)
            vert.visibility = View.VISIBLE
            vert.applyThemeConfig(themeConfig)
            vert.setIconResource(iconRes)
            vert.setQuickToggleActive(quickActive)
            vert.isEnabled = !forEditMode
            vert.isClickable = !forEditMode
            vert.isFocusable = !forEditMode
            vert.setProgress(progress, notifyListener = false)
            vert.setOnIconClickListener(
                if (forEditMode) null else {
                    {
                        if (isBrightness) callbacks.onBrightnessQuickAutoClick()
                        else callbacks.onVolumeQuickMuteClick()
                    }
                }
            )
            vert.setOnSliderChangeListener(
                if (forEditMode) null else object : LiquidGlassVerticalSliderView.OnSliderChangeListener {
                    override fun onProgressChanged(progress: Float, fromUser: Boolean) {
                        if (!fromUser) return
                        if (isBrightness) callbacks.onBrightnessChanged(progress, true)
                        else callbacks.onVolumeChanged(progress, true)
                    }

                    override fun onSliderReleased(progress: Float) {
                        if (isBrightness) callbacks.onBrightnessReleased(progress)
                    }

                    override fun onDragStateChanged(isDragging: Boolean) {
                        callbacks.onSliderDragStateChanged(isDragging)
                    }
                }
            )
        } else {
            vert.visibility = View.GONE
            vert.setOnSliderChangeListener(null)
            vert.setOnIconClickListener(null)
            horiz.visibility = View.VISIBLE
            horiz.applyThemeConfig(themeConfig)
            horiz.setIconResource(iconRes)
            horiz.setQuickToggleActive(quickActive)
            horiz.isEnabled = !forEditMode
            horiz.isClickable = !forEditMode
            horiz.isFocusable = !forEditMode
            horiz.setProgress(progress, notifyListener = false)
            horiz.setOnIconClickListener(
                if (forEditMode) null else {
                    {
                        if (isBrightness) callbacks.onBrightnessQuickAutoClick()
                        else callbacks.onVolumeQuickMuteClick()
                    }
                }
            )
            horiz.setOnSliderChangeListener(
                if (forEditMode) null else object : LiquidGlassHorizontalSliderView.OnSliderChangeListener {
                    override fun onProgressChanged(progress: Float, fromUser: Boolean) {
                        if (!fromUser) return
                        if (isBrightness) callbacks.onBrightnessChanged(progress, true)
                        else callbacks.onVolumeChanged(progress, true)
                    }

                    override fun onSliderReleased(progress: Float) {
                        if (isBrightness) callbacks.onBrightnessReleased(progress)
                    }

                    override fun onDragStateChanged(isDragging: Boolean) {
                        callbacks.onSliderDragStateChanged(isDragging)
                    }
                }
            )
        }
    }

    private fun bindMatrixContent(
        binding: ItemCpModuleMatrixBinding,
        tilesAdapter: ControlTilesAdapter,
        matrixLayoutManager: GridLayoutManager,
        module: ControlPanelModuleConfig,
        forEditMode: Boolean
    ) {
        val ctx = binding.root.context
        val density = ctx.resources.displayMetrics.density
        binding.moduleMatrixCard.background = LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(
            context = ctx,
            config = themeConfig,
            cornerRadiusDp = 26f
        )
        val horizPad = (8f * density).roundToInt()
        val vertPad = if (forEditMode && module.sizeTier <= 0) {
            (2f * density).roundToInt()
        } else {
            (6f * density).roundToInt()
        }
        binding.moduleMatrixCard.setPadding(horizPad, vertPad, horizPad, vertPad)

        matrixLayoutManager.spanCount = module.spanCols.coerceIn(2, 4)
        tilesAdapter.updateThemeConfig(themeConfig)
        tilesAdapter.setCompactDensity(
            compact = forEditMode || module.sizeTier <= 0,
            mini = forEditMode && module.sizeTier <= 0
        )
        val maxItems = when {
            module.sizeTier <= 0 -> matrixLayoutManager.spanCount
            module.sizeTier >= 2 -> matrixLayoutManager.spanCount * 3
            else -> matrixLayoutManager.spanCount * 2
        }
        tilesAdapter.submitList(snapshot.matrixTiles.take(maxItems))

        if (forEditMode) {
            binding.root.setPadding(0, 0, 0, 0)
            binding.btnModuleRemove.visibility = View.GONE
            binding.moduleResizeHandle.visibility = View.GONE
            binding.moduleMatrixCard.layoutParams = binding.moduleMatrixCard.layoutParams.apply {
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
            (binding.moduleMatrixRecycler.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.height = 0
                lp.weight = 1f
                binding.moduleMatrixRecycler.layoutParams = lp
            }
            tilesAdapter.setEditMode(true)
            binding.matrixEditHeader.visibility = View.VISIBLE
            binding.moduleMatrixRecycler.alpha = 1f
            LiquidGlassSurfaceHelper.styleGlassButton(binding.btnMatrixEditTiles, isPrimary = false)
            binding.btnMatrixEditTiles.setOnClickListener { callbacks.onOpenTileEditor() }
        } else {
            binding.moduleMatrixCard.layoutParams = binding.moduleMatrixCard.layoutParams.apply {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
            (binding.moduleMatrixRecycler.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                lp.weight = 0f
                binding.moduleMatrixRecycler.layoutParams = lp
            }
            tilesAdapter.setEditMode(false)
            binding.matrixEditHeader.visibility = View.GONE
            binding.moduleMatrixRecycler.alpha = 1f
            binding.btnMatrixEditTiles.setOnClickListener(null)
        }
    }

    private fun bindBottomBarContent(
        binding: ItemCpModuleBottomBarBinding,
        module: ControlPanelModuleConfig,
        forEditMode: Boolean
    ) {
        val ctx = binding.root.context
        val density = ctx.resources.displayMetrics.density
        val barH = if (module.sizeTier >= 1) 62 else 48
        binding.moduleBottomBarCard.layoutParams = binding.moduleBottomBarCard.layoutParams.apply {
            height = if (forEditMode) ViewGroup.LayoutParams.MATCH_PARENT else (barH * density).toInt()
        }
        val pillH = ((barH - 4) * density).toInt()
        listOf(
            binding.pillModuleCalls,
            binding.pillModuleMessages,
            binding.pillModuleSettings
        ).forEach { pill ->
            pill.layoutParams = pill.layoutParams.apply { height = pillH }
            pill.background = LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(
                context = ctx,
                config = themeConfig,
                cornerRadiusDp = 99f
            )
            if (forEditMode) {
                pill.setOnClickListener(null)
                pill.isClickable = false
                pill.isFocusable = false
            }
        }

        if (forEditMode) {
            binding.root.setPadding(0, 0, 0, 0)
            binding.btnModuleRemove.visibility = View.GONE
            binding.moduleResizeHandle.visibility = View.GONE
        } else {
            LiquidGlassTouchHelper.attachPressEffect(binding.pillModuleCalls, cornerRadiusDp = 99f, pressedScale = 0.96f)
            LiquidGlassTouchHelper.attachPressEffect(binding.pillModuleMessages, cornerRadiusDp = 99f, pressedScale = 0.96f)
            LiquidGlassTouchHelper.attachPressEffect(binding.pillModuleSettings, cornerRadiusDp = 99f, pressedScale = 0.96f)

            binding.pillModuleCalls.setOnClickListener { callbacks.onBottomActionCalls() }
            binding.pillModuleMessages.setOnClickListener { callbacks.onBottomActionMessages() }
            binding.pillModuleSettings.setOnClickListener { callbacks.onBottomActionSettings() }
        }
    }

    // ---- Edit Mode Tile & Empty Slot ViewHolders ----

    inner class EditTileViewHolder(private val editTileRoot: FrameLayout) :
        RecyclerView.ViewHolder(editTileRoot) {

        private val dragShadow: View = editTileRoot.findViewById(R.id.edit_tile_drag_shadow)
        private val glassOverlay: View = editTileRoot.findViewById(R.id.edit_tile_glass_overlay)
        private val contentContainer: FrameLayout = editTileRoot.findViewById(R.id.edit_tile_content)
        private val editBadge: TextView = editTileRoot.findViewById(R.id.edit_tile_badge)
        private val removeBadge: View = editTileRoot.findViewById(R.id.edit_tile_remove_badge)
        private val resizeHandle: View = editTileRoot.findViewById(R.id.edit_tile_resize_handle)

        private var cachedContentKind: Int = -1
        private var cachedPillBinding: ItemCpModulePillBinding? = null
        private var cachedCircleBinding: ItemCpModuleCircleBinding? = null
        private var cachedMediaBinding: ItemCpModuleMediaBinding? = null
        private var cachedSliderBinding: ItemCpModuleSliderBinding? = null
        private var cachedMatrixBinding: ItemCpModuleMatrixBinding? = null
        private var cachedMatrixAdapter: ControlTilesAdapter? = null
        private var cachedMatrixLm: GridLayoutManager? = null
        private var cachedBottomBinding: ItemCpModuleBottomBarBinding? = null

        fun bind(cell: ControlGridCell.ModuleCell) {
            val module = cell.config
            val ctx = editTileRoot.context
            val density = ctx.resources.displayMetrics.density

            // Enforce tight row-matched minimum height (1-row pills stay sleek 70dp; multi-row tiles span seamlessly)
            editTileRoot.minimumWidth = (64f * density).roundToInt()
            editTileRoot.minimumHeight = if (cell.rowSpan <= 1) {
                (70f * density).roundToInt()
            } else {
                (cell.rowSpan * 84f * density).roundToInt()
            }
            restoreDragVisuals(deferVisibility = false)

            val targetKind = when (module.type) {
                ControlModuleType.DND_CIRCLE,
                ControlModuleType.SOUND_CIRCLE -> if (module.spanCols <= 1) VIEW_CIRCLE else VIEW_PILL
                ControlModuleType.MEDIA_PLAYER -> VIEW_MEDIA
                ControlModuleType.BRIGHTNESS_SLIDER,
                ControlModuleType.VOLUME_SLIDER -> VIEW_SLIDER
                ControlModuleType.QUICK_MATRIX -> VIEW_MATRIX
                ControlModuleType.BOTTOM_ACTIONS -> VIEW_BOTTOM_BAR
                else -> VIEW_PILL
            }
            bindInnerContent(targetKind, module)

            // Clean frosted edit tiles matching reference without floating "Edit" pills covering labels
            editBadge.visibility = View.GONE

            // Remove badge (-): crisp frosted ice-mint circle with slate minus, brought cleanly to front
            (removeBadge as? android.widget.ImageView)?.setImageDrawable(
                LiquidGlassSurfaceHelper.createRemoveBadgeDrawable(ctx)
            )
            removeBadge.visibility = View.VISIBLE
            removeBadge.alpha = 1f
            removeBadge.elevation = 16f * density
            removeBadge.translationZ = 6f * density
            removeBadge.isClickable = true
            removeBadge.isFocusable = true
            removeBadge.setOnClickListener {
                removeBadge.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                callbacks.onRemoveModule(module.type)
            }

            // Corner resize handle (allows full 1..4 column expansion)
            resizeHandle.elevation = 16f * density
            resizeHandle.translationZ = 6f * density
            ControlPanelResizeHelper.bindCornerResizeHandle(
                handle = resizeHandle,
                surfaceFrame = editTileRoot,
                cardFillChild = null,
                itemRoot = editTileRoot,
                module = module,
                isEditMode = true,
                onResizingChanged = { resizing ->
                    isResizingAny = resizing
                    callbacks.onResizingStateChanged(resizing)
                },
                onResized = { t, span, tier -> callbacks.onModuleResized(t, span, tier) }
            )

            // Strictly ONLY Volume and Brightness sliders get the dedicated circular rotate (↻) control
            bindSliderRotateButton(module)

            // Guarantee remove (-) badge, resize handle, and slider rotate button stay strictly on top
            resizeHandle.bringToFront()
            editTileRoot.findViewById<View>(R.id.btnSliderRotate)?.bringToFront()
            removeBadge.bringToFront()

            // Hold-to-drag & swap/empty-slot drop
            editTileRoot.isClickable = true
            editTileRoot.isFocusable = true
            editTileRoot.isLongClickable = true
            editTileRoot.setOnLongClickListener { root ->
                if (!isEditMode || isResizingAny || isDraggingAny) return@setOnLongClickListener false
                root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                stopEditWiggle(contentContainer)

                dragShadow.visibility = View.VISIBLE
                dragShadow.alpha = 1f
                root.elevation = ctx.resources.getDimension(R.dimen.edit_tile_drag_elevation)
                val dragScale = ResourcesCompat.getFloat(ctx.resources, R.dimen.edit_tile_drag_scale)
                val dragAlpha = ResourcesCompat.getFloat(ctx.resources, R.dimen.edit_tile_drag_alpha)
                root.animate().scaleX(dragScale).scaleY(dragScale).alpha(dragAlpha).setDuration(110L).start()

                val clip = ClipData.newPlainText("cp_module", module.type.key)
                val shadow = View.DragShadowBuilder(root)
                isDraggingAny = true
                callbacks.onModuleDragStateChanged(true)
                val started = root.startDragAndDrop(clip, shadow, module.type, 0)
                if (!started) {
                    isDraggingAny = false
                    callbacks.onModuleDragStateChanged(false)
                    restoreDragVisuals(deferVisibility = false)
                }
                started
            }

            editTileRoot.setOnDragListener { _, event ->
                val draggedType = event.localState as? ControlModuleType ?: return@setOnDragListener false
                when (event.action) {
                    DragEvent.ACTION_DRAG_STARTED -> isEditMode
                    DragEvent.ACTION_DRAG_ENTERED,
                    DragEvent.ACTION_DRAG_LOCATION -> {
                        if (draggedType != module.type && glassOverlay.alpha < 0.5f) {
                            glassOverlay.alpha = 0.55f
                            editTileRoot.animate().scaleX(1.02f).scaleY(1.02f).setDuration(90L).start()
                        }
                        true
                    }
                    DragEvent.ACTION_DRAG_EXITED -> {
                        glassOverlay.alpha = 0f
                        if (draggedType != module.type) {
                            editTileRoot.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                        }
                        true
                    }
                    DragEvent.ACTION_DROP -> {
                        restoreDragVisuals(deferVisibility = true)
                        if (draggedType != module.type) {
                            editTileRoot.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            callbacks.onSwapModules(draggedType, module.type)
                        }
                        true
                    }
                    DragEvent.ACTION_DRAG_ENDED -> {
                        restoreDragVisuals(deferVisibility = true)
                        editTileRoot.post { isDraggingAny = false }
                        true
                    }
                    else -> false
                }
            }

            applyEditWiggle(contentContainer, bindingAdapterPosition.coerceAtLeast(0))
        }

        private fun restoreDragVisuals(deferVisibility: Boolean) {
            editTileRoot.animate().cancel()
            dragShadow.alpha = 0f
            if (deferVisibility) {
                editTileRoot.post {
                    if (dragShadow.alpha == 0f) {
                        dragShadow.visibility = View.GONE
                    }
                }
            } else {
                dragShadow.visibility = View.GONE
            }
            glassOverlay.alpha = 0f
            editTileRoot.elevation = 0f
            editTileRoot.scaleX = 1f
            editTileRoot.scaleY = 1f
            editTileRoot.alpha = 1f
        }

        private fun bindInnerContent(kind: Int, module: ControlPanelModuleConfig) {
            if (cachedContentKind != kind) {
                contentContainer.removeAllViews()
                cachedPillBinding = null
                cachedCircleBinding = null
                cachedMediaBinding = null
                cachedSliderBinding = null
                cachedMatrixBinding = null
                cachedBottomBinding = null
                val inflater = LayoutInflater.from(contentContainer.context)
                when (kind) {
                    VIEW_CIRCLE -> {
                        val b = ItemCpModuleCircleBinding.inflate(inflater, contentContainer, true)
                        cachedCircleBinding = b
                    }
                    VIEW_MEDIA -> {
                        val b = ItemCpModuleMediaBinding.inflate(inflater, contentContainer, true)
                        cachedMediaBinding = b
                    }
                    VIEW_SLIDER -> {
                        val b = ItemCpModuleSliderBinding.inflate(inflater, contentContainer, true)
                        cachedSliderBinding = b
                    }
                    VIEW_MATRIX -> {
                        val b = ItemCpModuleMatrixBinding.inflate(inflater, contentContainer, true)
                        val lm = GridLayoutManager(contentContainer.context, 4)
                        val adapter = ControlTilesAdapter(
                            onTileClick = {},
                            onTileLongClick = {},
                            onRemoveTileClick = { tileType -> callbacks.onRemoveMatrixTile(tileType) }
                        )
                        b.moduleMatrixRecycler.layoutManager = lm
                        b.moduleMatrixRecycler.adapter = adapter
                        cachedMatrixBinding = b
                        cachedMatrixLm = lm
                        cachedMatrixAdapter = adapter
                    }
                    VIEW_BOTTOM_BAR -> {
                        val b = ItemCpModuleBottomBarBinding.inflate(inflater, contentContainer, true)
                        cachedBottomBinding = b
                    }
                    else -> {
                        val b = ItemCpModulePillBinding.inflate(inflater, contentContainer, true)
                        cachedPillBinding = b
                    }
                }
                cachedContentKind = kind
            }

            // Force every inner module root & surface frame to fill 100% of its grid cell in Edit Mode
            contentContainer.setPadding(0, 0, 0, 0)
            for (i in 0 until contentContainer.childCount) {
                val child = contentContainer.getChildAt(i)
                child.layoutParams = (child.layoutParams ?: FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )).apply {
                    width = ViewGroup.LayoutParams.MATCH_PARENT
                    height = ViewGroup.LayoutParams.MATCH_PARENT
                }
                child.findViewById<ViewGroup>(R.id.moduleSurfaceFrame)?.let { surface ->
                    surface.layoutParams = (surface.layoutParams ?: FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )).apply {
                        width = ViewGroup.LayoutParams.MATCH_PARENT
                        height = ViewGroup.LayoutParams.MATCH_PARENT
                    }
                }
            }

            when (kind) {
                VIEW_CIRCLE -> cachedCircleBinding?.let { bindCircleContent(it, module, forEditMode = true) }
                VIEW_MEDIA -> cachedMediaBinding?.let { bindMediaContent(it, module, forEditMode = true) }
                VIEW_SLIDER -> cachedSliderBinding?.let { bindSliderContent(it, module, forEditMode = true) }
                VIEW_MATRIX -> cachedMatrixBinding?.let { b ->
                    bindMatrixContent(b, cachedMatrixAdapter!!, cachedMatrixLm!!, module, forEditMode = true)
                }
                VIEW_BOTTOM_BAR -> cachedBottomBinding?.let { bindBottomBarContent(it, module, forEditMode = true) }
                else -> cachedPillBinding?.let { bindPillContent(it, module, forEditMode = true) }
            }
        }

        private fun bindSliderRotateButton(module: ControlPanelModuleConfig) {
            val existing = editTileRoot.findViewById<View>(R.id.btnSliderRotate)
            if (!module.supportsOrientationToggle()) {
                // Strictly forbidden on any tile other than Brightness & Volume sliders
                if (existing != null) {
                    editTileRoot.removeView(existing)
                }
                return
            }

            val ctx = editTileRoot.context
            val density = ctx.resources.displayMetrics.density
            val btnSizePx = (24f * density).roundToInt()

            val btn = (existing as? ImageButton) ?: ImageButton(ctx).apply {
                id = R.id.btnSliderRotate
                setImageResource(R.drawable.ic_rotate_slider)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                val padPx = (4.5f * density).roundToInt()
                setPadding(padPx, padPx, padPx, padPx)
                background = LiquidGlassSurfaceHelper.createEditRotateBadgeDrawable(ctx)
                elevation = 16f * density
                translationZ = 6f * density
                isClickable = true
                isFocusable = true
                editTileRoot.addView(this)
            }

            // Place beside top-left (-) remove badge so both sit cleanly on the rim without overlap
            btn.layoutParams = (btn.layoutParams as? FrameLayout.LayoutParams ?: FrameLayout.LayoutParams(
                btnSizePx,
                btnSizePx
            )).apply {
                width = btnSizePx
                height = btnSizePx
                gravity = Gravity.TOP or Gravity.START
                marginStart = (24f * density).roundToInt()
                topMargin = ctx.resources.getDimensionPixelSize(R.dimen.edit_remove_badge_overhang)
                bottomMargin = 0
            }

            btn.contentDescription = ctx.getString(R.string.cp_rotate_slider_cd)
            btn.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                callbacks.onSliderOrientationSelected(module.type, !module.isSliderPortrait())
            }
        }
    }

    inner class EditEmptySlotViewHolder(private val emptySlotView: FrameLayout) :
        RecyclerView.ViewHolder(emptySlotView) {

        fun bind(cell: ControlGridCell.EmptySlotCell) {
            emptySlotView.isClickable = true
            emptySlotView.isFocusable = true
            emptySlotView.isActivated = false
            emptySlotView.scaleX = 1f
            emptySlotView.scaleY = 1f

            emptySlotView.setOnClickListener {
                emptySlotView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                callbacks.onEmptySlotClick(cell.row, cell.col)
            }

            emptySlotView.setOnDragListener { v, event ->
                val draggedType = event.localState as? ControlModuleType ?: return@setOnDragListener false
                when (event.action) {
                    DragEvent.ACTION_DRAG_STARTED -> isEditMode && v.tag == "edit_empty_slot"
                    DragEvent.ACTION_DRAG_ENTERED,
                    DragEvent.ACTION_DRAG_LOCATION -> {
                        if (!v.isActivated) {
                            v.isActivated = true
                            v.animate().scaleX(1.04f).scaleY(1.04f).setDuration(90L).start()
                        }
                        true
                    }
                    DragEvent.ACTION_DRAG_EXITED -> {
                        v.isActivated = false
                        v.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                        true
                    }
                    DragEvent.ACTION_DROP -> {
                        v.isActivated = false
                        v.animate().cancel()
                        v.scaleX = 1f
                        v.scaleY = 1f
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        callbacks.onDropModuleOnEmptySlot(draggedType, cell.row, cell.col)
                        true
                    }
                    DragEvent.ACTION_DRAG_ENDED -> {
                        v.isActivated = false
                        v.animate().cancel()
                        v.scaleX = 1f
                        v.scaleY = 1f
                        true
                    }
                    else -> false
                }
            }
        }
    }

    // ---- Normal Mode ViewHolders ----

    inner class PillViewHolder(private val binding: ItemCpModulePillBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(module: ControlPanelModuleConfig) {
            bindRemoveBadge(binding.btnModuleRemove, module.type)
            binding.moduleResizeHandle.visibility = View.GONE
            bindPillContent(binding, module, forEditMode = false)
        }
    }

    inner class CircleViewHolder(private val binding: ItemCpModuleCircleBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(module: ControlPanelModuleConfig) {
            bindRemoveBadge(binding.btnModuleRemove, module.type)
            binding.moduleResizeHandle.visibility = View.GONE
            bindCircleContent(binding, module, forEditMode = false)
        }
    }

    inner class MediaViewHolder(private val binding: ItemCpModuleMediaBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(module: ControlPanelModuleConfig) {
            bindRemoveBadge(binding.btnModuleRemove, module.type)
            binding.moduleResizeHandle.visibility = View.GONE
            bindMediaContent(binding, module, forEditMode = false)
        }
    }

    inner class SliderViewHolder(private val binding: ItemCpModuleSliderBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(module: ControlPanelModuleConfig) {
            bindRemoveBadge(binding.btnModuleRemove, module.type)
            binding.moduleResizeHandle.visibility = View.GONE
            bindSliderContent(binding, module, forEditMode = false)
        }
    }

    inner class MatrixViewHolder(private val binding: ItemCpModuleMatrixBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private val tilesAdapter = ControlTilesAdapter(
            onTileClick = { tileType ->
                if (!isEditMode) callbacks.onMatrixTileClick(tileType)
            },
            onTileLongClick = { tileType ->
                if (!isEditMode) callbacks.onMatrixTileLongClick(tileType)
            }
        )
        private val matrixLayoutManager = GridLayoutManager(binding.root.context, 4)

        init {
            binding.moduleMatrixRecycler.layoutManager = matrixLayoutManager
            binding.moduleMatrixRecycler.adapter = tilesAdapter
        }

        fun bind(module: ControlPanelModuleConfig) {
            bindRemoveBadge(binding.btnModuleRemove, module.type)
            binding.moduleResizeHandle.visibility = View.GONE
            bindMatrixContent(binding, tilesAdapter, matrixLayoutManager, module, forEditMode = false)
        }
    }

    inner class BottomBarViewHolder(private val binding: ItemCpModuleBottomBarBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(module: ControlPanelModuleConfig) {
            bindRemoveBadge(binding.btnModuleRemove, module.type)
            binding.moduleResizeHandle.visibility = View.GONE
            bindBottomBarContent(binding, module, forEditMode = false)
        }
    }
}
