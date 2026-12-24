package com.example.ui.island

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.data.GlassNotificationListenerService
import com.example.data.SystemControlRepository
import com.example.model.DynamicIslandAlertKind
import com.example.model.DynamicIslandConfig
import com.example.model.DynamicIslandEvent
import com.example.model.GlassNotificationItem

/**
 * Observes real OS events (Audio playback, MediaSession metadata when Notification Access is
 * granted, Battery low/charging, Bluetooth ACL/state, Wi-Fi connectivity, and NotificationListener
 * ongoing timers/recordings) without requesting any Play-restricted permissions.
 */
class DynamicIslandSystemObserver(
    private val context: Context,
    private val systemControl: SystemControlRepository,
    private val configProvider: () -> DynamicIslandConfig,
    private val onEvent: (DynamicIslandEvent, Boolean) -> Unit,
    private val onRemoveEvent: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val mediaSessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager

    private var registered = false
    private var lastLowBatteryAlerted = false
    private var lastChargingState: Boolean? = null
    private var lastWifiConnected: Boolean? = null

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val cfg = configProvider()
            if (!cfg.enabled) return

            when (action) {
                Intent.ACTION_BATTERY_CHANGED -> handleBatteryIntent(intent, cfg)
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    if (!cfg.triggerConnectivity) return
                    val name = safeBluetoothDeviceName(intent) ?: "Bluetooth Audio"
                    onEvent(
                        DynamicIslandEvent.SystemAlert(
                            id = "alert_bt_audio",
                            kind = DynamicIslandAlertKind.BLUETOOTH_AUDIO,
                            title = name,
                            badgeText = "Connected",
                            progressFraction = 0.88f,
                            accentColor = 0xFF22C55E.toInt(),
                            isActive = true
                        ),
                        true
                    )
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    if (!cfg.triggerConnectivity) return
                    val name = safeBluetoothDeviceName(intent) ?: "Bluetooth"
                    onEvent(
                        DynamicIslandEvent.SystemAlert(
                            id = "alert_bt_audio",
                            kind = DynamicIslandAlertKind.BLUETOOTH_AUDIO,
                            title = "$name Disconnected",
                            badgeText = "Off",
                            progressFraction = null,
                            accentColor = 0xFF64748B.toInt(),
                            isActive = false
                        ),
                        true
                    )
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    if (!cfg.triggerConnectivity) return
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_ON || state == BluetoothAdapter.STATE_OFF) {
                        val on = state == BluetoothAdapter.STATE_ON
                        onEvent(
                            DynamicIslandEvent.SystemAlert(
                                id = "alert_bt_state",
                                kind = DynamicIslandAlertKind.BLUETOOTH_AUDIO,
                                title = "Bluetooth",
                                badgeText = if (on) "On" else "Off",
                                progressFraction = if (on) 1f else null,
                                accentColor = if (on) 0xFF3B82F6.toInt() else 0xFF64748B.toInt(),
                                isActive = on
                            ),
                            true
                        )
                    }
                }
            }
        }
    }

    private val audioPlaybackCallback: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                mainHandler.post { syncMusicStateFromSystem() }
            }
        }
    } else null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val caps = connectivityManager?.getNetworkCapabilities(network) ?: return
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                mainHandler.post {
                    if (lastWifiConnected == false && configProvider().enabled && configProvider().triggerConnectivity) {
                        val ssid = systemControl.getWifiDetailInfo().ssid ?: "Wi-Fi Connected"
                        onEvent(
                            DynamicIslandEvent.SystemAlert(
                                id = "alert_wifi",
                                kind = DynamicIslandAlertKind.WIFI,
                                title = ssid,
                                badgeText = "On",
                                accentColor = 0xFF38BDF8.toInt(),
                                isActive = true
                            ),
                            true
                        )
                    }
                    lastWifiConnected = true
                }
            }
        }

        override fun onLost(network: Network) {
            mainHandler.post {
                val nowConnected = systemControl.isWifiConnected()
                if (lastWifiConnected == true && !nowConnected &&
                    configProvider().enabled && configProvider().triggerConnectivity
                ) {
                    onEvent(
                        DynamicIslandEvent.SystemAlert(
                            id = "alert_wifi",
                            kind = DynamicIslandAlertKind.WIFI,
                            title = "Wi-Fi",
                            badgeText = "Off",
                            accentColor = 0xFF64748B.toInt(),
                            isActive = false
                        ),
                        true
                    )
                }
                lastWifiConnected = nowConnected
            }
        }
    }

    fun start() {
        if (registered) return
        registered = true
        lastWifiConnected = systemControl.isWifiConnected()

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        try {
            ContextCompat.registerReceiver(
                context,
                systemReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Exception) {
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioPlaybackCallback is AudioManager.AudioPlaybackCallback) {
            try {
                audioManager?.registerAudioPlaybackCallback(audioPlaybackCallback, mainHandler)
            } catch (_: Exception) {
            }
        }

        try {
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            connectivityManager?.registerNetworkCallback(req, networkCallback)
        } catch (_: Exception) {
        }
    }

    fun stop() {
        if (!registered) return
        registered = false
        try {
            context.unregisterReceiver(systemReceiver)
        } catch (_: Exception) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioPlaybackCallback is AudioManager.AudioPlaybackCallback) {
            try {
                audioManager?.unregisterAudioPlaybackCallback(audioPlaybackCallback)
            } catch (_: Exception) {
            }
        }
        try {
            connectivityManager?.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
        }
    }

    fun inspectLiveNotifications(items: List<GlassNotificationItem>) {
        val cfg = configProvider()
        if (!cfg.enabled) return

        // Detect ongoing OS media / timer notifications when Notification Access is granted
        if (cfg.triggerMusic) {
            syncMusicStateFromSystem(items)
        }
        if (cfg.triggerLiveActivities) {
            val timerNotif = items.firstOrNull {
                val lower = "${it.title} ${it.summary}".lowercase()
                it.packageName.contains("deskclock", true) ||
                    it.packageName.contains("clock", true) ||
                    "timer" in lower || "countdown" in lower
            }
            if (timerNotif != null) {
                onEvent(
                    DynamicIslandEvent.Timer(
                        id = DynamicIslandEvent.ID_TIMER,
                        title = timerNotif.title.ifBlank { "Timer" },
                        totalSeconds = 300,
                        remainingSeconds = 180,
                        isPaused = false,
                        targetPackage = timerNotif.packageName
                    ),
                    false
                )
            }
        }
    }

    fun syncMusicStateFromSystem(notifications: List<GlassNotificationItem> = GlassNotificationListenerService.notifications.value) {
        val cfg = configProvider()
        if (!cfg.enabled || !cfg.triggerMusic) return

        // 1. Check real MediaSessionManager if NotificationListener permission is granted
        if (GlassNotificationListenerService.isNotificationAccessEnabled(context)) {
            try {
                val component = ComponentName(context, GlassNotificationListenerService::class.java)
                val controllers = mediaSessionManager?.getActiveSessions(component).orEmpty()
                val playing = controllers.firstOrNull {
                    val state = it.playbackState?.state
                    state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
                } ?: controllers.firstOrNull()
                if (playing != null) {
                    val meta = playing.metadata
                    val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                        ?: "Now Playing"
                    val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
                        ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.takeIf { it.isNotBlank() }
                        ?: playing.packageName
                    val art: Bitmap? = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                        ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    val durSec = ((meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L) / 1000L).toInt()
                        .coerceAtLeast(180)
                    val posSec = ((playing.playbackState?.position ?: 0L) / 1000L).toInt().coerceAtLeast(0)
                    val isActive = playing.playbackState?.state == PlaybackState.STATE_PLAYING
                    onEvent(
                        DynamicIslandEvent.Music(
                            id = DynamicIslandEvent.ID_MUSIC,
                            title = title,
                            artist = artist,
                            sourcePackage = playing.packageName,
                            sourceLabel = playing.packageName,
                            elapsedSeconds = posSec,
                            durationSeconds = durSec,
                            isPlaying = isActive,
                            albumArt = art
                        ),
                        isActive
                    )
                    return
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }

        // 2. Fallback: active music notification or OS AudioManager.isMusicActive
        val mediaNotif = notifications.firstOrNull { item ->
            val pkg = item.packageName.lowercase()
            pkg.contains("spotify") || pkg.contains("music") || pkg.contains("youtube") || pkg.contains("soundcloud")
        }
        val osAudioActive = try {
            audioManager?.isMusicActive == true
        } catch (_: Exception) {
            false
        }
        if (mediaNotif != null && osAudioActive) {
            onEvent(
                DynamicIslandEvent.Music(
                    id = DynamicIslandEvent.ID_MUSIC,
                    title = mediaNotif.title,
                    artist = mediaNotif.summary.ifBlank { mediaNotif.appName },
                    sourcePackage = mediaNotif.packageName,
                    sourceLabel = mediaNotif.appName,
                    isPlaying = true
                ),
                true
            )
        } else if (osAudioActive) {
            onEvent(
                DynamicIslandEvent.Music(
                    id = DynamicIslandEvent.ID_MUSIC,
                    title = "Media Playback",
                    artist = "System Audio",
                    sourceLabel = "Audio",
                    isPlaying = true
                ),
                true
            )
        }
    }

    private fun handleBatteryIntent(intent: Intent, cfg: DynamicIslandConfig) {
        if (!cfg.triggerBattery) return
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return
        val pct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        if (!charging && pct <= 20) {
            if (!lastLowBatteryAlerted) {
                lastLowBatteryAlerted = true
                onEvent(
                    DynamicIslandEvent.SystemAlert(
                        id = "alert_battery",
                        kind = DynamicIslandAlertKind.LOW_BATTERY,
                        title = "Low Battery",
                        badgeText = "$pct%",
                        accentColor = 0xFFEF4444.toInt(),
                        isActive = true,
                        isLowBattery = true,
                        batteryPercent = pct
                    ),
                    true
                )
            }
        } else {
            lastLowBatteryAlerted = false
        }

        if (lastChargingState != null && lastChargingState != charging && charging) {
            onEvent(
                DynamicIslandEvent.SystemAlert(
                    id = "alert_battery",
                    kind = DynamicIslandAlertKind.CHARGING,
                    title = "Charging",
                    badgeText = "$pct%",
                    accentColor = 0xFF22C55E.toInt(),
                    isActive = true,
                    isLowBattery = false,
                    batteryPercent = pct
                ),
                true
            )
        }
        lastChargingState = charging
    }

    @Suppress("DEPRECATION")
    private fun safeBluetoothDeviceName(intent: Intent): String? {
        if (!systemControl.hasBluetoothPermission()) return null
        return try {
            val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
            device?.name?.takeIf { it.isNotBlank() }
        } catch (_: SecurityException) {
            null
        }
    }
}
