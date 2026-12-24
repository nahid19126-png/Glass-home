package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.R
import com.example.model.BatterySaverMode
import com.example.model.GlassNotificationItem
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Provides Notification Center feed + real system telemetry (carrier, network badge, battery, memory trend)
 * combining live OS notifications (via NotificationListenerService) with genuine launcher/device status alerts.
 */
class NotificationCenterRepository(
    private val context: Context,
    private val systemControlRepo: SystemControlRepository,
    private val prefs: LauncherPreferences = LauncherPreferences.getInstance(context)
) {

    private val notifPrefs = context.getSharedPreferences(PREFS_NOTIF, Context.MODE_PRIVATE)
    private val memorySamples = ArrayDeque<Float>()

    fun isNotificationAccessGranted(): Boolean =
        GlassNotificationListenerService.isNotificationAccessEnabled(context)

    fun openNotificationAccessSettings() {
        GlassNotificationListenerService.openNotificationAccessSettings(context)
    }

    fun loadNotifications(): List<GlassNotificationItem> {
        val live = GlassNotificationListenerService.notifications.value
        val dismissedKeys = getDismissedKeys()
        val combined = mutableListOf<GlassNotificationItem>()
        combined.addAll(live)

        // Always include real on-device launcher/system status cards if not dismissed
        val now = System.currentTimeMillis()
        val localItems = buildRealDeviceStatusNotifications(now)
            .filterNot { it.key in dismissedKeys }
        localItems.forEach { item ->
            if (combined.none { it.key == item.key }) {
                combined.add(item)
            }
        }
        return combined.sortedByDescending { it.timestampMs }
    }

    fun dismissNotification(item: GlassNotificationItem) {
        if (item.isLiveSystemNotification) {
            GlassNotificationListenerService.dismissLiveNotification(item.key, item.packageName)
            return
        }
        val updated = getDismissedKeys().toMutableSet().apply { add(item.key) }
        saveDismissedKeys(updated)
    }

    fun clearAllNotifications(currentItems: List<GlassNotificationItem>) {
        if (currentItems.any { it.isLiveSystemNotification && it.isDismissible }) {
            GlassNotificationListenerService.clearAllLiveNotifications()
        }
        val updated = getDismissedKeys().toMutableSet()
        currentItems
            .filterNot { it.isLiveSystemNotification }
            .forEach { updated.add(it.key) }
        saveDismissedKeys(updated)
    }

    fun restoreDismissedSystemAlerts() {
        notifPrefs.edit().remove(KEY_DISMISSED).apply()
    }

    fun triggerNotificationAction(item: GlassNotificationItem): Boolean {
        val pending = item.contentIntent
        if (pending != null) {
            try {
                pending.send()
                return true
            } catch (_: Exception) {
            }
        }
        if (item.packageName != context.packageName) {
            val launch = context.packageManager.getLaunchIntentForPackage(item.packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    context.startActivity(launch)
                    return true
                } catch (_: Exception) {
                }
            }
        }
        return false
    }

    fun getCarrierLabel(): String {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val op = try {
            tm?.networkOperatorName?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
        return when {
            op.isNotBlank() && !op.equals("Android", ignoreCase = true) -> op.uppercase()
            systemControlRepo.isWifiConnected() -> "GLASS WI-FI"
            else -> "GLASS HOME"
        }
    }

    fun getNetworkBadgeLabel(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val net = cm?.activeNetwork
        val caps = net?.let { cm.getNetworkCapabilities(it) }
        if (caps != null) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return "Wi-Fi"
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    caps.linkDownstreamBandwidthKbps >= 80_000
                ) {
                    "5G"
                } else {
                    "LTE"
                }
            }
        }
        return if (systemControlRepo.isAirplaneModeOn()) "AIRPLANE" else "OFFLINE"
    }

    fun getMemoryTelemetry(): MemoryTelemetrySnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        try {
            am?.getMemoryInfo(info)
        } catch (_: Exception) {
        }
        val total = info.totalMem.coerceAtLeast(1L)
        val avail = info.availMem.coerceAtLeast(0L)
        val freeFraction = (avail.toFloat() / total.toFloat()).coerceIn(0.05f, 1f)
        val availGb = avail / (1024f * 1024f * 1024f)

        // Append live sample into rolling sparkline buffer (seeded realistically around current reading on first call)
        if (memorySamples.isEmpty()) {
            val offsets = floatArrayOf(-0.04f, -0.02f, -0.03f, 0.01f, -0.01f, 0.02f, 0.0f)
            offsets.forEach { d ->
                memorySamples.addLast((freeFraction + d).coerceIn(0.08f, 0.96f))
            }
        } else {
            if (memorySamples.size >= 14) {
                memorySamples.removeFirst()
            }
            memorySamples.addLast(freeFraction)
        }

        val label = context.getString(R.string.notif_center_trend_label)
        val valueText = if (availGb >= 0.5f) {
            String.format(Locale.US, "%.1f GB", availGb)
        } else {
            "${(freeFraction * 100f).roundToInt()}%"
        }
        return MemoryTelemetrySnapshot(
            label = label,
            valueText = valueText,
            freePercent = (freeFraction * 100f).roundToInt(),
            samples = memorySamples.toList(),
            lowMemory = info.lowMemory
        )
    }

    private fun buildRealDeviceStatusNotifications(now: Long): List<GlassNotificationItem> {
        val list = mutableListOf<GlassNotificationItem>()
        val (batteryPct, isCharging) = systemControlRepo.getBatteryInfo()
        val saverMode = systemControlRepo.getBatterySaverMode()

        if (isCharging || batteryPct <= 35 || saverMode != BatterySaverMode.NORMAL) {
            val statusLine = when {
                isCharging -> "Charging • $batteryPct% battery capacity"
                saverMode != BatterySaverMode.NORMAL -> "${context.getString(saverMode.labelRes)} active • $batteryPct% remaining"
                else -> "Battery at $batteryPct% • Tap to manage power mode"
            }
            list.add(
                GlassNotificationItem(
                    key = KEY_STATUS_BATTERY,
                    packageName = context.packageName,
                    appName = "System Power",
                    title = "Battery $batteryPct%",
                    summary = statusLine,
                    timestampMs = now - 60_000L,
                    badgeCount = 1,
                    isLiveSystemNotification = false,
                    iconDrawable = ContextCompat.getDrawable(context, R.drawable.ic_battery),
                    accentColor = if (batteryPct <= 25) 0xFFF59E0B.toInt() else 0xFF10B981.toInt()
                )
            )
        }

        val wifiInfo = systemControlRepo.getWifiDetailInfo()
        val band = when {
            wifiInfo.frequencyMhz >= 5000 -> "5 GHz"
            wifiInfo.frequencyMhz >= 2400 -> "2.4 GHz"
            else -> "Wi-Fi"
        }
        val netSummary = when {
            wifiInfo.connected && !wifiInfo.ssid.isNullOrBlank() ->
                "Connected to ${wifiInfo.ssid} • ${if (wifiInfo.linkSpeedMbps > 0) "${wifiInfo.linkSpeedMbps} Mbps" else band}"
            wifiInfo.enabled -> "Wi-Fi ready • No active network selected"
            systemControlRepo.isAirplaneModeOn() -> "Airplane Mode is active"
            else -> "Mobile & wireless standby"
        }
        list.add(
            GlassNotificationItem(
                key = KEY_STATUS_CONNECTIVITY,
                packageName = context.packageName,
                appName = "Connectivity",
                title = "Connectivity",
                summary = netSummary,
                timestampMs = now - 17 * 60_000L,
                badgeCount = 1,
                isLiveSystemNotification = false,
                iconDrawable = ContextCompat.getDrawable(context, R.drawable.ic_wifi),
                accentColor = 0xFF38BDF8.toInt()
            )
        )

        val noteTitle = prefs.getQuickNoteTitle().trim()
        val noteBody = prefs.getQuickNoteBody().trim()
        if (noteBody.isNotBlank()) {
            list.add(
                GlassNotificationItem(
                    key = KEY_STATUS_QUICK_NOTE,
                    packageName = context.packageName,
                    appName = "Quick Notes",
                    title = noteTitle.ifBlank { "Quick Notes" },
                    summary = noteBody,
                    timestampMs = now - 42 * 60_000L,
                    badgeCount = 1,
                    isLiveSystemNotification = false,
                    iconDrawable = ContextCompat.getDrawable(context, R.drawable.ic_note),
                    accentColor = 0xFFFBBF24.toInt()
                )
            )
        }

        val recentCount = prefs.recentApps.value.size
        val storageText = systemControlRepo.getStorageSummaryText()
        list.add(
            GlassNotificationItem(
                key = KEY_STATUS_WORKSPACE,
                packageName = context.packageName,
                appName = "Glass Home",
                title = "Workspace Status",
                summary = if (recentCount > 0) {
                    "$recentCount recent apps ready • $storageText"
                } else {
                    storageText
                },
                timestampMs = now - 3 * 3_600_000L,
                badgeCount = recentCount.coerceAtLeast(1),
                isLiveSystemNotification = false,
                iconDrawable = ContextCompat.getDrawable(context, R.drawable.ic_settings),
                accentColor = 0xFF818CF8.toInt()
            )
        )

        val sleepState = systemControlRepo.sleepTimerState.value
        if (sleepState.isRunning && sleepState.remainingSeconds > 0L) {
            val remaining = systemControlRepo.formatSleepTimerRemaining()
            list.add(
                GlassNotificationItem(
                    key = KEY_STATUS_SLEEP_TIMER,
                    packageName = context.packageName,
                    appName = context.getString(R.string.cp_sleep_timer),
                    title = "${context.getString(R.string.cp_sleep_timer)} • $remaining",
                    summary = "Tap to adjust • Media pauses & screen dims on completion",
                    timestampMs = now,
                    badgeCount = 1,
                    isLiveSystemNotification = false,
                    iconDrawable = ContextCompat.getDrawable(context, R.drawable.ic_timeout),
                    accentColor = 0xFF6366F1.toInt()
                )
            )
        }

        return list
    }

    private fun getDismissedKeys(): Set<String> =
        notifPrefs.getStringSet(KEY_DISMISSED, emptySet()).orEmpty()

    private fun saveDismissedKeys(keys: Set<String>) {
        notifPrefs.edit().putStringSet(KEY_DISMISSED, keys).apply()
    }

    data class MemoryTelemetrySnapshot(
        val label: String,
        val valueText: String,
        val freePercent: Int,
        val samples: List<Float>,
        val lowMemory: Boolean
    )

    companion object {
        private const val PREFS_NOTIF = "glass_notification_center_prefs"
        private const val KEY_DISMISSED = "dismissed_keys"
        const val KEY_STATUS_BATTERY = "glass_status_battery"
        const val KEY_STATUS_CONNECTIVITY = "glass_status_connectivity"
        const val KEY_STATUS_QUICK_NOTE = "glass_status_quick_note"
        const val KEY_STATUS_WORKSPACE = "glass_status_workspace"
        const val KEY_STATUS_SLEEP_TIMER = "glass_status_sleep_timer"
    }
}
