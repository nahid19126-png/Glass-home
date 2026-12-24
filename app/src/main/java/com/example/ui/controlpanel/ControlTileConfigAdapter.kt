package com.example.ui.controlpanel

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.databinding.ItemControlTileConfigBinding
import com.example.model.ControlTileConfig
import com.example.ui.glass.LiquidGlassSurfaceHelper
import java.util.Collections

class ControlTileConfigAdapter(
    initialItems: List<ControlTileConfig>,
    private val onStartDrag: (RecyclerView.ViewHolder) -> Unit,
    private val onItemsChanged: (List<ControlTileConfig>) -> Unit
) : RecyclerView.Adapter<ControlTileConfigAdapter.ConfigViewHolder>() {

    private val items = initialItems.toMutableList()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ConfigViewHolder {
        val binding = ItemControlTileConfigBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ConfigViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ConfigViewHolder, position: Int) {
        holder.bind(items[position], position)
    }

    override fun getItemCount(): Int = items.size

    fun moveItem(fromPosition: Int, toPosition: Int) {
        if (fromPosition !in items.indices || toPosition !in items.indices) return
        Collections.swap(items, fromPosition, toPosition)
        notifyItemMoved(fromPosition, toPosition)
        notifyItemChanged(fromPosition)
        notifyItemChanged(toPosition)
        onItemsChanged(items.toList())
    }

    inner class ConfigViewHolder(
        private val binding: ItemControlTileConfigBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        @SuppressLint("ClickableViewAccessibility")
        fun bind(item: ControlTileConfig, position: Int) {
            binding.tileConfigIcon.setImageResource(item.type.iconRes)
            binding.tileConfigTitle.setText(item.type.labelRes)

            binding.switchTileEnabled.setOnCheckedChangeListener(null)
            binding.switchTileEnabled.isChecked = item.enabled
            LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchTileEnabled)
            binding.switchTileEnabled.setOnCheckedChangeListener { _, isChecked ->
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    items[pos] = items[pos].copy(enabled = isChecked)
                    onItemsChanged(items.toList())
                }
            }

            binding.btnMoveUp.alpha = if (position > 0) 1f else 0.3f
            binding.btnMoveUp.isEnabled = position > 0
            binding.btnMoveUp.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos > 0) moveItem(pos, pos - 1)
            }

            binding.btnMoveDown.alpha = if (position < items.lastIndex) 1f else 0.3f
            binding.btnMoveDown.isEnabled = position < items.lastIndex
            binding.btnMoveDown.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos in 0 until items.lastIndex) moveItem(pos, pos + 1)
            }

            binding.dragHandle.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    onStartDrag(this)
                }
                false
            }
        }
    }
}
