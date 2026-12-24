package com.example.ui.controlpanel

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.example.R
import com.example.data.SystemControlRepository
import com.example.databinding.ViewControlDetailPopupBinding
import com.example.model.BatterySaverMode
import com.example.model.ControlTileType
import com.example.model.ScreenTimeoutOption
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import com.example.ui.settings.LauncherSettingsActivity

sealed class ControlDetailTarget {
    data object Wifi : ControlDetailTarget()
    data object MobileData : ControlDetailTarget()
    data object Bluetooth : ControlDetailTarget()
    data object Hotspot : ControlDetailTarget()
    data object DoNotDisturb : ControlDetailTarget()
    data object Flashlight : ControlDetailTarget()
    data object Airplane : ControlDetailTarget()
    data object Location : ControlDetailTarget()
    data object AutoRotate : ControlDetailTarget()
    data object SoundMute : ControlDetailTarget()
    data object DarkMode : ControlDetailTarget()
    data object QuickShare : ControlDetailTarget()
    data object PrivacyDisplay : ControlDetailTarget()
    data object NearbyDevices : ControlDetailTarget()
    data object SmartThings : ControlDetailTarget()
    data object BatterySaver : ControlDetailTarget()
    data object SleepTimer : ControlDetailTarget()
    data class MatrixTile(val tileType: ControlTileType) : ControlDetailTarget()
}

/**
 * Manages the centered Frosted Dark Liquid Glass quick-setting detail card shown when
 * long-pressing compact tiles or tapping the right bar zone of an expanded (>=3 col) bar.
 * Every control modifies state directly in place; "More Settings" is reserved solely for the bottom button.
 */
