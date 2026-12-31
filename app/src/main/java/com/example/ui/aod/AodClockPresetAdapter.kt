package com.example.ui.aod

import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.databinding.ItemAodClockPresetBinding
import com.example.model.AodClockPreset

class AodClockPresetAdapter(
    private val presets: List<AodClockPreset>,
    initialSelectedId: String,
    private val subInfoText: String,
    private val onSelect: (AodClockPreset) -> Unit
) : RecyclerView.Adapter<AodClockPresetAdapter.PresetViewHolder>() {

    var selectedPresetId: String = initialSelectedId
        private set

    fun selectPreset(presetId: String) {
        if (selectedPresetId == presetId) return
        val oldIndex = presets.indexOfFirst { it.id == selectedPresetId }
        selectedPresetId = presetId
        val newIndex = presets.indexOfFirst { it.id == presetId }
        if (oldIndex >= 0) notifyItemChanged(oldIndex)
        if (newIndex >= 0) notifyItemChanged(newIndex)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PresetViewHolder {
        val binding = ItemAodClockPresetBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return PresetViewHolder(binding)
    }

    override fun onBindViewHolder(holder: PresetViewHolder, position: Int) {
        holder.bind(presets[position])
    }

    override fun getItemCount(): Int = presets.size

    inner class PresetViewHolder(
        private val binding: ItemAodClockPresetBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(preset: AodClockPreset) {
            val isSelected = preset.id == selectedPresetId
            binding.aodPresetCardRoot.setBackgroundResource(
                if (isSelected) R.drawable.bg_aod_card_selected else R.drawable.bg_aod_card_normal
            )
            binding.aodPresetCardRoot.contentDescription = preset.label
            binding.aodPresetClockView.setCompactCardMode(true)
            binding.aodPresetClockView.setPreset(preset)
            binding.aodPresetClockView.setCurrentTime(DateFormat.is24HourFormat(binding.root.context))
            binding.aodPresetClockView.setSubInfo(subInfoText, showCloud = true)
            binding.aodPresetCardRoot.setOnClickListener {
                selectPreset(preset.id)
                onSelect(preset)
            }
        }
    }
}
