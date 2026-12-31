package com.example.ui.recents

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.example.R
import com.example.data.AppRepository
import com.example.data.GlassRecentsAccessibilityService
import com.example.data.LauncherPreferences
import com.example.databinding.ActivityRecentsSettingsBinding
import com.example.model.RecentsAnimationSpeed
import com.example.model.RecentsConfig
import com.example.model.RecentsLayoutMode
import com.example.model.RecentsNavMode
import com.example.model.RecentsPreviewMode
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/**
 * Clean, lightweight customization screen for Glass Home's Coexistence Custom Recent App System.
 */
class RecentsSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRecentsSettingsBinding
    private lateinit var prefs: LauncherPreferences
    private lateinit var appRepo: AppRepository
    private var isSyncing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityRecentsSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = LauncherPreferences.getInstance(this)
        appRepo = AppRepository(this)

        ViewCompat.setOnApplyWindowInsetsListener(binding.recentsSettingsRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.recentsSettingsHeader.updatePadding(top = bars.top + dp(6))
            binding.recentsSettingsScroll.updatePadding(bottom = bars.bottom + dp(24))
            insets
        }

        styleChrome()
        setupListeners()
        syncUi(prefs.recentsConfig.value)
    }

    override fun onResume() {
        super.onResume()
        syncUi(prefs.recentsConfig.value)
    }

    private fun styleChrome() {
        listOf(
            binding.cardCoexistSection,
            binding.cardStyleSection,
            binding.cardPrivacySection
        ).forEach { card ->
            card.background = LiquidGlassSurfaceHelper.createSettingsSectionCardDrawable(this, cornerRadiusDp = 22f)
        }
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchCoexistOverlay)
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchShowMemory)
    }

    private fun setupListeners() {
        binding.btnRecentsSettingsBack.setOnClickListener { finish() }

        binding.switchCoexistOverlay.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(coexistenceOverlayEnabled = checked) }
        }

        binding.btnGrantOverlayPerm.setOnClickListener {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } catch (_: Throwable) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                } catch (_: Throwable) {
                }
            }
        }

        binding.btnEnableAccessPerm.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: Throwable) {
            }
        }

        binding.chipGroupNavMode.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val mode = if (ids.firstOrNull() == R.id.chipNavGestureLine) {
                RecentsNavMode.GESTURE_LINE
            } else {
                RecentsNavMode.THREE_BUTTON
            }
            updateIfUser { it.copy(navMode = mode) }
        }

        binding.sliderGestureOffset.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) {
                updateIfUser { it.copy(gestureLineOffsetBottomDp = value.roundToInt()) }
            }
        }

        binding.cardStyleStack.setOnClickListener {
            updateIfUser { it.copy(layoutMode = RecentsLayoutMode.STACK) }
        }
        binding.cardStyleStandard.setOnClickListener {
            updateIfUser { it.copy(layoutMode = RecentsLayoutMode.HORIZONTALLY) }
        }
        binding.cardStyleSlide.setOnClickListener {
            updateIfUser { it.copy(layoutMode = RecentsLayoutMode.SLIDE) }
        }

        binding.chipGroupAnimSpeed.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val speed = if (ids.firstOrNull() == R.id.chipSpeedFast) {
                RecentsAnimationSpeed.FAST
            } else {
                RecentsAnimationSpeed.SMOOTH
            }
            updateIfUser { it.copy(animationSpeed = speed) }
        }

        binding.switchShowMemory.setOnCheckedChangeListener { _, checked ->
            updateIfUser { it.copy(showMemoryStatus = checked) }
        }

        binding.chipGroupPrivacyMode.setOnCheckedStateChangeListener { _, ids ->
            if (isSyncing) return@setOnCheckedStateChangeListener
            val mode = if (ids.firstOrNull() == R.id.chipPrivacyAllBlur) {
                RecentsPreviewMode.ALL_BLURRED
            } else {
                RecentsPreviewMode.ALL_CLEAR
            }
            prefs.setRecentsPreviewMode(mode)
            syncUi(prefs.recentsConfig.value)
        }

        binding.sliderRealLimit.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isSyncing) {
                val limit = value.roundToInt().coerceIn(
                    RecentsConfig.MIN_REAL_THUMBNAIL_LIMIT,
                    RecentsConfig.MAX_REAL_THUMBNAIL_LIMIT
                )
                RecentsSnapshotStore.enforceLimit(this, limit)
                updateIfUser { it.copy(realThumbnailLimit = limit) }
            }
        }

        binding.btnManageAllowlist.setOnClickListener {
            showAllowlistDialog()
        }

        binding.btnClearDiskCache.setOnClickListener {
            RecentsSnapshotStore.clear(this)
            syncUi(prefs.recentsConfig.value)
            Toast.makeText(this, R.string.recents_cache_cleared_toast, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAllowlistDialog() {
        lifecycleScope.launch {
            val candidates = linkedMapOf<String, String>()
            try {
                prefs.recentApps.value.forEach { entry ->
                    if (entry.packageName.isNotBlank() && entry.packageName != packageName) {
                        candidates[entry.packageName] = entry.label.ifBlank { entry.packageName }
                    }
                }
                appRepo.loadLaunchableApps(prefs.perAppConfigs.value).forEach { item ->
                    if (item.packageName.isNotBlank() && item.packageName != packageName) {
                        candidates.putIfAbsent(item.packageName, item.label.ifBlank { item.packageName })
                    }
                }
            } catch (_: Throwable) {
            }

            if (candidates.isEmpty() || isFinishing || isDestroyed) return@launch
            val pkgList = candidates.keys.toList()
            val labels = pkgList.map { candidates[it] ?: it }.toTypedArray()
            val currentAllowed = prefs.recentsConfig.value.captureAllowedPackages
            val checked = BooleanArray(pkgList.size) { i -> pkgList[i] in currentAllowed }

            MaterialAlertDialogBuilder(this@RecentsSettingsActivity)
                .setTitle(R.string.recents_allowlist_dialog_title)
                .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                    checked[which] = isChecked
                }
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val updated = mutableSetOf<String>()
                    for (i in pkgList.indices) {
                        if (checked[i]) updated.add(pkgList[i])
                    }
                    prefs.updateRecentsConfig { it.copy(captureAllowedPackages = updated) }
                    syncUi(prefs.recentsConfig.value)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun updateIfUser(transform: (RecentsConfig) -> RecentsConfig) {
        if (isSyncing) return
        prefs.updateRecentsConfig(transform)
        syncUi(prefs.recentsConfig.value)
    }

    private fun syncUi(cfg: RecentsConfig) {
        isSyncing = true
        val safe = cfg.sanitized()
        val activeColor = 0xFF60A5FA.toInt()
        val inactiveColor = ContextCompat.getColor(this, R.color.glass_text_primary)

        binding.switchCoexistOverlay.isChecked = safe.coexistenceOverlayEnabled

        val overlayReady = CoexistenceNavOverlayController.canDrawSystemOverlays(this)
        binding.btnGrantOverlayPerm.setText(
            if (overlayReady) R.string.recents_perm_overlay_granted else R.string.recents_perm_overlay_needed
        )
        val accessReady = GlassRecentsAccessibilityService.isEnabledInSettings(this) ||
            GlassRecentsAccessibilityService.isConnected.value
        binding.btnEnableAccessPerm.setText(
            if (accessReady) R.string.recents_perm_access_granted else R.string.recents_perm_access_needed
        )

        binding.chipGroupNavMode.check(
            if (safe.navMode == RecentsNavMode.GESTURE_LINE) R.id.chipNavGestureLine else R.id.chipNavThreeButton
        )
        binding.gestureOffsetGroup.visibility =
            if (safe.navMode == RecentsNavMode.GESTURE_LINE) View.VISIBLE else View.GONE
        binding.textGestureOffsetLabel.text =
            getString(R.string.recents_gesture_offset_fmt, safe.gestureLineOffsetBottomDp)
        binding.sliderGestureOffset.value = safe.gestureLineOffsetBottomDp.toFloat().coerceIn(16f, 96f)

        binding.previewStyleStack.setImageDrawable(
            RecentsPreviewArtDrawable(this, RecentsLayoutMode.STACK, safe.layoutMode == RecentsLayoutMode.STACK)
        )
        binding.previewStyleStandard.setImageDrawable(
            RecentsPreviewArtDrawable(this, RecentsLayoutMode.HORIZONTALLY, safe.layoutMode == RecentsLayoutMode.HORIZONTALLY)
        )
        binding.previewStyleSlide.setImageDrawable(
            RecentsPreviewArtDrawable(this, RecentsLayoutMode.SLIDE, safe.layoutMode == RecentsLayoutMode.SLIDE)
        )
        binding.labelStyleStack.setTextColor(if (safe.layoutMode == RecentsLayoutMode.STACK) activeColor else inactiveColor)
        binding.labelStyleStandard.setTextColor(if (safe.layoutMode == RecentsLayoutMode.HORIZONTALLY) activeColor else inactiveColor)
        binding.labelStyleSlide.setTextColor(if (safe.layoutMode == RecentsLayoutMode.SLIDE) activeColor else inactiveColor)

        binding.chipGroupAnimSpeed.check(
            if (safe.animationSpeed == RecentsAnimationSpeed.FAST) R.id.chipSpeedFast else R.id.chipSpeedSmooth
        )
        binding.switchShowMemory.isChecked = safe.showMemoryStatus

        binding.chipGroupPrivacyMode.check(
            if (safe.previewMode == RecentsPreviewMode.ALL_BLURRED) R.id.chipPrivacyAllBlur else R.id.chipPrivacyReal
        )
        binding.textRealLimitLabel.text = getString(R.string.recents_real_limit_fmt, safe.realThumbnailLimit)
        binding.sliderRealLimit.value = safe.realThumbnailLimit.toFloat().coerceIn(3f, 5f)
        val cachedCount = RecentsSnapshotStore.getCachedFileCount(this)
        binding.textCacheStatus.text = getString(R.string.recents_cache_status_fmt, cachedCount, safe.realThumbnailLimit)
        binding.btnManageAllowlist.text = getString(R.string.recents_allowlist_btn_fmt, safe.captureAllowedPackages.size)

        isSyncing = false
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
