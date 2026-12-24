package com.example.data

import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.example.model.BatterySaverMode
import com.example.model.ScreenTimeoutOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.roundToInt

class SystemControlRepository(private val context: Context) : LauncherSystemBridge {

    private val prefs = LauncherPreferences.getInstance(context)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    private var torchEnabled = false
    private var torchCallbackRegistered = false
    private var onTorchChangedListener: ((Boolean) -> Unit)? = null

    private var systemObserversRegistered = false
    private var onSystemStateChangedListener: (() -> Unit)? = null
    private var onSleepTimerFinishedListener: ((dimScreen: Boolean) -> Unit)? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val controlStatePrefs = context.getSharedPreferences(PREFS_CONTROL_STATE, Context.MODE_PRIVATE)
    private val _sleepTimerState = MutableStateFlow(SleepTimerState())
    override val sleepTimerState: StateFlow<SleepTimerState> = _sleepTimerState.asStateFlow()
    private val _sleepModeActive = MutableStateFlow(
        controlStatePrefs.getBoolean(KEY_SLEEP_MODE_ACTIVE, false)
    )
    override val sleepModeActive: StateFlow<Boolean> = _sleepModeActive.asStateFlow()

    companion object {
        private const val PREFS_CONTROL_STATE = "control_panel_state"
        private const val KEY_SLEEP_MODE_ACTIVE = "cp_sleep_mode_active"
    }

