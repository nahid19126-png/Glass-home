package com.example.ui.lockscreen

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.setMargins
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.model.LockScreenCollectionPreset
import com.example.ui.glass.WallpaperRenderer

class LockCollectionCarouselAdapter(
    private val onSelectPreset: (LockScreenCollectionPreset) -> Unit
) : RecyclerView.Adapter<LockCollectionCarouselAdapter.CardHolder>() {

    private var items: List<LockScreenCollectionPreset> = emptyList()
    private var activeId: String = ""
    private var currentTime: String = "14:05"
    private var currentDate: String = "Fri, 11 Sep"

    fun submitList(
        presets: List<LockScreenCollectionPreset>,
        selectedId: String,
        timeText: String,
        dateText: String
    ) {
        items = presets
        activeId = selectedId
        currentTime = timeText
        currentDate = dateText
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardHolder {
        val density = parent.resources.displayMetrics.density
        val cardWidth = (212 * density).toInt()
        val cardHeight = (404 * density).toInt()

        val root = FrameLayout(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(cardWidth, cardHeight).apply {
                setMargins((10 * density).toInt())
            }
            clipToOutline = true
        }

        val wallpaperBg = ImageView(parent.context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        root.addView(wallpaperBg)

        val contentCol = LinearLayout(parent.context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(
                (12 * density).toInt(),
                (24 * density).toInt(),
                (12 * density).toInt(),
                (14 * density).toInt()
            )
        }

        val dateLabel = TextView(parent.context).apply {
            textSize = 11f
            setTextColor(0xF0FFFFFF.toInt())
        }
        contentCol.addView(dateLabel)

        val miniClock = GlassmorphicDepthClockView(parent.context).apply {
            layoutParams = LinearLayout.LayoutParams(
                (164 * density).toInt(),
                (82 * density).toInt()
            ).apply {
                topMargin = (4 * density).toInt()
            }
        }
        contentCol.addView(miniClock)

        val spacer = android.widget.Space(parent.context).apply {
            layoutParams = LinearLayout.LayoutParams(1, 0, 1f)
        }
        contentCol.addView(spacer)

        val titlePill = TextView(parent.context).apply {
            textSize = 11.5f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setPadding(
                (12 * density).toInt(),
                (5 * density).toInt(),
                (12 * density).toInt(),
                (5 * density).toInt()
            )
        }
        contentCol.addView(titlePill)

        root.addView(contentCol)
        return CardHolder(root, wallpaperBg, dateLabel, miniClock, titlePill)
    }

    override fun onBindViewHolder(holder: CardHolder, position: Int) {
        val item = items[position]
        val density = holder.itemView.resources.displayMetrics.density
        val isSelected = item.id == activeId

        holder.wallpaperBg.setImageBitmap(
            WallpaperRenderer.generatePresetBitmap(item.wallpaperPreset, 200, 380)
        )
        holder.dateLabel.text = currentDate
        holder.miniClock.setTimeText(currentTime)
        holder.miniClock.setClockAppearance(
            font = item.clockFont,
            style = item.clockStyle,
            color = item.clockColor,
            opacity = item.clockOpacity
        )
        holder.miniClock.scaleX = item.clockScale.coerceIn(0.60f, 1.08f)
        holder.miniClock.scaleY = item.clockScale.coerceIn(0.60f, 1.08f)
        holder.titlePill.text = item.name

        holder.titlePill.background = GradientDrawable().apply {
            cornerRadius = 999f
            setColor(if (isSelected) 0xCC2563EB.toInt() else 0x880F172A.toInt())
            setStroke((1f * density).toInt().coerceAtLeast(1), 0x88FFFFFF.toInt())
        }

        holder.itemView.background = GradientDrawable().apply {
            cornerRadius = 26f * density
            setStroke(
                ((if (isSelected) 3f else 1.5f) * density).toInt().coerceAtLeast(1),
                if (isSelected) 0xFF60A5FA.toInt() else 0x55FFFFFF
            )
        }
        holder.itemView.scaleX = if (isSelected) 1.0f else 0.94f
        holder.itemView.scaleY = if (isSelected) 1.0f else 0.94f
        holder.itemView.setOnClickListener {
            onSelectPreset(item)
        }
    }

    class CardHolder(
        root: FrameLayout,
        val wallpaperBg: ImageView,
        val dateLabel: TextView,
        val miniClock: GlassmorphicDepthClockView,
        val titlePill: TextView
    ) : RecyclerView.ViewHolder(root)
}
