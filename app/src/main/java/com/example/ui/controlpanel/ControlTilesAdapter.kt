package com.example.ui.controlpanel

import android.graphics.Color
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.databinding.ItemControlTileBinding
import com.example.model.ControlTileRuntimeState
import com.example.model.ControlTileType
import com.example.model.GlassThemeConfig
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import kotlin.math.roundToInt

class ControlTilesAdapter(
    private val onTileClick: (ControlTileType) -> Unit,
    private val onTileLongClick: (ControlTileType) -> Unit = {},
    private val onRemoveTileClick: (ControlTileType) -> Unit = {}
) : ListAdapter<ControlTileRuntimeState, ControlTilesAdapter.TileViewHolder>(DiffCallback) {

    private var themeConfig: GlassThemeConfig = GlassThemeConfig()
    private var compactMode: Boolean = false
    private var miniMode: Boolean = false
    private var editMode: Boolean = false

    fun updateThemeConfig(config: GlassThemeConfig) {
        themeConfig = config
        notifyDataSetChanged()
    }

    fun setEditMode(edit: Boolean) {
        if (editMode != edit) {
            editMode = edit
            notifyDataSetChanged()
        }
    }

    fun setCompactDensity(compact: Boolean, mini: Boolean = false) {
        if (compactMode != compact || miniMode != mini) {
            compactMode = compact
            miniMode = mini
            notifyDataSetChanged()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TileViewHolder {
        val binding = ItemControlTileBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TileViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TileViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class TileViewHolder(
        private val binding: ItemControlTileBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(state: ControlTileRuntimeState) {
            val ctx = binding.root.context
            val density = ctx.resources.displayMetrics.density
            val type = state.config.type

            val circleDp = when {
                miniMode -> 32f
                compactMode -> 38f
                else -> 46f
            }
            val iconDp = when {
                miniMode -> 16f
                compactMode -> 18f
                else -> 21f
            }
            val minHeightDp = when {
                miniMode -> 46f
                compactMode -> 54f
                else -> 62f
            }
            val vertPadDp = when {
                miniMode -> 1f
                compactMode -> 2f
                else -> 4f
            }

            binding.root.minimumHeight = (minHeightDp * density).toInt()
            val horizPad = (2f * density).toInt()
            val vertPad = (vertPadDp * density).toInt()
            binding.root.setPadding(horizPad, vertPad, horizPad, vertPad)

            binding.tileIconCircle.layoutParams = (binding.tileIconCircle.layoutParams as ViewGroup.MarginLayoutParams).apply {
                val sizePx = (circleDp * density).toInt()
                width = sizePx
                height = sizePx
                if (editMode) {
                    val sideMargin = (4f * density).roundToInt()
                    marginStart = sideMargin
                    marginEnd = sideMargin
                    topMargin = (3f * density).roundToInt()
                } else {
                    marginStart = 0
                    marginEnd = 0
                    topMargin = 0
                }
            }
            binding.tileIconImage.layoutParams = binding.tileIconImage.layoutParams.apply {
                val iconPx = (iconDp * density).toInt()
                width = iconPx
                height = iconPx
            }
            (binding.tileLabelText.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.topMargin = ((if (miniMode) 1.5f else 3f) * density).toInt()
                binding.tileLabelText.layoutParams = lp
            }
            binding.tileLabelText.textSize = when {
                miniMode -> 9.5f
                compactMode -> 10f
                else -> 10.5f
            }

            val activeColor = when (type) {
                ControlTileType.BATTERY,
                ControlTileType.BATTERY_SAVER,
                ControlTileType.QUICK_MOBILE_DATA -> 0xFF10B981.toInt()
                ControlTileType.QUICK_FLASHLIGHT,
                ControlTileType.QUICK_AIRPLANE -> 0xFFF59E0B.toInt()
                ControlTileType.QUICK_LOCATION -> 0xFF38BDF8.toInt()
                ControlTileType.QUICK_HOTSPOT -> 0xFF0EA5E9.toInt()
                ControlTileType.CAMERA -> 0xFF0EA5E9.toInt()
                ControlTileType.SOUND_PANEL -> 0xFF8B5CF6.toInt()
                else -> 0xFF2563EB.toInt()
            }

            binding.tileIconCircle.background = LiquidGlassSurfaceHelper.createDarkSmokyCircleDrawable(
                context = ctx,
                config = themeConfig,
                isActive = state.isActive,
                activeColor = activeColor
            )

            binding.tileIconImage.setImageDrawable(ContextCompat.getDrawable(ctx, type.iconRes))
            binding.tileIconImage.setColorFilter(
                if (state.isActive) 0xFF0F172A.toInt() else Color.WHITE
            )

            val label = state.subtitle?.takeIf { it.isNotBlank() } ?: ctx.getString(type.labelRes)
            binding.tileLabelText.text = label
            binding.root.contentDescription = ctx.getString(type.labelRes)

            if (editMode) {
                binding.btnTileRemove.visibility = View.VISIBLE
                binding.btnTileRemove.setImageDrawable(LiquidGlassSurfaceHelper.createRemoveBadgeDrawable(ctx))
                val badgePx = ((if (miniMode) 15f else 18f) * density).roundToInt()
                binding.btnTileRemove.layoutParams = binding.btnTileRemove.layoutParams.apply {
                    width = badgePx
                    height = badgePx
                }
                binding.btnTileRemove.bringToFront()
                binding.btnTileRemove.setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onRemoveTileClick(type)
                }

                LiquidGlassTouchHelper.attachTapAndHoldEffect(binding.tileIconCircle, isCircle = true, enabled = false)
                LiquidGlassTouchHelper.attachTapAndHoldEffect(binding.root, enabled = false)
                binding.tileIconCircle.isClickable = false
                binding.tileIconCircle.isFocusable = false
                binding.root.isClickable = false
                binding.root.isFocusable = false
            } else {
                binding.btnTileRemove.visibility = View.GONE
                binding.btnTileRemove.setOnClickListener(null)
                binding.tileIconCircle.isClickable = true
                binding.tileIconCircle.isFocusable = true
                binding.root.isClickable = true
                binding.root.isFocusable = true

                LiquidGlassTouchHelper.attachTapAndHoldEffect(
                    view = binding.tileIconCircle,
                    isCircle = true,
                    pressedScale = 0.94f,
                    holdDurationMs = 450L,
                    enabled = true,
                    onTap = { onTileClick(type) },
                    onHold = { onTileLongClick(type) }
                )
                LiquidGlassTouchHelper.attachTapAndHoldEffect(
                    view = binding.root,
                    cornerRadiusDp = 16f,
                    pressedScale = 0.96f,
                    holdDurationMs = 450L,
                    enabled = true,
                    onTap = { onTileClick(type) },
                    onHold = { onTileLongClick(type) }
                )
            }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<ControlTileRuntimeState>() {
        override fun areItemsTheSame(
            oldItem: ControlTileRuntimeState,
            newItem: ControlTileRuntimeState
        ): Boolean = oldItem.config.type == newItem.config.type

        override fun areContentsTheSame(
            oldItem: ControlTileRuntimeState,
            newItem: ControlTileRuntimeState
        ): Boolean = oldItem == newItem
    }
}
