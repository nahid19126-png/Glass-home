package com.example.data

data class WifiNetworkEntry(
    val ssid: String,
    val signalPercent: Int,
    val isSecured: Boolean,
    val isConnected: Boolean,
    val bandLabel: String
)

data class WifiDetailInfo(
    val enabled: Boolean,
    val connected: Boolean,
    val ssid: String?,
    val linkSpeedMbps: Int,
    val frequencyMhz: Int,
    val availableNetworks: List<WifiNetworkEntry> = emptyList()
)

data class MobileDataDetailInfo(
    val active: Boolean,
    val carrierName: String,
    val simStateLabel: String,
    val mobileUsageBytes: Long,
    val dataSaverEnabled: Boolean
)

data class BluetoothDeviceEntry(
    val name: String,
    val isConnected: Boolean,
    val address: String = ""
)

data class BluetoothDetailInfo(
    val hasPermission: Boolean,
    val enabled: Boolean,
    val pairedDevices: List<BluetoothDeviceEntry>
)

data class HotspotDetailInfo(
    val enabled: Boolean,
    val deviceName: String,
    val securityNote: String,
    val password: String
)

data class LocationDetailInfo(
    val enabled: Boolean,
    val gpsEnabled: Boolean,
    val networkEnabled: Boolean
)

data class InPlaceActionResult(
    val newStateActive: Boolean,
    val appliedToOsDirectly: Boolean,
    val statusMessage: String? = null
)
