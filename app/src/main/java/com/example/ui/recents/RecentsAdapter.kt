package com.example.ui.recents

import android.app.ActivityManager
import android.content.Context
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.databinding.ItemRecentAppCardBinding
import com.example.model.AppItem
import com.example.model.GlassThemeConfig
import com.example.model.RecentAppEntry
import com.example.model.RecentsConfig
import com.example.model.RecentsLayoutMode
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import kotlin.math.roundToInt

class RecentsAdapter(
    private val context: Context,
    private val onCardClicked: (entry: RecentAppEntry, position: Int, cardView: View) -> Unit
) : RecyclerView.Adapter<RecentsAdapter.RecentViewHolder>() {

    private var entries: List<RecentAppEntry> = emptyList()
    private var appLookup: Map<String, AppItem> = emptyMap()
    private var recentsConfig = RecentsConfig()
    private var themeConfig = GlassThemeConfig()
    private var viewportWidthPx = 0
    private var viewportHeightPx = 0

    // Safe low-RAM / pre-API 31 guard cached once for mid-range 4GB RAM devices
    private val allowHardwareBlur: Boolean = run {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            false
        } else {
            try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                am?.isLowRamDevice != true
            } catch (_: Throwable) {
                true
            }
        }
    }

    // Pre-allocated quantized RenderEffect palette (0..7) so scrolling never allocates per frame
    private val depthBlurEffects: Array<RenderEffect?> = if (
        allowHardwareBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        val density = context.resources.displayMetrics.density.coerceIn(1f, 3f)
        Array(BLUR_STEPS) { step ->
            if (step == 0) {
                null
            } else {
                val radiusPx = (step * 1.95f * density).coerceIn(2f, 28f)
                try {
                    RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
                } catch (_: Throwable) {
                    null
                }
            }
        }
    } else {
        arrayOfNulls(BLUR_STEPS)
    }

    private val privacyBlurEffect: RenderEffect? = if (
        allowHardwareBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        try {
            RenderEffect.createBlurEffect(26f, 26f, Shader.TileMode.CLAMP)
        } catch (_: Throwable) {
            null
        }
    } else {
        null
    }

    fun submitData(
        newEntries: List<RecentAppEntry>,
        appsByPackage: Map<String, AppItem>,
        config: RecentsConfig,
        theme: GlassThemeConfig
    ) {
        entries = newEntries
        appLookup = appsByPackage
        recentsConfig = config
        themeConfig = theme
        notifyDataSetChanged()
    }

    fun updateViewportSize(widthPx: Int, heightPx: Int) {
        if (widthPx > 0 && heightPx > 0 && (widthPx != viewportWidthPx || heightPx != viewportHeightPx)) {
            viewportWidthPx = widthPx
            viewportHeightPx = heightPx
            notifyDataSetChanged()
        }
    }

    fun getItemAt(position: Int): RecentAppEntry? = entries.getOrNull(position)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecentViewHolder {
        val binding = ItemRecentAppCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return RecentViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RecentViewHolder, position: Int) {
        holder.bind(entries[position], position)
    }

    override fun onViewRecycled(holder: RecentViewHolder) {
        super.onViewRecycled(holder)
        holder.releaseTransientBitmap()
    }

    override fun getItemCount(): Int = entries.size

    private fun resolveCleanAppLabel(appItem: AppItem?, entry: RecentAppEntry): String {
        val candidate = appItem?.label?.takeIf { it.isNotBlank() } ?: entry.label
        if (candidate.isNotBlank() && !looksLikePackageName(candidate)) {
            return candidate
        }
        return humanizePackageName(entry.packageName)
    }

    private fun looksLikePackageName(value: String): Boolean {
        return !value.contains(' ') && (
            value.startsWith("com.") ||
                value.startsWith("org.") ||
                value.startsWith("net.") ||
                value.startsWith("android.") ||
                value.count { it == '.' } >= 2
            )
    }

    private fun humanizePackageName(pkg: String): String {
        val lower = pkg.lowercase()
        val known = when {
            "messaging" in lower || "mms" in lower || "sms" in lower -> "Messages"
            "deskclock" in lower || "clock" in lower -> "Clock"
            "dialer" in lower || "telecom" in lower -> "Phone"
            "contacts" in lower -> "Contacts"
            "chrome" in lower -> "Chrome"
            "youtube" in lower -> "YouTube"
            "vending" in lower -> "Play Store"
            "photos" in lower -> "Photos"
            "camera" in lower -> "Camera"
            "calculator" in lower -> "Calculator"
            "settings" in lower -> "Settings"
            "maps" in lower -> "Maps"
            "gm" == lower.substringAfterLast('.') || "gmail" in lower -> "Gmail"
            "keep" in lower -> "Notes"
            "calendar" in lower -> "Calendar"
            "documentsui" in lower -> "Files"
            "gemini" in lower || "bard" in lower -> "Gemini"
            "chatgpt" in lower || "openai" in lower -> "ChatGPT"
            "telegram" in lower -> "Telegram"
            "whatsapp" in lower -> "WhatsApp"
            "instagram" in lower -> "Instagram"
            "facebook" in lower -> "Facebook"
            else -> null
        }
        if (known != null) return known
        val last = pkg.substringAfterLast('.').replace('_', ' ').replace('-', ' ').trim()
        return if (last.isBlank()) "App" else last.replaceFirstChar { it.uppercase() }
    }

    inner class RecentViewHolder(
        private val binding: ItemRecentAppCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private val cornerRadiusPx = 26f * binding.root.resources.displayMetrics.density
        private val headerClipRect = Rect()
        private var lastBlurLevel = -1
        private var isPrivacyBlurred = false

        init {
            binding.recentCardSurface.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                }
            }
            binding.recentCardSurface.clipToOutline = true
            LiquidGlassTouchHelper.attachPressEffect(
                binding.recentCardSurface,
                cornerRadiusDp = 26f,
                pressedScale = 0.97f
            )
        }

        /**
         * Zero-allocation GPU update driven continuously by scrollProgress / dragOffset.
         * Enforces exact 2-focus blur-to-sharp depth transitions on API 31+ (non-low-RAM)
         * and lightweight frosted depth + scrim modulation on API < 31 / low-RAM devices.
         */
        fun updateVisualDepth(
            scrimAlpha: Float,
            rimAlpha: Float,
            innerParallaxPx: Float,
            depthBlurFactor: Float,
            headerAlpha: Float,
            badgeAlpha: Float
        ) {
            binding.recentCardDepthScrim.alpha = scrimAlpha
            binding.recentCardRimBorder.alpha = rimAlpha
            binding.recentCardPreviewLayer.translationX = innerParallaxPx
            binding.recentCardHeader.alpha = headerAlpha
            binding.recentCardModeBadge.alpha = badgeAlpha

            if (isPrivacyBlurred) {
                binding.recentCardDepthFrost.alpha = 0f
                return
            }

            val clampedBlur = depthBlurFactor.coerceIn(0f, 1f)
            if (allowHardwareBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val level = (clampedBlur * (BLUR_STEPS - 1)).roundToInt().coerceIn(0, BLUR_STEPS - 1)
                if (level != lastBlurLevel) {
                    lastBlurLevel = level
                    try {
                        binding.recentCardPreviewLayer.setRenderEffect(depthBlurEffects[level])
                    } catch (_: Throwable) {
                    }
                }
                binding.recentCardDepthFrost.alpha = 0f
            } else {
                // Smooth pre-API 31 / low-RAM frosted depth fallback (zero RenderEffect cost)
                binding.recentCardDepthFrost.alpha = clampedBlur * 0.72f
            }
        }

        /**
         * Dynamically clips the header's right edge at the next overlapping card's left border
         * so two headers (e.g. Messages / Clock) can never collide or bleed across each other.
         */
        fun updateHeaderClipWidth(maxWidthPx: Int?) {
            val header = binding.recentCardHeader
            if (maxWidthPx == null) {
                if (header.clipBounds != null) {
                    header.clipBounds = null
                }
                return
            }
            val h = header.height.coerceAtLeast(1)
            val w = maxWidthPx.coerceAtLeast(0)
            headerClipRect.set(0, 0, w, h)
            header.clipBounds = headerClipRect
        }

        fun resetInteractiveState() {
            itemView.alpha = 1f
            itemView.translationY = 0f
            itemView.scaleX = 1f
            itemView.scaleY = 1f
            binding.recentCardPreviewLayer.translationX = 0f
            binding.recentCardHeader.alpha = 1f
            binding.recentCardHeader.clipBounds = null
            binding.recentCardDepthFrost.alpha = 0f
            if (!isPrivacyBlurred && allowHardwareBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                lastBlurLevel = 0
                try {
                    binding.recentCardPreviewLayer.setRenderEffect(null)
                } catch (_: Throwable) {
                }
            }
        }

        fun releaseTransientBitmap() {
            binding.recentCardSnapshotImage.setImageDrawable(null)
            binding.recentCardSnapshotImage.visibility = View.GONE
        }

        fun bind(entry: RecentAppEntry, position: Int) {
            val ctx = binding.root.context
            val metrics = ctx.resources.displayMetrics
            val density = metrics.density
            val hostW = viewportWidthPx.takeIf { it > 0 } ?: metrics.widthPixels
            val hostH = viewportHeightPx.takeIf { it > 0 } ?: (metrics.heightPixels * 0.68f).roundToInt()

            val rootLp = binding.recentCardRoot.layoutParams as? ViewGroup.MarginLayoutParams
                ?: RecyclerView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val surfaceLp = binding.recentCardSurface.layoutParams

            when (recentsConfig.layoutMode) {
                RecentsLayoutMode.VERTICALLY -> {
                    val colGap = (6f * density).roundToInt()
                    rootLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                    rootLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    rootLp.setMargins(colGap, (8f * density).roundToInt(), colGap, (10f * density).roundToInt())
                    surfaceLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                    surfaceLp.height = (hostH * 0.34f).roundToInt().coerceIn(
                        (180f * density).roundToInt(),
                        (268f * density).roundToInt()
                    )
                }
                RecentsLayoutMode.HORIZONTALLY -> {
                    val cardW = (hostW * 0.64f).roundToInt().coerceIn(
                        (210f * density).roundToInt(),
                        (340f * density).roundToInt()
                    )
                    val cardH = (hostH * 0.68f).roundToInt().coerceIn(
                        (272f * density).roundToInt(),
                        (490f * density).roundToInt()
                    )
                    val hMargin = (8f * density).roundToInt()
                    rootLp.width = cardW
                    rootLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    rootLp.setMargins(hMargin, (6f * density).roundToInt(), hMargin, (6f * density).roundToInt())
                    surfaceLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                    surfaceLp.height = cardH
                }
                RecentsLayoutMode.STACK -> {
                    val cardW = (hostW * 0.69f).roundToInt().coerceIn(
                        (232f * density).roundToInt(),
                        (364f * density).roundToInt()
                    )
                    val cardH = (hostH * 0.72f).roundToInt().coerceIn(
                        (304f * density).roundToInt(),
                        (536f * density).roundToInt()
                    )
                    val hMargin = (2f * density).roundToInt()
                    rootLp.width = cardW
                    rootLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    rootLp.setMargins(hMargin, (8f * density).roundToInt(), hMargin, (8f * density).roundToInt())
                    surfaceLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                    surfaceLp.height = cardH
                }
                RecentsLayoutMode.SLIDE -> {
                    val cardW = (hostW * 0.72f).roundToInt().coerceIn(
                        (236f * density).roundToInt(),
                        (372f * density).roundToInt()
                    )
                    val cardH = (hostH * 0.74f).roundToInt().coerceIn(
                        (310f * density).roundToInt(),
                        (548f * density).roundToInt()
                    )
                    val hMargin = (6f * density).roundToInt()
                    rootLp.width = cardW
                    rootLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    rootLp.setMargins(hMargin, (6f * density).roundToInt(), hMargin, (6f * density).roundToInt())
                    surfaceLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                    surfaceLp.height = cardH
                }
            }
            binding.recentCardRoot.layoutParams = rootLp
            binding.recentCardSurface.layoutParams = surfaceLp

            val appItem = appLookup[entry.packageName]
            val displayLabel = resolveCleanAppLabel(appItem, entry)
            val iconStyle = appItem?.styleOverride ?: themeConfig.globalIconStyle
            val tintOverride = appItem?.tintOverride
            val iconScale = appItem?.iconScale ?: 0.68f

            binding.recentCardAppLabel.text = displayLabel
            binding.recentCardHeader.clipBounds = null

            binding.recentCardAppIcon.bindIcon(
                key = "recents_hdr_${entry.packageName}",
                drawable = appItem?.icon,
                style = iconStyle,
                tintOverride = tintOverride,
                iconScale = iconScale,
                themeConfig = themeConfig
            )

            // Keep preview slightly oversized so inner ±6px parallax never exposes bare edges
            binding.recentCardPreviewLayer.scaleX = 1.045f
            binding.recentCardPreviewLayer.scaleY = 1.045f

            val isPrivacyBlocked = recentsConfig.isPackageBlurred(entry.packageName)
            val isWithinRealLimit = position < recentsConfig.realThumbnailLimit
            val snapshot = if (!isPrivacyBlocked && isWithinRealLimit && recentsConfig.previewMode != com.example.model.RecentsPreviewMode.ALL_BLURRED) {
                RecentsSnapshotStore.get(ctx, entry.packageName)
            } else {
                null
            }
            val showBlurCard = isPrivacyBlocked || snapshot == null

            if (snapshot != null && !isPrivacyBlocked) {
                // Real captured thumbnail (lazy-loaded from filesDir/recents_cache/)
                binding.recentCardSnapshotImage.setImageBitmap(snapshot)
                binding.recentCardSnapshotImage.visibility = View.VISIBLE
                binding.recentCardFallbackPreview.visibility = View.GONE
                binding.recentCardBlurOverlay.visibility = View.GONE
            } else {
                // Lightweight zero-bitmap color-coded Blur Card with prominent icon & title
                binding.recentCardSnapshotImage.setImageDrawable(null)
                binding.recentCardSnapshotImage.visibility = View.GONE
                binding.recentCardFallbackPreview.setImageDrawable(
                    RecentsBlurCardDrawable(
                        context = ctx,
                        packageName = entry.packageName,
                        appTitle = displayLabel
                    )
                )
                binding.recentCardFallbackPreview.visibility = View.VISIBLE
                binding.recentCardBlurOverlay.visibility = View.VISIBLE
                binding.recentCardBlurCenterIcon.bindIcon(
                    key = "recents_blur_${entry.packageName}",
                    drawable = appItem?.icon,
                    style = iconStyle,
                    tintOverride = tintOverride,
                    iconScale = 0.66f,
                    themeConfig = themeConfig
                )
                binding.recentCardBlurCenterTitle.text = displayLabel
                binding.recentCardBlurCenterStatus.setText(
                    if (isPrivacyBlocked || !recentsConfig.canCapturePackage(entry.packageName)) {
                        R.string.recents_blur_card_privacy
                    } else {
                        R.string.recents_blur_card_light
                    }
                )
            }

            // Compact mode pill (hidden on non-focused Stack cards via badgeAlpha)
            val modeLabel = when (entry.launchModeTag) {
                RecentAppEntry.MODE_POPUP -> ctx.getString(R.string.recents_badge_popup)
                RecentAppEntry.MODE_SPLIT -> ctx.getString(R.string.recents_badge_split)
                else -> ctx.getString(R.string.recents_badge_fullscreen)
            }
            binding.recentCardModeBadge.text = modeLabel
            binding.recentCardModeBadge.visibility =
                if (recentsConfig.layoutMode == RecentsLayoutMode.STACK && entry.launchModeTag == RecentAppEntry.MODE_FULLSCREEN) {
                    View.GONE
                } else {
                    View.VISIBLE
                }
            binding.recentCardModeBadge.background = GradientDrawable().apply {
                cornerRadius = 99f * density
                setColor(
                    when (entry.launchModeTag) {
                        RecentAppEntry.MODE_POPUP -> 0x4D2563EB
                        RecentAppEntry.MODE_SPLIT -> 0x4D0EA5E9
                        else -> 0x26FFFFFF
                    }
                )
                setStroke((1f * density).roundToInt().coerceAtLeast(1), 0x40FFFFFF)
            }

            binding.recentCardSurface.background = LiquidGlassSurfaceHelper.createDarkSmokyPopupCardDrawable(
                context = ctx,
                cornerRadiusDp = 26f
            )

            isPrivacyBlurred = showBlurCard
            lastBlurLevel = -1
            if (allowHardwareBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    binding.recentCardPreviewLayer.setRenderEffect(
                        if (isPrivacyBlocked && snapshot != null) privacyBlurEffect else null
                    )
                    if (!isPrivacyBlurred) lastBlurLevel = 0
                } catch (_: Throwable) {
                }
            }

            updateVisualDepth(
                scrimAlpha = 0f,
                rimAlpha = 1f,
                innerParallaxPx = 0f,
                depthBlurFactor = 0f,
                headerAlpha = 1f,
                badgeAlpha = if (recentsConfig.layoutMode == RecentsLayoutMode.STACK) 0f else 1f
            )

            val clickListener = View.OnClickListener {
                val pos = bindingAdapterPosition
                onCardClicked(entry, pos, binding.root)
            }
            binding.recentCardSurface.setOnClickListener(clickListener)
            binding.recentCardRoot.setOnClickListener(clickListener)
        }
    }

    companion object {
        private const val BLUR_STEPS = 8
    }
}
