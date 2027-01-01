package com.example.ui.vault

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.data.GlassNotificationListenerService
import com.example.data.LauncherPreferences
import com.example.databinding.ItemAppVaultCategoryBinding
import com.example.databinding.ViewAppVaultBinding
import com.example.model.AppItem
import com.example.model.GlassNotificationItem
import com.example.model.GlassThemeConfig
import com.example.ui.glass.LiquidGlassIconView
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import com.example.ui.launcher.AppGridAdapter
import kotlin.math.abs
import kotlin.math.roundToInt

data class AppVaultCategory(
    val id: String,
    val title: String,
    val apps: List<AppItem>
)

class AppVaultController(
    private val context: Context,
    private val binding: ViewAppVaultBinding,
    private val prefs: LauncherPreferences,
    private val onAppClick: (AppItem, View) -> Unit,
    private val onAppLongClick: (AppItem, View) -> Unit,
    private val onVisibilityChanged: (Boolean) -> Unit
) {

    private var isOpen = false
    private var currentTheme = GlassThemeConfig()
    private var allVisibleApps: List<AppItem> = emptyList()
    private var expandedCategory: AppVaultCategory? = null
    private var currentCategories: List<AppVaultCategory> = emptyList()
    private var liveNotifications: List<GlassNotificationItem> = emptyList()

    private val categoryAdapter = CategoryAdapter()
    private val expandedAppsAdapter = AppGridAdapter(
        isDockMode = false,
        allowEditRemove = false,
        onAppClick = { item, view ->
            close()
            onAppClick(item, view)
        },
        onAppLongClick = { item, view ->
            onAppLongClick(item, view)
        }
    )

    init {
        binding.appVaultRecycler.layoutManager = GridLayoutManager(context, 2)
        binding.appVaultRecycler.adapter = categoryAdapter

        binding.appVaultExpandedAppsRecycler.layoutManager = GridLayoutManager(context, 4)
        binding.appVaultExpandedAppsRecycler.adapter = expandedAppsAdapter

        setupInteractions()
        applyTheme(prefs.glassTheme.value)
        updateLiveNotifications(GlassNotificationListenerService.notifications.value)
    }

    fun isOpen(): Boolean = isOpen

    fun updateLiveNotifications(items: List<GlassNotificationItem>) {
        liveNotifications = items.take(MAX_VAULT_NOTIFICATIONS)
        renderLiveNotifications()
    }

    fun updateApps(allApps: List<AppItem>) {
        val hidden = prefs.hiddenPackages.value
        allVisibleApps = if (hidden.isEmpty()) allApps else allApps.filterNot { it.packageName in hidden }
        currentCategories = buildCategories(allVisibleApps)
        categoryAdapter.submitList(currentCategories)
        refreshContentMode()
    }

    fun open() {
        if (isOpen) return
        isOpen = true
        expandedCategory = null
        binding.appVaultSearchInput.setText("")
        updateApps(allVisibleApps)
        updateLiveNotifications(GlassNotificationListenerService.notifications.value)

        val root = binding.appVaultRoot
        val screenW = (root.parent as? View)?.width?.takeIf { it > 0 }
            ?: context.resources.displayMetrics.widthPixels
        root.visibility = View.VISIBLE
        root.alpha = 0f
        root.translationX = -screenW * 0.45f
        root.bringToFront()

        root.animate()
            .alpha(1f)
            .setDuration(210L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        SpringAnimation(root, DynamicAnimation.TRANSLATION_X, 0f).apply {
            spring.stiffness = 380f
            spring.dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
            start()
        }
        onVisibilityChanged(true)
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        expandedCategory = null
        hideKeyboard()
        binding.appVaultSearchInput.clearFocus()

        val root = binding.appVaultRoot
        val screenW = (root.parent as? View)?.width?.takeIf { it > 0 }
            ?: context.resources.displayMetrics.widthPixels
        root.animate()
            .alpha(0f)
            .translationX(-screenW * 0.52f)
            .setDuration(200L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!isOpen) {
                    root.visibility = View.GONE
                    root.translationX = 0f
                }
            }
            .start()
        onVisibilityChanged(false)
    }

    fun handleBackPressed(): Boolean {
        if (!isOpen) return false
        val query = binding.appVaultSearchInput.text?.toString()?.trim().orEmpty()
        if (query.isNotEmpty()) {
            binding.appVaultSearchInput.setText("")
            return true
        }
        if (expandedCategory != null) {
            expandedCategory = null
            refreshContentMode()
            return true
        }
        close()
        return true
    }

    fun applyTheme(theme: GlassThemeConfig) {
        currentTheme = theme
        binding.appVaultRoot.background = LiquidGlassSurfaceHelper.createDrawerFrostDrawable(context, theme)
        binding.appVaultSearchBar.background = LiquidGlassSurfaceHelper.createGlassSearchBarDrawable(context, theme)
        binding.appVaultLiveNotifContainer.background = LiquidGlassSurfaceHelper.createAppVaultCardDrawable(
            context = context,
            config = theme,
            cornerRadiusDp = 22f
        )
        binding.btnVaultClose.background = LiquidGlassSurfaceHelper.createCircleToggleDrawable(
            context = context,
            config = theme.copy(panelOpacity = 0.28f),
            isActive = false
        )
        binding.btnVaultCategoryBack.background = LiquidGlassSurfaceHelper.createCircleToggleDrawable(
            context = context,
            config = theme.copy(panelOpacity = 0.28f),
            isActive = false
        )
        expandedAppsAdapter.updateVisualConfig(theme, prefs.layoutConfig.value.iconSizeDp, true)
        categoryAdapter.notifyDataSetChanged()
    }

    private fun setupInteractions() {
        LiquidGlassTouchHelper.attachPressEffect(binding.btnVaultClose, isCircle = true, pressedScale = 0.92f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnVaultCategoryBack, isCircle = true, pressedScale = 0.92f)

        binding.btnVaultClose.setOnClickListener { close() }
        binding.btnVaultClearSearch.setOnClickListener {
            binding.appVaultSearchInput.setText("")
        }
        binding.btnVaultCategoryBack.setOnClickListener {
            expandedCategory = null
            refreshContentMode()
        }
        binding.btnVaultEnableNotifAccess.setOnClickListener {
            GlassNotificationListenerService.openNotificationAccessSettings(context)
        }
        binding.btnVaultNotifClearAll.setOnClickListener {
            GlassNotificationListenerService.clearAllLiveNotifications()
            updateLiveNotifications(GlassNotificationListenerService.notifications.value)
        }

        binding.appVaultSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim().orEmpty()
                binding.btnVaultClearSearch.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                refreshContentMode()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        // Allow swiping left anywhere on the vault to return cleanly to Home
        val swipeCloseDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (dx < -120f && abs(dx) > abs(dy) * 1.25f && abs(velocityX) > 250f) {
                    close()
                    return true
                }
                return false
            }
        })
        val swipeTouchListener = View.OnTouchListener { _, event ->
            swipeCloseDetector.onTouchEvent(event)
            false
        }
        binding.appVaultRoot.setOnTouchListener(swipeTouchListener)
        binding.appVaultRecycler.setOnTouchListener(swipeTouchListener)
        binding.appVaultExpandedAppsRecycler.setOnTouchListener(swipeTouchListener)
    }

    private fun refreshContentMode() {
        val query = binding.appVaultSearchInput.text?.toString()?.trim().orEmpty()
        val detailCat = expandedCategory
        when {
            query.isNotEmpty() -> {
                val matches = allVisibleApps.filter { it.label.contains(query, ignoreCase = true) }
                binding.appVaultCategoryDetailHeader.visibility = View.GONE
                binding.appVaultRecycler.visibility = View.GONE
                binding.appVaultExpandedAppsRecycler.visibility = if (matches.isEmpty()) View.GONE else View.VISIBLE
                binding.appVaultEmptyState.visibility = if (matches.isEmpty()) View.VISIBLE else View.GONE
                expandedAppsAdapter.submitList(matches)
            }
            detailCat != null -> {
                binding.appVaultCategoryDetailHeader.visibility = View.VISIBLE
                binding.tvVaultCategoryDetailTitle.text = detailCat.title
                binding.appVaultRecycler.visibility = View.GONE
                binding.appVaultExpandedAppsRecycler.visibility = if (detailCat.apps.isEmpty()) View.GONE else View.VISIBLE
                binding.appVaultEmptyState.visibility = if (detailCat.apps.isEmpty()) View.VISIBLE else View.GONE
                expandedAppsAdapter.submitList(detailCat.apps)
            }
            else -> {
                binding.appVaultCategoryDetailHeader.visibility = View.GONE
                binding.appVaultRecycler.visibility = if (currentCategories.isEmpty()) View.GONE else View.VISIBLE
                binding.appVaultExpandedAppsRecycler.visibility = View.GONE
                binding.appVaultEmptyState.visibility = if (currentCategories.isEmpty()) View.VISIBLE else View.GONE
            }
        }
        renderLiveNotifications()
    }

    private fun renderLiveNotifications() {
        val listView = binding.appVaultNotifList
        for (i in 0 until listView.childCount) {
            val child = listView.getChildAt(i) as? ViewGroup
            if (child != null && child.childCount > 0) {
                (child.getChildAt(0) as? ImageView)?.setImageDrawable(null)
            }
        }
        listView.removeAllViews()

        val query = binding.appVaultSearchInput.text?.toString()?.trim().orEmpty()
        if (query.isNotEmpty() || expandedCategory != null) {
            binding.appVaultLiveNotifContainer.visibility = View.GONE
            return
        }

        val hasAccess = try {
            GlassNotificationListenerService.isNotificationAccessEnabled(context)
        } catch (_: Throwable) {
            false
        }
        val visibleItems = liveNotifications.take(MAX_VAULT_NOTIFICATIONS)
        when {
            visibleItems.isEmpty() && !hasAccess -> {
                binding.appVaultLiveNotifContainer.visibility = View.VISIBLE
                binding.appVaultNotifPermissionCard.visibility = View.VISIBLE
                binding.btnVaultNotifClearAll.visibility = View.GONE
                listView.visibility = View.GONE
            }
            visibleItems.isEmpty() -> {
                binding.appVaultLiveNotifContainer.visibility = View.GONE
            }
            else -> {
                binding.appVaultLiveNotifContainer.visibility = View.VISIBLE
                binding.appVaultNotifPermissionCard.visibility = View.GONE
                val anyDismissible = visibleItems.any { it.isDismissible }
                binding.btnVaultNotifClearAll.visibility = if (anyDismissible) View.VISIBLE else View.GONE
                listView.visibility = View.VISIBLE

                val density = context.resources.displayMetrics.density
                val iconSizePx = (30f * density).roundToInt()
                val minRowHeightPx = (52f * density).roundToInt()
                val btnSizePx = (48f * density).roundToInt()
                val padSmPx = (6f * density).roundToInt()

                visibleItems.forEach { item ->
                    val row = LinearLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply {
                            topMargin = (2f * density).roundToInt()
                        }
                        minimumHeight = minRowHeightPx
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, padSmPx, 0, padSmPx)
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            val opened = GlassNotificationListenerService.openNotificationItem(context, item)
                            if (opened) {
                                close()
                            } else {
                                Toast.makeText(context, R.string.notif_open_fallback_toast, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }

                    val iconView = ImageView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(iconSizePx, iconSizePx).apply {
                            marginEnd = (10f * density).roundToInt()
                        }
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        contentDescription = item.appName
                        val drawable = item.iconDrawable?.constantState?.newDrawable()?.mutate()
                            ?: item.iconDrawable
                        if (drawable != null) {
                            setImageDrawable(drawable)
                        } else {
                            setImageResource(R.drawable.ic_info)
                            setColorFilter(Color.WHITE)
                        }
                    }
                    row.addView(iconView)

                    val textCol = LinearLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f
                        )
                        orientation = LinearLayout.VERTICAL
                    }
                    textCol.addView(TextView(context).apply {
                        text = item.title
                        setTextColor(Color.WHITE)
                        textSize = 13f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    textCol.addView(TextView(context).apply {
                        text = item.summary
                        setTextColor(Color.argb(190, 255, 255, 255))
                        textSize = 11.5f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    row.addView(textCol)

                    if (item.isDismissible) {
                        val dismissBtn = ImageButton(context).apply {
                            layoutParams = LinearLayout.LayoutParams(btnSizePx, btnSizePx)
                            setBackgroundColor(Color.TRANSPARENT)
                            setImageResource(R.drawable.ic_close)
                            setColorFilter(Color.argb(200, 255, 255, 255))
                            scaleType = ImageView.ScaleType.CENTER_INSIDE
                            val iconPad = (14f * density).roundToInt()
                            setPadding(iconPad, iconPad, iconPad, iconPad)
                            contentDescription = context.getString(R.string.vault_notif_dismiss_cd)
                            setOnClickListener {
                                GlassNotificationListenerService.dismissLiveNotification(item.key, item.packageName)
                                updateLiveNotifications(GlassNotificationListenerService.notifications.value)
                            }
                        }
                        row.addView(dismissBtn)
                    }
                    listView.addView(row)
                }
            }
        }
    }

    companion object {
        const val MAX_VAULT_NOTIFICATIONS = 3
    }

    private fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.appVaultSearchInput.windowToken, 0)
    }

    private fun buildCategories(apps: List<AppItem>): List<AppVaultCategory> {
        if (apps.isEmpty()) return emptyList()
        val byPkg = apps.associateBy { it.packageName }

        val recentSuggested = prefs.recentApps.value.mapNotNull { byPkg[it.packageName] }
        val dockSuggested = prefs.dockPackages.value.mapNotNull { byPkg[it] }
        val suggestions = (recentSuggested + dockSuggested + apps).distinctBy { it.packageName }.take(8)

        val utilities = apps.filter { app ->
            app.isLauncherSettingsApp ||
                app.packageName.contains("calc", ignoreCase = true) ||
                app.packageName.contains("clock", ignoreCase = true) ||
                app.packageName.contains("files", ignoreCase = true) ||
                app.packageName.contains("documentsui", ignoreCase = true) ||
                app.packageName.contains("settings", ignoreCase = true)
        }

        val communication = apps.filter { app ->
            app.packageName.contains("dialer", ignoreCase = true) ||
                app.packageName.contains("phone", ignoreCase = true) ||
                app.packageName.contains("messaging", ignoreCase = true) ||
                app.packageName.contains("messages", ignoreCase = true) ||
                app.packageName.contains("mms", ignoreCase = true) ||
                app.packageName.contains("whatsapp", ignoreCase = true) ||
                app.packageName.contains("telegram", ignoreCase = true) ||
                app.packageName.contains("mail", ignoreCase = true) ||
                app.packageName.contains("gm", ignoreCase = true) ||
                app.packageName.contains("contacts", ignoreCase = true)
        }

        val productivity = apps.filter { app ->
            app.packageName.contains("note", ignoreCase = true) ||
                app.packageName.contains("keep", ignoreCase = true) ||
                app.packageName.contains("calendar", ignoreCase = true) ||
                app.packageName.contains("docs", ignoreCase = true) ||
                app.packageName.contains("sheets", ignoreCase = true) ||
                app.packageName.contains("drive", ignoreCase = true)
        }

        val media = apps.filter { app ->
            app.packageName.contains("camera", ignoreCase = true) ||
                app.packageName.contains("photos", ignoreCase = true) ||
                app.packageName.contains("gallery", ignoreCase = true) ||
                app.packageName.contains("music", ignoreCase = true) ||
                app.packageName.contains("youtube", ignoreCase = true) ||
                app.packageName.contains("video", ignoreCase = true) ||
                app.packageName.contains("spotify", ignoreCase = true)
        }

        val categorizedPkgs = (utilities + communication + productivity + media)
            .map { it.packageName }
            .toSet()

        val systemAndWeb = apps.filter { app ->
            app.packageName.contains("chrome", ignoreCase = true) ||
                app.packageName.contains("browser", ignoreCase = true) ||
                app.packageName !in categorizedPkgs
        }

        return listOf(
            AppVaultCategory("suggestions", context.getString(R.string.app_vault_cat_suggestions), suggestions),
            AppVaultCategory("utilities", context.getString(R.string.app_vault_cat_utilities), utilities),
            AppVaultCategory("communication", context.getString(R.string.app_vault_cat_communication), communication),
            AppVaultCategory("productivity", context.getString(R.string.app_vault_cat_productivity), productivity),
            AppVaultCategory("media", context.getString(R.string.app_vault_cat_media), media),
            AppVaultCategory("system", context.getString(R.string.app_vault_cat_system), systemAndWeb)
        ).filter { it.apps.isNotEmpty() }
    }

    private inner class CategoryAdapter : RecyclerView.Adapter<CategoryAdapter.VaultHolder>() {

        private var items: List<AppVaultCategory> = emptyList()

        fun submitList(list: List<AppVaultCategory>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VaultHolder {
            val itemBinding = ItemAppVaultCategoryBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return VaultHolder(itemBinding)
        }

        override fun onBindViewHolder(holder: VaultHolder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class VaultHolder(
            private val itemBinding: ItemAppVaultCategoryBinding
        ) : RecyclerView.ViewHolder(itemBinding.root) {

            private val iconViews: List<LiquidGlassIconView> = listOf(
                itemBinding.vaultIcon0,
                itemBinding.vaultIcon1,
                itemBinding.vaultIcon2,
                itemBinding.vaultIcon3
            )

            fun bind(category: AppVaultCategory) {
                itemBinding.vaultCategoryTitle.text = category.title
                itemBinding.appVaultCategoryCard.background =
                    LiquidGlassSurfaceHelper.createAppVaultCardDrawable(
                        context = itemBinding.root.context,
                        config = currentTheme,
                        cornerRadiusDp = 24f
                    )
                LiquidGlassTouchHelper.attachPressEffect(
                    itemBinding.appVaultCategoryCard,
                    cornerRadiusDp = 24f,
                    pressedScale = 0.96f
                )

                val previewApps = category.apps.take(4)
                iconViews.forEachIndexed { idx, iconView ->
                    val app = previewApps.getOrNull(idx)
                    if (app == null) {
                        iconView.visibility = View.INVISIBLE
                        iconView.setOnClickListener(null)
                        iconView.setOnLongClickListener(null)
                    } else {
                        iconView.visibility = View.VISIBLE
                        iconView.bindIcon(
                            key = "vault_${category.id}_${app.packageName}",
                            drawable = app.icon,
                            style = app.styleOverride ?: currentTheme.globalIconStyle,
                            tintOverride = app.tintOverride,
                            iconScale = app.iconScale,
                            themeConfig = currentTheme
                        )
                        iconView.contentDescription = app.label
                        if (idx == 3 && category.apps.size > 4) {
                            iconView.alpha = 0.84f
                            iconView.setOnClickListener {
                                expandedCategory = category
                                refreshContentMode()
                            }
                            iconView.setOnLongClickListener(null)
                        } else {
                            iconView.alpha = 1f
                            iconView.setOnClickListener {
                                close()
                                onAppClick(app, iconView)
                            }
                            iconView.setOnLongClickListener {
                                onAppLongClick(app, iconView)
                                true
                            }
                        }
                    }
                }

                itemBinding.appVaultCategoryCard.setOnClickListener {
                    expandedCategory = category
                    refreshContentMode()
                }
            }
        }
    }
}
