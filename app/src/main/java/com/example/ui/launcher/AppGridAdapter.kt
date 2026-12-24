package com.example.ui.launcher

import android.app.ActivityManager
import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.data.AppShortcutCatalog
import com.example.databinding.ItemAppIconBinding
import com.example.databinding.ItemAppWidgetTileBinding
import com.example.model.AppItem
import com.example.model.AppShortcutOption
import com.example.model.AppWidgetSizePreset
import com.example.model.AppWidgetTileConfig
import com.example.model.GlassThemeConfig
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import kotlin.math.hypot
import kotlin.math.roundToInt

class AppGridAdapter(
    private val isDockMode: Boolean = false,
    private val allowEditRemove: Boolean = true,
    private val onAppClick: (AppItem, View) -> Unit,
    private val onAppLongClick: (AppItem, View) -> Unit,
    private val onEditRemoveClick: ((AppItem) -> Unit)? = null,
    private val onItemStartDrag: ((AppItem, View, MotionEvent) -> Unit)? = null,
    private val onAppWidgetShortcutClick: ((AppItem, AppShortcutOption, Int) -> Unit)? = null,
    private val onAppWidgetPlusClick: ((AppItem, Int, View) -> Unit)? = null,
    private val onAppWidgetResizeDrag: ((AppItem, AppWidgetSizePreset) -> Unit)? = null,
    private val deferLongClickUntilRelease: Boolean = false
) : ListAdapter<AppItem, RecyclerView.ViewHolder>(DiffCallback) {

    private var themeConfig: GlassThemeConfig = GlassThemeConfig()
    private var iconSizeDp: Int = 60
    private var showLabels: Boolean = true
    private var isEditMode: Boolean = false
    private var appWidgetConfigs: Map<String, AppWidgetTileConfig> = emptyMap()
    private var activeResizingPackage: String? = null
    private var spotlightLetter: Char? = null
    private var blurSupportedCache: Boolean? = null

    fun setSpotlightLetter(letter: Char?) {
        val normalized = letter?.uppercaseChar()
        if (spotlightLetter == normalized) return
        spotlightLetter = normalized
        notifyItemRangeChanged(0, itemCount, PAYLOAD_SPOTLIGHT)
    }

    fun getSpotlightLetter(): Char? = spotlightLetter

    fun getFirstIndexForLetter(letter: Char): Int {
        val target = letter.uppercaseChar()
        return currentList.indexOfFirst { it.label.trim().firstOrNull()?.uppercaseChar() == target }
    }

    private fun canUseHardwareBlur(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        blurSupportedCache?.let { return it }
        val isLowRam = try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.isLowRamDevice == true
        } catch (_: Exception) {
            false
        }
        val supported = !isLowRam
        blurSupportedCache = supported
        return supported
    }

    fun updateVisualConfig(
        themeConfig: GlassThemeConfig,
        iconSizeDp: Int,
        showLabels: Boolean
    ) {
        this.themeConfig = themeConfig
        this.iconSizeDp = iconSizeDp
        this.showLabels = showLabels
        notifyDataSetChanged()
    }

    fun setEditMode(enabled: Boolean) {
        if (isEditMode == enabled) return
        isEditMode = enabled
        notifyDataSetChanged()
    }

    fun isEditMode(): Boolean = isEditMode

    fun updateAppWidgetConfigs(
        configs: Map<String, AppWidgetTileConfig>,
        resizingPackage: String? = activeResizingPackage
    ) {
        this.appWidgetConfigs = configs
        this.activeResizingPackage = resizingPackage
        notifyDataSetChanged()
    }

    fun setActiveResizingPackage(packageName: String?) {
        if (activeResizingPackage == packageName) return
        activeResizingPackage = packageName
        notifyDataSetChanged()
    }

    fun getColumnSpanAt(position: Int, maxColumns: Int): Int {
        if (isDockMode || position !in 0 until itemCount) return 1
        val item = getItem(position)
        val cfg = appWidgetConfigs[item.packageName]
        return (cfg?.sizePreset?.colSpan ?: 1).coerceIn(1, maxColumns.coerceAtLeast(1))
    }

    override fun getItemViewType(position: Int): Int {
        if (isDockMode) return VIEW_TYPE_ICON
        val item = getItem(position)
        val cfg = appWidgetConfigs[item.packageName]
        val isExpanded = cfg != null && cfg.sizePreset != AppWidgetSizePreset.SIZE_1X1
        return if (isExpanded) VIEW_TYPE_WIDGET_TILE else VIEW_TYPE_ICON
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_WIDGET_TILE) {
            AppWidgetTileViewHolder(ItemAppWidgetTileBinding.inflate(inflater, parent, false))
        } else {
            AppViewHolder(ItemAppIconBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = getItem(position)
        when (holder) {
            is AppWidgetTileViewHolder -> {
                holder.bind(item)
                holder.applySpotlight(item, spotlightLetter)
            }
            is AppViewHolder -> {
                holder.bind(item)
                holder.applySpotlight(item, spotlightLetter)
            }
        }
    }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.contains(PAYLOAD_SPOTLIGHT)) {
            val item = getItem(position)
            when (holder) {
                is AppViewHolder -> holder.applySpotlight(item, spotlightLetter)
                is AppWidgetTileViewHolder -> holder.applySpotlight(item, spotlightLetter)
            }
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    inner class AppViewHolder(
        private val binding: ItemAppIconBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var lastTouchEvent: MotionEvent? = null
        private var downX = 0f
        private var downY = 0f
        private var hasMoved = false
        private var isLongPressHeld = false
        private var dragStarted = false
        private var heldItem: AppItem? = null

        init {
            binding.root.setOnTouchListener { v, event ->
                val density = v.resources.displayMetrics.density
                val slop = 12f * density
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        hasMoved = false
                        isLongPressHeld = false
                        dragStarted = false
                        heldItem = null
                        lastTouchEvent?.recycle()
                        lastTouchEvent = MotionEvent.obtain(event)
                        binding.appIconView.setPressedVisualState(true)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val movedDist = hypot(event.rawX - downX, event.rawY - downY)
                        if (movedDist > slop) {
                            if (!hasMoved) {
                                hasMoved = true
                                binding.appIconView.setPressedVisualState(false)
                            }
                            if (deferLongClickUntilRelease && isLongPressHeld && !dragStarted) {
                                val dragItem = heldItem
                                if (dragItem != null && onItemStartDrag != null) {
                                    dragStarted = true
                                    isLongPressHeld = false
                                    heldItem = null
                                    binding.appIconView.animate().cancel()
                                    binding.appIconView.scaleX = 1f
                                    binding.appIconView.scaleY = 1f
                                    onItemStartDrag.invoke(dragItem, binding.root, event)
                                }
                            }
                        }
                        lastTouchEvent?.recycle()
                        lastTouchEvent = MotionEvent.obtain(event)
                    }
                    MotionEvent.ACTION_UP -> {
                        binding.appIconView.setPressedVisualState(false)
                        if (deferLongClickUntilRelease && isLongPressHeld) {
                            binding.appIconView.animate().cancel()
                            binding.appIconView.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                            val releasedItem = heldItem
                            val shouldOpenMenu = !dragStarted && releasedItem != null
                            isLongPressHeld = false
                            dragStarted = false
                            heldItem = null
                            v.parent?.requestDisallowInterceptTouchEvent(false)
                            if (shouldOpenMenu && releasedItem != null) {
                                onAppLongClick(releasedItem, binding.root)
                                return@setOnTouchListener true
                            }
                        }
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        binding.appIconView.setPressedVisualState(false)
                        if (isLongPressHeld || dragStarted) {
                            binding.appIconView.animate().cancel()
                            binding.appIconView.scaleX = 1f
                            binding.appIconView.scaleY = 1f
                            v.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                        isLongPressHeld = false
                        dragStarted = false
                        heldItem = null
                    }
                }
                false
            }
        }

        fun bind(item: AppItem) {
            val context = binding.root.context
            val density = binding.root.resources.displayMetrics.density
            val targetPx = (iconSizeDp * density).toInt()
            val lp = binding.appIconView.layoutParams
            if (lp.width != targetPx || lp.height != targetPx) {
                lp.width = targetPx
                lp.height = targetPx
                binding.appIconView.layoutParams = lp
            }

            val vPad = if (isDockMode) (2 * density).toInt() else (6 * density).toInt()
            binding.root.setPadding(
                binding.root.paddingLeft,
                vPad,
                binding.root.paddingRight,
                vPad
            )

            val effectiveStyle = item.styleOverride ?: themeConfig.globalIconStyle
            binding.appIconView.bindIcon(
                key = "${item.packageName}/${item.activityName}",
                drawable = item.icon,
                style = effectiveStyle,
                tintOverride = item.tintOverride,
                iconScale = item.iconScale,
                themeConfig = themeConfig
            )
            binding.appIconView.contentDescription = item.label

            binding.appLabelText.text = item.label
            binding.appLabelText.visibility = if (showLabels && !isDockMode) View.VISIBLE else View.GONE

            val showBadge = isEditMode && allowEditRemove
            if (showBadge) {
                binding.btnEditRemoveBadge.setImageDrawable(
                    LiquidGlassSurfaceHelper.createRemoveBadgeDrawable(context)
                )
                binding.btnEditRemoveBadge.visibility = View.VISIBLE
                binding.btnEditRemoveBadge.setOnClickListener {
                    onEditRemoveClick?.invoke(item)
                }
                val tiltDeg = if (bindingAdapterPosition % 2 == 0) -1.2f else 1.2f
                binding.appIconFrame.rotation = tiltDeg
            } else {
                binding.btnEditRemoveBadge.visibility = View.GONE
                binding.btnEditRemoveBadge.setOnClickListener(null)
                binding.appIconFrame.rotation = 0f
            }

            binding.root.setOnClickListener {
                onAppClick(item, binding.appIconView)
            }
            binding.root.setOnLongClickListener { v ->
                if (hasMoved) {
                    return@setOnLongClickListener true
                }
                binding.appIconView.setPressedVisualState(false)
                if (deferLongClickUntilRelease && onItemStartDrag != null) {
                    isLongPressHeld = true
                    dragStarted = false
                    heldItem = item
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    binding.appIconView.animate().cancel()
                    binding.appIconView.animate().scaleX(1.08f).scaleY(1.08f).setDuration(110L).start()
                    return@setOnLongClickListener true
                }
                val ev = lastTouchEvent
                if (onItemStartDrag != null && ev != null) {
                    onItemStartDrag.invoke(item, binding.appIconView, ev)
                } else {
                    onAppLongClick(item, binding.appIconView)
                }
                true
            }
        }

        fun applySpotlight(item: AppItem, letter: Char?) {
            val root = binding.root
            root.animate().cancel()
            if (letter == null) {
                root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(120L).start()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        root.setRenderEffect(null)
                    } catch (_: Throwable) {
                    }
                }
                return
            }
            val matches = item.label.trim().firstOrNull()?.uppercaseChar() == letter
            if (matches) {
                root.animate().alpha(1f).scaleX(1.04f).scaleY(1.04f).setDuration(100L).start()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        root.setRenderEffect(null)
                    } catch (_: Throwable) {
                    }
                }
            } else {
                root.animate().alpha(0.24f).scaleX(0.93f).scaleY(0.93f).setDuration(100L).start()
                if (canUseHardwareBlur(root.context)) {
                    try {
                        root.setRenderEffect(
                            RenderEffect.createBlurEffect(10f, 10f, Shader.TileMode.CLAMP)
                        )
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }

    inner class AppWidgetTileViewHolder(
        private val binding: ItemAppWidgetTileBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun applySpotlight(item: AppItem, letter: Char?) {
            val root = binding.root
            root.animate().cancel()
            if (letter == null) {
                root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(120L).start()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        root.setRenderEffect(null)
                    } catch (_: Throwable) {
                    }
                }
                return
            }
            val matches = item.label.trim().firstOrNull()?.uppercaseChar() == letter
            root.animate()
                .alpha(if (matches) 1f else 0.24f)
                .scaleX(if (matches) 1.02f else 0.94f)
                .scaleY(if (matches) 1.02f else 0.94f)
                .setDuration(100L)
                .start()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    root.setRenderEffect(
                        if (!matches && canUseHardwareBlur(root.context)) {
                            RenderEffect.createBlurEffect(10f, 10f, Shader.TileMode.CLAMP)
                        } else {
                            null
                        }
                    )
                } catch (_: Throwable) {
                }
            }
        }

        fun bind(item: AppItem) {
            val ctx = binding.root.context
            val density = ctx.resources.displayMetrics.density
            val config = appWidgetConfigs[item.packageName]
                ?: AppWidgetTileConfig(item.packageName, AppWidgetSizePreset.SIZE_2X1)
            val sizePreset = config.sizePreset
            val showResizeChrome = isEditMode || activeResizingPackage == item.packageName

            val cardHeightDp = if (sizePreset == AppWidgetSizePreset.SIZE_2X2) 136f else 68f
            binding.appWidgetTileCard.minimumHeight = (cardHeightDp * density).roundToInt()
            binding.appWidgetTileCard.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
                context = ctx,
                config = themeConfig.copy(panelOpacity = (themeConfig.panelOpacity + 0.08f).coerceAtMost(0.42f)),
                cornerRadiusDp = 24f
            )
            LiquidGlassTouchHelper.attachPressEffect(
                binding.appWidgetTileCard,
                cornerRadiusDp = 24f,
                pressedScale = 0.97f
            )

            binding.appWidgetMainIcon.bindIcon(
                key = "widget_${item.packageName}/${item.activityName}",
                drawable = item.icon,
                style = item.styleOverride ?: themeConfig.globalIconStyle,
                tintOverride = item.tintOverride,
                iconScale = item.iconScale,
                themeConfig = themeConfig
            )
            binding.appWidgetMainIcon.contentDescription = item.label

            binding.appWidgetLabelText.text = item.label
            binding.appWidgetLabelText.visibility = if (showLabels) View.VISIBLE else View.GONE

            binding.appWidgetTileCard.setOnClickListener {
                onAppClick(item, binding.appWidgetMainIcon)
            }
            binding.appWidgetTileCard.setOnLongClickListener {
                onAppLongClick(item, binding.appWidgetTileCard)
                true
            }

            // Populate shortcut slots (+ buttons in edit/resize mode, active shortcuts in normal mode)
            binding.appWidgetSlotsRow.removeAllViews()
            val hasAssignedShortcuts = config.slotActionIds.any { !it.isNullOrBlank() }
            val showSlots = showResizeChrome || hasAssignedShortcuts

            if (!showSlots) {
                binding.appWidgetSlotsRow.visibility = View.GONE
                binding.appWidgetTileCard.orientation = LinearLayout.HORIZONTAL
                binding.appWidgetTileCard.gravity = Gravity.CENTER
                val iconLp = binding.appWidgetMainIcon.layoutParams as LinearLayout.LayoutParams
                iconLp.width = (48f * density).roundToInt()
                iconLp.height = (48f * density).roundToInt()
                iconLp.gravity = Gravity.CENTER_VERTICAL
                binding.appWidgetMainIcon.layoutParams = iconLp
            } else {
                binding.appWidgetSlotsRow.visibility = View.VISIBLE
                if (sizePreset == AppWidgetSizePreset.SIZE_2X2) {
                    binding.appWidgetTileCard.orientation = LinearLayout.VERTICAL
                    binding.appWidgetTileCard.gravity = Gravity.CENTER_HORIZONTAL
                    val iconLp = binding.appWidgetMainIcon.layoutParams as LinearLayout.LayoutParams
                    iconLp.width = (42f * density).roundToInt()
                    iconLp.height = (42f * density).roundToInt()
                    iconLp.gravity = Gravity.START
                    binding.appWidgetMainIcon.layoutParams = iconLp

                    val slotsLp = binding.appWidgetSlotsRow.layoutParams as LinearLayout.LayoutParams
                    slotsLp.width = LinearLayout.LayoutParams.MATCH_PARENT
                    slotsLp.height = LinearLayout.LayoutParams.WRAP_CONTENT
                    slotsLp.marginStart = 0
                    slotsLp.topMargin = (6f * density).roundToInt()
                    slotsLp.weight = 0f
                    binding.appWidgetSlotsRow.layoutParams = slotsLp
                    binding.appWidgetSlotsRow.orientation = LinearLayout.VERTICAL
                    binding.appWidgetSlotsRow.gravity = Gravity.CENTER_HORIZONTAL

                    val topRow = createSlotRow(ctx)
                    val bottomRow = createSlotRow(ctx)
                    for (slotIndex in 0 until sizePreset.slotCount) {
                        val slotView = buildSlotButton(
                            item = item,
                            slotIndex = slotIndex,
                            actionId = config.slotActionIds.getOrNull(slotIndex),
                            showResizeChrome = showResizeChrome,
                            compact = true
                        ) ?: continue
                        if (slotIndex < 2) topRow.addView(slotView) else bottomRow.addView(slotView)
                    }
                    if (topRow.childCount > 0) binding.appWidgetSlotsRow.addView(topRow)
                    if (bottomRow.childCount > 0) binding.appWidgetSlotsRow.addView(bottomRow)
                } else {
                    binding.appWidgetTileCard.orientation = LinearLayout.HORIZONTAL
                    binding.appWidgetTileCard.gravity = Gravity.CENTER_VERTICAL
                    val iconLp = binding.appWidgetMainIcon.layoutParams as LinearLayout.LayoutParams
                    iconLp.width = (48f * density).roundToInt()
                    iconLp.height = (48f * density).roundToInt()
                    binding.appWidgetMainIcon.layoutParams = iconLp

                    val slotsLp = binding.appWidgetSlotsRow.layoutParams as LinearLayout.LayoutParams
                    slotsLp.width = 0
                    slotsLp.height = LinearLayout.LayoutParams.WRAP_CONTENT
                    slotsLp.marginStart = (6f * density).roundToInt()
                    slotsLp.topMargin = 0
                    slotsLp.weight = 1f
                    binding.appWidgetSlotsRow.layoutParams = slotsLp
                    binding.appWidgetSlotsRow.orientation = LinearLayout.HORIZONTAL
                    binding.appWidgetSlotsRow.gravity = Gravity.CENTER_VERTICAL or Gravity.END

                    for (slotIndex in 0 until sizePreset.slotCount) {
                        val slotView = buildSlotButton(
                            item = item,
                            slotIndex = slotIndex,
                            actionId = config.slotActionIds.getOrNull(slotIndex),
                            showResizeChrome = showResizeChrome,
                            compact = sizePreset == AppWidgetSizePreset.SIZE_3X1
                        ) ?: continue
                        binding.appWidgetSlotsRow.addView(slotView)
                    }
                }
            }

            if (isEditMode && allowEditRemove) {
                binding.btnAppWidgetRemoveBadge.setImageDrawable(
                    LiquidGlassSurfaceHelper.createRemoveBadgeDrawable(ctx)
                )
                binding.btnAppWidgetRemoveBadge.visibility = View.VISIBLE
                binding.btnAppWidgetRemoveBadge.setOnClickListener {
                    onEditRemoveClick?.invoke(item)
                }
            } else {
                binding.btnAppWidgetRemoveBadge.visibility = View.GONE
                binding.btnAppWidgetRemoveBadge.setOnClickListener(null)
            }

            if (showResizeChrome) {
                binding.appWidgetSelectionBorder.background =
                    LiquidGlassSurfaceHelper.createEditSelectionFrameDrawable(ctx, cornerRadiusDp = 24f)
                binding.appWidgetSelectionBorder.visibility = View.VISIBLE
                binding.appWidgetResizeHandle.setImageDrawable(
                    LiquidGlassSurfaceHelper.createCornerResizeHandleDrawable(ctx)
                )
                binding.appWidgetResizeHandle.visibility = View.VISIBLE
                attachResizeHandleTouch(binding.appWidgetResizeHandle, item, sizePreset)
            } else {
                binding.appWidgetSelectionBorder.visibility = View.GONE
                binding.appWidgetResizeHandle.visibility = View.GONE
                binding.appWidgetResizeHandle.setOnTouchListener(null)
            }
        }

        private fun createSlotRow(ctx: android.content.Context): LinearLayout {
            return LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
        }

        private fun buildSlotButton(
            item: AppItem,
            slotIndex: Int,
            actionId: String?,
            showResizeChrome: Boolean,
            compact: Boolean
        ): View? {
            val ctx = binding.root.context
            val density = ctx.resources.displayMetrics.density
            val assigned = AppShortcutCatalog.findShortcut(item, actionId)
            if (assigned == null && !showResizeChrome) {
                return null
            }

            val hitSizePx = (48f * density).roundToInt()
            val padPx = if (compact) (11f * density).roundToInt() else (10f * density).roundToInt()
            return ImageButton(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(hitSizePx, hitSizePx).apply {
                    marginStart = (2f * density).roundToInt()
                }
                setPadding(padPx, padPx, padPx, padPx)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                background = LiquidGlassSurfaceHelper.createCircleToggleDrawable(
                    context = ctx,
                    config = themeConfig.copy(panelOpacity = if (assigned != null) 0.28f else 0.18f),
                    isActive = false
                )
                if (assigned != null) {
                    setImageResource(assigned.iconRes)
                    setColorFilter(0xFFFFFFFF.toInt())
                    contentDescription = ctx.getString(assigned.labelRes)
                    setOnClickListener {
                        if (showResizeChrome) {
                            onAppWidgetPlusClick?.invoke(item, slotIndex, this)
                        } else {
                            onAppWidgetShortcutClick?.invoke(item, assigned, slotIndex)
                        }
                    }
                } else {
                    setImageResource(R.drawable.ic_plus)
                    setColorFilter(0xE6FFFFFF.toInt())
                    contentDescription = ctx.getString(R.string.app_widget_add_slot_cd)
                    setOnClickListener {
                        onAppWidgetPlusClick?.invoke(item, slotIndex, this)
                    }
                }
            }
        }

        private fun attachResizeHandleTouch(
            handle: View,
            item: AppItem,
            startPreset: AppWidgetSizePreset
        ) {
            var downX = 0f
            var downY = 0f
            var lastPreset = startPreset
            val density = handle.resources.displayMetrics.density
            handle.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        downX = event.rawX
                        downY = event.rawY
                        lastPreset = startPreset
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downX
                        val dy = event.rawY - downY
                        val nextPreset = when {
                            dy > 44f * density -> AppWidgetSizePreset.SIZE_2X2
                            dx > 52f * density -> when (startPreset) {
                                AppWidgetSizePreset.SIZE_1X1 -> AppWidgetSizePreset.SIZE_2X1
                                AppWidgetSizePreset.SIZE_2X1 -> AppWidgetSizePreset.SIZE_3X1
                                else -> startPreset
                            }
                            dx < -44f * density -> when (startPreset) {
                                AppWidgetSizePreset.SIZE_3X1 -> AppWidgetSizePreset.SIZE_2X1
                                AppWidgetSizePreset.SIZE_2X1, AppWidgetSizePreset.SIZE_2X2 -> AppWidgetSizePreset.SIZE_1X1
                                else -> startPreset
                            }
                            else -> startPreset
                        }
                        if (nextPreset != lastPreset) {
                            lastPreset = nextPreset
                            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (lastPreset != startPreset) {
                            onAppWidgetResizeDrag?.invoke(item, lastPreset)
                        }
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<AppItem>() {
        override fun areItemsTheSame(oldItem: AppItem, newItem: AppItem): Boolean =
            oldItem.packageName == newItem.packageName && oldItem.activityName == newItem.activityName

        override fun areContentsTheSame(oldItem: AppItem, newItem: AppItem): Boolean =
            oldItem == newItem
    }

    companion object {
        private const val VIEW_TYPE_ICON = 0
        private const val VIEW_TYPE_WIDGET_TILE = 1
        private const val PAYLOAD_SPOTLIGHT = "spotlight"
    }
}