class ControlDetailPopupController(
    private val context: Context,
    private val binding: ViewControlDetailPopupBinding,
    private val systemControl: SystemControlRepository,
    private val onRequestBluetoothPermission: () -> Unit,
    private val onStateMutated: () -> Unit,
    private val onCloseControlPanelRequested: () -> Unit
) {

    private var isShowing = false
    private var currentTarget: ControlDetailTarget? = null
    private var scanAnimator: ObjectAnimator? = null
    private var dotAnimator: ValueAnimator? = null

    init {
        binding.cpDetailPopupOverlay.setOnClickListener { dismiss() }
        binding.cpDetailPopupCard.setOnClickListener { /* consume inside card */ }
        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(
            binding.cpDetailSwitch,
            useEmeraldChecked = true
        )
        LiquidGlassTouchHelper.attachPressEffect(binding.btnDetailMoreSettings, cornerRadiusDp = 99f, pressedScale = 0.96f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnDetailInlineAction, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnDetailSubAction, cornerRadiusDp = 99f, pressedScale = 0.95f)
        applySurfaceStyling()
    }

    fun isOpen(): Boolean = isShowing

    fun show(target: ControlDetailTarget) {
        currentTarget = target
        applySurfaceStyling()
        bindTarget(target)

        if (isShowing) return
        isShowing = true
        val overlay = binding.cpDetailPopupOverlay
        val card = binding.cpDetailPopupCard
        overlay.bringToFront()
        overlay.visibility = View.VISIBLE
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(180L).start()

        card.scaleX = 0.88f
        card.scaleY = 0.88f
        card.alpha = 0f
        card.animate().alpha(1f).setDuration(180L).setInterpolator(DecelerateInterpolator()).start()
        SpringAnimation(card, DynamicAnimation.SCALE_X, 1f).apply {
            spring.stiffness = 460f
            spring.dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
            start()
        }
        SpringAnimation(card, DynamicAnimation.SCALE_Y, 1f).apply {
            spring.stiffness = 460f
            spring.dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
            start()
        }
    }

    fun dismiss() {
        if (!isShowing) return
        isShowing = false
        stopAnimations()
        val overlay = binding.cpDetailPopupOverlay
        val card = binding.cpDetailPopupCard
        card.animate()
            .scaleX(0.92f)
            .scaleY(0.92f)
            .alpha(0f)
            .setDuration(150L)
            .start()
        overlay.animate()
            .alpha(0f)
            .setDuration(160L)
            .withEndAction {
                if (!isShowing) {
                    overlay.visibility = View.GONE
                    card.scaleX = 1f
                    card.scaleY = 1f
                    card.alpha = 1f
                }
            }
            .start()
    }

    fun refreshIfVisible() {
        val target = currentTarget ?: return
        if (isShowing) {
            bindTarget(target)
        }
    }

    private fun applySurfaceStyling() {
        binding.cpDetailPopupCard.background =
            LiquidGlassSurfaceHelper.createDarkSmokyPopupCardDrawable(context, 28f)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnDetailMoreSettings, isPrimary = false)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnDetailInlineAction, isPrimary = false)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnDetailSubAction, isPrimary = false)
    }

    private fun bindTarget(target: ControlDetailTarget) {
        stopAnimations()
        binding.cpDetailExtraList.removeAllViews()
        binding.cpDetailSwitch.setOnCheckedChangeListener(null)
        binding.cpDetailScanTrack.visibility = View.GONE
        binding.cpDetailSubHeaderRow.visibility = View.GONE
        binding.btnDetailSubAction.visibility = View.GONE
        binding.btnDetailSubAction.setOnClickListener(null)
        binding.cpDetailScanDots.visibility = View.VISIBLE
        binding.cpDetailRow1SimBadge.visibility = View.GONE
        binding.cpDetailRow1Icon.visibility = View.VISIBLE
        binding.cpDetailRow1Meta.visibility = View.GONE
        binding.cpDetailRow1Check.visibility = View.GONE
        binding.btnDetailInlineAction.visibility = View.GONE

        when (target) {
            ControlDetailTarget.Wifi -> bindWifi()
            ControlDetailTarget.MobileData -> bindMobileData()
            ControlDetailTarget.Bluetooth -> bindBluetooth()
            ControlDetailTarget.Hotspot -> bindHotspot()
            ControlDetailTarget.DoNotDisturb -> bindDnd()
            ControlDetailTarget.Flashlight -> bindFlashlight()
            ControlDetailTarget.Airplane -> bindAirplane()
            ControlDetailTarget.Location -> bindLocation()
            ControlDetailTarget.AutoRotate -> bindAutoRotate()
            ControlDetailTarget.SoundMute -> bindSoundMute()
            ControlDetailTarget.DarkMode -> bindDarkMode()
            ControlDetailTarget.QuickShare -> bindQuickShare()
            ControlDetailTarget.PrivacyDisplay -> bindPrivacyDisplay()
            ControlDetailTarget.NearbyDevices -> bindNearbyDevices()
            ControlDetailTarget.SmartThings -> bindSmartThings()
            ControlDetailTarget.BatterySaver -> bindBatterySaver()
            ControlDetailTarget.SleepTimer -> bindSleepTimer()
            is ControlDetailTarget.MatrixTile -> bindMatrixTile(target.tileType)
        }
    }

    private fun bindWifi() {
        val info = systemControl.getWifiDetailInfo()
        binding.cpDetailTitle.setText(R.string.cp_wifi)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = info.enabled
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            val res = systemControl.toggleWifiInPlace()
            if (!res.appliedToOsDirectly) {
                refreshIfVisible()
                systemControl.openWifiSystemSettings()
            } else {
                onStateMutated()
                refreshIfVisible()
            }
        }

        binding.cpDetailScanTrack.visibility = View.VISIBLE
        if (info.enabled) {
            startScanAnimation()
        } else {
            binding.cpDetailScanIndicator.translationX = 0f
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_wifi)
        if (info.connected) {
            binding.cpDetailRow1Title.text = info.ssid ?: "Wi-Fi Connected"
            val freqText = if (info.frequencyMhz >= 4900) "5 GHz" else if (info.frequencyMhz > 0) "2.4 GHz" else "Active"
            val speedText = if (info.linkSpeedMbps > 0) " • ${info.linkSpeedMbps} Mbps" else ""
            binding.cpDetailRow1Subtitle.text = "$freqText$speedText"
            binding.cpDetailRow1Check.visibility = View.VISIBLE
        } else if (info.enabled) {
            binding.cpDetailRow1Title.text = "Scanning nearby networks…"
            binding.cpDetailRow1Subtitle.text = "Tap a saved or scanned network below to connect"
        } else {
            binding.cpDetailRow1Title.text = "Wi-Fi is turned off"
            binding.cpDetailRow1Subtitle.text = "Flip the switch above to enable Wi-Fi"
        }

        binding.cpDetailSubHeaderRow.visibility = View.VISIBLE
        binding.cpDetailSubHeaderText.setText(R.string.cp_wifi_saved_networks)
        binding.cpDetailScanDots.visibility = View.GONE
        binding.btnDetailSubAction.visibility = if (info.enabled) View.VISIBLE else View.GONE
        binding.btnDetailSubAction.setText(R.string.cp_refresh_scan)
        binding.btnDetailSubAction.setOnClickListener {
            systemControl.triggerWifiScan()
            refreshIfVisible()
        }

        if (info.enabled) {
            info.availableNetworks.forEach { net ->
                val secLabel = if (net.isSecured) "Secured" else "Open"
                binding.cpDetailExtraList.addView(
                    ControlDetailInteractiveHelper.createInteractiveOptionRow(
                        context = context,
                        iconRes = R.drawable.ic_wifi,
                        title = net.ssid,
                        subtitle = "${net.bandLabel} • ${net.signalPercent}% • $secLabel",
                        isSelected = net.isConnected,
                        accentColor = 0xFF2563EB.toInt(),
                        tagName = "wifi_${net.ssid}"
                    ) {
                        val result = systemControl.connectToWifiNetwork(net.ssid)
                        result.statusMessage?.let { msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                        onStateMutated()
                        refreshIfVisible()
                    }
                )
            }
        }

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openWifiSystemSettings()
        }
    }

    private fun bindMobileData() {
        val info = systemControl.getMobileDataDetailInfo()
        binding.cpDetailTitle.setText(R.string.cp_mobile_data)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = info.active
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            val res = systemControl.toggleMobileDataInPlace()
            if (!res.appliedToOsDirectly) {
                refreshIfVisible()
                dismiss()
                onCloseControlPanelRequested()
                systemControl.openMobileDataSettings()
            } else {
                onStateMutated()
                refreshIfVisible()
            }
        }

        binding.cpDetailRow1Icon.visibility = View.GONE
        binding.cpDetailRow1SimBadge.visibility = View.VISIBLE
        binding.cpDetailRow1Title.text = info.carrierName
        binding.cpDetailRow1Subtitle.text = info.simStateLabel
        binding.cpDetailRow1Meta.visibility = View.VISIBLE
        binding.cpDetailRow1Meta.text = if (info.mobileUsageBytes > 0L) {
            "Used this session: ${Formatter.formatShortFileSize(context, info.mobileUsageBytes)}"
        } else {
            "Cellular usage metered by system"
        }
        binding.cpDetailRow1Check.visibility = if (info.active) View.VISIBLE else View.GONE

        binding.cpDetailExtraList.addView(
            ControlDetailInteractiveHelper.createInteractiveOptionRow(
                context = context,
                iconRes = R.drawable.ic_mobile_data,
                title = context.getString(R.string.cp_data_saver_row),
                subtitle = if (info.dataSaverEnabled) "Background cellular data restricted" else "Full cellular background sync",
                isSelected = info.dataSaverEnabled,
                accentColor = 0xFF10B981.toInt(),
                tagName = "mobile_data_saver_toggle"
            ) {
                val res = systemControl.toggleDataSaverInPlace()
                if (!res.appliedToOsDirectly) {
                    dismiss()
                    onCloseControlPanelRequested()
                    systemControl.openDataSaverSettings()
                } else {
                    onStateMutated()
                    refreshIfVisible()
                }
            }
        )

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openMobileDataSettings()
        }
    }

    private fun bindBluetooth() {
        val info = systemControl.getBluetoothDetailInfo()
        binding.cpDetailTitle.setText(R.string.cp_bluetooth)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = info.enabled
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            if (!info.hasPermission) {
                refreshIfVisible()
                onRequestBluetoothPermission()
            } else {
                val res = systemControl.toggleBluetoothInPlace()
                if (!res.appliedToOsDirectly) {
                    refreshIfVisible()
                    dismiss()
                    onCloseControlPanelRequested()
                    systemControl.openBluetoothSettings()
                } else {
                    onStateMutated()
                    refreshIfVisible()
                }
            }
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_bluetooth)
        if (!info.hasPermission) {
            binding.cpDetailRow1Title.text = "Bluetooth access required"
            binding.cpDetailRow1Subtitle.text = "Allow permission to view & control paired devices"
            binding.btnDetailInlineAction.visibility = View.VISIBLE
            binding.btnDetailInlineAction.setText(R.string.cp_allow_bluetooth)
            binding.btnDetailInlineAction.setOnClickListener {
                onRequestBluetoothPermission()
            }
        } else if (!info.enabled) {
            binding.cpDetailRow1Title.text = "Bluetooth is off"
            binding.cpDetailRow1Subtitle.text = "Flip switch above to enable Bluetooth"
        } else if (info.pairedDevices.isNotEmpty()) {
            val first = info.pairedDevices.first()
            binding.cpDetailRow1Title.text = first.name
            binding.cpDetailRow1Subtitle.text = if (first.isConnected) "Connected" else "Paired • Tap below to connect"
            binding.cpDetailRow1Check.visibility = if (first.isConnected) View.VISIBLE else View.GONE

            info.pairedDevices.forEach { entry ->
                binding.cpDetailExtraList.addView(
                    ControlDetailInteractiveHelper.createInteractiveOptionRow(
                        context = context,
                        iconRes = R.drawable.ic_bluetooth,
                        title = entry.name,
                        subtitle = if (entry.isConnected) "Connected • Tap to disconnect" else "Saved • Tap to connect",
                        isSelected = entry.isConnected,
                        accentColor = 0xFF2563EB.toInt(),
                        tagName = "bt_${entry.name}"
                    ) {
                        systemControl.toggleBluetoothDeviceConnected(entry.name)
                        onStateMutated()
                        refreshIfVisible()
                    }
                )
            }
        } else {
            binding.cpDetailRow1Title.text = "No paired devices yet"
            binding.cpDetailRow1Subtitle.text = "Tap More Settings to pair a new device"
        }

        binding.cpDetailSubHeaderRow.visibility = View.VISIBLE
        binding.cpDetailSubHeaderText.setText(R.string.cp_available_devices)
        if (info.enabled) {
            startDotsAnimation()
        } else {
            binding.cpDetailScanDots.alpha = 0.35f
        }

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openBluetoothSettings()
        }
    }

    private fun bindHotspot() {
        val info = systemControl.getHotspotDetailInfo()
        binding.cpDetailTitle.setText(R.string.cp_hotspot)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = info.enabled
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            val res = systemControl.toggleHotspotInPlace()
            if (!res.appliedToOsDirectly) {
                refreshIfVisible()
                dismiss()
                onCloseControlPanelRequested()
                systemControl.openHotspotSettings()
            } else {
                onStateMutated()
                refreshIfVisible()
            }
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_hotspot)
        binding.cpDetailRow1Title.text = info.deviceName
        binding.cpDetailRow1Subtitle.text = info.securityNote
        binding.cpDetailRow1Meta.visibility = View.VISIBLE
        binding.cpDetailRow1Meta.text = "Password: ${info.password}"
        binding.cpDetailRow1Check.visibility = if (info.enabled) View.VISIBLE else View.GONE

        binding.cpDetailExtraList.addView(
            ControlDetailInteractiveHelper.createInteractiveOptionRow(
                context = context,
                iconRes = R.drawable.ic_settings,
                title = context.getString(R.string.cp_hotspot_configure),
                subtitle = "SSID: ${info.deviceName}",
                isSelected = false,
                tagName = "hotspot_configure_row"
            ) {
                ControlDetailInteractiveHelper.showHotspotConfigDialog(
                    context = context,
                    currentSsid = info.deviceName,
                    currentPassword = info.password
                ) { nextSsid, nextPass ->
                    systemControl.updateHotspotConfig(nextSsid, nextPass)
                    onStateMutated()
                    refreshIfVisible()
                }
            }
        )

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openHotspotSettings()
        }
    }

    private fun bindSleepTimer() {
        val currentMs = systemControl.getScreenTimeoutMs()
        val activeOpt = ScreenTimeoutOption.fromDurationMs(currentMs)
        val canWrite = systemControl.canWriteSystemSettings()
        val sleepState = systemControl.sleepTimerState.value

        binding.cpDetailTitle.setText(R.string.cp_sleep_timer)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = sleepState.isRunning
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                val mins = sleepState.durationMinutes.takeIf { it > 0 } ?: 15
                systemControl.startSleepTimer(mins)
                Toast.makeText(
                    context,
                    context.getString(R.string.cp_sleep_timer_started_fmt, mins),
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                systemControl.cancelSleepTimer()
                Toast.makeText(context, R.string.cp_sleep_timer_cancelled, Toast.LENGTH_SHORT).show()
            }
            onStateMutated()
            refreshIfVisible()
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_timeout)
        if (sleepState.isRunning) {
            binding.cpDetailRow1Title.text =
                "Sleep countdown: ${systemControl.formatSleepTimerRemaining()} • Screen: ${activeOpt.shortLabel}"
            binding.cpDetailRow1Subtitle.text = "Pauses media & dims screen automatically when countdown ends"
            binding.cpDetailRow1Check.visibility = View.VISIBLE
        } else {
            binding.cpDetailRow1Title.text = "Timer Off • Display sleep: ${activeOpt.fullLabel}"
            binding.cpDetailRow1Subtitle.text = context.getString(R.string.cp_sleep_timer_desc)
            binding.cpDetailRow1Check.visibility = View.VISIBLE
        }

        // Preserve exact 6 ScreenTimeoutOption rows in cpDetailExtraList
        ControlDetailInteractiveHelper.buildSleepTimeoutSelector(
            context = context,
            container = binding.cpDetailExtraList,
            activeTimeoutMs = currentMs
        ) { chosen ->
            val appliedSystem = systemControl.setScreenTimeoutMs(chosen.durationMs)
            val msg = if (appliedSystem) {
                context.getString(R.string.cp_sleep_applied_fmt, chosen.fullLabel)
            } else {
                context.getString(R.string.cp_sleep_profile_fmt, chosen.fullLabel)
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            onStateMutated()
            refreshIfVisible()
        }

        binding.btnDetailInlineAction.visibility = View.VISIBLE
        val cycleLabel = if (sleepState.isRunning) {
            val nextMin = when (sleepState.durationMinutes) {
                15 -> 30
                30 -> 45
                45 -> 60
                else -> 15
            }
            context.getString(R.string.cp_sleep_timer_cycle_btn, "${nextMin}m")
        } else {
            context.getString(R.string.cp_sleep_timer_cycle_btn, "15m")
        }
        binding.btnDetailInlineAction.text = cycleLabel
        binding.btnDetailInlineAction.setOnClickListener {
            val nextMin = if (!sleepState.isRunning) {
                15
            } else {
                when (sleepState.durationMinutes) {
                    15 -> 30
                    30 -> 45
                    45 -> 60
                    else -> 15
                }
            }
            systemControl.startSleepTimer(nextMin)
            Toast.makeText(
                context,
                context.getString(R.string.cp_sleep_timer_started_fmt, nextMin),
                Toast.LENGTH_SHORT
            ).show()
            onStateMutated()
            refreshIfVisible()
        }

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            if (!canWrite) {
                systemControl.openWriteSettingsPermission()
            } else {
                systemControl.openDisplaySettings()
            }
        }
    }

    private fun bindBatterySaver() {
        val (pct, charging) = systemControl.getBatteryInfo()
        val activeMode = systemControl.getBatterySaverMode()

        binding.cpDetailTitle.setText(R.string.cp_tile_battery_saver)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = activeMode != BatterySaverMode.NORMAL
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, isChecked ->
            val targetMode = if (isChecked) BatterySaverMode.BATTERY_SAVER else BatterySaverMode.NORMAL
            systemControl.setBatterySaverMode(targetMode)
            onStateMutated()
            refreshIfVisible()
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_battery)
        binding.cpDetailRow1Title.text = "$pct% ${if (charging) "• Charging" else "• ${context.getString(activeMode.labelRes)}"}"
        binding.cpDetailRow1Subtitle.text = "Select active launcher & standby power profile"
        binding.cpDetailRow1Check.visibility = if (activeMode != BatterySaverMode.NORMAL) View.VISIBLE else View.GONE

        ControlDetailInteractiveHelper.buildBatterySaverSelector(
            context = context,
            container = binding.cpDetailExtraList,
            activeMode = activeMode
        ) { chosenMode ->
            systemControl.setBatterySaverMode(chosenMode)
            onStateMutated()
            refreshIfVisible()
        }

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openBatterySaverSettings()
        }
    }

    private fun bindDnd() {
        val active = systemControl.isDndEnabled()
        val hasAccess = systemControl.hasDndAccess()
        binding.cpDetailTitle.setText(R.string.cp_dnd)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = active
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            if (!systemControl.toggleDnd()) {
                binding.cpDetailSwitch.isChecked = systemControl.isDndEnabled()
                Toast.makeText(context, R.string.cp_dnd_permission_prompt, Toast.LENGTH_SHORT).show()
            } else {
                onStateMutated()
                refreshIfVisible()
            }
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_dnd)
        binding.cpDetailRow1Title.text = if (active) "Priority interruptions only" else "All notifications allowed"
        binding.cpDetailRow1Subtitle.text = if (hasAccess) {
            "System interruption filter ready"
        } else {
            "Notification Policy access needed to toggle directly"
        }
        binding.cpDetailRow1Check.visibility = if (active) View.VISIBLE else View.GONE

        if (!hasAccess) {
            binding.btnDetailInlineAction.visibility = View.VISIBLE
            binding.btnDetailInlineAction.setText(R.string.cp_grant_access)
            binding.btnDetailInlineAction.setOnClickListener {
                systemControl.openDndAccessSettings()
            }
        }

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openDndAccessSettings()
        }
    }

    private fun bindFlashlight() {
        val torchOn = systemControl.isFlashlightOn()
        binding.cpDetailTitle.setText(R.string.cp_flashlight)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = torchOn
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            val result = systemControl.toggleFlashlight()
            if (result == null) {
                binding.cpDetailSwitch.isChecked = false
                Toast.makeText(context, R.string.cp_torch_unavailable, Toast.LENGTH_SHORT).show()
            } else {
                onStateMutated()
                refreshIfVisible()
            }
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_flashlight)
        binding.cpDetailRow1Title.setText(if (torchOn) R.string.flashlight_status_on else R.string.flashlight_status_off)
        binding.cpDetailRow1Subtitle.text = "Hardware camera LED torch control"
        binding.cpDetailRow1Check.visibility = if (torchOn) View.VISIBLE else View.GONE

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openCamera()
        }
    }

    private fun bindAirplane() {
        val active = systemControl.isAirplaneModeOn()
        binding.cpDetailTitle.setText(R.string.cp_airplane)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = active
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            val res = systemControl.toggleAirplaneInPlace()
            if (!res.appliedToOsDirectly) {
                refreshIfVisible()
                dismiss()
                onCloseControlPanelRequested()
                systemControl.openAirplaneModeSettings()
            } else {
                onStateMutated()
                refreshIfVisible()
            }
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_airplane)
        binding.cpDetailRow1Title.text = if (active) "Airplane mode is On" else "Radios active"
        binding.cpDetailRow1Subtitle.text = "Cellular, Wi-Fi & Bluetooth radios"
        binding.cpDetailRow1Check.visibility = if (active) View.VISIBLE else View.GONE

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openAirplaneModeSettings()
        }
    }

    private fun bindLocation() {
        val info = systemControl.getLocationDetailInfo()
        binding.cpDetailTitle.setText(R.string.cp_location)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = info.enabled
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            val res = systemControl.toggleLocationInPlace()
            if (!res.appliedToOsDirectly) {
                refreshIfVisible()
                dismiss()
                onCloseControlPanelRequested()
                systemControl.openLocationSettings()
            } else {
                onStateMutated()
                refreshIfVisible()
            }
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_location)
        binding.cpDetailRow1Title.text = if (info.enabled) "Location Services On" else "Location Services Off"
        binding.cpDetailRow1Subtitle.text = buildString {
            append(if (info.gpsEnabled) "GPS Active" else "GPS Standby")
            append(" • ")
            append(if (info.networkEnabled) "Network Positioning" else "Offline")
        }
        binding.cpDetailRow1Check.visibility = if (info.enabled) View.VISIBLE else View.GONE

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openLocationSettings()
        }
    }

    private fun bindAutoRotate() {
        val enabled = systemControl.isAutoRotateEnabled()
        val canWrite = systemControl.canWriteSystemSettings()
        binding.cpDetailTitle.setText(R.string.cp_auto_rotate)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = enabled
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            if (!systemControl.toggleAutoRotate()) {
                binding.cpDetailSwitch.isChecked = systemControl.isAutoRotateEnabled()
                Toast.makeText(context, R.string.cp_write_settings_prompt, Toast.LENGTH_SHORT).show()
            } else {
                onStateMutated()
                refreshIfVisible()
            }
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_auto_rotate)
        binding.cpDetailRow1Title.text = if (enabled) "Auto-rotate screen enabled" else "Portrait lock active"
        binding.cpDetailRow1Subtitle.text = if (canWrite) {
            "Accelerometer orientation switching"
        } else {
            "Allow Modify System Settings to toggle directly"
        }
        binding.cpDetailRow1Check.visibility = if (enabled) View.VISIBLE else View.GONE

        if (!canWrite) {
            binding.btnDetailInlineAction.visibility = View.VISIBLE
            binding.btnDetailInlineAction.setText(R.string.cp_grant_access)
            binding.btnDetailInlineAction.setOnClickListener {
                systemControl.openWriteSettingsPermission()
            }
        }

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openDisplaySettings()
        }
    }

    private fun bindSoundMute() {
        val muted = systemControl.isMediaMuted()
        val volPct = (systemControl.getMediaVolumeNormalized() * 100f).toInt().coerceIn(0, 100)
        binding.cpDetailTitle.setText(R.string.cp_sound_panel)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = !muted
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            systemControl.toggleMediaMute()
            onStateMutated()
            refreshIfVisible()
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_volume)
        binding.cpDetailRow1Title.text = if (muted) "Media audio muted" else "Media volume $volPct%"
        binding.cpDetailRow1Subtitle.text = "Tap switch to mute/unmute media output"
        binding.cpDetailRow1Check.visibility = if (!muted) View.VISIBLE else View.GONE

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openMediaOutputSettings()
        }
    }

    private fun bindDarkMode() {
        val isDark = systemControl.isDarkThemeActive()
        binding.cpDetailTitle.setText(R.string.cp_tile_dark_theme)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = isDark
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            val res = systemControl.toggleDarkModeInPlace()
            if (!res.appliedToOsDirectly) {
                refreshIfVisible()
                dismiss()
                onCloseControlPanelRequested()
                systemControl.openDisplaySettings()
            } else {
                onStateMutated()
                refreshIfVisible()
            }
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_sun_brightness)
        binding.cpDetailRow1Title.text = if (isDark) "Dark Theme Active" else "Light Theme Active"
        binding.cpDetailRow1Subtitle.text = "In-place display appearance toggle"
        binding.cpDetailRow1Check.visibility = if (isDark) View.VISIBLE else View.GONE

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openDisplaySettings()
        }
    }

    private fun bindQuickShare() {
        val active = systemControl.isQuickShareEnabled()
        binding.cpDetailTitle.setText(R.string.cp_quick_share)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = active
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            systemControl.toggleQuickShareInPlace()
            onStateMutated()
            refreshIfVisible()
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_cast)
        binding.cpDetailRow1Title.text = if (active) "Visible to nearby devices" else "Quick Share & Cast Standby"
        binding.cpDetailRow1Subtitle.text = context.getString(R.string.cp_cast_nearby)
        binding.cpDetailRow1Check.visibility = if (active) View.VISIBLE else View.GONE

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openCastSettings()
        }
    }

    private fun bindPrivacyDisplay() {
        val active = systemControl.isPrivacyDisplayEnabled()
        binding.cpDetailTitle.setText(R.string.cp_privacy_display)
        binding.cpDetailSwitch.visibility = View.VISIBLE
        binding.cpDetailSwitch.isChecked = active
        binding.cpDetailSwitch.setOnCheckedChangeListener { _, _ ->
            systemControl.togglePrivacyDisplayInPlace()
            onStateMutated()
            refreshIfVisible()
        }

        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_privacy_shield)
        binding.cpDetailRow1Title.text = if (active) "Privacy screen guard active" else "Privacy display standby"
        binding.cpDetailRow1Subtitle.text = "Dim & narrow shoulder-surf viewing protection"
        binding.cpDetailRow1Check.visibility = if (active) View.VISIBLE else View.GONE

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openDisplaySettings()
        }
    }

    private fun bindNearbyDevices() {
        binding.cpDetailTitle.setText(R.string.cp_nearby_devices)
        binding.cpDetailSwitch.visibility = View.GONE
        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_nearby_devices)
        binding.cpDetailRow1Title.setText(R.string.cp_nearby_devices)
        binding.cpDetailRow1Subtitle.text = "Scan & connect accessories, audio & Nearby Share"

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openNearbyDevicesSettings()
        }
    }

    private fun bindSmartThings() {
        binding.cpDetailTitle.setText(R.string.cp_smart_things)
        binding.cpDetailSwitch.visibility = View.GONE
        binding.cpDetailRow1Icon.setImageResource(R.drawable.ic_smart_things)
        binding.cpDetailRow1Title.setText(R.string.cp_smart_things)
        binding.cpDetailRow1Subtitle.setText(R.string.cp_smart_things_sub)

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            systemControl.openSmartThingsOrDeviceControls()
        }
    }

    private fun bindMatrixTile(type: ControlTileType) {
        when (type) {
            ControlTileType.QUICK_AIRPLANE -> {
                bindAirplane()
                return
            }
            ControlTileType.QUICK_FLASHLIGHT -> {
                bindFlashlight()
                return
            }
            ControlTileType.QUICK_MOBILE_DATA -> {
                bindMobileData()
                return
            }
            ControlTileType.QUICK_HOTSPOT -> {
                bindHotspot()
                return
            }
            ControlTileType.QUICK_LOCATION -> {
                bindLocation()
                return
            }
            ControlTileType.BATTERY, ControlTileType.BATTERY_SAVER -> {
                bindBatterySaver()
                return
            }
            ControlTileType.DISPLAY_TIMEOUT -> {
                bindSleepTimer()
                return
            }
            ControlTileType.NETWORK_SETTINGS -> {
                bindWifi()
                return
            }
            ControlTileType.SOUND_PANEL -> {
                bindSoundMute()
                return
            }
            ControlTileType.DARK_THEME -> {
                bindDarkMode()
                return
            }
            ControlTileType.CAST -> {
                bindQuickShare()
                return
            }
            ControlTileType.DATA_SAVER -> {
                bindMobileData()
                return
            }
            else -> Unit
        }

        binding.cpDetailTitle.setText(type.labelRes)
        binding.cpDetailSwitch.visibility = View.GONE
        binding.cpDetailRow1Icon.setImageResource(type.iconRes)
        if (type == ControlTileType.STORAGE) {
            binding.cpDetailRow1Title.text = systemControl.getStorageSummaryText()
            binding.cpDetailRow1Subtitle.text = "Device internal storage status"
        } else {
            binding.cpDetailRow1Title.setText(type.labelRes)
            binding.cpDetailRow1Subtitle.text = "Quick control shortcut"
        }

        binding.btnDetailMoreSettings.setOnClickListener {
            dismiss()
            onCloseControlPanelRequested()
            when (type) {
                ControlTileType.CAMERA -> systemControl.openCamera()
                ControlTileType.ALARM -> systemControl.openAlarmClock()
                ControlTileType.CALCULATOR -> systemControl.openCalculator()
                ControlTileType.SETTINGS -> context.startActivity(
                    Intent(context, LauncherSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                ControlTileType.QR_SCANNER -> systemControl.openQrScanner()
                ControlTileType.STORAGE -> systemControl.openStorageSettings()
                else -> Unit
            }
        }
    }

    private fun startScanAnimation() {
        val track = binding.cpDetailScanTrack
        val bar = binding.cpDetailScanIndicator
        track.post {
            val maxShift = (track.width - bar.width).coerceAtLeast(160).toFloat()
            scanAnimator = ObjectAnimator.ofFloat(bar, View.TRANSLATION_X, 0f, maxShift).apply {
                duration = 1150L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                start()
            }
        }
    }

    private fun startDotsAnimation() {
        dotAnimator = ValueAnimator.ofFloat(0.25f, 1f).apply {
            duration = 700L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                binding.cpDetailDot1.alpha = v
                binding.cpDetailDot2.alpha = 1.25f - v
            }
            start()
        }
    }

    private fun stopAnimations() {
        scanAnimator?.cancel()
        scanAnimator = null
        dotAnimator?.cancel()
        dotAnimator = null
    }
}