    private val sleepTimerTickRunnable = object : Runnable {
        override fun run() {
            val current = _sleepTimerState.value
            if (!current.isRunning) return
            val nextRemaining = (current.remainingSeconds - 1L).coerceAtLeast(0L)
            if (nextRemaining <= 0L) {
                finishSleepTimer(current)
            } else {
                _sleepTimerState.value = current.copy(remainingSeconds = nextRemaining)
                onSystemStateChangedListener?.invoke()
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            torchEnabled = enabled
            onTorchChangedListener?.invoke(enabled)
            onSystemStateChangedListener?.invoke()
        }
    }

    private val systemStateBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    val osPowerSave = try {
                        powerManager?.isPowerSaveMode == true
                    } catch (_: Exception) {
                        false
                    }
                    if (!osPowerSave && prefs.batterySaverMode.value == BatterySaverMode.BATTERY_SAVER) {
                        prefs.setBatterySaverMode(BatterySaverMode.NORMAL)
                    } else if (osPowerSave && prefs.batterySaverMode.value == BatterySaverMode.NORMAL) {
                        prefs.setBatterySaverMode(BatterySaverMode.BATTERY_SAVER)
                    }
                }
            }
            onSystemStateChangedListener?.invoke()
        }
    }

    private val systemSettingsObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            val path = uri?.lastPathSegment
            if (path == Settings.System.SCREEN_BRIGHTNESS_MODE) {
                prefs.setNullableBooleanPref(LauncherPreferences.KEY_STATE_AUTO_BRIGHTNESS, null)
            } else if (path == Settings.System.SCREEN_OFF_TIMEOUT) {
                try {
                    val osTimeout = Settings.System.getInt(
                        context.contentResolver,
                        Settings.System.SCREEN_OFF_TIMEOUT,
                        prefs.screenTimeoutMs.value
                    )
                    prefs.setScreenTimeoutMs(osTimeout)
                } catch (_: Exception) {
                }
            }
            onSystemStateChangedListener?.invoke()
        }
    }

    private var networkCallbackRegistered = false
    private val defaultNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.post { onSystemStateChangedListener?.invoke() }
        }

        override fun onLost(network: Network) {
            mainHandler.post { onSystemStateChangedListener?.invoke() }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            mainHandler.post { onSystemStateChangedListener?.invoke() }
        }
    }

    init {
        clearLegacySystemOverrides()
    }

    private fun clearLegacySystemOverrides() {
        listOf(
            LauncherPreferences.KEY_STATE_WIFI,
            LauncherPreferences.KEY_STATE_MOBILE_DATA,
            LauncherPreferences.KEY_STATE_DATA_SAVER,
            LauncherPreferences.KEY_STATE_HOTSPOT,
            LauncherPreferences.KEY_STATE_AIRPLANE,
            LauncherPreferences.KEY_STATE_LOCATION,
            LauncherPreferences.KEY_STATE_DARK_MODE,
            LauncherPreferences.KEY_STATE_BT_OVERRIDE
        ).forEach { key ->
            prefs.setNullableBooleanPref(key, null)
        }
    }

    fun registerTorchListener(listener: (Boolean) -> Unit) {
        onTorchChangedListener = listener
        if (!torchCallbackRegistered) {
            try {
                cameraManager.registerTorchCallback(torchCallback, mainHandler)
                torchCallbackRegistered = true
            } catch (_: Exception) {
            }
        }
    }

    fun unregisterTorchListener() {
        onTorchChangedListener = null
        if (torchCallbackRegistered) {
            try {
                cameraManager.unregisterTorchCallback(torchCallback)
            } catch (_: Exception) {
            }
            torchCallbackRegistered = false
        }
    }

    fun registerSystemObservers(listener: () -> Unit) {
        clearLegacySystemOverrides()
        onSystemStateChangedListener = listener
        if (systemObserversRegistered) return
        systemObserversRegistered = true

        val filter = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            @Suppress("DEPRECATION")
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction("android.net.wifi.WIFI_AP_STATE_CHANGED")
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(LocationManager.MODE_CHANGED_ACTION)
            @Suppress("DEPRECATION")
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                addAction(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED)
            }
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction("android.media.VOLUME_CHANGED_ACTION")
        }
        try {
            ContextCompat.registerReceiver(
                context,
                systemStateBroadcastReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Exception) {
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !networkCallbackRegistered) {
            try {
                connectivityManager.registerDefaultNetworkCallback(defaultNetworkCallback)
                networkCallbackRegistered = true
            } catch (_: Exception) {
            }
        }

        try {
            val cr = context.contentResolver
            listOf(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE),
                Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION),
                Settings.System.getUriFor(Settings.System.SCREEN_OFF_TIMEOUT),
                Settings.Global.getUriFor(Settings.Global.AIRPLANE_MODE_ON),
                Settings.Global.getUriFor("mobile_data")
            ).forEach { uri ->
                cr.registerContentObserver(uri, false, systemSettingsObserver)
            }
        } catch (_: Exception) {
        }
    }

    fun unregisterSystemObservers() {
        onSystemStateChangedListener = null
        if (!systemObserversRegistered) return
        systemObserversRegistered = false
        try {
            context.unregisterReceiver(systemStateBroadcastReceiver)
        } catch (_: IllegalArgumentException) {
        }
        if (networkCallbackRegistered) {
            try {
                connectivityManager.unregisterNetworkCallback(defaultNetworkCallback)
            } catch (_: Exception) {
            }
            networkCallbackRegistered = false
        }
        try {
            context.contentResolver.unregisterContentObserver(systemSettingsObserver)
        } catch (_: Exception) {
        }
    }

    // ---- Wi-Fi ----

    fun isWifiEnabled(): Boolean {
        return try {
            wifiManager?.isWifiEnabled == true || isWifiConnected()
        } catch (_: Exception) {
            isWifiConnected()
        }
    }

    fun isWifiConnected(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    @Suppress("DEPRECATION")
    fun toggleWifiInPlace(): InPlaceActionResult {
        val currentlyEnabled = isWifiEnabled()
        val next = !currentlyEnabled
        var appliedDirectly = false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            appliedDirectly = try {
                wifiManager?.setWifiEnabled(next) == true
            } catch (_: Exception) {
                false
            }
        }
        val actualAfter = if (appliedDirectly) next else isWifiEnabled()
        if (appliedDirectly && actualAfter) {
            triggerWifiScan()
        }
        return InPlaceActionResult(
            newStateActive = actualAfter,
            appliedToOsDirectly = appliedDirectly,
            statusMessage = null
        )
    }

    @Suppress("DEPRECATION")
    fun triggerWifiScan(): Boolean {
        return try {
            wifiManager?.startScan() == true
        } catch (_: Exception) {
            false
        }
    }

    fun connectToWifiNetwork(ssid: String): InPlaceActionResult {
        var appliedDirectly = false
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val suggestion = WifiNetworkSuggestion.Builder()
                    .setSsid(ssid)
                    .build()
                wifiManager?.addNetworkSuggestions(listOf(suggestion))
                appliedDirectly = true
            }
        } catch (_: Exception) {
        }
        return InPlaceActionResult(
            newStateActive = isWifiEnabled(),
            appliedToOsDirectly = appliedDirectly,
            statusMessage = if (appliedDirectly) "Suggested $ssid" else null
        )
    }

    @Suppress("DEPRECATION")
    fun getWifiDetailInfo(): WifiDetailInfo {
        val enabled = isWifiEnabled()
        val osConnected = isWifiConnected()
        var ssid: String? = null
        var speed = 0
        var freq = 0
        try {
            val info = wifiManager?.connectionInfo
            if (info != null && osConnected) {
                val rawSsid = info.ssid?.trim('"')
                if (!rawSsid.isNullOrBlank() && rawSsid != "<unknown ssid>") {
                    ssid = rawSsid
                }
                speed = info.linkSpeed.coerceAtLeast(0)
                freq = info.frequency.coerceAtLeast(0)
            }
        } catch (_: Exception) {
        }
        val connected = enabled && osConnected

        val networks = mutableListOf<WifiNetworkEntry>()
        if (enabled && !ssid.isNullOrBlank()) {
            networks.add(
                WifiNetworkEntry(
                    ssid = ssid,
                    signalPercent = 96,
                    isSecured = true,
                    isConnected = true,
                    bandLabel = if (freq >= 4900) "5 GHz" else "Wi-Fi"
                )
            )
        }

        return WifiDetailInfo(
            enabled = enabled,
            connected = connected,
            ssid = ssid,
            linkSpeedMbps = speed,
            frequencyMhz = freq,
            availableNetworks = networks.take(6)
        )
    }

    fun openWifiSystemSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            safeStartActivity(Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) {
                safeStartActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } else {
            safeStartActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    // ---- Bluetooth ----

    fun hasBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isBluetoothEnabled(): Boolean {
        return try {
            bluetoothManager?.adapter?.isEnabled == true
        } catch (_: SecurityException) {
            false
        }
    }

    @Suppress("DEPRECATION")
    fun toggleBluetoothInPlace(): InPlaceActionResult {
        val next = !isBluetoothEnabled()
        var appliedDirectly = false
        if (hasBluetoothPermission() && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                val adapter = bluetoothManager?.adapter
                if (adapter != null) {
                    appliedDirectly = if (next) adapter.enable() else adapter.disable()
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
        val actualAfter = if (appliedDirectly) next else isBluetoothEnabled()
        return InPlaceActionResult(
            newStateActive = actualAfter,
            appliedToOsDirectly = appliedDirectly,
            statusMessage = null
        )
    }

    fun toggleBluetoothDeviceConnected(deviceName: String): Boolean {
        return false
    }

    fun getBluetoothDetailInfo(): BluetoothDetailInfo {
        val hasPerm = hasBluetoothPermission()
        val enabled = isBluetoothEnabled()
        val entries = mutableListOf<BluetoothDeviceEntry>()
        if (hasPerm && enabled) {
            try {
                val bonded: Set<BluetoothDevice> = bluetoothManager?.adapter?.bondedDevices.orEmpty()
                bonded.take(6).forEach { device ->
                    val name = try {
                        device.name?.takeIf { it.isNotBlank() } ?: device.address ?: "Bluetooth Device"
                    } catch (_: SecurityException) {
                        "Paired Device"
                    }
                    val osConnected = try {
                        val method = device.javaClass.getMethod("isConnected")
                        (method.invoke(device) as? Boolean) == true
                    } catch (_: Exception) {
                        false
                    }
                    entries.add(
                        BluetoothDeviceEntry(
                            name = name,
                            isConnected = osConnected,
                            address = device.address.orEmpty()
                        )
                    )
                }
            } catch (_: SecurityException) {
            }
        }
        return BluetoothDetailInfo(
            hasPermission = hasPerm,
            enabled = enabled,
            pairedDevices = entries
        )
    }

    fun openBluetoothSettings() {
        safeStartActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---- Mobile Data & Data Saver ----

    fun isMobileDataActive(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                if (telephonyManager != null) {
                    return telephonyManager.isDataEnabled
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
        val globalData = try {
            Settings.Global.getInt(context.contentResolver, "mobile_data", -1)
        } catch (_: Exception) {
            -1
        }
        if (globalData >= 0) {
            return globalData == 1
        }
        val network = connectivityManager.activeNetwork
        val caps = network?.let { connectivityManager.getNetworkCapabilities(it) }
        return caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
    }

    fun toggleMobileDataInPlace(): InPlaceActionResult {
        return InPlaceActionResult(
            newStateActive = isMobileDataActive(),
            appliedToOsDirectly = false,
            statusMessage = null
        )
    }

    fun isDataSaverActive(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                connectivityManager.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    }

    fun toggleDataSaverInPlace(): InPlaceActionResult {
        return InPlaceActionResult(
            newStateActive = isDataSaverActive(),
            appliedToOsDirectly = false,
            statusMessage = null
        )
    }

    fun getMobileDataDetailInfo(): MobileDataDetailInfo {
        val active = isMobileDataActive()
        val rawCarrier = try {
            telephonyManager?.networkOperatorName?.takeIf { it.isNotBlank() }
                ?: telephonyManager?.simOperatorName?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
        val simState = try {
            when (telephonyManager?.simState) {
                TelephonyManager.SIM_STATE_READY -> if (active) "Cellular Data Active" else "SIM Ready"
                TelephonyManager.SIM_STATE_ABSENT -> if (active) "Cellular Active (No SIM)" else "No SIM Card"
                else -> if (active) "Cellular Data Active" else "SIM Standby"
            }
        } catch (_: Exception) {
            if (active) "Cellular Data Active" else "Mobile Network"
        }
        val rx = TrafficStats.getMobileRxBytes().takeIf { it > 0 } ?: 0L
        val tx = TrafficStats.getMobileTxBytes().takeIf { it > 0 } ?: 0L
        return MobileDataDetailInfo(
            active = active,
            carrierName = rawCarrier ?: "SIM 1",
            simStateLabel = simState,
            mobileUsageBytes = rx + tx,
            dataSaverEnabled = isDataSaverActive()
        )
    }

    fun openMobileDataSettings() {
        safeStartActivity(Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) {
            safeStartActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) {
                safeStartActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    // ---- Hotspot ----

    fun isHotspotEnabled(): Boolean {
        return try {
            val method = wifiManager?.javaClass?.getDeclaredMethod("isWifiApEnabled")
            method?.isAccessible = true
            (method?.invoke(wifiManager) as? Boolean) == true
        } catch (_: Exception) {
            false
        }
    }

    fun toggleHotspotInPlace(): InPlaceActionResult {
        return InPlaceActionResult(newStateActive = isHotspotEnabled(), appliedToOsDirectly = false)
    }

    fun updateHotspotConfig(ssid: String, password: String) {
        prefs.setHotspotConfig(ssid, password)
    }

    fun getHotspotDetailInfo(): HotspotDetailInfo {
        val enabled = isHotspotEnabled()
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val fallbackName = if (model.startsWith(manufacturer, ignoreCase = true)) {
            model
        } else {
            "$manufacturer $model".trim()
        }.ifBlank { "Glass Hotspot" }
        val customSsid = prefs.getHotspotCustomSsid()
        val activeName = customSsid.ifBlank { fallbackName }
        val password = prefs.getHotspotCustomPassword().ifBlank { "glasshome24" }
        val securityNote = if (enabled) {
            "Hotspot active • WPA2/WPA3 Personal"
        } else {
            "WPA2/WPA3 Personal • Tap to configure SSID & key"
        }
        return HotspotDetailInfo(
            enabled = enabled,
            deviceName = activeName,
            securityNote = securityNote,
            password = password
        )
    }

    fun openHotspotSettings() {
        safeStartActivity(Intent("android.settings.TETHER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) {
            safeStartActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    // ---- Battery Saver & Sleep / Display Timer ----

    fun getBatterySaverMode(): BatterySaverMode {
        val saved = prefs.batterySaverMode.value
        val osPowerSave = try {
            powerManager?.isPowerSaveMode == true
        } catch (_: Exception) {
            false
        }
        return if (osPowerSave && saved == BatterySaverMode.NORMAL) {
            BatterySaverMode.BATTERY_SAVER
        } else {
            saved
        }
    }

    fun setBatterySaverMode(mode: BatterySaverMode): BatterySaverMode {
        prefs.setBatterySaverMode(mode)
        return mode
    }

    fun toggleBatterySaverCycle(): BatterySaverMode {
        val next = when (getBatterySaverMode()) {
            BatterySaverMode.NORMAL -> BatterySaverMode.BATTERY_SAVER
            BatterySaverMode.BATTERY_SAVER -> BatterySaverMode.SUPER_BATTERY_SAVER
            BatterySaverMode.SUPER_BATTERY_SAVER -> BatterySaverMode.NORMAL
        }
        return setBatterySaverMode(next)
    }

    fun getScreenTimeoutMs(): Int {
        return try {
            Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_OFF_TIMEOUT,
                prefs.screenTimeoutMs.value
            )
        } catch (_: Exception) {
            prefs.screenTimeoutMs.value
        }
    }

    fun setScreenTimeoutMs(timeoutMs: Int): Boolean {
        prefs.setScreenTimeoutMs(timeoutMs)
        if (!canWriteSystemSettings()) return false
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_OFF_TIMEOUT,
                timeoutMs
            )
        } catch (_: Exception) {
            false
        }
    }

    fun cycleScreenTimeoutInPlace(): ScreenTimeoutOption {
        val current = ScreenTimeoutOption.fromDurationMs(getScreenTimeoutMs())
        val all = ScreenTimeoutOption.entries
        val next = all[(all.indexOf(current) + 1) % all.size]
        setScreenTimeoutMs(next.durationMs)
        return next
    }

    // ---- LauncherSystemBridge Implementation (Two-Way OS Sync & Fallbacks) ----

    fun setSleepTimerCompletionListener(listener: ((dimScreen: Boolean) -> Unit)?) {
        onSleepTimerFinishedListener = listener
    }

    override fun readWifiState(): WifiBridgeState {
        val detail = getWifiDetailInfo()
        return WifiBridgeState(
            enabled = detail.enabled,
            connected = detail.connected,
            ssid = detail.ssid,
            linkSpeedMbps = detail.linkSpeedMbps,
            requiresSystemPanelFallback = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        )
    }

    override fun toggleOrOpenWifi(): InPlaceActionResult = toggleWifiInPlace()

    override fun toggleWifiDirect(): ToggleActionResult {
        val res = toggleWifiInPlace()
        return if (res.appliedToOsDirectly) {
            ToggleActionResult.Applied(newStateActive = res.newStateActive)
        } else {
            ToggleActionResult.SystemRestricted(
                reason = "Android blocks direct Wi-Fi toggle. Long-press Wi-Fi for options.",
                currentStateActive = res.newStateActive
            )
        }
    }

    override fun readBluetoothState(): BluetoothBridgeState {
        val detail = getBluetoothDetailInfo()
        val connectedName = detail.pairedDevices.firstOrNull { it.isConnected }?.name
        return BluetoothBridgeState(
            enabled = detail.enabled,
            hasPermission = detail.hasPermission,
            connectedDeviceName = connectedName,
            requiresSystemSettingsFallback = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || !detail.hasPermission
        )
    }

    override fun toggleOrRequestBluetooth(): InPlaceActionResult = toggleBluetoothInPlace()

    override fun toggleBluetoothDirect(): ToggleActionResult {
        val enabledNow = isBluetoothEnabled()
        if (!hasBluetoothPermission()) {
            return ToggleActionResult.NeedsPermission(
                permissionHint = Manifest.permission.BLUETOOTH_CONNECT,
                currentStateActive = enabledNow
            )
        }
        val res = toggleBluetoothInPlace()
        return if (res.appliedToOsDirectly) {
            ToggleActionResult.Applied(newStateActive = res.newStateActive)
        } else {
            ToggleActionResult.SystemRestricted(
                reason = "Android restricts direct Bluetooth toggle. Long-press Bluetooth for options.",
                currentStateActive = res.newStateActive
            )
        }
    }

    override fun toggleMobileDataDirect(): ToggleActionResult {
        return ToggleActionResult.SystemRestricted(
            reason = "Android restricts direct Mobile Data toggle. Long-press for options.",
            currentStateActive = isMobileDataActive()
        )
    }

    override fun toggleHotspotDirect(): ToggleActionResult {
        return ToggleActionResult.SystemRestricted(
            reason = "Android restricts direct Hotspot toggle. Long-press for options.",
            currentStateActive = isHotspotEnabled()
        )
    }

    override fun toggleAirplaneDirect(): ToggleActionResult {
        val onNow = isAirplaneModeOn()
        val next = !onNow
        if (canWriteSystemSettings()) {
            try {
                Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, if (next) 1 else 0)
                val intent = Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED).apply {
                    putExtra("state", next)
                }
                context.sendBroadcast(intent)
                return ToggleActionResult.Applied(newStateActive = next, statusMessage = if (next) "Airplane Mode On" else "Airplane Mode Off")
            } catch (_: Exception) {
            }
        }
        return ToggleActionResult.SystemRestricted(
            reason = "Airplane Mode requires Write Settings permission or System Settings panel.",
            currentStateActive = onNow
        )
    }

    override fun toggleLocationDirect(): ToggleActionResult {
        return ToggleActionResult.SystemRestricted(
            reason = "Android restricts direct Location toggle. Long-press for options.",
            currentStateActive = getLocationDetailInfo().enabled
        )
    }

    override fun toggleDarkModeDirect(): ToggleActionResult {
        return ToggleActionResult.SystemRestricted(
            reason = "Android restricts direct Dark Mode toggle. Long-press for options.",
            currentStateActive = isDarkThemeActive()
        )
    }

    override fun toggleDataSaverDirect(): ToggleActionResult {
        return ToggleActionResult.SystemRestricted(
            reason = "Android restricts direct Data Saver toggle.",
            currentStateActive = isDataSaverActive()
        )
    }

    override fun toggleBatterySaverDirect(): ToggleActionResult {
        val nextMode = toggleBatterySaverCycle()
        return ToggleActionResult.Applied(
            newStateActive = nextMode != BatterySaverMode.NORMAL,
            statusMessage = context.getString(nextMode.labelRes)
        )
    }

    fun isSleepModeActive(): Boolean = _sleepModeActive.value

    override fun toggleSleepModeDirect(): ToggleActionResult {
        val next = !_sleepModeActive.value
        _sleepModeActive.value = next
        controlStatePrefs.edit().putBoolean(KEY_SLEEP_MODE_ACTIVE, next).apply()
        if (!next && _sleepTimerState.value.isRunning) {
            cancelSleepTimer()
        } else {
            onSystemStateChangedListener?.invoke()
        }
        return ToggleActionResult.Applied(newStateActive = next)
    }

    override fun readBatterySaverState(): BatterySaverBridgeState {
        val (pct, charging) = getBatteryInfo()
        val osPowerSave = try {
            powerManager?.isPowerSaveMode == true
        } catch (_: Exception) {
            false
        }
        return BatterySaverBridgeState(
            mode = getBatterySaverMode(),
            osPowerSaveActive = osPowerSave,
            batteryPercent = pct,
            isCharging = charging
        )
    }

    override fun cycleBatterySaverMode(): BatterySaverMode = toggleBatterySaverCycle()

    override fun startSleepTimer(
        minutes: Int,
        pauseMediaOnEnd: Boolean,
        dimScreenOnEnd: Boolean
    ) {
        val safeMinutes = minutes.coerceIn(1, 180)
        mainHandler.removeCallbacks(sleepTimerTickRunnable)
        _sleepTimerState.value = SleepTimerState(
            isRunning = true,
            durationMinutes = safeMinutes,
            remainingSeconds = safeMinutes * 60L,
            pauseMediaOnEnd = pauseMediaOnEnd,
            dimScreenOnEnd = dimScreenOnEnd
        )
        mainHandler.postDelayed(sleepTimerTickRunnable, 1000L)
        onSystemStateChangedListener?.invoke()
    }

    override fun cancelSleepTimer() {
        mainHandler.removeCallbacks(sleepTimerTickRunnable)
        val current = _sleepTimerState.value
        _sleepTimerState.value = current.copy(isRunning = false, remainingSeconds = 0L)
        onSystemStateChangedListener?.invoke()
    }

    override fun formatSleepTimerRemaining(): String {
        val current = _sleepTimerState.value
        if (!current.isRunning || current.remainingSeconds <= 0L) return "Off"
        val mins = current.remainingSeconds / 60L
        val secs = current.remainingSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    fun triggerSleepTimerCompletionForTestOrEnd() {
        finishSleepTimer(_sleepTimerState.value)
    }

    private fun finishSleepTimer(state: SleepTimerState) {
        mainHandler.removeCallbacks(sleepTimerTickRunnable)
        _sleepTimerState.value = state.copy(isRunning = false, remainingSeconds = 0L)
        if (state.pauseMediaOnEnd) {
            try {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
            } catch (_: Exception) {
            }
        }
        if (state.dimScreenOnEnd && canWriteSystemSettings()) {
            setSystemBrightnessNormalized(0.10f)
        }
        onSleepTimerFinishedListener?.invoke(state.dimScreenOnEnd)
        onSystemStateChangedListener?.invoke()
    }

    // ---- Flashlight, DND, Auto-Rotate, Airplane, Location, Dark Mode, Quick Share ----

    fun isFlashlightOn(): Boolean = torchEnabled

    fun toggleFlashlight(): Boolean? {
        return try {
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return null

            val next = !torchEnabled
            cameraManager.setTorchMode(cameraId, next)
            torchEnabled = next
            next
        } catch (_: Exception) {
            null
        }
    }

    fun isDndEnabled(): Boolean {
        return notificationManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }

    fun hasDndAccess(): Boolean = notificationManager.isNotificationPolicyAccessGranted

    fun toggleDnd(): Boolean {
        if (!notificationManager.isNotificationPolicyAccessGranted) {
            return false
        }
        val nextFilter = if (isDndEnabled()) {
            NotificationManager.INTERRUPTION_FILTER_ALL
        } else {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY
        }
        notificationManager.setInterruptionFilter(nextFilter)
        return true
    }

    fun openDndAccessSettings() {
        safeStartActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun canWriteSystemSettings(): Boolean = Settings.System.canWrite(context)

    fun openWriteSettingsPermission() {
        val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        safeStartActivity(intent)
    }

    fun isAutoRotateEnabled(): Boolean {
        return Settings.System.getInt(
            context.contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            1
        ) == 1
    }

    fun toggleAutoRotate(): Boolean {
        if (!canWriteSystemSettings()) return false
        val next = if (isAutoRotateEnabled()) 0 else 1
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            next
        )
        return true
    }

    fun isAirplaneModeOn(): Boolean {
        return try {
            Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.AIRPLANE_MODE_ON,
                0
            ) != 0
        } catch (_: Exception) {
            false
        }
    }

    fun toggleAirplaneInPlace(): InPlaceActionResult {
        return InPlaceActionResult(
            newStateActive = isAirplaneModeOn(),
            appliedToOsDirectly = false,
            statusMessage = null
        )
    }

    fun getLocationDetailInfo(): LocationDetailInfo {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val gps = try {
            lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
        } catch (_: Exception) {
            false
        }
        val net = try {
            lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
        } catch (_: Exception) {
            false
        }
        val osEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                lm?.isLocationEnabled == true
            } catch (_: Exception) {
                gps || net
            }
        } else {
            gps || net
        }
        return LocationDetailInfo(enabled = osEnabled, gpsEnabled = gps, networkEnabled = net)
    }

    fun toggleLocationInPlace(): InPlaceActionResult {
        return InPlaceActionResult(
            newStateActive = getLocationDetailInfo().enabled,
            appliedToOsDirectly = false,
            statusMessage = null
        )
    }

    fun isDarkThemeActive(): Boolean {
        val mask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mask == Configuration.UI_MODE_NIGHT_YES
    }

    fun toggleDarkModeInPlace(): InPlaceActionResult {
        return InPlaceActionResult(
            newStateActive = isDarkThemeActive(),
            appliedToOsDirectly = false,
            statusMessage = null
        )
    }

    fun isQuickShareEnabled(): Boolean {
        return prefs.getNullableBooleanPref(LauncherPreferences.KEY_STATE_QUICK_SHARE) ?: false
    }

    fun toggleQuickShareInPlace(): InPlaceActionResult {
        val next = !isQuickShareEnabled()
        prefs.setNullableBooleanPref(LauncherPreferences.KEY_STATE_QUICK_SHARE, next)
        return InPlaceActionResult(
            newStateActive = next,
            appliedToOsDirectly = true,
            statusMessage = null
        )
    }

    fun isPrivacyDisplayEnabled(): Boolean {
        return prefs.getNullableBooleanPref(LauncherPreferences.KEY_STATE_PRIVACY_DISPLAY) ?: false
    }

    fun togglePrivacyDisplayInPlace(): InPlaceActionResult {
        val next = !isPrivacyDisplayEnabled()
        prefs.setNullableBooleanPref(LauncherPreferences.KEY_STATE_PRIVACY_DISPLAY, next)
        return InPlaceActionResult(
            newStateActive = next,
            appliedToOsDirectly = true,
            statusMessage = null
        )
    }

    // ---- Brightness, Volume, Media, Battery, Storage, Launch Shortcuts ----

    fun getScreenBrightnessNormalized(): Float {
        val current = Settings.System.getInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS,
            150
        ).coerceIn(10, 255)
        return (current - 10) / 245f
    }

    fun isAutoBrightnessEnabled(): Boolean {
        val osAuto = try {
            Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        } catch (_: Exception) {
            false
        }
        return if (canWriteSystemSettings()) {
            osAuto
        } else {
            prefs.getNullableBooleanPref(LauncherPreferences.KEY_STATE_AUTO_BRIGHTNESS) ?: osAuto
        }
    }

    fun toggleAutoBrightness(): Boolean {
        val nextAuto = !isAutoBrightnessEnabled()
        if (!nextAuto) {
            val restoreLevel = prefs.getControlFloatPref(
                LauncherPreferences.KEY_LAST_MANUAL_BRIGHTNESS,
                getScreenBrightnessNormalized().coerceIn(0.15f, 1f)
            )
            if (canWriteSystemSettings()) {
                setSystemBrightnessNormalized(restoreLevel)
            }
        } else {
            prefs.setControlFloatPref(
                LauncherPreferences.KEY_LAST_MANUAL_BRIGHTNESS,
                getScreenBrightnessNormalized().coerceIn(0.05f, 1f)
            )
            if (canWriteSystemSettings()) {
                try {
                    Settings.System.putInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                    )
                } catch (_: Exception) {
                }
            }
        }
        if (canWriteSystemSettings()) {
            prefs.setNullableBooleanPref(LauncherPreferences.KEY_STATE_AUTO_BRIGHTNESS, null)
        } else {
            prefs.setNullableBooleanPref(LauncherPreferences.KEY_STATE_AUTO_BRIGHTNESS, nextAuto)
        }
        return nextAuto
    }

    fun setSystemBrightnessNormalized(fraction: Float): Boolean {
        val clamped = fraction.coerceIn(0f, 1f)
        prefs.setControlFloatPref(LauncherPreferences.KEY_LAST_MANUAL_BRIGHTNESS, clamped)
        prefs.setNullableBooleanPref(LauncherPreferences.KEY_STATE_AUTO_BRIGHTNESS, false)
        if (!canWriteSystemSettings()) return false
        val value = (10 + clamped * 245f).toInt().coerceIn(10, 255)
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS,
            value
        )
        return true
    }

    fun getMediaVolumeNormalized(): Float {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (current.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    }

    fun setMediaVolumeNormalized(fraction: Float) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val clamped = fraction.coerceIn(0f, 1f)
        val target = (clamped * max).toInt().coerceIn(0, max)
        if (target > 0) {
            prefs.setControlFloatPref(LauncherPreferences.KEY_LAST_NON_ZERO_VOLUME, clamped)
        }
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
    }

    fun isMusicPlaying(): Boolean = audioManager.isMusicActive

    fun dispatchMediaKey(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    fun getBatteryInfo(): Pair<Int, Boolean> {
        val statusIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = statusIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = statusIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        val status = statusIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }

    fun isMediaMuted(): Boolean {
        return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
    }

    fun toggleMediaMute(): Boolean {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return if (currentVol <= 0) {
            val restoredNorm = prefs.getControlFloatPref(
                LauncherPreferences.KEY_LAST_NON_ZERO_VOLUME,
                0.5f
            ).coerceIn(0.10f, 1f)
            val restoredStep = (restoredNorm * max).roundToInt().coerceIn(1, max)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, restoredStep, 0)
            false
        } else {
            val currentNorm = (currentVol.toFloat() / max.toFloat()).coerceIn(0.05f, 1f)
            prefs.setControlFloatPref(LauncherPreferences.KEY_LAST_NON_ZERO_VOLUME, currentNorm)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            true
        }
    }

    fun getStorageSummaryText(): String {
        return try {
            val stat = StatFs(Environment.getDataDirectory().path)
            val totalGb = stat.totalBytes / (1024f * 1024f * 1024f)
            val freeGb = stat.availableBytes / (1024f * 1024f * 1024f)
            String.format(Locale.US, "%.1f GB free of %.1f GB", freeGb, totalGb)
        } catch (_: Exception) {
            "Internal Storage"
        }
    }

    fun openAirplaneModeSettings() {
        safeStartActivity(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) {
            safeStartActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun openCamera() {
        safeStartActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openAlarmClock() {
        safeStartActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openCalculator() {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_CALCULATOR)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        safeStartActivity(intent)
    }

    fun openBatterySettings() {
        safeStartActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openLocationSettings() {
        safeStartActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openDisplaySettings() {
        safeStartActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openMediaOutputSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            safeStartActivity(Intent(Settings.Panel.ACTION_VOLUME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) {
                safeStartActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } else {
            safeStartActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun openDialer(number: String = "") {
        val uri = if (number.isBlank()) Uri.parse("tel:") else Uri.parse("tel:${Uri.encode(number)}")
        safeStartActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openMessages() {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_MESSAGING)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        safeStartActivity(intent) {
            val smsFallback = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("sms:")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            safeStartActivity(smsFallback)
        }
    }

    fun openQrScanner() {
        val qrIntent = Intent("android.settings.QR_CODE_SCANNER").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        safeStartActivity(qrIntent) {
            openCamera()
        }
    }

    override fun openBatterySaverSettings() {
        safeStartActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) {
            openBatterySettings()
        }
    }

    fun openCastSettings() {
        safeStartActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) {
            openDisplaySettings()
        }
    }

    fun openNearbyDevicesSettings() {
        safeStartActivity(Intent("android.settings.NEARBY_DEVICES_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) {
            safeStartActivity(Intent("com.android.settings.NEARBY_DEVICES_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) {
                openBluetoothSettings()
            }
        }
    }

    fun openSmartThingsOrDeviceControls() {
        safeStartActivity(Intent("android.service.controls.action.SHOW_CONTROLS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) {
            openCastSettings()
        }
    }

    fun openDataSaverSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            safeStartActivity(Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }) {
                openMobileDataSettings()
            }
        } else {
            openMobileDataSettings()
        }
    }

    fun openStorageSettings() {
        safeStartActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun expandSystemNotifications() {
        try {
            @Suppress("WrongConstant")
            val sbService = context.getSystemService("statusbar")
            val statusBarManager = Class.forName("android.app.StatusBarManager")
            val method = statusBarManager.getMethod("expandNotificationsPanel")
            method.invoke(sbService)
        } catch (_: Exception) {
        }
    }

    private fun safeStartActivity(intent: Intent, fallback: (() -> Unit)? = null) {
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            fallback?.invoke()
        }
    }
}
