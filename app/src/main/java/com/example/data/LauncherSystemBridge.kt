package com.example.data

import com.example.model.BatterySaverMode
import kotlinx.coroutines.flow.StateFlow

data class WifiBridgeState(
    val enabled: Boolean,
    val connected: Boolean,
    val ssid: String?,
    val linkSpeedMbps: Int,
    val requiresSystemPanelFallback: Boolean
)

data class BluetoothBridgeState(
    val enabled: Boolean,
    val hasPermission: Boolean,
    val connectedDeviceName: String?,
    val requiresSystemSettingsFallback: Boolean
)

data class BatterySaverBridgeState(
    val mode: BatterySaverMode,
    val osPowerSaveActive: Boolean,
    val batteryPercent: Int,
    val isCharging: Boolean
)

data class SleepTimerState(
    val isRunning: Boolean = false,
    val durationMinutes: Int = 15,
    val remainingSeconds: Long = 0L,
    val pauseMediaOnEnd: Boolean = true,
    val dimScreenOnEnd: Boolean = true
)

sealed class ToggleActionResult {
    data class Applied(
        val newStateActive: Boolean,
        val statusMessage: String? = null
    ) : ToggleActionResult()

    data class NeedsPermission(
        val permissionHint: String,
        val currentStateActive: Boolean
    ) : ToggleActionResult()

    data class SystemRestricted(
        val reason: String,
        val currentStateActive: Boolean
    ) : ToggleActionResult()
}

/**
 * Clean typed two-way Kotlin/Android bridge contract separating real OS/hardware state & fallbacks
 * from UI controllers and Robolectric preview states.
 */
interface LauncherSystemBridge {
    val sleepTimerState: StateFlow<SleepTimerState>
    val sleepModeActive: StateFlow<Boolean>

    fun readWifiState(): WifiBridgeState
    fun toggleOrOpenWifi(): InPlaceActionResult
    fun toggleWifiDirect(): ToggleActionResult

    fun readBluetoothState(): BluetoothBridgeState
    fun toggleOrRequestBluetooth(): InPlaceActionResult
    fun toggleBluetoothDirect(): ToggleActionResult

    fun toggleMobileDataDirect(): ToggleActionResult
    fun toggleHotspotDirect(): ToggleActionResult
    fun toggleAirplaneDirect(): ToggleActionResult
    fun toggleLocationDirect(): ToggleActionResult
    fun toggleDarkModeDirect(): ToggleActionResult
    fun toggleDataSaverDirect(): ToggleActionResult
    fun toggleBatterySaverDirect(): ToggleActionResult
    fun toggleSleepModeDirect(): ToggleActionResult

    fun readBatterySaverState(): BatterySaverBridgeState
    fun cycleBatterySaverMode(): BatterySaverMode
    fun openBatterySaverSettings()

    fun startSleepTimer(
        minutes: Int,
        pauseMediaOnEnd: Boolean = true,
        dimScreenOnEnd: Boolean = true
    )

    fun cancelSleepTimer()
    fun formatSleepTimerRemaining(): String
}
