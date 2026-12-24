package com.example.ui.notifications

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.example.databinding.ItemNotificationGlassCardBinding
import com.example.model.GlassNotificationItem
import com.example.model.GlassThemeConfig
import com.example.model.NotificationTimeFormatter
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper

class NotificationCardsAdapter(
    private val onItemClick: (GlassNotificationItem) -> Unit,
    private val onDismissClick: (GlassNotificationItem) -> Unit = {}
) : RecyclerView.Adapter<NotificationCardsAdapter.NotifViewHolder>() {

    private var items: List<GlassNotificationItem> = emptyList()
    private var themeConfig: GlassThemeConfig = GlassThemeConfig()

    fun submitItems(newItems: List<GlassNotificationItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun getItemAt(position: Int): GlassNotificationItem? = items.getOrNull(position)

    fun getCurrentItems(): List<GlassNotificationItem> = items

    fun updateThemeConfig(config: GlassThemeConfig) {
        themeConfig = config
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NotifViewHolder {
        val binding = ItemNotificationGlassCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return NotifViewHolder(binding)
    }

    override fun onBindViewHolder(holder: NotifViewHolder, position: Int) {
        holder.bind(items[position], themeConfig)
    }

    override fun getItemCount(): Int = items.size

    inner class NotifViewHolder(
        private val binding: ItemNotificationGlassCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: GlassNotificationItem, theme: GlassThemeConfig) {
            val ctx = binding.root.context
            val density = ctx.resources.displayMetrics.density

            binding.notifMainCard.background =
                LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(
                    context = ctx,
                    config = theme,
                    cornerRadiusDp = 24f,
                    isActive = false
                )

            if (item.badgeCount > 1) {
                binding.notifStackedBackLayer.visibility = View.VISIBLE
                binding.notifStackedBackLayer.background = GradientDrawable().apply {
                    cornerRadius = 22f * density
                    setColor(0x52111827)
                    setStroke((1f * density).toInt().coerceAtLeast(1), 0x45FFFFFF)
                }
            } else {
                binding.notifStackedBackLayer.visibility = View.GONE
            }

            binding.notifIconShell.background = GradientDrawable().apply {
                cornerRadius = 12f * density
                setColor(ColorUtils.setAlphaComponent(item.accentColor, if (item.isLiveSystemNotification) 36 else 186))
                setStroke((1f * density).toInt().coerceAtLeast(1), 0x66FFFFFF)
            }

            if (item.iconDrawable != null) {
                binding.notifAppIcon.setImageDrawable(item.iconDrawable)
                if (item.isLiveSystemNotification) {
                    binding.notifAppIcon.imageTintList = null
                } else {
                    binding.notifAppIcon.imageTintList = ColorStateList.valueOf(Color.WHITE)
                }
            } else {
                binding.notifAppIcon.setImageDrawable(null)
            }

            if (item.badgeCount > 1) {
                binding.notifBadgeCount.visibility = View.VISIBLE
                binding.notifBadgeCount.text = item.badgeCount.toString()
                binding.notifBadgeCount.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 99f * density
                    setColor(0xF5FFFFFF.toInt())
                }
            } else {
                binding.notifBadgeCount.visibility = View.GONE
            }

            binding.notifAppName.text = item.appName
            binding.notifSummary.text = item.summary
            binding.notifTimeText.text = NotificationTimeFormatter.formatRelative(item.timestampMs)

            binding.btnNotifDismiss.visibility = if (item.isDismissible) View.VISIBLE else View.GONE
            binding.btnNotifDismiss.setOnClickListener {
                onDismissClick(item)
            }

            LiquidGlassTouchHelper.attachPressEffect(
                binding.notifMainCard,
                cornerRadiusDp = 24f,
                pressedScale = 0.98f
            )
            binding.notifMainCard.setOnClickListener {
                onItemClick(item)
            }
        }
    }
}
