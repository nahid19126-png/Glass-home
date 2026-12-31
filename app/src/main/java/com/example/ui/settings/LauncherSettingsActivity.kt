package com.example.ui.settings

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.R
import com.example.data.AppRepository
import com.example.data.LauncherPreferences
import com.example.databinding.ActivityLauncherSettingsBinding
import com.example.ui.aod.AodSettingsActivity
import com.example.ui.controlpanel.ControlPanelSettingsActivity
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper

/**
 * Clean phone-style Launcher Settings hub:
 * - Search bar
 * - Top Glass Home profile/status banner
 * - Connectivity group card (Wi-Fi, Mobile Data, Bluetooth, Other Connections)
 * - Launcher Customization group card (routes to dedicated detail sub-screens)
 */
class LauncherSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLauncherSettingsBinding
    private lateinit var prefs: LauncherPreferences
    private lateinit var appRepo: AppRepository

    private data class FilterableRow(
        val row: View,
        val dividerBefore: View?,
        val keywords: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityLauncherSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = LauncherPreferences.getInstance(this)
        appRepo = AppRepository(this)

        ViewCompat.setOnApplyWindowInsetsListener(binding.launcherSettingsRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBar.updatePadding(top = bars.top)
            binding.launcherSettingsRoot.updatePadding(bottom = bars.bottom)
            insets
        }

        binding.toolbar.setNavigationOnClickListener { finish() }

        applyLiquidGlassChrome()
        setupSettingsSearch()
        bindCategoryClicks()
        refreshProfileBanner()
    }

    override fun onResume() {
        super.onResume()
        refreshProfileBanner()
    }

    private fun applyLiquidGlassChrome() {
        binding.settingsSearchBar.background = LiquidGlassSurfaceHelper.createGlassSearchBarDrawable(this)

        listOf(
            binding.cardLauncherProfile,
            binding.cardGroupConnectivity,
            binding.cardGroupCustomization
        ).forEach { card ->
            card.background = LiquidGlassSurfaceHelper.createSettingsSectionCardDrawable(this, cornerRadiusDp = 24f)
        }

        // Circular colored icon badges (phone-settings style)
        binding.badgeWifi.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF0EA5E9.toInt(), 99f)
        binding.badgeMobileData.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF22C55E.toInt(), 99f)
        binding.badgeBluetooth.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF3B82F6.toInt(), 99f)
        binding.badgeOtherConnections.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF8B5CF6.toInt(), 99f)

        binding.badgeIconEngine.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF06B6D4.toInt(), 99f)
        binding.badgeGridDock.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF2563EB.toInt(), 99f)
        binding.badgeWallpaperBlur.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFFEC4899.toInt(), 99f)
        binding.badgePopupSplit.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF7C3AED.toInt(), 99f)
        binding.badgeControlPanelTiles.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFFF59E0B.toInt(), 99f)
        binding.badgeControlPanelBar.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF38BDF8.toInt(), 99f)
        binding.badgeDynamicIsland.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF10B981.toInt(), 99f)
        binding.badgeRecentApps.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF6366F1.toInt(), 99f)
        binding.badgeAodLockControls.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF0EA5E9.toInt(), 99f)
        binding.badgeFingerprintAnimation.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF06B6D4.toInt(), 99f)
        binding.badgeAboutReset.background = LiquidGlassSurfaceHelper.createRowIconBadgeDrawable(this, 0xFF14B8A6.toInt(), 99f)

        LiquidGlassTouchHelper.attachPressEffect(binding.cardLauncherProfile, cornerRadiusDp = 24f, pressedScale = 0.985f)
    }

    private fun refreshProfileBanner() {
        val theme = prefs.glassTheme.value
        val sampleDrawable = ContextCompat.getDrawable(this, R.mipmap.ic_launcher)
        binding.profileLauncherIcon.bindIcon(
            key = "settings_profile_${theme.globalIconStyle.key}",
            drawable = sampleDrawable,
            style = theme.globalIconStyle,
            tintOverride = null,
            iconScale = 0.64f,
            themeConfig = theme
        )
        val isDefault = appRepo.isDefaultHomeLauncher()
        binding.textProfileDefaultStatus.setText(
            if (isDefault) R.string.settings_profile_sub_active
            else R.string.settings_profile_sub_inactive
        )
    }

    private fun bindCategoryClicks() {
        binding.cardLauncherProfile.setOnClickListener {
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_ABOUT_RESET
                )
            )
        }

        // Connectivity group -> Android system settings intents
        binding.rowWifiNetwork.setOnClickListener {
            openSystemSettingsSafely(Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)
        }
        binding.rowMobileData.setOnClickListener {
            openSystemSettingsSafely(
                Settings.ACTION_DATA_USAGE_SETTINGS,
                Settings.ACTION_NETWORK_OPERATOR_SETTINGS,
                Settings.ACTION_WIRELESS_SETTINGS
            )
        }
        binding.rowBluetooth.setOnClickListener {
            openSystemSettingsSafely(Settings.ACTION_BLUETOOTH_SETTINGS)
        }
        binding.rowOtherConnections.setOnClickListener {
            openSystemSettingsSafely(Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_CAST_SETTINGS)
        }

        // Launcher customization group -> dedicated sub-screens
        binding.rowIconEngine.setOnClickListener {
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_ICON_ENGINE
                )
            )
        }
        binding.rowGridDock.setOnClickListener {
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_GRID_DOCK
                )
            )
        }
        binding.rowWallpaperBlur.setOnClickListener {
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_WALLPAPER_BLUR
                )
            )
        }
        binding.rowPopupSplit.setOnClickListener {
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_POPUP_SPLIT
                )
            )
        }
        binding.rowControlPanelTiles.setOnClickListener {
            startActivity(Intent(this, ControlPanelSettingsActivity::class.java))
        }
        binding.rowControlPanelBar.setOnClickListener {
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_CONTROL_PANEL_BAR
                )
            )
        }
        binding.rowDynamicIsland.setOnClickListener {
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_DYNAMIC_ISLAND
                )
            )
        }
        binding.rowRecentApps.setOnClickListener {
            startActivity(Intent(this, com.example.ui.recents.RecentsSettingsActivity::class.java))
        }
        binding.rowAodLockControls.setOnClickListener {
            startActivity(Intent(this, AodSettingsActivity::class.java))
        }
        binding.rowFingerprintAnimation.setOnClickListener {
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_FINGERPRINT
                )
            )
        }
        binding.rowAboutReset.setOnClickListener {
            startActivity(
                LauncherSettingsDetailActivity.newIntent(
                    this,
                    LauncherSettingsDetailActivity.SECTION_ABOUT_RESET
                )
            )
        }
    }

    private fun openSystemSettingsSafely(vararg actions: String) {
        for (action in actions) {
            try {
                val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.resolveActivity(packageManager) != null) {
                    startActivity(intent)
                    return
                }
            } catch (_: Exception) {
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(this, R.string.settings_connectivity_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupSettingsSearch() {
        binding.btnClearSettingsSearch.setOnClickListener {
            binding.settingsSearchInput.setText("")
        }
        binding.settingsSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim().orEmpty()
                binding.btnClearSettingsSearch.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                filterSettingsSections(query)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    internal fun filterSettingsSections(query: String) {
        val connectivityRows = listOf(
            FilterableRow(binding.rowWifiNetwork, null, "wi-fi wifi network internet"),
            FilterableRow(binding.rowMobileData, binding.dividerWifiMobile, "mobile data sim cellular"),
            FilterableRow(binding.rowBluetooth, binding.dividerMobileBluetooth, "bluetooth pairing audio"),
            FilterableRow(binding.rowOtherConnections, binding.dividerBluetoothOther, "other connections hotspot cast vpn")
        )
        val customizationRows = listOf(
            FilterableRow(
                binding.rowIconEngine,
                null,
                "liquid glass icon engine style squircle bubble prism clear adaptive rim glow specular"
            ),
            FilterableRow(
                binding.rowGridDock,
                binding.dividerIconGrid,
                "home grid dock columns icon size labels gestures swipe down double tap edge pull handle"
            ),
            FilterableRow(
                binding.rowWallpaperBlur,
                binding.dividerGridWallpaper,
                "wallpapers depth blur backdrop ai generator gemini parallax clock subject aurora mountain cosmic horizon gallery photo system"
            ),
            FilterableRow(
                binding.rowPopupSplit,
                binding.dividerWallpaperPopup,
                "popup split window behavior launch mode size anchor corner heavy game lag fallback exceptions"
            ),
            FilterableRow(
                binding.rowControlPanelTiles,
                binding.dividerPopupCp,
                "control panel tiles opacity glow tint vertical sliders"
            ),
            FilterableRow(
                binding.rowControlPanelBar,
                binding.dividerCpBar,
                "control panel bar stealth trigger top right left bottom thickness length opacity swipe"
            ),
            FilterableRow(
                binding.rowDynamicIsland,
                binding.dividerBarDynamicIsland,
                "dynamic island camera cutout pill music timer video recording alert live activity offset"
            ),
            FilterableRow(
                binding.rowRecentApps,
                binding.dividerBarRecents,
                "recent apps arrange recents stack vertically horizontally memory status blur previews"
            ),
            FilterableRow(
                binding.rowAodLockControls,
                binding.dividerAodFingerprint,
                "aod always on display sleep floating lock button double tap swipe up brightness schedule music monogram font color live preview"
            ),
            FilterableRow(
                binding.rowFingerprintAnimation,
                binding.dividerRecentsFingerprint,
                "fingerprint animation lock screen aod always on display sleep clock widget big clock monogram graphic biometric prompt placement safe zone edit collections font color neon pulse liquid ripple starlight particle unlock"
            ),
            FilterableRow(
                binding.rowAboutReset,
                binding.dividerCpAbout,
                "about reset defaults default home launcher version permissions"
            )
        )

        if (query.isBlank()) {
            binding.cardLauncherProfile.visibility = View.VISIBLE
            binding.cardGroupConnectivity.visibility = View.VISIBLE
            binding.cardGroupCustomization.visibility = View.VISIBLE
            (connectivityRows + customizationRows).forEach { entry ->
                entry.row.visibility = View.VISIBLE
                entry.dividerBefore?.visibility = View.VISIBLE
            }
            binding.settingsEmptySearchHint.visibility = View.GONE
            return
        }

        val lower = query.lowercase()
        val profileVisible = "glass home launcher default".contains(lower)
        binding.cardLauncherProfile.visibility = if (profileVisible) View.VISIBLE else View.GONE

        val connMatches = filterGroupCard(binding.cardGroupConnectivity, connectivityRows, lower)
        val customMatches = filterGroupCard(binding.cardGroupCustomization, customizationRows, lower)
        val totalMatches = (if (profileVisible) 1 else 0) + connMatches + customMatches
        binding.settingsEmptySearchHint.visibility = if (totalMatches == 0) View.VISIBLE else View.GONE
    }

    private fun filterGroupCard(
        card: View,
        rows: List<FilterableRow>,
        lowerQuery: String
    ): Int {
        var visibleCount = 0
        rows.forEach { entry ->
            val match = entry.keywords.contains(lowerQuery)
            entry.row.visibility = if (match) View.VISIBLE else View.GONE
            entry.dividerBefore?.visibility = if (match && visibleCount > 0) View.VISIBLE else View.GONE
            if (match) visibleCount++
        }
        card.visibility = if (visibleCount > 0) View.VISIBLE else View.GONE
        return visibleCount
    }
}
